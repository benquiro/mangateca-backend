#!/usr/bin/env bash
# Stops the API task and the database to save ~1.08 USD/day (the ALB keeps billing). Undo with resume.sh.
set -euo pipefail

param() { aws ssm get-parameter --name "$1" --query Parameter.Value --output text; }
CLUSTER=$(param /mangateca/cluster/name)
SERVICE=$(param /mangateca/app/service_name)
DB=$(param /mangateca/data/instance_id)

aws ecs update-service --cluster "$CLUSTER" --service "$SERVICE" --desired-count 0 > /dev/null
aws ecs wait services-stable --cluster "$CLUSTER" --services "$SERVICE"
aws rds stop-db-instance --db-instance-identifier "$DB" > /dev/null
echo "paused: 0 tasks, $DB stopping (RDS restarts by itself after 7 days: run pause.sh again if needed)"
