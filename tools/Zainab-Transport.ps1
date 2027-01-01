# Fonctions partagees entre la demo manuelle et le test local sans tunnel.

# Le java.exe du PATH peut etre un lanceur Oracle qui demarre une seconde JVM : Kill n'arreterait que le lanceur.
function Get-ZainabJava {
    $settings=cmd.exe /c 'java -XshowSettings:properties -version 2>&1'
    if ($LASTEXITCODE) { throw 'Verification Java impossible.' }
    $line=$settings | Where-Object { $_ -match '^\s*java\.home = ' } | Select-Object -First 1
    $java=if ($line) { Join-Path ($line -replace '^\s*java\.home = ','').Trim() 'bin\java.exe' }
    if (!$java -or !(Test-Path $java)) { throw 'JDK 21 introuvable dans le PATH.' }
    return $java
}

function New-ZainabTransportInfo([string]$File,[string]$Arguments) {
    $info=[Diagnostics.ProcessStartInfo]::new($File,$Arguments)
    $info.UseShellExecute=$false
    $info.CreateNoWindow=$true
    foreach ($key in @($info.EnvironmentVariables.Keys)) {
        if ($key -match '^(TELEGRAM_|LLM_|MCP_|TUNNEL_|CLOUDFLARE_)') { $info.EnvironmentVariables.Remove($key) }
    }
    return $info
}

function Start-ZainabRelay {
    $port=([uri]$ZainabDemo.urls[3]).Port
    $source=Join-Path $PSScriptRoot 'TelegramRelay.java'
    $arguments='-Xmx64m -XX:TieredStopAtLevel=1 -Dsun.net.httpserver.maxReqTime=10 -Dsun.net.httpserver.maxRspTime=10 -Djdk.httpserver.maxConnections=64 "'+$source+'" '+$port
    $info=New-ZainabTransportInfo (Get-ZainabJava) $arguments
    $info.EnvironmentVariables['TELEGRAM_WEBHOOK_SECRET']=$ZainabDemo.secret
    $info.RedirectStandardOutput=$true
    try { $ZainabDemo.relay=[Diagnostics.Process]::Start($info) }
    finally { $info.EnvironmentVariables.Remove('TELEGRAM_WEBHOOK_SECRET') }
    $ready=$ZainabDemo.relay.StandardOutput.ReadLineAsync()
    if (!$ready.Wait(30000) -or $ready.Result -notmatch '^[0-9]{1,5}$' -or $ZainabDemo.relay.HasExited) {
        throw 'Relais indisponible. Verifier le JDK 21.'
    }
    $ZainabDemo.origin="http://127.0.0.1:$($ready.Result)"
}

function Get-ZainabTunnelUrl([string]$Line) {
    if ($Line -cmatch 'https://[a-z0-9-]+\.trycloudflare\.com(?=\s|\||$)') { return $Matches[0] }
}

function Start-ZainabTunnel([string]$Executable) {
    if (!$ZainabDemo.relay -or $ZainabDemo.relay.HasExited) { throw 'Relais inactif' }
    $info=New-ZainabTransportInfo $Executable "tunnel --no-autoupdate --url $($ZainabDemo.origin)"
    $info.RedirectStandardError=$true
    $info.RedirectStandardOutput=$true
    $ZainabDemo.tunnel=[Diagnostics.Process]::Start($info)
    # cloudflared publie son URL sur stderr. Ne pas enregistrer les journaux.
    $ZainabDemo.stdout=$ZainabDemo.tunnel.StandardOutput.BaseStream.CopyToAsync([IO.Stream]::Null)
    $reader=$ZainabDemo.tunnel.StandardError
    $clock=[Diagnostics.Stopwatch]::StartNew()
    $base=$null
    $connected=$false
    while ($clock.Elapsed.TotalSeconds -lt 60) {
        $line=$reader.ReadLineAsync()
        if (!$line.Wait([Math]::Max(1,60000-[int]$clock.ElapsedMilliseconds)) -or $null -eq $line.Result) { break }
        if (!$base) { $base=Get-ZainabTunnelUrl $line.Result }
        if ($line.Result -match 'Registered tunnel connection') { $connected=$true }
        if ($base -and $connected -and !$ZainabDemo.tunnel.HasExited) {
            $ZainabDemo.stderr=$reader.BaseStream.CopyToAsync([IO.Stream]::Null)
            $ZainabDemo.webhook="$base/webhooks/telegram"
            return
        }
    }
    throw 'Quick Tunnel non connecte apres attente. Verifier cloudflared et le reseau.'
}

