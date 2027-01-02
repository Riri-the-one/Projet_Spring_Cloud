# Windows PowerShell 5.1. Execute the real launcher in a disposable tree, without Docker or credentials.
$ErrorActionPreference = 'Stop'
$initial = $env:TICKETFLOW_CONFIG_MODE
$here = $PWD.Path
$testRoot = Join-Path ([IO.Path]::GetTempPath()) ("tf-mode-" + [guid]::NewGuid().ToString('N'))
try {
    foreach ($dir in 'tools','frontend/node_modules','infra/reprise/.local') {
        New-Item -ItemType Directory -Force (Join-Path $testRoot $dir) | Out-Null
    }
    Copy-Item "$PSScriptRoot/Start-Reprise.ps1" "$testRoot/tools/"
    Set-Content "$testRoot/mvnw.cmd" '@exit /b 0' -Encoding Ascii
    Set-Content "$testRoot/infra/reprise/.local/realm.json" '{}' -Encoding Ascii
    foreach ($name in 'admin','customer','event','booking','payment','ticket','notification','booking-client') {
        New-Item -ItemType File "$testRoot/infra/reprise/.local/$name.secret" | Out-Null
    }
    function npm.cmd { $probe.built = $true; $script:LASTEXITCODE = 0; if ($failBuild) { throw 'angular-test' } }
    function Get-NetTCPConnection { }
    function docker {
        $script:LASTEXITCODE = 0
        switch ($args[0]) {
            'ps' { 'ticketflow-reprise-config-server-1' }
            'inspect' { 'SPRING_PROFILES_ACTIVE=native' }
            'compose' {
                if ($args -notcontains 'up') { throw 'Unexpected command' }
                $probe.observed = $env:TICKETFLOW_CONFIG_MODE
                $probe.recreated = $args -contains '--force-recreate'
                throw 'compose-test'
            }
        }
    }
    function Test-Mode($before, $git, $rebuild, $failBuild) {
        $env:TICKETFLOW_CONFIG_MODE = $before
        $probe = @{}
        $probe.built = $false
        $expected = if ($git) { 'git' } else { 'native' }
        $stop = if ($failBuild) { 'angular-test' } else { 'compose-test' }
        try { & "$testRoot/tools/Start-Reprise.ps1" -ConfigGit:$git -Rebuild:$rebuild; throw 'Missing stop' }
        catch { if ($_.Exception.Message -ne $stop) { throw } }
        if (!$probe.built -or $PWD.Path -ne $here -or $env:TICKETFLOW_CONFIG_MODE -cne $before) { throw 'Restoration failed' }
        if (!$failBuild -and ($probe.observed -ne $expected -or $probe.recreated -ne ($git -or $rebuild))) {
            throw "Incorrect Compose mode: expected $expected"
        }
    }
    Test-Mode $null $true $true $false
    Test-Mode 'git' $false $false $false
    Test-Mode 'native' $true $false $false
    Test-Mode 'original' $true $true $true
    Write-Host 'OK: git + rebuild, native, profile change, restoration after failure'
} finally {
    $env:TICKETFLOW_CONFIG_MODE = $initial
    if ((Test-Path -LiteralPath $testRoot) -and (Resolve-Path -LiteralPath $testRoot).Path -eq $testRoot) {
        Remove-Item -LiteralPath $testRoot -Recurse -Force
    }
}
