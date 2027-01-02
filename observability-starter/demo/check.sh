#!/usr/bin/env bash
# Starts the demo, sends one order, and looks for it in Tempo, Loki, Prometheus and Grafana.
set -euo pipefail
cd "$(dirname "$0")"
trap 'status=$?; [ $status = 0 ] || docker compose logs --tail 40; docker compose down --volumes --timeout 5; exit $status' EXIT

# Asks from inside the network, because only the order service and Grafana are open to this computer
ask() { docker compose exec -T order-service curl --silent --fail --get "$@"; }
wait_for() {
  local name=$1; shift
  for _ in $(seq 60); do
    if "$@"; then echo "ok: $name"; return; fi
    sleep 2
  done
  echo "missing: $name"; return 1
}

docker compose up --build --detach
started() { curl --silent --fail --output /dev/null http://localhost:8080/actuator/health; }
payment_started() { ask --output /dev/null http://payment-service:8080/actuator/health; }
wait_for "order service" started
wait_for "payment service" payment_started

trace_id=$(curl --silent --fail --include --request POST http://localhost:8080/orders | tr -d '\r' | awk 'tolower($1) == "x-trace-id:" { print $2 }')
echo "trace: $trace_id"
[ ${#trace_id} = 32 ]

in_tempo() {
  local trace; trace=$(ask "http://tempo:3200/api/traces/$trace_id") || return 1
  for part in order-service payment-service 'http post /orders' 'http post /payments' query 'order-paid'; do grep -q "$part" <<< "$trace" || return 1; done
}
in_loki() {
  local lines; lines=$(ask http://loki:3100/loki/api/v1/query_range --data-urlencode "query={service_name=~\".+\"} |= \"$trace_id\"") || return 1
  for part in 'Order received' 'sent in the background' 'Payment for order' 'Event from Kafka' '"service_name":"payment-service"'; do grep -q "$part" <<< "$lines" || return 1; done
}
in_prometheus() {
  ask http://prometheus:9090/api/v1/query --data-urlencode 'query=http_server_requests_seconds_bucket{application="payment-service", uri="/payments"}' | grep -q '"le":"0.5"'
}
in_grafana() {
  curl --silent --fail http://localhost:3000/api/dashboards/uid/services | grep -q 'Requests per second' \
    && curl --silent --fail "http://localhost:3000/api/datasources/proxy/uid/tempo/api/traces/$trace_id" --output /dev/null
}
wait_for "one trace across both services, database and Kafka in Tempo" in_tempo
wait_for "log lines of both services by trace ID in Loki" in_loki
wait_for "metrics in Prometheus" in_prometheus
wait_for "dashboard and data sources in Grafana" in_grafana
