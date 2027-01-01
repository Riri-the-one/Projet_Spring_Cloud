<# TP3 : lit le vrai dépôt Git de configuration, puis prouve le refresh v1 -> v2 sans redémarrage.
   Ports isolés (18888, 18890, 18092) ; ne touche ni à GitHub ni aux autres piles. #>
param([string]$Preuve)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$uri = 'https://github.com/Vi0ma/ticketflow-config.git'
$work = Join-Path $root 'target/tp3-reprise'
if (!$env:JAVA_HOME) { throw 'JAVA_HOME doit désigner un JDK 21.' }
Push-Location $root
$clone = "target/tp3-reprise/clone-$([guid]::NewGuid().ToString('N'))" # neuf à chaque fois : Windows verrouille l'ancien
$server = $null
try {
    New-Item -ItemType Directory -Force $work | Out-Null
    if (!(Test-Path "$work/external")) { cmd /c "git clone -q $uri `"$work/external`" 2>&1" | Out-Null }
    $jar = 'services/config-server/target/config-server-0.0.1-SNAPSHOT.jar'
    $server = Start-Process "$env:JAVA_HOME/bin/java.exe" -WindowStyle Hidden -PassThru -RedirectStandardOutput "$work/server.log" -RedirectStandardError "$work/server.err" -ArgumentList '-Xmx256m','-jar',$jar,'--server.address=127.0.0.1','--server.port=18888','--spring.profiles.active=git',"--spring.cloud.config.server.git.uri=$uri",'--spring.cloud.config.server.git.default-label=main',"--spring.cloud.config.server.git.basedir=$clone"
    $until = (Get-Date).AddSeconds(60)
    do { Start-Sleep 1; try { $up = (Invoke-RestMethod http://127.0.0.1:18888/actuator/health -TimeoutSec 2).status } catch { $up = '' } } until ($up -eq 'UP' -or (Get-Date) -gt $until)
    $result = @("TP3, $((Get-Date).ToUniversalTime().ToString('u'))", '== Lecture du depot Git distant')
    $ErrorActionPreference = 'Continue'
    $result += & powershell -NoProfile -ExecutionPolicy Bypass -File tools/Test-Tp3ConfigGit.ps1 -RepositoryUri $uri -ConfigServer http://127.0.0.1:18888 2>&1 | ForEach-Object { "$_" }
    $readCode = $LASTEXITCODE
    $result += '== Refresh dynamique v1 -> v2, meme JVM'
    $refresh = & powershell -NoProfile -ExecutionPolicy Bypass -File tools/Test-Tp3Refresh.ps1 -HistorySource "$work/external" 2>&1 | ForEach-Object { "$_" }
    $refreshCode = $LASTEXITCODE
    $result += $refresh | Select-Object -Last 14 | ForEach-Object { $_.Replace("$root\", '') }
    $result += "BILAN TP3 : lecture Git code $readCode, refresh code $refreshCode"
    $result
    if ($Preuve) { [IO.File]::WriteAllLines((Join-Path $root $Preuve), $result) }
    exit ([int]($readCode -ne 0 -or $refreshCode -ne 0))
} finally {
    if ($server -and !$server.HasExited) { Stop-Process -Id $server.Id; $server.WaitForExit() }
    Remove-Item -Recurse -Force (Join-Path $root $clone) -ErrorAction SilentlyContinue
    Pop-Location
}
