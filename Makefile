# Local development suite: infrastructure (PostgreSQL, Redis, Mailpit), observability stack
# (Prometheus, Tempo, Grafana) and the API. See README.md, section "Arranque local".

COMPOSE := docker compose --profile observability

# The application and Prometheus must share the same metrics password; the dev profile default is used.
# Traces are exported to the local Tempo. Both values can be overridden from the environment.
export MANGATECA_OBSERVABILITY_METRICS_PASSWORD ?= mangateca-local
export OTEL_EXPORTER_OTLP_ENDPOINT ?= http://localhost:4318

.PHONY: up stop down reset

## up: start the whole suite (containers in background, API in foreground; Ctrl+C stops only the API)
up:
	$(COMPOSE) up -d --wait
	./mvnw spring-boot:run

## stop: stop the containers, keeping containers and data
stop:
	$(COMPOSE) stop

## down: remove the containers (the PostgreSQL database is recreated and reseeded on the next "make up")
down:
	$(COMPOSE) down --remove-orphans

## reset: remove the containers and every volume (including Prometheus, Tempo and Grafana data)
reset:
	$(COMPOSE) down --volumes --remove-orphans
