#!/bin/sh
set -eu
cd "$(dirname "$0")"
topic=${1:-analysis-task}

admin() {
    docker compose exec -T broker sh mqadmin "$@"
}

docker compose up -d
for attempt in $(seq 1 30); do
    if admin clusterList -n namesrv:9876 2>&1 | grep -Fq '127.0.0.1:19911'; then
        admin updateTopic -n namesrv:9876 -b 127.0.0.1:19911 -t "$topic" -r 4 -w 4
        for check in $(seq 1 15); do
            if admin topicRoute -n namesrv:9876 -t "$topic" 2>&1 | grep -Fq '127.0.0.1:19911'; then
                echo "$topic -> 127.0.0.1:19911"
                exit 0
            fi
            sleep 1
        done
        break
    fi
    sleep 1
done
docker compose logs --tail 20
exit 1
