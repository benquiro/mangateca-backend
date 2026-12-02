#!/usr/bin/env bash
# Stops the API task and the database to save ~1.08 USD/day (the ALB keeps billing). Undo with resume.sh.
set -euo pipefail

param() { aws ssm get-parameter --name "$1" --query Parameter.Value --output text; }
CLUSTER=$(param /mangateca/cluster/name)
SERVICE=$(param /mangateca/app/service_name)
DB=$(param /mangateca/data/instance_id)

# With zero tasks the "no healthy targets" alarm would fire on purpose
aws cloudwatch disable-alarm-actions --alarm-names mangateca-api-no-healthy-targets
aws ecs update-service --cluster "$CLUSTER" --service "$SERVICE" --desired-count 0 > /dev/null
aws ecs wait services-stable --cluster "$CLUSTER" --services "$SERVICE"
aws rds stop-db-instance --db-instance-identifier "$DB" > /dev/null
# resume.sh cannot start an instance that is still stopping, and the CLI has no waiter for "stopped"
until [[ $(aws rds describe-db-instances --db-instance-identifier "$DB" --query 'DBInstances[0].DBInstanceStatus' --output text) == stopped ]]; do sleep 20; done
echo "paused: 0 tasks, $DB stopped (RDS restarts by itself after 7 days: run pause.sh again if needed)"
