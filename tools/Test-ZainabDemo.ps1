param([switch]$Panne)
$ErrorActionPreference='Stop'
if (!$global:ZainabDemo) { throw 'Lancer Start-ZainabDemo dans cette console' }
if ($ZainabDemo.live) { throw 'Capture locale desactivee en mode Telegram reel.' }
$urls=$ZainabDemo.urls
$headers=@{'X-Telegram-Bot-Api-Secret-Token'=$ZainabDemo.secret}
function Read-ZainabReply {
    Invoke-RestMethod "$($urls[2])/capture" -Headers $headers -TimeoutSec 3
}
function Test-ZainabUpdate($text,$expected) {
    $now=[DateTimeOffset]::UtcNow
    $body=@{update_id=$now.ToUnixTimeMilliseconds();message=@{date=$now.ToUnixTimeSeconds();chat=@{id=1};text=$text}} | ConvertTo-Json -Depth 4
    foreach ($copy in 1,2) {
        $null=Invoke-RestMethod "$($urls[3])/webhooks/telegram" -Method Post -ContentType application/json -Body $body -Headers $headers -TimeoutSec 10
    }
    $end=(Get-Date).AddSeconds(25)
    do { Start-Sleep -Milliseconds 250; $reply=Read-ZainabReply } until ($reply -or (Get-Date) -gt $end)
    Write-Host "$text => $reply"
    foreach ($value in $expected) {
        if (!$reply -or !$reply.Contains($value) -or $reply.Contains('Secret')) { throw "Reponse incorrecte : $value" }
    }
    Start-Sleep -Milliseconds 500
    if (Read-ZainabReply) { throw 'Doublon' }
}
$event=Invoke-RestMethod "$($urls[0])/api/events/12" -TimeoutSec 5
if ($event.status -ne 'PUBLISHED' -or $event.title -ne 'Concert Atlas') { throw 'Event incorrect' }
$facts=@($event.title,([datetimeoffset]$event.startsAt).UtcDateTime.ToString('yyyy-MM-ddTHH:mm:ssZ'),[string][int]$event.price)
Test-ZainabUpdate '/search concert' $facts
Test-ZainabUpdate '/event 12' $facts
Test-ZainabUpdate 'Find Atlas' 'Price'
Test-ZainabUpdate '/event 13' 'introuvable'
Test-ZainabUpdate 'Paie' 'transactions'
if ($Panne) {
    $ZainabDemo.processes[1].Kill()
    Test-ZainabUpdate '/event 12' 'indisponible'
}
