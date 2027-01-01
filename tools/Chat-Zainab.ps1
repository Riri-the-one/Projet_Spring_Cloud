$ErrorActionPreference='Stop'
if (!$global:ZainabDemo) { throw 'Lancer Start-ZainabDemo dans cette console.' }
if ($ZainabDemo.live) { throw 'Capture locale desactivee en mode Telegram reel.' }
$urls=$ZainabDemo.urls
$headers=@{'X-Telegram-Bot-Api-Secret-Token'=$ZainabDemo.secret}
Write-Host 'TicketFlow | Catalogue public uniquement. Tapez exit pour quitter.'
while ($true) {
    $question=Read-Host 'Vous'
    if ($null -eq $question -or $question.Trim() -eq 'exit') { break }
    if ([string]::IsNullOrWhiteSpace($question)) { continue }
    $id=[BitConverter]::ToInt64([guid]::NewGuid().ToByteArray(),0) -band [long]::MaxValue
    $message=@{date=[DateTimeOffset]::UtcNow.ToUnixTimeSeconds();chat=@{id=1};text=$question}
    $body=@{update_id=$id;message=$message} | ConvertTo-Json -Depth 4 -Compress
    try {
        $null=Invoke-RestMethod "$($urls[3])/webhooks/telegram" -Method Post -ContentType 'application/json; charset=utf-8' -Headers $headers -Body ([Text.Encoding]::UTF8.GetBytes($body)) -TimeoutSec 10
        $end=(Get-Date).AddSeconds(30)
        do {
            Start-Sleep -Milliseconds 200
            $result=Invoke-WebRequest "$($urls[2])/capture?update=$id" -UseBasicParsing -Headers $headers -TimeoutSec 3
        } until ($result.Headers['X-AI-Source'] -or (Get-Date) -gt $end)
        if (!$result.Headers['X-AI-Source']) { Write-Warning 'Delai de reponse depasse'; continue }
        Write-Host "[$($result.Headers['X-AI-Source'])] $($result.Content)"
    } catch { Write-Warning 'Gateway ou assistant inaccessible. Verifier la demo.' }
}
