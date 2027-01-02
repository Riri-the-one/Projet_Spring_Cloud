# Fonctions partagees entre la demo manuelle et le test local sans tunnel.

# Un Job Windows par lancement : si la console disparait, le dernier handle est ferme
# et Windows termine uniquement ses enfants. Aucun balayage des PID ou des noms Java.
function New-ZainabProcessJob {
    if (!('TicketFlow.DemoJob' -as [type])) {
        Add-Type -Path "$PSScriptRoot\DemoJob.cs"
    }
    return [TicketFlow.DemoJob]::new()
}

function Start-ZainabChild([Diagnostics.ProcessStartInfo]$Info) {
    $child=[Diagnostics.Process]::Start($Info)
    try {
        if ($ZainabDemo.job) { $ZainabDemo.job.Attach($child) }
        return $child
    } catch {
        if (!$child.HasExited) { $child.Kill(); $null=$child.WaitForExit(10000) }
        $child.Dispose()
        throw
    }
}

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
    try { $ZainabDemo.relay=Start-ZainabChild $info }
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

function Test-ZainabStop {
    return ($ZainabDemo.stopSignal -and [IO.File]::Exists($ZainabDemo.stopSignal))
}

function Start-ZainabTunnel([string]$Executable) {
    if (!$ZainabDemo.relay -or $ZainabDemo.relay.HasExited) { throw 'Relais inactif' }
    $info=New-ZainabTransportInfo $Executable "tunnel --no-autoupdate --url $($ZainabDemo.origin)"
    $info.RedirectStandardError=$true
    $info.RedirectStandardOutput=$true
    $ZainabDemo.tunnel=Start-ZainabChild $info
    # cloudflared publie son URL sur stderr. Ne pas enregistrer les journaux.
    $ZainabDemo.stdout=$ZainabDemo.tunnel.StandardOutput.BaseStream.CopyToAsync([IO.Stream]::Null)
    $reader=$ZainabDemo.tunnel.StandardError
    $clock=[Diagnostics.Stopwatch]::StartNew()
    $base=$null
    $connected=$false
    while ($clock.Elapsed.TotalSeconds -lt 60) {
        if (Test-ZainabStop) { throw 'Demarrage annule.' }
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
    Throw-ZainabUnavailable "Quick Tunnel non connecte (URL detectee : $([bool]$base), connexion : $connected)."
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
        return -1 # Aucun succes presume, y compris en cas d'erreur TLS.
    } finally {
        if ($response) { $response.Dispose() }
        $client.Dispose()
    }
}

# Un NXDOMAIN initial peut rester en cache apres la publication publique.
# Ne remplacer la resolution que pour ce GET anonyme, jamais pour Telegram.
function Get-ZainabDnsStatus([uri]$Url) {
    $curl=Get-Command curl.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if (!$curl) { return 0 }
    foreach ($resolver in 'https://dns.google/resolve','https://cloudflare-dns.com/dns-query') {
        try {
            $dns=Invoke-RestMethod ($resolver+'?name='+$Url.Host+'&type=A') -Headers @{Accept='application/dns-json'} -MaximumRedirection 0 -TimeoutSec 4 -ErrorAction Stop
            if ($dns.Status -ne 0) { continue }
            foreach ($record in $dns.Answer) {
                if ($record.type -ne 1 -or $record.name.TrimEnd('.') -ine $Url.Host -or $record.data -notmatch '^[0-9]{1,3}(\.[0-9]{1,3}){3}$') { continue }
                # -q ignore curlrc ; URL originale pour SNI et verification du certificat.
                $arguments="-q -s --max-time 8 --resolve $($Url.Host):443:$($record.data) -o NUL -w %{http_code} $($Url.AbsoluteUri)"
                $info=New-ZainabTransportInfo $curl.Source $arguments
                $info.RedirectStandardOutput=$true
                $proc=[Diagnostics.Process]::Start($info)
                try {
                    if (!$proc.WaitForExit(10000)) { $proc.Kill(); continue }
                    $code=$proc.StandardOutput.ReadToEnd()
                    if (!$proc.ExitCode -and $code -match '^[1-5][0-9]{2}$') {
                        Write-Host "DNS local indisponible, DNS public valide, HTTPS $code."
                        return [int]$code
                    }
                } finally { $proc.Dispose() }
            }
        } catch { continue }
    }
    return 0
}

function Throw-ZainabUnavailable([string]$Message) {
    $failure=[InvalidOperationException]::new($Message)
    $failure.Data['TunnelUnavailable']=$true
    throw $failure
}

function Connect-ZainabWebhook([string]$Executable) {
    if ((Get-ZainabPublicStatus ($ZainabDemo.origin+'/webhooks/telegram')) -ne 405) { throw 'Relais local indisponible.' }
    for ($round=1; $round -le 2; $round++) {
        Write-Host "Quick Tunnel $round/2"
        try {
            Start-ZainabTunnel $Executable
            Register-ZainabWebhook
            return
        } catch {
            if (!$_.Exception.Data['TunnelUnavailable']) { throw }
            if ($round -eq 2) { throw "$($_.Exception.Message) Deux tunnels en echec. Alternative : -Telegram -Polling." }
            Write-Warning $_.Exception.Message
            $old=$ZainabDemo.tunnel
            if ($old) {
                if (!$old.HasExited) { $old.Kill(); if (!$old.WaitForExit(5000)) { throw 'Arret tunnel impossible.' } }
                $old.Dispose()
                $ZainabDemo.tunnel=$null
            }
            $ZainabDemo.registrationAttempted=$false
            $ZainabDemo.webhook=$null
        }
    }
}

