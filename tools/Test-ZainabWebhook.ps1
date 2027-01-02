# Test autonome : Bot API redirigee uniquement dans une copie en memoire et sur disque temporaire.
$ErrorActionPreference='Stop'
if ($global:ZainabDemo) { throw 'Utiliser une console sans demo active.' }
$folder=Join-Path ([IO.Path]::GetTempPath()) ('webhook-'+[guid]::NewGuid().ToString('N'))
$null=New-Item -ItemType Directory -Path $folder
$fixture=$null
try {
    . "$PSScriptRoot\Zainab-Transport.ps1"
    $info=New-ZainabTransportInfo (Get-ZainabJava) ('"'+$PSScriptRoot+'\WebhookFixture.java"')
    $info.RedirectStandardOutput=$true
    $fixture=[Diagnostics.Process]::Start($info)
    $ready=$fixture.StandardOutput.ReadLineAsync()
    if (!$ready.Wait(20000) -or $ready.Result -notmatch '^\d+$') { throw 'Fixture indisponible' }
    $local="http://127.0.0.1:$($ready.Result)"
    $api=(Get-Content -Raw "$PSScriptRoot\Telegram-Zainab.ps1").Replace('https://api.telegram.org',$local)
    if ($api.Contains('api.telegram.org') -or !$api.Contains($local)) { throw 'API non isolee' }
    Set-Content "$folder\Telegram-Zainab.ps1" $api -Encoding UTF8
    Copy-Item "$PSScriptRoot\Stop-ZainabDemo.ps1" $folder
    $transport=(Get-Content -Raw "$PSScriptRoot\Zainab-Transport.ps1").Replace('$client.GetAsync($Url,','$client.GetAsync($local+"/webhooks/telegram",')
    if (!$transport.Contains('$client.GetAsync($local+')) { throw 'GET non isole' }
    Set-Content "$folder\Zainab-Transport.ps1" $transport -Encoding UTF8
    . "$folder\Zainab-Transport.ps1"
    function Start-Sleep([int]$Seconds) { if ($Seconds -notin 4,8,12,16,20,30) { throw 'Delai incorrect' } }
    $bot=ConvertTo-SecureString '123:fiction' -AsPlainText -Force
    function Test-WebhookCase($case,$expected,$errorPattern) {
        $null=Invoke-RestMethod "$local/case/$case" -TimeoutSec 3
        $ZainabDemo=@{webhook='https://test-123.trycloudflare.com/webhooks/telegram';bot=$bot;secret='fixture_secret';
            tunnel=@{HasExited=$false};relay=@{HasExited=$false}}
        if ($case -eq 'path') { $ZainabDemo.webhook+='/' }
        if ($case -eq 'dns') {
            $counter=@{n=0}
            function Get-ZainabPublicStatus { if (++$counter.n -eq 1) { return 0 }; return 405 }
        }
        $message=''
        $ZainabDemo.origin=$local
        if ($case -eq 'rotate' -or $case -eq 'limit') {
            $ZainabDemo.round=0
            function Start-ZainabTunnel {
                $ZainabDemo.round++
                $ZainabDemo.webhook='https://test-123.trycloudflare.com/webhooks/telegram'
                $ZainabDemo.tunnel=@{HasExited=$false}
                $ZainabDemo.tunnel | Add-Member ScriptMethod Kill {}
                $ZainabDemo.tunnel | Add-Member ScriptMethod WaitForExit { return $true }
                $ZainabDemo.tunnel | Add-Member ScriptMethod Dispose {}
            }
            function Get-ZainabPublicStatus { if (!$ZainabDemo.round -or ($case -eq 'rotate' -and $ZainabDemo.round -eq 2)) { return 405 }; return 0 }
            function Get-ZainabDnsStatus { return 0 }
        }
        try {
            if ($case -eq 'stopPoll') {
                $checks=@{count=0}
                function Test-ZainabStop { return (++$checks.count -gt 1) }
                Start-ZainabPolling 'fixture'
            }
            elseif ($case -eq 'poll') { Start-ZainabPolling 'fixture' }
            elseif ($case -eq 'stopHook') {
                $global:ZainabDemo=$ZainabDemo
                $ZainabDemo.bot=$bot.Copy()
                Register-ZainabWebhook
                $ZainabDemo.tunnel=$ZainabDemo.relay=$null
                & "$folder\Stop-ZainabDemo.ps1"
                if ($global:ZainabDemo) { throw 'Session encore active' }
            }
            elseif ($case -in 'rotate','limit') { Connect-ZainabWebhook 'fixture' }
            else { Register-ZainabWebhook }
        } catch { $message=$_.Exception.Message }
        $calls=(Invoke-WebRequest "$local/calls" -UseBasicParsing -TimeoutSec 3)
        $trace=[Text.Encoding]::UTF8.GetString($calls.RawContentStream.ToArray())
        if ($message -match 'fixture_secret|123:fiction|gsk_fake') { throw 'Diagnostic non expurge' }
        if ($trace -cne $expected -or $message -notmatch $errorPattern) { throw "$case : trace=$trace ; $message" }
        Write-Host "$case OK ($trace)"
    }
    Test-WebhookCase poll IUMBU 'getUpdates : 409'
    Test-WebhookCase stopPoll IUMBU '^$'
    Test-WebhookCase stopHook GISIIDI '^$'
    Test-WebhookCase rotate ISI '^$'
    Test-WebhookCase limit '' 'Deux tunnels'
    Test-WebhookCase success GISI '^$'
    Test-WebhookCase dns ISI '^$'
    Test-WebhookCase retry GISGISI '^$'
    Test-WebhookCase permanent GIS 'HTTP 400, error_code=400, description=Bad Request: invalid port'
    Test-WebhookCase permanentDns GIS 'invalid hostname'
    Test-WebhookCase invalid GIS 'JSON invalide'
    Test-WebhookCase race GISGI 'existe deja'
    Test-WebhookCase exhaust ('GIS'*7) 'Temporary failure'
    Test-WebhookCase redirect G 'HTTP 302'
    Test-WebhookCase path '' 'URL Quick Tunnel invalide'
} finally {
    if ($fixture -and !$fixture.HasExited) { $fixture.Kill(); $null=$fixture.WaitForExit(5000) }
    if ($bot -is [Security.SecureString]) { $bot.Dispose() }
    foreach ($name in 'Telegram-Zainab.ps1','Zainab-Transport.ps1','Stop-ZainabDemo.ps1') {
        $file=Join-Path $folder $name
        if (Test-Path -LiteralPath $file) { Remove-Item -LiteralPath $file }
    }
    [IO.Directory]::Delete($folder)
}
