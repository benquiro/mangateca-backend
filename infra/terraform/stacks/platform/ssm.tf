# Only values read outside this stack (app stack, scripts, CI). Never secrets.
resource "aws_ssm_parameter" "task_subnet_id" {
  name  = "/mangateca/network/task_subnet_id"
  type  = "String"
  value = aws_subnet.this["public-a"].id
}

resource "aws_ssm_parameter" "sg_app_id" {
  name  = "/mangateca/network/sg_app_id"
  type  = "String"
  value = aws_security_group.app.id
}

resource "aws_ssm_parameter" "db_endpoint" {
  name  = "/mangateca/data/endpoint"
  type  = "String"
  value = aws_db_instance.db.address
}

resource "aws_ssm_parameter" "db_instance_id" {
  name  = "/mangateca/data/instance_id"
  type  = "String"
  value = aws_db_instance.db.identifier
}

resource "aws_ssm_parameter" "api_repository_url" {
  name  = "/mangateca/registry/api_repository_url"
  type  = "String"
  value = aws_ecr_repository.api.repository_url
}

# Pinned to patch version + index digest (verified arm64, 2026-12-02).
resource "aws_ssm_parameter" "valkey_image" {
  name  = "/mangateca/registry/valkey_image"
  type  = "String"
  value = "${data.aws_caller_identity.current.account_id}.dkr.ecr.us-east-1.amazonaws.com/ecr-public/valkey/valkey:8.1.12@sha256:5032c4dd7abe08d6fd9382054608183e2bf1f7e3895ef619b8784698454325f7"
}

# CloudWatch agent: the collector sidecar that takes the API's spans to CloudWatch (Omni). Tag 1.300075.0b2061, index digest, arm64 verified 2026-12-02.
resource "aws_ssm_parameter" "cloudwatch_agent_image" {
  name  = "/mangateca/registry/cloudwatch_agent_image"
  type  = "String"
  value = "${data.aws_caller_identity.current.account_id}.dkr.ecr.us-east-1.amazonaws.com/ecr-public/cloudwatch-agent/cloudwatch-agent:1.300075.0b2061@sha256:982b213b6ce7ecbaa55d97c77075ca2badbb7a07e77f6979e1152fb0af3fc52b"
}

resource "aws_ssm_parameter" "app_secret_arn" {
  name  = "/mangateca/secrets/app_secret_arn"
  type  = "String"
  value = aws_secretsmanager_secret.app.arn
}

resource "aws_ssm_parameter" "sender_email" {
  name  = "/mangateca/mail/sender_email"
  type  = "String"
  value = var.sender_email
}

resource "aws_ssm_parameter" "smtp_secret_arn" {
  name  = "/mangateca/mail/smtp_secret_arn"
  type  = "String"
  value = aws_secretsmanager_secret.smtp.arn
}

resource "aws_ssm_parameter" "cluster_name" {
  name  = "/mangateca/cluster/name"
  type  = "String"
  value = aws_ecs_cluster.main.name
}

resource "aws_ssm_parameter" "execution_role_arn" {
  name  = "/mangateca/cluster/execution_role_arn"
  type  = "String"
  value = aws_iam_role.ecs_execution.arn
}

resource "aws_ssm_parameter" "api_task_role_arn" {
  name  = "/mangateca/cluster/api_task_role_arn"
  type  = "String"
  value = aws_iam_role.api_task.arn
}

resource "aws_ssm_parameter" "api_log_group" {
  name  = "/mangateca/cluster/api_log_group"
  type  = "String"
  value = aws_cloudwatch_log_group.api.name
}

resource "aws_ssm_parameter" "valkey_log_group" {
  name  = "/mangateca/cluster/valkey_log_group"
  type  = "String"
  value = aws_cloudwatch_log_group.valkey.name
}

resource "aws_ssm_parameter" "collector_log_group" {
  name  = "/mangateca/cluster/collector_log_group"
  type  = "String"
  value = aws_cloudwatch_log_group.otel_collector.name
}