function Register-ZainabWebhook {
    $api=Join-Path $PSScriptRoot 'Telegram-Zainab.ps1'
    $url=$ZainabDemo.webhook
    if ($url -cnotmatch '\Ahttps://[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.trycloudflare\.com/webhooks/telegram\z') {
        throw 'URL Quick Tunnel invalide : HTTPS et chemin exact requis.'
    }

    $delays=@(4,8,12,16,20,30)
    for ($attempt=0; $attempt -le $delays.Count; $attempt++) {
        if ($attempt) {
            $delay=$delays[$attempt-1]
            Write-Host "Propagation DNS : nouvelle verification dans $delay s."
            if ($ZainabDemo.stopSignal) {
                for ($s=0; $s -lt $delay -and !(Test-ZainabStop); $s++) { Start-Sleep -Seconds 1 }
            } else { Start-Sleep -Seconds $delay }
        }
        if (Test-ZainabStop) { throw 'Demarrage annule.' }
        if ($ZainabDemo.relay.HasExited) { throw 'Relais arrete.' }
        if ($ZainabDemo.tunnel.HasExited) { Throw-ZainabUnavailable 'Tunnel arrete.' }
        $status=Get-ZainabPublicStatus $url
        if ($status -eq 0 -and $attempt) { $status=Get-ZainabDnsStatus $url }
        if ($status -in 0,-1,502,503,504,530) {
            if ($attempt -eq $delays.Count) { Throw-ZainabUnavailable "Tunnel inaccessible (0=DNS, -1=transport/TLS, sinon HTTP) : $status." }
            continue
        }
        if ($status -ne 405) { throw "GET public : HTTP $status au lieu de 405. Enregistrement bloque." }

        # Ne jamais remplacer un autre webhook, meme entre deux tentatives.
        $current=& $api getWebhookInfo -BotToken $ZainabDemo.bot
        if ($current.url) {
            if ($ZainabDemo.registrationAttempted -and $current.url -ceq $url) { return }
            throw "Un webhook existe deja. Aucun remplacement automatique. Utiliser l'option 8 du menu."
        }
        Write-Host 'GET HTTPS public : 405 attendu, relais accessible.'
        if (Test-ZainabStop) { throw 'Demarrage annule.' }
        $ZainabDemo.registrationAttempted=$true
        try {
            & $api setWebhook -BotToken $ZainabDemo.bot -WebhookUrl $url -WebhookSecret $ZainabDemo.secret
        } catch {
            if (!$_.Exception.Data['TemporaryDns']) { throw }
            if ($attempt -eq $delays.Count) { Throw-ZainabUnavailable $_.Exception.Message }
            Write-Warning $_.Exception.Message
            continue
        }
        $current=& $api getWebhookInfo -BotToken $ZainabDemo.bot
        if ($current.url -cne $url) { throw 'Telegram ne confirme pas le webhook de cette session.' }
        return
    }
}

# Premier plan : Ctrl+C declenche le finally du lanceur. Aucun webhook supprime.
function Start-ZainabPolling([string]$BotName) {
    $api=Join-Path $PSScriptRoot 'Telegram-Zainab.ps1'
    if ((& $api getWebhookInfo -BotToken $ZainabDemo.bot).url) { throw "Webhook actif : polling refuse. Utiliser l'option 8 du menu." }
    $endpoint=[uri]($ZainabDemo.origin+'/webhooks/telegram')
    if ($endpoint.Host -ne '127.0.0.1' -or $endpoint.Scheme -ne 'http') { throw 'Relais non local.' }
    $handler=[Net.Http.HttpClientHandler]::new()
    $handler.AllowAutoRedirect=$false
    $handler.UseProxy=$false
    $client=[Net.Http.HttpClient]::new($handler)
    $client.Timeout=[TimeSpan]::FromSeconds(15)
    $offset=0L
    $errors=0
    try {
        $client.DefaultRequestHeaders.Add('X-Telegram-Bot-Api-Secret-Token',[string]$ZainabDemo.secret)
        Write-Host "Polling : ouvrir https://t.me/$BotName et envoyer /start. Q pour arreter."
        while (!$ZainabDemo.relay.HasExited) {
            if ((Test-ZainabStop) -or (![Console]::IsInputRedirected -and [Console]::KeyAvailable -and [Console]::ReadKey($true).Key -eq 'Q')) {
                # Confirmer uniquement les updates deja traites, sans consommer le suivant.
                if ($offset) { $null=& $api getUpdates -BotToken $ZainabDemo.bot -Offset $offset -Acknowledge }
                return
            }
            try {
                $batch=@(& $api getUpdates -BotToken $ZainabDemo.bot -Offset $offset)
                $errors=0
            } catch {
                if ($_.Exception.Data['Status'] -notin 'reseau',500,502,503,504 -or ++$errors -gt 3) { throw }
                Start-Sleep -Seconds (2*$errors)
                continue
            }
            foreach ($update in $batch) {
                if ($update.update_id -isnot [int] -and $update.update_id -isnot [long]) { throw 'Identifiant absent.' }
                if ($update.update_id -lt $offset) { continue }
                if ($update.message -or $update.callback_query) {
                    $body=$response=$null
                    try {
                        $json=ConvertTo-Json -InputObject $update -Compress -Depth 64
                        $body=[Net.Http.StringContent]::new($json,[Text.Encoding]::UTF8,'application/json')
                        $response=$client.PostAsync($endpoint,$body).GetAwaiter().GetResult()
                        if (!$response.IsSuccessStatusCode) { throw 'Refus' }
                    } catch { throw 'Echec du relais local : mise a jour non acquittee.' }
                    finally {
                        if ($response) { $response.Dispose() }
                        if ($body) { $body.Dispose() }
                    }
                }
                $offset=[long]$update.update_id+1
            }
        }
        throw 'Relais arrete.'
    } finally { $client.Dispose() }
}
