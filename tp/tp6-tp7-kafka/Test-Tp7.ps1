# TP7 - Kafka Streams. Lancer Start-TpKafka.ps1 avant.
param([string]$Preuve)
[Console]::OutputEncoding = [Text.Encoding]::UTF8
$lignes = New-Object System.Collections.Generic.List[string]
docker exec kafka bash /tp/tp7.sh | ForEach-Object { $_; $lignes.Add($_) }
$code = $LASTEXITCODE
if ($Preuve) { [IO.File]::WriteAllLines($Preuve, $lignes) }
exit $code
