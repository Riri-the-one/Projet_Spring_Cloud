param([switch]$Groq,[switch]$Telegram,[switch]$NoBuild,[switch]$Polling,[string]$StopSignal,[switch]$CommonCatalog)
$ErrorActionPreference='Stop'
if ($global:ZainabDemo) { throw 'Demo deja lancee dans cette console' }
. "$PSScriptRoot\Zainab-Transport.ps1"
if ($Polling -and !$Telegram) { throw 'Utiliser -Telegram -Polling.' }
if ($CommonCatalog) {
    $public='http://127.0.0.1:8082'
    $null=Invoke-RestMethod "$public/api/events?page=0&size=1" -MaximumRedirection 0 -TimeoutSec 5
    Write-Host 'Catalogue Event commun (8082) : aucune JVM Event ni initialisation SQL locale.'
}
if ($Telegram -and !$Polling) {
    $cloud=Get-Command cloudflared.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if (!$cloud) { throw 'cloudflared absent du PATH : winget install --id Cloudflare.cloudflared --exact ; rouvrir PowerShell.' }
    foreach ($file in 'config.yaml','config.yml') {
        if (Test-Path "$HOME\.cloudflared\$file") { throw 'Configuration cloudflared existante : utiliser un profil sans configuration pour le Quick Tunnel.' }
    }
}
Push-Location "$PSScriptRoot\.."
$secureKey=$null
$originalKey=$env:LLM_API_KEY
$originalBot=$env:TELEGRAM_BOT_TOKEN
$originalSecret=$env:TELEGRAM_WEBHOOK_SECRET
$global:ZainabDemo=@{ processes=@(); secret=[guid]::NewGuid().ToString('N'); live=[bool]$Telegram; stopSignal=$StopSignal }
try {
    $ZainabDemo.job=New-ZainabProcessJob
    $runId=[guid]::NewGuid().ToString('N')
    # Maven et les JVM ne doivent pas heriter de la cle.
    $env:LLM_API_KEY=$null
    $env:TELEGRAM_BOT_TOKEN=$null
    $env:TELEGRAM_WEBHOOK_SECRET=$null
    if ($Telegram) {
        $ZainabDemo.bot=Read-Host 'Jeton BotFather (saisie masquee)' -AsSecureString
        if (!$ZainabDemo.bot.Length) { throw 'Jeton obligatoire' }
        $botName=& "$PSScriptRoot\Telegram-Zainab.ps1" getMe -BotToken $ZainabDemo.bot
        Write-Host "Bot verifie : @$botName"
        $created=$false
        $ZainabDemo.guard=[Threading.EventWaitHandle]::new($false,[Threading.EventResetMode]::ManualReset,"Local\TicketFlow-$botName",[ref]$created)
        if (!$created) { throw 'Ce bot est deja utilise dans une autre console Windows.' }
        if ((& "$PSScriptRoot\Telegram-Zainab.ps1" getWebhookInfo -BotToken $ZainabDemo.bot).url) {
            throw "Webhook existant : arreter la session proprietaire ou utiliser l'option 8 du menu."
        }
    }
    if ($Groq -and [string]::IsNullOrWhiteSpace($originalKey)) {
        $secureKey=Read-Host 'Cle API Groq (saisie masquee)' -AsSecureString
        if (!$secureKey.Length) { throw 'Cle Groq obligatoire' }
    }
    if (!$NoBuild) {
        $modules='services/api-gateway,services/mcp-tool-server,services/telegram-bot-service'
        if (!$CommonCatalog) { $modules+=',services/event-service' }
        .\mvnw.cmd -B -ntp -pl $modules -am package -DskipTests
        if ($LASTEXITCODE) { throw 'Echec Maven' }
    }
    # Ne jamais emprunter 8080/8082, meme si Compose est encore en cours de demarrage.
    # Garder toutes les reservations jusqu'au choix du dernier port pour eviter les doublons.
    $listeners=@()
    try {
        foreach ($index in 0..3) {
            $listener=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0)
            $listener.ExclusiveAddressUse=$true
            $listener.Start()
            $listeners+=$listener
        }
        $ports=@($listeners | ForEach-Object { $_.LocalEndpoint.Port })
    } finally { foreach ($listener in $listeners) { $listener.Stop() } }
    $urls = @($ports | ForEach-Object { "http://127.0.0.1:$_" })
    if ($CommonCatalog) { $urls[0]=$public }
    $ZainabDemo.urls=$urls
    $token = [guid]::NewGuid().ToString('N')
    if (!$CommonCatalog) { $seed = ([uri](Resolve-Path tools/zainab-data.sql).Path).AbsoluteUri }
    $java = Get-ZainabJava
    $names = 'event-service','mcp-tool-server','telegram-bot-service','api-gateway'
    $indexes=if ($CommonCatalog) { 1..3 } else { 0..3 }
    if ($CommonCatalog) { $ZainabDemo.processes=@($null) }
    foreach ($i in $indexes) {
        $name = $names[$i]
        $info = [Diagnostics.ProcessStartInfo]::new()
        $info.UseShellExecute=$false
        $info.CreateNoWindow=$true
        $info.WorkingDirectory=$pwd.Path
        $info.FileName=$java
        $info.Arguments="-XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=2 -Xmx192m -jar services/$name/target/$name-0.0.1-SNAPSHOT.jar --server.address=127.0.0.1 --server.port=$($ports[$i]) --spring.cloud.config.enabled=false --eureka.client.enabled=false --spring.profiles.active=zainab-demo --logging.file.name=services/$name/target/demo-$runId.log"
        $vars=$info.EnvironmentVariables
        if ($i -eq 0) {
            # La projection de stock de Manar lit aussi cette table JDBC, hors du schema JPA.
            $info.Arguments += " --spring.datasource.url=jdbc:h2:mem:zainab --spring.datasource.username=sa --spring.datasource.password= --spring.jpa.hibernate.ddl-auto=create-drop --spring.flyway.enabled=false --spring.jpa.defer-datasource-initialization=true --spring.sql.init.mode=always --spring.sql.init.schema-locations=classpath:db/migration/V2__create_event_seat_holds.sql --spring.sql.init.data-locations=$seed"
        }
        if ($i -in 1,2) { $vars['MCP_SERVICE_TOKEN']=$token }
        if ($i -eq 1) { $vars['EVENT_SERVICE_URL']=$urls[0] }
        if ($i -eq 2) {
            $vars['MCP_SERVER_URL']=$urls[1]
            $vars['TELEGRAM_WEBHOOK_SECRET']=$ZainabDemo.secret
            $vars['TELEGRAM_MODE']='mock'
            if ($Telegram) {
                $vars['TELEGRAM_MODE']='live'
                $vars['TELEGRAM_BOT_TOKEN']=[Net.NetworkCredential]::new('', $ZainabDemo.bot).Password
            }
            $vars['AI_PROVIDER']='mock'
            if ($Groq) {
                $vars['AI_PROVIDER']='openai'
                $vars['LLM_BASE_URL']='https://api.groq.com/openai/v1'
                $vars['LLM_MODEL']='openai/gpt-oss-120b'
                $vars['LLM_API_KEY']=if ($secureKey) { [Net.NetworkCredential]::new('', $secureKey).Password } else { $originalKey }
            }
        }
        if ($i -eq 3) { $info.Arguments += " --spring.config.location=classpath:gateway-routes.yml --spring.security.oauth2.resourceserver.jwt.issuer-uri=http://127.0.0.1:8180 --spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://127.0.0.1:8180/certs --ticketflow.security.audience=ticketflow-api --ticketflow.security.cors-origins=http://localhost:4200"; $vars['TELEGRAM_BOT_URL']=$urls[2] }
        try { $ZainabDemo.processes += Start-ZainabChild $info }
        finally { $vars.Remove('LLM_API_KEY'); $vars.Remove('TELEGRAM_BOT_TOKEN'); $vars.Remove('TELEGRAM_WEBHOOK_SECRET'); $vars.Remove('MCP_SERVICE_TOKEN') }
    }
    foreach ($i in $indexes) {
        $limit=(Get-Date).AddSeconds(150)
        $path=if ($i -eq 0) {'/api/events/12'} else {'/actuator/health'}
        while ($true) {
            if (Test-ZainabStop) { throw 'Demarrage annule.' }
            if ($ZainabDemo.processes[$i].HasExited -or (Get-Date) -gt $limit) {
                throw "Echec $($names[$i]) : voir services/$($names[$i])/target/demo-$runId.log"
            }
            try { $null=Invoke-RestMethod ($urls[$i]+$path) -TimeoutSec 2; break }
            catch { Start-Sleep -Milliseconds 500 }
        }
        Write-Host "$($names[$i]) : $($urls[$i])"
    }
    if ($Telegram) {
        if (Test-ZainabStop) { throw 'Demarrage annule.' }
        Start-ZainabRelay
        if ($Polling) {
            try { Start-ZainabPolling $botName }
            finally { & "$PSScriptRoot\Stop-ZainabDemo.ps1" }
            return
        }
        Connect-ZainabWebhook $cloud.Source
        Write-Host "Webhook confirme. Ouvrir https://t.me/$botName et envoyer /start. Garder cette console ouverte."
    }
} catch { & "$PSScriptRoot\Stop-ZainabDemo.ps1"; throw }
finally {
    $env:TELEGRAM_BOT_TOKEN=$originalBot
    $env:TELEGRAM_WEBHOOK_SECRET=$originalSecret
    $env:LLM_API_KEY=$originalKey
    if ($secureKey) { $secureKey.Dispose() }
    Pop-Location
}
