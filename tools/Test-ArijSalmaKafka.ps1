[CmdletBinding()]
param([Parameter(Mandatory)][string]$PostgresqlDriver)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$scratch = Join-Path $root 'target/isolated'
$issuer = 'http://127.0.0.1:48181/realms/ticketflow'
$bookingApi = 'http://127.0.0.1:48083/api/bookings'
$eventApi = 'http://127.0.0.1:48082/api/events'
$paymentApi = 'http://127.0.0.1:48086/api/payments'
$broker = 'arij-salma-e2e-kafka-1'
$postgres = 'arij-salma-e2e-pg'
$processes = @()
$paused = $false
$runId = [guid]::NewGuid().ToString('N')

function Assert([bool]$condition, [string]$description) {
    if (!$condition) { throw $description }
}

function Wait-For([string]$description, [scriptblock]$condition) {
    $deadline = (Get-Date).AddSeconds(120)
    do {
        if (& $condition) { return }
        Start-Sleep -Milliseconds 700
    } while ((Get-Date) -lt $deadline)
    throw "Timeout: $description"
}

function Sql([string]$db, [string]$query) {
    $row = docker exec $postgres psql -U postgres -d "ticketflow_$db" -Atq -v ON_ERROR_STOP=1 -c $query
    Assert ($LASTEXITCODE -eq 0) "SQL $db"
    return $row
}

function Request([string]$method, [string]$uri, [string]$token, $body, [string]$key) {
    $headers = @{ Authorization = "Bearer $token" }
    if ($key) { $headers['Idempotency-Key'] = $key }
    $options = @{ Method = $method; Uri = $uri; Headers = $headers; TimeoutSec = 20 }
    if ($null -ne $body) {
        $options.ContentType = 'application/json'
        $options.Body = $body | ConvertTo-Json -Depth 12 -Compress
    }
    Invoke-RestMethod @options
}

function Expect-Status([int[]]$status, [scriptblock]$request) {
    try { & $request | Out-Null } catch {
        if ($_.Exception.Response -and $status -contains [int]$_.Exception.Response.StatusCode) {
            return [int]$_.Exception.Response.StatusCode
        }
        throw
    }
    throw "Expected HTTP $status"
}

function Token([string]$realm, [hashtable]$body) {
    $url = "http://127.0.0.1:48181/realms/$realm/protocol/openid-connect/token"
    (Invoke-RestMethod -Method Post -Uri $url -ContentType 'application/x-www-form-urlencoded' -Body $body).access_token
}

