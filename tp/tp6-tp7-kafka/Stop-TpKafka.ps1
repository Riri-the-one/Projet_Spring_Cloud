# Arrete le broker des TP. Par defaut les donnees sont gardees ; -Supprimer efface ce seul conteneur.
param([switch]$Supprimer)
$compose = Join-Path $PSScriptRoot 'docker-compose.yml'
if ($Supprimer) { docker compose -f $compose down } else { docker compose -f $compose stop }
