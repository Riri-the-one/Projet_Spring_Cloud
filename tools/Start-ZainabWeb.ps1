# Integration temporaire de la branche Zainab avec Manar, sans toucher au checkout ni aux volumes.
[CmdletBinding()] param([switch]$Check)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$base = 'origin/main'
$manar = 'origin/feature/manar-tp10-events-chat'
$assistant = 'services/ai-assistant-service'
$work = Join-Path ([IO.Path]::GetTempPath()) ('tf-web-' + [guid]::NewGuid().ToString('N'))
$created = $false

function Invoke-WebDemoCommand([string]$program) {
    & $program @args
    if ($LASTEXITCODE) { throw "$program : code $LASTEXITCODE" }
}

Push-Location $root
try {
    if ((git branch --show-current) -ne 'feature/zainab-tp10-spring-ai' -or $LASTEXITCODE) {
        throw 'Lancer depuis feature/zainab-tp10-spring-ai.'
    }
    Invoke-WebDemoCommand git worktree add --detach $work $base
    $created = $true
    # Appliquer uniquement les fichiers du lot Manar dans la copie jetable, sans fusion Git.
    $toolsPatch = Join-Path $work 'manar.diff'
    Invoke-WebDemoCommand git diff "--output=$toolsPatch" '273c106^' $manar -- frontend services/event-service "$assistant/src"
    Invoke-WebDemoCommand git -C $work apply $toolsPatch

    # Le diff ne contient que les sources du module web. Git ecrit les octets (pas de UTF-16 PS5).
    $patch = Join-Path $work 'assistant.diff'
    Invoke-WebDemoCommand git diff "--output=$patch" $base -- "$assistant/src"
    if ((Get-Item -LiteralPath $patch).Length) {
        Invoke-WebDemoCommand git -C $work apply $patch
    }
    $newFiles = @(Invoke-WebDemoCommand git ls-files --others --exclude-standard -- "$assistant/src")
    foreach ($file in $newFiles) {
        if ($file -notmatch '(/(ConversationStore|EventCatalog|EventQuery|AssistantServiceTest)\.java|/assistant-v1\.txt)$') { continue }
        Copy-Item -LiteralPath (Join-Path $root $file) -Destination (Join-Path $work $file)
    }

    Set-Location -LiteralPath $work
    Invoke-WebDemoCommand .\mvnw.cmd -B -ntp -pl 'services/ai-assistant-service,services/api-gateway,services/event-service' -am package -DskipTests
    Set-Location -LiteralPath "$work/frontend"
    Invoke-WebDemoCommand npm.cmd ci --prefer-offline --no-audit --no-fund
    Invoke-WebDemoCommand npm.cmd run build
    Set-Location -LiteralPath "$work/tools/e2e"
    Invoke-WebDemoCommand npm.cmd ci --prefer-offline --no-audit --no-fund
    Set-Location -LiteralPath $root
    if ($Check) {
        Invoke-WebDemoCommand node tools/Test-ZainabWeb.mjs $work --check
    } else {
        Invoke-WebDemoCommand node tools/Test-ZainabWeb.mjs $work --interactive
    }
} finally {
    Pop-Location
    # Uniquement le worktree unique cree ici, jamais un chemin fourni par l'utilisateur.
    if ($created -and (Resolve-Path -LiteralPath $work).Path -eq $work) {
        & git -C $root worktree remove --force $work
        if ($LASTEXITCODE) { Write-Warning "Worktree temporaire a verifier : $work" }
    }
}
