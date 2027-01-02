$ErrorActionPreference='Stop'
if (!$global:ZainabDemo) { return }
$failed=@()
try {
    if ($ZainabDemo.registrationAttempted) {
        $api=Join-Path $PSScriptRoot 'Telegram-Zainab.ps1'
        $current=& $api getWebhookInfo -BotToken $ZainabDemo.bot
        if ($current.url -and $current.url -ceq $ZainabDemo.webhook) {
            & $api deleteWebhook -BotToken $ZainabDemo.bot
            $after=& $api getWebhookInfo -BotToken $ZainabDemo.bot
            if ($after.url -ceq $ZainabDemo.webhook) { throw 'Webhook encore actif' }
        } elseif ($current.url) { Write-Warning 'Webhook remplace ailleurs : conserve.' }
    }
} catch { $failed+='Telegram : retrait non confirme, verifier getWebhookInfo manuellement' }
finally {
    foreach ($child in (@($ZainabDemo.tunnel,$ZainabDemo.relay)+$ZainabDemo.processes)) {
        if (!$child) { continue }
        try {
            if (!$child.HasExited) {
                $child.Kill()
                if (!$child.WaitForExit(10000)) { throw 'Delai' }
            }
            $child.Dispose()
        } catch { $failed+="Arret incomplet du processus $($child.Id)" }
    }
    if ($ZainabDemo.bot) { $ZainabDemo.bot.Dispose() }
    if ($ZainabDemo.guard) { $ZainabDemo.guard.Dispose() }
    $ZainabDemo.Clear()
    $global:ZainabDemo=$null
}
if ($failed.Count) { Write-Warning ($failed -join '; ') }
