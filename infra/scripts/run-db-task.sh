#!/usr/bin/env bash
# Runs a database admin task (mangateca-db-bootstrap or mangateca-db-harden-seed), waits for it,
# prints its log and exits with the container's exit code.
set -euo pipefail

TASK=${1:?usage: run-db-task.sh <mangateca-db-bootstrap|mangateca-db-harden-seed>}
param() { aws ssm get-parameter --name "$1" --query Parameter.Value --output text; }

CLUSTER=$(param /mangateca/cluster/name)
SUBNET=$(param /mangateca/network/task_subnet_id)
SG=$(param /mangateca/network/sg_app_id)

TASK_ARN=$(aws ecs run-task --cluster "$CLUSTER" --launch-type FARGATE --task-definition "$TASK" \
  --network-configuration "awsvpcConfiguration={subnets=[$SUBNET],securityGroups=[$SG],assignPublicIp=ENABLED}" \
  --query 'tasks[0].taskArn' --output text)
echo "Started $TASK_ARN"
aws ecs wait tasks-stopped --cluster "$CLUSTER" --tasks "$TASK_ARN"

read -r CODE REASON < <(aws ecs describe-tasks --cluster "$CLUSTER" --tasks "$TASK_ARN" \
  --query 'tasks[0].[containers[0].exitCode, stoppedReason]' --output text)

TASK_ID=${TASK_ARN##*/}
aws logs get-log-events --log-group-name /ecs/mangateca/db-admin --log-stream-name "$TASK/psql/$TASK_ID" \
  --query 'events[].message' --output text 2>/dev/null | tr '\t' '\n' || true

echo "exit code: $CODE ($REASON)"
[[ "$CODE" == "0" ]]
