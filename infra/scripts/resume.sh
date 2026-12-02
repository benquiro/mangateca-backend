#!/usr/bin/env bash
# Starts the database and the API task again after pause.sh.
set -euo pipefail

param() { aws ssm get-parameter --name "$1" --query Parameter.Value --output text; }
CLUSTER=$(param /mangateca/cluster/name)
SERVICE=$(param /mangateca/app/service_name)
DB=$(param /mangateca/data/instance_id)

aws rds start-db-instance --db-instance-identifier "$DB" > /dev/null
aws rds wait db-instance-available --db-instance-identifier "$DB"
aws ecs update-service --cluster "$CLUSTER" --service "$SERVICE" --desired-count 1 > /dev/null
aws ecs wait services-stable --cluster "$CLUSTER" --services "$SERVICE"
aws cloudwatch enable-alarm-actions --alarm-names mangateca-api-no-healthy-targets
echo "resumed: $SERVICE running"
