# TP6 - tous les exercices, y compris le reseau (6) et stop/start (9). Lancer Start-TpKafka.ps1 avant.
param([string]$Preuve)
[Console]::OutputEncoding = [Text.Encoding]::UTF8
$script:lignes = New-Object System.Collections.Generic.List[string]
$script:echecs = 0
function Log([string]$t) { Write-Output $t; $script:lignes.Add($t) }
function Check([string]$libelle, [bool]$ok) { if ($ok) { Log "[OK]    $libelle" } else { Log "[ECHEC] $libelle"; $script:echecs++ } }
$compose = Join-Path $PSScriptRoot 'docker-compose.yml'

# L'exercice 6 est independant : il tourne en parallele des autres pour gagner du temps.
$reseau = Start-Job {
    $interne = docker run --rm --network kafka-tp apache/kafka:4.0.0 /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:19092 --list
    $code = $LASTEXITCODE
    # "timeout 20" borne l'attente ; l'echec attendu est une adresse injoignable.
    $hote = docker run --rm --network kafka-tp apache/kafka:4.0.0 sh -c 'timeout 20 /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --list 2>&1; echo code=$?'
    [pscustomobject]@{ Interne = $interne; Code = $code; Hote = $hote }
}
docker exec kafka bash /tp/tp6.sh | ForEach-Object { Log $_ }
if ($LASTEXITCODE -ne 0) { $script:echecs++ }

Log ''; Log '===== Exercice 6 - Listeners et reseau Docker ====='
$r = $reseau | Wait-Job | Receive-Job; $hote = $r.Hote; Remove-Job $reseau
Check 'kafka:19092 depuis un autre conteneur : reponse du broker' (($r.Code -eq 0) -and ($r.Interne -contains '__consumer_offsets'))
Log (($hote | Select-String 'localhost|code=' | Select-Object -First 3 | ForEach-Object { $_.Line }) -join [Environment]::NewLine)
Check 'kafka:9092 depuis un autre conteneur : echec, le broker renvoie vers localhost:9092' (($hote -join ' ') -match 'localhost.*could not be established' -and ($hote -join ' ') -notmatch 'ticketflow\.payment')

Log ''; Log '===== Section 9 - Arret puis redemarrage ====='
cmd /c "docker compose -f `"$compose`" stop 2>nul"
cmd /c "docker compose -f `"$compose`" up -d --wait --wait-timeout 120 2>nul"
$apres = docker exec kafka /opt/kafka/bin/kafka-get-offsets.sh --bootstrap-server kafka:9092 --topic ticketflow.payment.succeeded
$apres | ForEach-Object { Log $_ }
$somme = ($apres | ForEach-Object { [int]($_ -split ':')[2] } | Measure-Object -Sum).Sum
Check "topics et messages conserves apres stop/start ($somme messages)" ($somme -gt 11)

foreach ($t in 'ticketflow.payment.succeeded', 'ticketflow.payment.failed', 'ticketflow.booking.cancelled', 'ticketflow.booking.status') {
    docker exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --delete --topic $t
}
$reste = docker exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --list
Check 'topics du TP6 supprimes' (-not ($reste -match '^ticketflow\.'))
Log ''; Log "BILAN GENERAL TP6 : $($script:echecs) echec(s)"
if ($Preuve) { [IO.File]::WriteAllLines($Preuve, $script:lignes) }
exit $script:echecs
