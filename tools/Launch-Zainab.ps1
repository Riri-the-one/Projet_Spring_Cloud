# Windows PowerShell 5.1. Les consoles enfants gardent la propriete des processus et des secrets.
[CmdletBinding()]
param([ValidateSet('Menu','Web','Webhook','Polling')][string]$Mode='Menu',[guid]$Session,[switch]$H2)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$launcher=$PSCommandPath
$children=@{}
$model='llama3.2:latest'
$issuer='http://localhost:8180/realms/ticketflow/.well-known/openid-configuration'

function Get-StopSignal([guid]$Id) {
    Join-Path ([IO.Path]::GetTempPath()) "ticketflow-$Id.stop"
}

function Remove-OldTelegramWebhook {
    $api=Join-Path $PSScriptRoot 'Telegram-Zainab.ps1'
    $token=$guard=$null
    try {
        $token=Read-Host 'Jeton BotFather (saisie masquee)' -AsSecureString
        if (!$token.Length) { Write-Warning 'Jeton obligatoire.'; return }
        $botName=& $api getMe -BotToken $token
        Write-Host "Bot verifie : @$botName"
        # Meme garde que Start-ZainabDemo, conservee pendant la confirmation.
        $created=$false
        $guard=[Threading.EventWaitHandle]::new($false,[Threading.EventResetMode]::ManualReset,"Local\TicketFlow-$botName",[ref]$created)
        $url=(& $api getWebhookInfo -BotToken $token).url
        if (!$url) { Write-Host 'Aucun webhook configure.'; return }
        Write-Host "Domaine du webhook : $(([uri]$url).Host)"
        if (!$created) { Write-Warning 'Session locale active : suppression refusee. Arreter la session proprietaire.'; return }
        if ((Read-Host 'Supprimer ce webhook ? [O/N]') -ne 'O') { Write-Host 'Suppression annulee.'; return }
        if ((& $api getWebhookInfo -BotToken $token).url -cne $url) {
            Write-Warning 'Webhook modifie entre-temps : suppression annulee.'
            return
        }
        & $api deleteWebhook -BotToken $token
        if ((& $api getWebhookInfo -BotToken $token).url) { Write-Warning 'Un webhook est encore actif.' }
        else { Write-Host 'Suppression confirmee.' }
    } catch { Write-Warning 'Verification ou suppression non confirmee. Verifier le jeton et la connexion.' }
    finally {
        if ($guard) { $guard.Dispose() }
        if ($token) { $token.Dispose() }
    }
}

function Invoke-DemoConsole {
    if (!$Session -or $Session -eq [guid]::Empty) { throw 'Session absente.' }
    $signal=Get-StopSignal $Session
    try {
        if ([IO.File]::Exists($signal)) { return }
        if ($Mode -eq 'Web') {
            $env:OLLAMA_MODEL=$model
            $env:TF_WEB_STOP_SIGNAL=$signal
            & "$PSScriptRoot\Start-ZainabWeb.ps1" -H2:$H2
        } else {
            & "$PSScriptRoot\Start-ZainabDemo.ps1" -Telegram -Groq -NoBuild -CommonCatalog:(!$H2) -Polling:($Mode -eq 'Polling') -StopSignal $signal
            if ($Mode -eq 'Webhook') {
                Write-Host 'Q pour retirer le webhook et arreter. Ne pas fermer la fenetre avec X.'
                while (![IO.File]::Exists($signal)) {
                    if ([Console]::KeyAvailable -and [Console]::ReadKey($true).Key -eq 'Q') { break }
                    if ($ZainabDemo.tunnel.HasExited -or $ZainabDemo.relay.HasExited) { throw 'Transport interrompu.' }
                    Start-Sleep -Milliseconds 400
                }
            }
        }
    } finally {
        if ($global:ZainabDemo) { & "$PSScriptRoot\Stop-ZainabDemo.ps1" }
        if ([IO.File]::Exists($signal)) { [IO.File]::Delete($signal) }
    }
}

