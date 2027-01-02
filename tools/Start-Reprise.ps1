<# Lance TicketFlow en entier, isolé des autres piles Docker (projet « ticketflow-reprise »).
   .\tools\Start-Reprise.ps1            compile si besoin, puis démarre
   .\tools\Start-Reprise.ps1 -Rebuild   recompile Java et Angular avant de démarrer
   .\tools\Start-Reprise.ps1 -ConfigGit configuration lue dans le dépôt GitHub du TP3, pas dans infra/config-demo #>
[CmdletBinding()] param([switch]$Rebuild, [switch]$ConfigGit)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$state = Join-Path $root 'infra/reprise/.local'
$compose = @('compose','-p','ticketflow-reprise','--env-file',"$root/infra/reprise/compose.env",'-f',"$root/infra/docker-compose.reprise.yml")
$java = 'config-server','discovery-server','api-gateway','customer-service','event-service','booking-service','payment-service','ticket-service','notification-service','ai-assistant-service'
$secrets = 'admin','customer','event','booking','payment','ticket','notification','booking-client'
$clock = [Diagnostics.Stopwatch]::StartNew()
$previousMode = $env:TICKETFLOW_CONFIG_MODE
$env:TICKETFLOW_CONFIG_MODE = if ($ConfigGit) { 'git' } else { 'native' }
Push-Location $root
try {
    docker info --format '{{.ServerVersion}}' 2>$null | Out-Null
    if ($LASTEXITCODE) { throw 'Démarrer Docker Desktop, attendre « Engine running », puis relancer ce script.' }

    # Un port déjà pris par une AUTRE application : on s'arrête, on n'arrête rien à sa place.
    $owned = @(docker ps --filter label=com.docker.compose.project=ticketflow-reprise --format '{{.Ports}}') -join ','
    if ($LASTEXITCODE) { throw 'Inventaire des ports Docker indisponible.' }
    $busy = @(Get-NetTCPConnection -State Listen -ErrorAction SilentlyContinue | Where-Object { $_.LocalPort -in (4200,8080,8081,8082,8083,8084,8085,8086,8087,8180,8761,8888,39092) -and $owned -notmatch ":$($_.LocalPort)->" } | Select-Object -ExpandProperty LocalPort -Unique)
    if ($busy.Count) { throw "Ports déjà utilisés : $($busy -join ', '). Fermer l'application concernée (docker ps, ng serve, IntelliJ) puis relancer." }

    if ($Rebuild -or @($java | Where-Object { !(Test-Path "services/$_/target/$_-0.0.1-SNAPSHOT.jar") }).Count) {
        & .\mvnw.cmd -B -ntp -q -T 3 package -DskipTests
        if ($LASTEXITCODE) { throw 'Compilation Maven en échec.' }
    }
    if ($Rebuild -or !(Test-Path 'frontend/dist/ticketflow-web/browser/index.html')) {
        Push-Location frontend
        try {
            if (!(Test-Path node_modules)) { npm.cmd ci --no-audit --no-fund; if ($LASTEXITCODE) { throw 'npm ci en échec.' } }
            npm.cmd run build
            if ($LASTEXITCODE) { throw 'Compilation Angular en échec.' }
        } finally { Pop-Location }
    }

    # Mots de passe locaux, créés une seule fois : ils doivent rester avec les volumes.
    $missing = @($secrets | Where-Object { !(Test-Path "$state/$_.secret") })
    $volumes = @(docker volume ls --filter label=com.docker.compose.project=ticketflow-reprise --format '{{.Name}}')
    if ($LASTEXITCODE) { throw 'Inventaire des volumes indisponible : aucune migration lancée.' }
    if ($missing.Count -and $volumes.Count) { throw "Volumes existants mais mots de passe absents dans $state : restaurer ce dossier." }
    New-Item -ItemType Directory -Force $state | Out-Null
    foreach ($name in $missing) { [IO.File]::WriteAllText("$state/$name.secret", [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')) }
    if (!(Test-Path "$state/realm.json")) {
        $realm = [IO.File]::ReadAllText("$root/infra/keycloak/ticketflow-cours-realm.json") | ConvertFrom-Json
        ($realm.clients | Where-Object clientId -eq 'ticketflow-booking-service') | Add-Member secret ([IO.File]::ReadAllText("$state/booking-client.secret"))
        [IO.File]::WriteAllText("$state/realm.json", ($realm | ConvertTo-Json -Depth 60))
    }

    # PR #29 : avant Flyway, ne démarrer que PostgreSQL. Relire chaque archive depuis l'hôte
    # et la décompresser entièrement ; une sauvegarde illisible interdit le démarrage métier.
    if ($volumes -contains 'ticketflow-reprise_postgres-data') {
        & docker @compose up -d --no-deps --wait postgres
        if ($LASTEXITCODE) { throw 'PostgreSQL indisponible : aucune migration lancée.' }
        $stamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
        foreach ($db in 'ticketflow_booking','ticketflow_payment') {
            $file = "$db-$stamp.dump"
            & docker @compose exec -T postgres pg_dump -U postgres -Fc -f "/tmp/$file" $db
            if ($LASTEXITCODE) { throw "Échec sauvegarde $db." }
            & docker @compose cp "postgres:/tmp/$file" "$state/$file"
            if ($LASTEXITCODE) { throw "Échec copie $db." }
            & docker @compose exec -T postgres pg_restore -f /dev/null "/demo/$file"
            if ($LASTEXITCODE) { throw "Archive invalide : $file." }
            & docker @compose exec -T postgres rm -f "/tmp/$file"
            Write-Host "Sauvegarde vérifiée : $state/$file"
        }
    }

    # Les services lisent leur configuration au démarrage : changer de source impose de les recréer.
    $current = "$(docker ps -a --filter name=ticketflow-reprise-config-server-1 --format '{{.Names}}')"
    $modeChanged = $current -and ((docker inspect $current --format '{{range .Config.Env}}{{println .}}{{end}}') -notcontains "SPRING_PROFILES_ACTIVE=$env:TICKETFLOW_CONFIG_MODE")

    # Compose attend lui-même que chaque dépendance soit saine.
    & docker @compose up -d --quiet-pull $(if ($Rebuild -or $modeChanged) { '--force-recreate' })
    if ($LASTEXITCODE) { throw 'Démarrage en échec : docker compose -f infra/docker-compose.reprise.yml ps' }

    $expected = 'API-GATEWAY','CUSTOMER-SERVICE','EVENT-SERVICE','BOOKING-SERVICE','PAYMENT-SERVICE','TICKET-SERVICE','NOTIFICATION-SERVICE','AI-ASSISTANT-SERVICE'
    $until = (Get-Date).AddMinutes(4)
    do {
        Start-Sleep -Seconds 2
        $healthy = @(docker ps --filter label=com.docker.compose.project=ticketflow-reprise --filter health=healthy --format '{{.Names}}').Count
        try {
            $apps = @((Invoke-RestMethod http://localhost:8761/eureka/apps -Headers @{Accept='application/json'} -TimeoutSec 4).applications.application | ForEach-Object name)
            $viaGateway = (Invoke-WebRequest -UseBasicParsing http://localhost:8080/api/events -TimeoutSec 5).StatusCode
        } catch { $apps = @(); $viaGateway = 0 }
        $ready = $healthy -ge 13 -and !@($expected | Where-Object { $apps -notcontains $_ }).Count -and $viaGateway -eq 200
    } until ($ready -or (Get-Date) -gt $until)
    if (!$ready) { throw 'Services incomplets après 4 minutes : docker compose -f infra/docker-compose.reprise.yml ps, puis docker logs ticketflow-reprise-<service>-1' }

    # Keycloak n'importe le realm qu'une fois. Ceci active aussi l'inscription (rôle CUSTOMER) sur un volume déjà créé ; sans effet sinon.
    docker exec ticketflow-reprise-keycloak-1 bash -c 'k=/opt/keycloak/bin/kcadm.sh; c=--config=/tmp/kcadm.config; { $k config credentials $c --server http://localhost:8080 --realm master --user $KC_BOOTSTRAP_ADMIN_USERNAME --password $KC_BOOTSTRAP_ADMIN_PASSWORD && $k update realms/ticketflow $c -s registrationAllowed=true && $k add-roles $c -r ticketflow --rname default-roles-ticketflow --rolename CUSTOMER; r=$?; rm -f /tmp/kcadm.config; exit $r; } >/dev/null 2>&1'
    if ($LASTEXITCODE) { Write-Warning "Inscription non activée automatiquement : dans la console Keycloak, realm ticketflow, Realm settings > Login > User registration, puis User registration > Default roles > CUSTOMER." }

    Write-Host ("TicketFlow est prêt en {0:n0} s." -f $clock.Elapsed.TotalSeconds) -ForegroundColor Green
    Write-Host '  Application : http://localhost:4200     Gateway : http://localhost:8080/api/events'
    Write-Host '  Eureka      : http://localhost:8761     Keycloak : http://localhost:8180'
    Write-Host '  Comptes du TP8 : salma, youssef (CUSTOMER), karim (ORGANIZER), amina (ADMIN)'
} finally { $env:TICKETFLOW_CONFIG_MODE = $previousMode; Pop-Location }