function Start-Service([string]$domain, [int]$port, [string[]]$settings) {
    $service = "$domain-service"
    $jar = Join-Path $root "services/$service/target/$service-0.0.1-SNAPSHOT.jar"
    Assert (Test-Path $jar) "Missing jar for $service"
    $env:SPRING_DATASOURCE_PASSWORD = [IO.File]::ReadAllText("$scratch/$domain.secret")
    $env:BOOKING_CLIENT_SECRET = if ($domain -eq 'booking') { $bookingSecret } else { '' }
    $arguments = @('-jar', ('"' + $jar + '"'))
    if ($domain -eq 'booking') {
        $arguments = @(
            ('"-Dloader.path=' + (Resolve-Path $PostgresqlDriver).Path + '"'),
            '-cp', ('"' + $jar + '"'), 'org.springframework.boot.loader.launch.PropertiesLauncher'
        )
    }
    $arguments += @(
        "--server.port=$port", '--server.address=127.0.0.1',
        '--CONFIG_SERVER_URL=http://127.0.0.1:48888',
        '--eureka.client.service-url.defaultZone=http://127.0.0.1:48761/eureka/',
        "--spring.datasource.url=jdbc:postgresql://127.0.0.1:45433/ticketflow_$domain",
        "--spring.datasource.username=ticketflow_$domain",
        '--spring.kafka.bootstrap-servers=127.0.0.1:39092',
        "--spring.security.oauth2.resourceserver.jwt.issuer-uri=$issuer",
        "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=$issuer/protocol/openid-connect/certs"
    ) + $settings
    try {
        Start-Process java -ArgumentList $arguments -WindowStyle Hidden -PassThru `
            -RedirectStandardOutput "$scratch/$domain.stdout.log" -RedirectStandardError "$scratch/$domain.stderr.log"
    } finally {
        Remove-Item Env:SPRING_DATASOURCE_PASSWORD,Env:BOOKING_CLIENT_SECRET -ErrorAction SilentlyContinue
    }
}

function Publish([string]$key, [string]$payload) {
    "$key|$payload" | docker exec -i $broker /opt/kafka/bin/kafka-console-producer.sh `
        --bootstrap-server kafka:9092 --topic ticketflow.booking.events.v1 --reader-property parse.key=true --reader-property 'key.separator=|'
    Assert ($LASTEXITCODE -eq 0) 'Publish test record'
}

foreach ($container in $broker, $postgres, 'arij-salma-e2e-oidc') {
    Assert ((docker inspect --format '{{.State.Running}}' $container) -eq 'true') "$container must be running"
}
$ports = @(48081..48086) + @(48761,48888)
Assert (!(Get-NetTCPConnection -LocalPort $ports -State Listen -ErrorAction SilentlyContinue)) 'Test HTTP ports already in use'

$admin = Token master @{
    grant_type = 'password'; client_id = 'admin-cli'; username = 'integration-admin'
    password = [IO.File]::ReadAllText("$scratch/kc.secret")
}
$clientsApi = 'http://127.0.0.1:48181/admin/realms/ticketflow/clients'
$client = @(Request Get "${clientsApi}?clientId=ticketflow-booking-service" $admin)[0]
$bookingSecret = (Request Get "$clientsApi/$($client.id)/client-secret" $admin).value
Assert (![string]::IsNullOrWhiteSpace($bookingSecret)) 'Missing isolated Booking client secret'
$subject = (Request Get "$clientsApi/$($client.id)/service-account-user" $admin).id
$otherClient = @{
    clientId = 'integration-other-service'; protocol = 'openid-connect'; enabled = $true
    standardFlowEnabled = $false; serviceAccountsEnabled = $true; publicClient = $false
    clientAuthenticatorType = 'client-secret'
    protocolMappers = @(@{
        name = 'event-service-audience'; protocol = 'openid-connect'; protocolMapper = 'oidc-audience-mapper'
        config = @{ 'included.custom.audience' = 'event-service'; 'access.token.claim' = 'true' }
    })
}
$other = @(Request Get "${clientsApi}?clientId=integration-other-service" $admin)[0]
if (!$other) {
    Request Post $clientsApi $admin $otherClient | Out-Null
    $other = @(Request Get "${clientsApi}?clientId=integration-other-service" $admin)[0]
}
$otherSecret = (Request Get "$clientsApi/$($other.id)/client-secret" $admin).value
$otherToken = Token ticketflow @{
    grant_type = 'client_credentials'; client_id = $otherClient.clientId; client_secret = $otherSecret
}
$demo = Get-Content "$scratch/ticketflow-realm.json" -Raw | ConvertFrom-Json
$userToken = @{}
foreach ($role in 'customer','organizer') {
    $user = $demo.users | Where-Object username -eq "demo-$role"
    $userToken[$role] = Token ticketflow @{
        grant_type = 'password'; client_id = 'ticketflow-web'; username = $user.username; password = $user.credentials[0].value
    }
}

try {
    foreach ($infra in @(@('config-server',48888),@('discovery-server',48761))) {
        $name, $port = $infra
        $jar = Join-Path $root "services/$name/target/$name-0.0.1-SNAPSHOT.jar"
        $arguments = @('-jar', ('"' + $jar + '"'), "--server.port=$port", '--server.address=127.0.0.1')
        if ($name -eq 'config-server') {
            $repo = ([uri](Join-Path $root 'infra/config-demo')).AbsoluteUri
            $arguments += @('--spring.profiles.active=native', "--spring.cloud.config.server.native.search-locations=$repo")
        }
        $processes += Start-Process java -ArgumentList $arguments -WindowStyle Hidden -PassThru `
            -RedirectStandardOutput "$scratch/$name.stdout.log" -RedirectStandardError "$scratch/$name.stderr.log"
        Wait-For "$name startup" {
            [bool](Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue)
        }
    }
    $processes += Start-Service customer 48081 @('--spring.profiles.active=postgresql','--ticketflow.message=integration')
    $processes += Start-Service event 48082 @('--spring.profiles.active=postgres',
        '--spring.security.oauth2.resourceserver.jwt.audiences=', "--ticketflow.security.booking-subject=$subject")
    $processes += Start-Service booking 48083 @('--spring.jpa.hibernate.ddl-auto=update',
        '--customer.service.url=http://127.0.0.1:48081','--ticketflow.clients.event-service.url=http://127.0.0.1:48082',
        "--ticketflow.booking.token-url=$issuer/protocol/openid-connect/token")
    $processes += Start-Service ticket 48084 @('--spring.profiles.active=postgresql','--ticketflow.ticket.business-enabled=true')
    $processes += Start-Service notification 48085 @('--spring.profiles.active=postgresql',
        '--ticketflow.notification.ingress=business','--ticketflow.notification.business-enabled=true',
        '--ticketflow.notification.failure-authority=payment')
    $processes += Start-Service payment 48086 @('--booking.service.url=http://127.0.0.1:48083',
        '--spring.kafka.producer.properties[max.block.ms]=10000')
    foreach ($port in 48081..48086) {
        Wait-For "startup on $port" {
            $running = $processes | Where-Object HasExited
            Assert (!$running) "A service stopped during startup. See $scratch logs."
            [bool](Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue)
        }
    }

    try {
        $customer = Request Get 'http://127.0.0.1:48081/api/customers/me' $userToken.customer
    } catch {
        if (!$_.Exception.Response -or [int]$_.Exception.Response.StatusCode -ne 404) { throw }
        $customer = Request Post 'http://127.0.0.1:48081/api/customers' $userToken.customer @{
            firstName = 'Kafka'; lastName = 'Integration'; email = 'kafka-e2e@example.test'
        }
    }
    $event = Request Post $eventApi $userToken.organizer @{
        title = 'Kafka E2E'; venue = 'Test'; startsAt = [DateTime]::UtcNow.AddHours(3).ToString('o')
        price = 25; capacity = 8
    }
    Request Post "$eventApi/$($event.id)/publish" $userToken.organizer | Out-Null
    $internal = "http://127.0.0.1:48082/internal/events/$($event.id)/seat-holds/denied"
    Expect-Status 403 { Request Put $internal $userToken.customer @{ quantity = 1 } } | Out-Null
    Expect-Status 403 { Request Put $internal $otherToken @{ quantity = 1 } } | Out-Null
    Write-Output 'PASS wrong audience and unauthorized service account'

    $booking = Request Post $bookingApi $userToken.customer @{ eventId = $event.id; quantity = 2 } "e2e-success-$runId"
    Assert ($booking.status -eq 'PENDING') 'Reservation pending after Event hold'
    $id = [long]$booking.id
    $eventId = [long]$event.id
    Assert ((Sql event "select count(*) from event_seat_holds where event_id=$eventId") -eq '1') 'Event persisted the seat hold'
    Expect-Status 409 { Request Post $bookingApi $userToken.customer @{ eventId = $event.id; quantity = 8 } "e2e-stock-$runId" } | Out-Null
    Write-Output 'PASS secured seat hold and insufficient stock'

    docker pause $broker | Out-Null
    Assert ($LASTEXITCODE -eq 0) 'Pause isolated broker'
    $paused = $true
    $paid = Request Post $paymentApi $userToken.customer @{ bookingId = $id; amount = 50; success = $true }
    Assert ($paid.status -eq 'SUCCEEDED') 'Payment API succeeded'
    Assert ((Sql payment "select count(*) from payment_outbox where booking_id=$id and published_at is null") -eq '1') 'Payment and pending outbox persisted during broker outage'
    Assert ((Sql booking "select status from bookings where id=$id") -eq 'PENDING') 'Confirmation waited for Kafka'
    $paymentEventId = Sql payment "select event_id from payment_outbox where booking_id=$id"
    Wait-For 'failed Payment producer attempt' {
        [bool](Select-String -Path "$scratch/payment.stdout.log" -SimpleMatch "Kafka publication failed for event $paymentEventId" -Quiet)
    }
    Assert ((Sql payment "select count(*) from payment_outbox where booking_id=$id and published_at is null") -eq '1') 'Outbox remains unpublished after send failure'
    docker unpause $broker | Out-Null
    Assert ($LASTEXITCODE -eq 0) 'Resume isolated broker'
    $paused = $false
    Wait-For 'Booking confirmation and tickets' { (Sql ticket "select count(*) from tickets where booking_id=$id") -eq '2' }
    Wait-For 'simulated notification' { (Sql notification "select count(*) from notifications where booking_id=$id and kind='CONFIRMATION' and status='SENT'") -eq '1' }
    Assert ((Sql notification "select count(*) from simulated_receipts r join notifications n using (event_id) where n.booking_id=$id") -eq '1') 'Simulated channel receipt persisted'
    Assert ((Sql booking "select status from bookings where id=$id") -eq 'CONFIRMED') 'Booking PostgreSQL status'
    Wait-For 'published Payment outbox' { (Sql payment "select count(*) from payment_outbox where booking_id=$id and published_at is not null") -eq '1' }
    Wait-For 'published Booking outbox' { (Sql booking "select count(*) from booking_outbox where booking_id=$id and (cast(payload as jsonb)->>'eventType')='BookingConfirmed' and published_at is not null") -eq '1' }
    Write-Output 'PASS real Kafka flow, two tickets, one simulated notification and outbox recovery'

    $confirmation = Sql booking "select payload from booking_outbox where booking_id=$id and (cast(payload as jsonb)->>'eventType')='BookingConfirmed'"
    Publish $id $confirmation
    Publish $id $confirmation
    $invalid = '{"schemaVersion":99,"fixture":"' + $runId + '"}'
    $sha = [Security.Cryptography.SHA256]::Create()
    try {
        $hash = [BitConverter]::ToString($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($invalid))).Replace('-', '').ToLowerInvariant()
    } finally {
        $sha.Dispose()
    }
    Publish $id $invalid
    Wait-For 'durable Notification quarantine after replay' {
        (Sql notification "select count(*) from notification_quarantine where reason='INVALID_BUSINESS_EVENT' and payload_hash='$hash'") -eq '1'
    }
    Wait-For 'durable Ticket quarantine after replay' {
        (Sql ticket "select count(*) from ticket_kafka_rejections where reason='INVALID_EVENT' and payload_hash='$hash'") -eq '1'
    }
    Assert ((Sql ticket "select count(*) from tickets where booking_id=$id") -eq '2') 'No double tickets'
    Assert ((Sql notification "select count(*) from notifications where booking_id=$id") -eq '1') 'No double notification'
    Write-Output 'PASS replays and invalid record quarantine'

    $failed = Request Post $bookingApi $userToken.customer @{ eventId = $event.id; quantity = 1 } "e2e-failure-$runId"
    $failedId = [long]$failed.id
    $declined = Request Post $paymentApi $userToken.customer @{ bookingId = $failedId; amount = 25; success = $false }
    Assert ($declined.status -eq 'FAILED') 'Payment API decline'
    Wait-For 'declined booking cancellation' { (Sql booking "select status from bookings where id=$failedId") -eq 'CANCELLED' }
    Wait-For 'failed payment notification' { (Sql notification "select count(*) from notifications where booking_id=$failedId and kind='FAILURE' and status='SENT'") -eq '1' }
    Assert ((Sql ticket "select count(*) from tickets where booking_id=$failedId") -eq '0') 'No tickets for decline'
    Wait-For 'decline cancellation handled by Ticket' { (Sql ticket "select count(*) from ticket_kafka_rejections where cancelled_booking_id=$failedId") -eq '1' }
    $failedHold = Sql booking "select hold_request_id from bookings where id=$failedId"
    Wait-For 'release of declined hold' { (Sql event "select status from event_seat_holds where event_id=$eventId and request_id='$failedHold'") -eq 'RELEASED' }
    Assert ((Sql notification "select count(*) from notifications where booking_id=$failedId") -eq '1') 'One notification for the decline'
    Write-Output 'PASS payment decline, cancellation and one simulated notification'

    $expired = Request Post $bookingApi $userToken.customer @{ eventId = $event.id; quantity = 1 } "e2e-expiry-$runId"
    $expiredId = [long]$expired.id
    Sql booking "update bookings set expires_at=now()-interval '1 second' where id=$expiredId" | Out-Null
    Wait-For 'booking expiry' { (Sql booking "select status from bookings where id=$expiredId") -eq 'EXPIRED' }
    $expiryStatus = Expect-Status @(409,403) { Request Post $paymentApi $userToken.customer @{ bookingId = $expiredId; amount = 25; success = $true } }
    Assert ((Sql payment "select count(*) from payments where booking_id=$expiredId") -eq '0') 'No payment after expiry'
    Assert ((Sql payment "select count(*) from payment_outbox where booking_id=$expiredId") -eq '0') 'No Payment outbox after expiry'
    Wait-For 'published expiry event' { (Sql booking "select count(*) from booking_outbox where booking_id=$expiredId and (cast(payload as jsonb)->>'eventType')='BookingExpired' and published_at is not null") -eq '1' }
    $expiredHold = Sql booking "select hold_request_id from bookings where id=$expiredId"
    Wait-For 'release of expired hold' { (Sql event "select status from event_seat_holds where event_id=$eventId and request_id='$expiredHold'") -eq 'RELEASED' }
    Assert ((Sql ticket "select count(*) from tickets where booking_id=$expiredId") -eq '0') 'No tickets after expiry'
    Write-Output "PASS booking expiry and payment rejection without persistence (HTTP $expiryStatus)"
} finally {
    if ($paused) { docker unpause $broker | Out-Null }
    foreach ($process in $processes) {
        if (!$process.HasExited) {
            $process.Kill()
            $process.WaitForExit(5000) | Out-Null
        }
    }
}