function Test-LocalEndpoint([string]$Url) {
    try { return (Invoke-WebRequest -UseBasicParsing $Url -MaximumRedirection 0 -TimeoutSec 3).StatusCode -eq 200 }
    catch { return $false }
}

function Test-LocalModel {
    try { return (Invoke-RestMethod 'http://localhost:11434/api/tags' -TimeoutSec 3).models.name -contains $model }
    catch { return $false }
}

function Get-ActiveDemo([string]$Key) {
    $item=$children[$Key]
    if (!$item) { return $false }
    if (!$item.Process.HasExited) { return $true }
    if ($item.Process.ExitCode) { Write-Warning "$Key : fin avec code $($item.Process.ExitCode)." }
    $item.Process.Dispose()
    if ([IO.File]::Exists($item.Signal)) { [IO.File]::Delete($item.Signal) }
    $children.Remove($Key)
    return $false
}

function Start-DemoConsole([string]$Kind) {
    $key=if ($Kind -eq 'Web') { 'Web' } else { 'Telegram' }
    if (Get-ActiveDemo $key) { throw "$key deja en cours. Utiliser 6 ou la console d'origine." }
    if ($key -eq 'Web') {
        if (!(Test-LocalEndpoint $issuer)) { throw 'Keycloak indisponible : lancer 1 et attendre.' }
        if (!(Test-LocalModel)) { throw "Demarrer Ollama avec $model." }
    } else {
        if ($Kind -eq 'Webhook' -and !(Get-Command cloudflared.exe -ErrorAction SilentlyContinue)) { throw 'cloudflared absent : utiliser 4.' }
        foreach ($service in 'event-service','api-gateway','mcp-tool-server','telegram-bot-service') {
            if (!(Test-Path "services/$service/target/$service-0.0.1-SNAPSHOT.jar")) { throw "JAR absent : $service. Compiler selon le guide." }
        }
    }
    $id=[guid]::NewGuid()
    $process=Start-Process -FilePath "$PSHOME\powershell.exe" -WorkingDirectory $root -PassThru -WindowStyle Normal -ArgumentList (
        '-NoProfile -ExecutionPolicy Bypass -File "'+$launcher+'" -Mode '+$Kind+' -Session '+$id+$(if ($H2) {' -H2'}))
    $children[$key]=@{Process=$process; Signal=(Get-StopSignal $id); Mode=$Kind}
    Write-Host "$Kind : suivre la console separee. Option 6 pour demander l'arret."
}

function Stop-MenuDemos {
    foreach ($key in @($children.Keys)) {
        if (Get-ActiveDemo $key) { [IO.File]::WriteAllText($children[$key].Signal,'stop') }
    }
    foreach ($key in @($children.Keys)) {
        if (!$children[$key].Process.WaitForExit(20000)) {
            Write-Warning "$key : arret demande. Terminer les invites ou attendre la fin du demarrage dans sa console."
        } else { $null=Get-ActiveDemo $key }
    }
}

function Show-TicketFlowStatus {
    foreach ($command in 'java','javac','git','node','npm.cmd','docker','ollama','cloudflared.exe','curl.exe') {
        Write-Host "$command : $([bool](Get-Command $command -ErrorAction SilentlyContinue))"
    }
    if (Get-Command javac -ErrorAction SilentlyContinue) { javac -version }
    Write-Host "Edge : $((Test-Path 'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe') -or (Test-Path 'C:\Program Files\Microsoft\Edge\Application\msedge.exe'))"
    foreach ($service in 'event-service','api-gateway','mcp-tool-server','telegram-bot-service') {
        Write-Host "JAR $service : $(Test-Path "services/$service/target/$service-0.0.1-SNAPSHOT.jar")"
    }
    Write-Host "Ollama $model : $(Test-LocalModel)"
    foreach ($url in $issuer,'http://localhost:4200','http://localhost:8080/api/events','http://localhost:8761','http://localhost:8888/actuator/health') {
        Write-Host "$url : $(Test-LocalEndpoint $url)"
    }
    foreach ($key in 'Web','Telegram') { Write-Host "Console $key active : $(Get-ActiveDemo $key)" }
    if (Get-Command docker -ErrorAction SilentlyContinue) {
        docker compose version
        docker ps -a --filter label=com.docker.compose.project=ticketflow-reprise --format '{{.Names}} : {{.Status}}'
        if ($LASTEXITCODE) { Write-Warning 'Docker Desktop indisponible.' }
    }
}

