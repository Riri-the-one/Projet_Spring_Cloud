# Demarre le broker isole des TP6 et TP7 et installe libstdc++ (TP7, WordCountDemo).
$ErrorActionPreference = 'Stop'
$compose = Join-Path $PSScriptRoot 'docker-compose.yml'
docker compose -f $compose up -d --wait --wait-timeout 120
if ($LASTEXITCODE -ne 0) { throw 'Kafka ne demarre pas. Le port 9092 ou le nom de conteneur "kafka" est peut-etre deja pris.' }
docker exec -u root kafka sh -c 'test -e /usr/lib/libstdc++.so.6 || apk add --no-cache libstdc++'
if ($LASTEXITCODE -ne 0) { throw 'Installation de libstdc++ impossible (connexion Internet necessaire).' }
Write-Output 'Kafka des TP pret : localhost:9092 depuis Windows, kafka:19092 depuis Docker.'
