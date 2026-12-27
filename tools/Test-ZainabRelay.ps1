# Aucune connexion externe : seulement une demo mock et le relais de boucle locale.
$ErrorActionPreference='Stop'
if ($global:ZainabDemo) { throw 'Arreter la demo existante avant ce test isole.' }
. "$PSScriptRoot\Zainab-Transport.ps1"
Add-Type -AssemblyName System.Net.Http
$client=[Net.Http.HttpClient]::new()
$client.Timeout=[TimeSpan]::FromSeconds(12)
function Test-RelayRequest($method,$path,$secret,$expected,$json='{}') {
    $request=[Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::new($method),$ZainabDemo.origin+$path)
    try {
        if ($secret) { $request.Headers.Add('X-Telegram-Bot-Api-Secret-Token',$secret) }
        if ($method -eq 'POST') { $request.Content=[Net.Http.StringContent]::new($json,[Text.Encoding]::UTF8,'application/json') }
        $result=$client.SendAsync($request).GetAwaiter().GetResult()
        if ([int]$result.StatusCode -ne $expected) { throw "$method $path : $([int]$result.StatusCode) au lieu de $expected" }
        if ($result.Content.ReadAsByteArrayAsync().Result.Length) { throw 'Corps amont expose' }
        Write-Host "$method $path : $expected"
    } finally { $request.Dispose() }
}
try {
    if ((Get-ZainabTunnelUrl 'INF | https://demo-123.trycloudflare.com |') -cne 'https://demo-123.trycloudflare.com' -or
        (Get-ZainabTunnelUrl 'https://demo.trycloudflare.com.invalid')) { throw 'Extraction URL invalide' }
    & "$PSScriptRoot\Start-ZainabDemo.ps1" -NoBuild
    Start-ZainabRelay
    $secret=$ZainabDemo.secret
    $route='/webhooks/telegram'
    foreach ($path in '/','/mcp','/capture','/actuator/health','/api/events','/webhooks/telegram/','/webhooks/telegram?x=1','/webhooks/other') {
        Test-RelayRequest POST $path $secret 404
    }
    foreach ($verb in 'GET','PUT','DELETE','OPTIONS') { Test-RelayRequest $verb $route $secret 405 }
    Test-RelayRequest POST $route $null 403
    Test-RelayRequest POST $route 'incorrect' 403
    Test-RelayRequest POST $route $secret 413 ('a'*32769)
    Test-RelayRequest POST $route $secret 400
    $now=[DateTimeOffset]::UtcNow
    $body=@{update_id=77;message=@{date=$now.ToUnixTimeSeconds();chat=@{id=1};text='/event 12'}} | ConvertTo-Json -Depth 4
    Test-RelayRequest POST $route $secret 200 $body
    Test-RelayRequest POST $route $secret 200 $body
    $headers=@{'X-Telegram-Bot-Api-Secret-Token'=$secret}
    $end=(Get-Date).AddSeconds(25)
    do {
        Start-Sleep -Milliseconds 300
        $reply=Invoke-RestMethod "$($ZainabDemo.urls[2])/capture?update=77" -Headers $headers -TimeoutSec 4
    } until ($reply -or (Get-Date) -gt $end)
    if (!$reply -or !$reply.Contains('Concert Atlas')) { throw 'Reponse Event absente' }
    Write-Host "Relais -> Gateway -> Assistant -> MCP -> Event : $reply"
    & "$PSScriptRoot\Test-ZainabDemo.ps1" -Panne
} finally {
    $client.Dispose()
    & "$PSScriptRoot\Stop-ZainabDemo.ps1"
}
