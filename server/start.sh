#!/bin/bash
# (Her)bouw en start de container sport (sport.klanke.be). Uitleg: docs/SERVER.md.
set -e
BRON=/mnt/user/Projects/Corunner/server
D=/mnt/cache/system/docker/appdata/sport
docker build -q -t sport:lokaal "$BRON" >/dev/null
# De map meteen op naam van de gebruiker waaronder de container draait.
docker run --rm -v "$D/data":/data sport:lokaal chown 99:100 /data
docker rm -f sport >/dev/null 2>&1 || true
docker run -d --name sport --restart unless-stopped \
  --network voordeur -p 127.0.0.1:8110:8000 \
  --user 99:100 --memory 192m --cpus 0.5 \
  -e TZ=Europe/Brussels \
  -v "$D/data":/data \
  sport:lokaal >/dev/null
echo "sport draait op 127.0.0.1:8110"