# GET anonyme, sans redirection, cookie ni en-tete du bot. Zero signifie DNS non pret.
function Get-ZainabPublicStatus([uri]$Url) {
    Add-Type -AssemblyName System.Net.Http
    $handler=[Net.Http.HttpClientHandler]::new()
    $handler.AllowAutoRedirect=$false
    $handler.UseCookies=$false
    $client=[Net.Http.HttpClient]::new($handler)
    $client.Timeout=[TimeSpan]::FromSeconds(6)
    $response=$null
    try {
        $response=$client.GetAsync($Url,[Net.Http.HttpCompletionOption]::ResponseHeadersRead).GetAwaiter().GetResult()
        return [int]$response.StatusCode
    } catch {
        for ($cause=$_.Exception; $cause; $cause=$cause.InnerException) {
            if ($cause -is [Net.WebException] -and $cause.Status -eq 'NameResolutionFailure') { return 0 }
            if ($cause -is [Net.Sockets.SocketException] -and $cause.SocketErrorCode -in 'HostNotFound','TryAgain','NoData') { return 0 }
        }
        throw 'GET public impossible : verifier le tunnel, le reseau et TLS. Aucun enregistrement.'
    } finally {
        if ($response) { $response.Dispose() }
        $client.Dispose()
    }
}

function Register-ZainabWebhook {
    $api=Join-Path $PSScriptRoot 'Telegram-Zainab.ps1'
    $url=$ZainabDemo.webhook
    if ($url -cnotmatch '\Ahttps://[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.trycloudflare\.com/webhooks/telegram\z') {
        throw 'URL Quick Tunnel invalide : HTTPS et chemin exact requis.'
    }

    $delays=@(2,4,8,12)
    for ($attempt=0; $attempt -le $delays.Count; $attempt++) {
        if ($attempt) {
            $delay=$delays[$attempt-1]
            Write-Host "Propagation DNS : nouvelle verification dans $delay s."
            Start-Sleep -Seconds $delay
        }
        if ($ZainabDemo.tunnel.HasExited -or $ZainabDemo.relay.HasExited) { throw 'Tunnel ou relais arrete.' }
        $status=Get-ZainabPublicStatus $url
        if ($status -notin 0,405) { throw "GET public : HTTP $status au lieu de 405. Enregistrement bloque." }

        # Ne jamais remplacer un autre webhook, meme entre deux tentatives.
        $current=& $api getWebhookInfo -BotToken $ZainabDemo.bot
        if ($current.url) {
            if ($ZainabDemo.registrationAttempted -and $current.url -ceq $url) { return }
            throw 'Un webhook existe deja. Aucun remplacement automatique.'
        }
        if ($status -eq 0) {
            if ($attempt -eq $delays.Count) { throw 'DNS Cloudflare non resolu apres 5 controles publics.' }
            continue
        }
        Write-Host 'GET HTTPS public : 405 attendu, relais accessible.'
        $ZainabDemo.registrationAttempted=$true
        try {
            & $api setWebhook -BotToken $ZainabDemo.bot -WebhookUrl $url -WebhookSecret $ZainabDemo.secret
        } catch {
            if (!$_.Exception.Data['TemporaryDns'] -or $attempt -eq $delays.Count) { throw }
            Write-Warning $_.Exception.Message
            continue
        }
        $current=& $api getWebhookInfo -BotToken $ZainabDemo.bot
        if ($current.url -cne $url) { throw 'Telegram ne confirme pas le webhook de cette session.' }
        return
    }
}
