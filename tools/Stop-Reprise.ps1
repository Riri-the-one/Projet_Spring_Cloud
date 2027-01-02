<# Arrête la pile « ticketflow-reprise ». Les données restent dans leurs volumes. #>
$root = Split-Path $PSScriptRoot
docker compose -p ticketflow-reprise --env-file "$root/infra/reprise/compose.env" -f "$root/infra/docker-compose.reprise.yml" stop