function Invoke-TicketFlowStack([switch]$Stop) {
    if (Get-ActiveDemo Web) { throw 'Arreter la demo web avant de modifier la pile Keycloak.' }
    $env:COMPOSE_PROJECT_NAME='ticketflow-reprise'
    if ($Stop) {
        if (!$H2 -and (Get-ActiveDemo Telegram)) { throw 'Arreter Telegram avec 6 avant la plateforme.' }
        & "$PSScriptRoot\Stop-Reprise.ps1"
        if ($LASTEXITCODE) { throw 'Echec de Docker Compose stop.' }
    } else {
        if (Get-ActiveDemo Telegram) { throw 'Demarrer la plateforme avant Telegram pour eviter un conflit de ports.' }
        $env:ASSISTANT_PROVIDER='ollama'
        $env:OLLAMA_MODEL=$model
        $env:OLLAMA_URL='http://host.docker.internal:11434'
        & "$PSScriptRoot\Start-Reprise.ps1" -ConfigGit -Rebuild
    }
}

Push-Location $root
$previous=@{}
try {
    foreach ($name in 'COMPOSE_PROJECT_NAME','ASSISTANT_PROVIDER','OLLAMA_URL','OLLAMA_MODEL','TELEGRAM_BOT_TOKEN','TELEGRAM_WEBHOOK_SECRET','LLM_API_KEY','TF_WEB_STOP_SIGNAL') {
        $previous[$name]=[Environment]::GetEnvironmentVariable($name)
        [Environment]::SetEnvironmentVariable($name,$null)
    }
    if ($Mode -ne 'Menu') {
        try { Invoke-DemoConsole }
        catch { Write-Warning $_.Exception.Message; $null=Read-Host 'Entree pour fermer'; exit 1 }
        return
    }
    do {
        Write-Host @'
TicketFlow | Zainab
1 - Demarrer la plateforme TicketFlow avec ConfigGit
2 - Demarrer le chatbot web interactif avec Ollama
3 - Demarrer Telegram avec Groq et Webhook
4 - Demarrer Telegram avec Groq et Long Polling
5 - Verifier l'etat des services et prerequis
6 - Arreter proprement les demonstrations de ce menu
7 - Arreter la plateforme Docker
8 - Vérifier et supprimer l'ancien webhook Telegram
0 - Quitter (les consoles ouvertes restent autonomes)
'@
        if ($H2) { Write-Host 'Options 2-4 : catalogues H2 isoles.' }
        else { Write-Host 'Options 2-4 : catalogue de la plateforme (lancer 1 avant).' }
        $choice=Read-Host 'Choix'
        try {
            switch ($choice) {
                '1' { Invoke-TicketFlowStack }
                '2' { Start-DemoConsole Web }
                '3' { Start-DemoConsole Webhook }
                '4' { Start-DemoConsole Polling }
                '5' { Show-TicketFlowStatus }
                '6' { Stop-MenuDemos }
                '7' { Invoke-TicketFlowStack -Stop }
                '8' { Remove-OldTelegramWebhook }
                '0' { return }
                default { Write-Warning 'Choisir entre 0 et 8.' }
            }
        } catch { Write-Warning $_.Exception.Message }
    } while ($null -ne $choice)
} finally {
    foreach ($name in $previous.Keys) { [Environment]::SetEnvironmentVariable($name,$previous[$name]) }
    Pop-Location
}
