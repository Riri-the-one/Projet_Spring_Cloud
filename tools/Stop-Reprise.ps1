<# Arrête la pile « ticketflow-reprise ». Les données restent dans leurs volumes. #>
$root = Split-Path $PSScriptRoot
docker compose --env-file "$root/infra/reprise/compose.env" -f "$root/infra/docker-compose.reprise.yml" stop
