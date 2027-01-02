param(
    [Parameter(Mandatory)][ValidateSet('getMe','getUpdates','setWebhook','getWebhookInfo','deleteWebhook')][string]$Action,
    [Security.SecureString]$BotToken,
    [string]$WebhookUrl=$env:TELEGRAM_WEBHOOK_URL,
    [string]$WebhookSecret=$env:TELEGRAM_WEBHOOK_SECRET,
    [long]$Offset=0,
    [switch]$Acknowledge
)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Net.Http
$credential=if ($BotToken) { [Net.NetworkCredential]::new('', $BotToken).Password } else { $env:TELEGRAM_BOT_TOKEN }
if ($credential -notmatch '^[0-9]+:[A-Za-z0-9_-]+$') { throw 'Format du jeton BotFather incorrect.' }
$data=@{}
if ($Action -eq 'getUpdates') {
    $data=@{offset=$Offset;timeout=10;limit=10;allowed_updates=@('message','callback_query')}
    if ($Acknowledge) { $data.timeout=0; $data.limit=1 }
}
if ($Action -eq 'setWebhook') {
    $url=$null
    if (![uri]::TryCreate($WebhookUrl,[UriKind]::Absolute,[ref]$url) -or $WebhookUrl -cne $url.AbsoluteUri) { throw 'URL webhook non canonique' }
    if (!$url.IsAbsoluteUri -or $url.Scheme -ne 'https' -or $url.UserInfo -or $url.Query -or $url.Fragment -or $url.AbsolutePath -cne '/webhooks/telegram') { throw 'URL HTTPS exacte requise' }
    if ($WebhookSecret -notmatch '^[a-zA-Z0-9_-]{1,256}$') { throw 'Secret webhook invalide' }
    $data=@{url=$url.AbsoluteUri;secret_token=$WebhookSecret;allowed_updates=@('message','callback_query');max_connections=4}
}
$handler=[Net.Http.HttpClientHandler]::new()
$handler.AllowAutoRedirect=$false
$client=[Net.Http.HttpClient]::new($handler)
$client.Timeout=[TimeSpan]::FromSeconds(15)
$status='reseau'
$response=$null
$payload=$null
$diagnostic=$null
$temporaryDns=$false
try {
    $payload=[Net.Http.StringContent]::new(($data | ConvertTo-Json -Depth 4 -Compress),[Text.Encoding]::UTF8,'application/json')
    $response=$client.PostAsync("https://api.telegram.org/bot$credential/$Action",$payload).GetAwaiter().GetResult()
    $status=[int]$response.StatusCode
    # Telegram fournit aussi error_code et description sur les reponses non 2xx.
    $raw=$response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
    $result=$null
    try { $result=ConvertFrom-Json -InputObject $raw -ErrorAction Stop } catch { $result=$null }
    if (!$response.IsSuccessStatusCode -or $result.ok -isnot [bool] -or !$result.ok) {
        $code=if ($result.error_code -is [int] -or $result.error_code -is [long]) { $result.error_code } else { $status }
        $description='Reponse Telegram absente ou JSON invalide.'
        if ($result.description -is [string] -and $result.description.Trim()) {
            $description=$result.description
            foreach ($value in @($credential,$WebhookSecret,$env:LLM_API_KEY,$env:TELEGRAM_BOT_TOKEN,$env:TELEGRAM_WEBHOOK_SECRET)) {
                if ($value) {
                    $description=$description.Replace($value,'[masque]').Replace([uri]::EscapeDataString($value),'[masque]')
                }
            }
            $description=$description -replace '(?i)https?://\S+|[0-9]+(?::|%3a)[a-z0-9_-]{12,}|(?:gsk_|sk-)[a-z0-9_-]+|[a-z0-9_-]{32,}','[masque]'
            $description=($description -replace '[\p{Cc}\p{Cf}]',' ').Trim()
            $description=$description.Substring(0,[Math]::Min(350,$description.Length))
        }
        $temporaryDns=$Action -eq 'setWebhook' -and $status -eq 400 -and $code -eq 400 -and
            $description -match '(?i)temporary failure in name resolution|failed to resolve host:\s*(?:temporary failure|try again)'
        $diagnostic="Telegram $Action : HTTP $status, error_code=$code, description=$description"
        throw 'Refus Telegram'
    }
    switch ($Action) {
        'getUpdates' {
            if ($result.result -isnot [array]) { throw 'Lot Telegram invalide' }
            $result.result
        }
        'getMe' {
            if (!$result.result.is_bot -or !$result.result.username) { throw 'Bot invalide' }
            $result.result.username
        }
        'getWebhookInfo' {
            if ($result.result.url -isnot [string]) { throw 'Etat absent' }
            $result.result | Select-Object url,pending_update_count,last_error_date
        }
        default { if ($result.result -ne $true) { throw 'Echec' }; Write-Host "$Action OK" }
    }
} catch {
    if ($Action -eq 'getUpdates') { $diagnostic="Telegram getUpdates : $status." }
    if (!$diagnostic) { $diagnostic="Telegram $Action ($status) : connexion impossible ou reponse inattendue." }
    $failure=[InvalidOperationException]::new($diagnostic)
    $failure.Data['Status']=$status
    $failure.Data['TemporaryDns']=$temporaryDns
    throw $failure
}
finally {
    $credential=$null
    if ($response) { $response.Dispose() }
    if ($payload) { $payload.Dispose() }
    $client.Dispose()
}
