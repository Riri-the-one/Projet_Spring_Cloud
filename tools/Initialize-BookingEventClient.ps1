# Windows PowerShell. Supply a short-lived admin access token issued for this installation.
[CmdletBinding()]
param([ValidateRange(1,65535)][int]$Port = 8180)
$ErrorActionPreference = 'Stop'
$base = "http://localhost:$Port"
$issuer = "$base/realms/ticketflow"
$clients = "$base/admin/realms/ticketflow/clients"
$infra = Join-Path $PSScriptRoot '../infra'
$realm = Get-Content "$infra/keycloak/ticketflow-realm.json" -Raw -Encoding UTF8 | ConvertFrom-Json
$client = $realm.clients | Where-Object clientId -eq 'ticketflow-booking-service'
$inputToken = Read-Host 'Jeton administrateur Keycloak temporaire (saisie masquee)' -AsSecureString
$auth = @{ Authorization = 'Bearer ' + [Net.NetworkCredential]::new('', $inputToken).Password }
function Read-Admin($uri) {
    Invoke-RestMethod -Uri $uri -Headers $auth -MaximumRedirection 0
}
function Decode-Base64Url([string]$value) {
    $value = $value.Replace('-', '+').Replace('_', '/')
    [Convert]::FromBase64String($value.PadRight($value.Length + (4 - $value.Length % 4) % 4, '='))
}
$query = "${clients}?clientId=$($client.clientId)"
$found = @((Read-Admin $query) | Where-Object clientId -eq $client.clientId)
if (!$found.Count) {
    Invoke-RestMethod -Method Post -Uri $clients -Headers $auth -MaximumRedirection 0 -ContentType application/json -Body ($client | ConvertTo-Json -Depth 10) | Out-Null
    $found = @((Read-Admin $query) | Where-Object clientId -eq $client.clientId)
}
if ($found.Count -ne 1) { throw 'Client introuvable ou ambigu.' }
$uri = "$clients/$($found[0].id)"
$current = Read-Admin $uri
foreach ($field in 'enabled','protocol','publicClient','clientAuthenticatorType','serviceAccountsEnabled','standardFlowEnabled','implicitFlowEnabled','directAccessGrantsEnabled','fullScopeAllowed') {
    if ($current.$field -ne $client.$field) { throw "Client existant divergent ($field). Examiner ses usages avant modification." }
}
$account = Read-Admin "$uri/service-account-user"
$key = (Read-Admin "$uri/client-secret").value
if (!$key) { throw 'Secret absent. Verifier les credentials du client dans Keycloak.' }
$jwt = (Invoke-RestMethod -Method Post -Uri "$issuer/protocol/openid-connect/token" -MaximumRedirection 0 -Body @{
    client_id = $client.clientId
    client_secret = $key
    grant_type = 'client_credentials'
}).access_token
$h,$p,$s = $jwt.Split('.')
$header = [Text.Encoding]::UTF8.GetString((Decode-Base64Url $h)) | ConvertFrom-Json
$claims = [Text.Encoding]::UTF8.GetString((Decode-Base64Url $p)) | ConvertFrom-Json
$keys = (Invoke-RestMethod "$issuer/protocol/openid-connect/certs" -MaximumRedirection 0).keys
$jwk = @($keys | Where-Object { $_.kid -ceq $header.kid -and $_.kty -ceq 'RSA' -and $_.use -ceq 'sig' })
if ($header.alg -cne 'RS256' -or $jwk.Count -ne 1) { throw 'Cle de signature inattendue.' }
$rsa = [Security.Cryptography.RSA]::Create()
try {
    $parameters = New-Object Security.Cryptography.RSAParameters
    $parameters.Modulus = Decode-Base64Url $jwk[0].n
    $parameters.Exponent = Decode-Base64Url $jwk[0].e
    $rsa.ImportParameters($parameters)
    if (!$rsa.VerifyData([Text.Encoding]::ASCII.GetBytes("$h.$p"), [byte[]](Decode-Base64Url $s), [Security.Cryptography.HashAlgorithmName]::SHA256, [Security.Cryptography.RSASignaturePadding]::Pkcs1)) {
        throw 'Signature JWT invalide.'
    }
} finally { $rsa.Dispose() }
$now = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
if ($claims.iss -cne $issuer -or $claims.azp -cne $client.clientId -or !$account.id -or $claims.sub -cne $account.id -or
    @($claims.aud).Count -ne 1 -or @($claims.aud) -cnotcontains 'event-service' -or $claims.exp -le $now -or
    $claims.iat -gt $now -or $claims.exp -le $claims.iat -or $claims.realm_access -or $claims.resource_access) { throw 'Claims JWT inattendus.' }
$secureKey = ConvertTo-SecureString $key -AsPlainText -Force
$secureKey | ConvertFrom-SecureString | Set-Content "$infra/.env.booking-secret.dpapi" -Encoding Ascii
"BOOKING_SERVICE_SUBJECT=$($claims.sub)" | Set-Content "$infra/.env.booking-event" -Encoding Ascii
"BOOKING_SERVICE_SUBJECT=$($claims.sub)"
