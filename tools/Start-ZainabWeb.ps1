# Utilise les sources fusionnees et, par defaut, la plateforme deja lancee.
[CmdletBinding()] param([switch]$Check,[switch]$H2,[string]$Captures)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
Push-Location $root
try {
    $null=Invoke-RestMethod 'http://localhost:8180/realms/ticketflow/.well-known/openid-configuration' -TimeoutSec 5
    if ($H2) {
        & .\mvnw.cmd -B -ntp -q -pl 'services/ai-assistant-service,services/api-gateway,services/event-service' -am package -DskipTests
        if ($LASTEXITCODE) { throw 'Echec Maven.' }
        if (!(Test-Path frontend/dist/ticketflow-web/browser/index.html)) {
            if (!(Test-Path frontend/node_modules)) {
                npm.cmd ci --prefix frontend --no-audit --no-fund
                if ($LASTEXITCODE) { throw 'Echec npm frontend.' }
            }
            npm.cmd run build --prefix frontend
            if ($LASTEXITCODE) { throw 'Echec Angular.' }
        }
    } else {
        $null=Invoke-WebRequest 'http://localhost:4200' -UseBasicParsing -TimeoutSec 5
        $null=Invoke-RestMethod 'http://localhost:8080/api/events?page=0&size=1' -TimeoutSec 5
        $null=Invoke-RestMethod 'http://localhost:8087/actuator/health' -TimeoutSec 5
    }
    if (!(Test-Path tools/e2e/node_modules/playwright-core)) {
        npm.cmd ci --prefix tools/e2e --prefer-offline --no-audit --no-fund
        if ($LASTEXITCODE) { throw 'Echec npm e2e.' }
    }
    $mode=if ($Check) {'--check'} else {'--interactive'}
    $catalog=if ($H2) {'h2'} else {'common'}
    node tools/Test-ZainabWeb.mjs $root $mode $catalog $Captures
    if ($LASTEXITCODE) { throw 'Echec Edge.' }
} finally { Pop-Location }
