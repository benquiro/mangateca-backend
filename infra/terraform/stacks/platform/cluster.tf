locals {
  account_id = data.aws_caller_identity.current.account_id
  # Third-party image through the ecr-public pull-through cache, pinned to patch version + index digest (2026-12-02).
  postgres_image = "${local.account_id}.dkr.ecr.us-east-1.amazonaws.com/ecr-public/docker/library/postgres:18.7@sha256:64c8b0d31e4ab6ea665e8426ea406a94bf52de3c05b3a4a8bf713704eefa9328"
}

# --- Cluster ---

resource "aws_ecs_cluster" "main" {
  name = "mangateca"
  tags = { Name = "mangateca" }

  setting {
    name  = "containerInsights"
    value = "disabled" # cost; basic CPU and memory metrics are free
  }
}

resource "aws_ecs_cluster_capacity_providers" "main" {
  cluster_name       = aws_ecs_cluster.main.name
  capacity_providers = ["FARGATE"]
}

# --- Roles ---

data "aws_iam_policy_document" "ecs_tasks_trust" {
  statement {
    actions = ["sts:AssumeRole"]
    principals {
      type        = "Service"
      identifiers = ["ecs-tasks.amazonaws.com"]
    }
    condition { # confused deputy
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [local.account_id]
    }
  }
}

resource "aws_iam_role" "ecs_execution" {
  name               = "mangateca-ecs-execution"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_trust.json
  tags               = { Name = "mangateca-ecs-execution" }
}

resource "aws_iam_role_policy_attachment" "ecs_execution_managed" {
  role       = aws_iam_role.ecs_execution.name
  policy_arn = "arn:aws:iam::aws:policy/service-role/AmazonECSTaskExecutionRolePolicy"
}

resource "aws_iam_role_policy" "ecs_execution" {
  name = "mangateca-ecs-execution-extra"
  role = aws_iam_role.ecs_execution.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect = "Allow"
        Action = "secretsmanager:GetSecretValue"
        Resource = [
          aws_secretsmanager_secret.app.arn,
          aws_secretsmanager_secret.smtp.arn,
          aws_db_instance.db.master_user_secret[0].secret_arn,
        ]
      },
      {
        Effect   = "Allow"
        Action   = ["ecr:CreateRepository", "ecr:BatchImportUpstreamImage"]
        Resource = "arn:aws:ecr:us-east-1:${local.account_id}:repository/ecr-public/*"
      },
    ]
  })
}

# The API calls no AWS API itself; this role allows ECS Exec and lets the CloudWatch agent sidecar (same task, same role) send the API's spans.
resource "aws_iam_role" "api_task" {
  name               = "mangateca-api-task"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_trust.json
  tags               = { Name = "mangateca-api-task" }
}

resource "aws_iam_role_policy" "api_task" {
  name = "mangateca-api-task-exec"
  role = aws_iam_role.api_task.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect = "Allow"
        Action = [
          "ssmmessages:CreateControlChannel", "ssmmessages:CreateDataChannel",
          "ssmmessages:OpenControlChannel", "ssmmessages:OpenDataChannel",
        ]
        Resource = "*"
      },
      { # only the traces endpoint is used (the API exports no OTLP metrics or logs), so CloudWatchAgentServerPolicy would be wider than needed
        Sid      = "SendSpans"
        Effect   = "Allow"
        Action   = ["xray:PutTraceSegments", "xray:PutTelemetryRecords"]
        Resource = "*" # these actions admit no resource-level scoping
      },
    ]
  })
}

# No permissions: the admin tasks only talk to PostgreSQL.
resource "aws_iam_role" "db_admin_task" {
  name               = "mangateca-db-admin-task"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_trust.json
  tags               = { Name = "mangateca-db-admin-task" }
}

# --- Log groups ---

resource "aws_cloudwatch_log_group" "api" {
  name              = "/ecs/mangateca/api"
  retention_in_days = 7
  tags              = { Name = "/ecs/mangateca/api" }
}

resource "aws_cloudwatch_log_group" "valkey" {
  name              = "/ecs/mangateca/valkey"
  retention_in_days = 7
  tags              = { Name = "/ecs/mangateca/valkey" }
}

resource "aws_cloudwatch_log_group" "otel_collector" {
  name              = "/ecs/mangateca/otel-collector"
  retention_in_days = 7
  tags              = { Name = "/ecs/mangateca/otel-collector" }
}

resource "aws_cloudwatch_log_group" "db_admin" {
  name              = "/ecs/mangateca/db-admin"
  retention_in_days = 7
  tags              = { Name = "/ecs/mangateca/db-admin" }
}

# --- Database admin tasks (psql only) ---

locals {
  db_admin_tasks = {
    "mangateca-db-bootstrap" = {
      sql = file("${path.module}/../../../sql/db-bootstrap.sql")
      environment = [
        { name = "PGHOST", value = aws_db_instance.db.address },
        { name = "PGDATABASE", value = "postgres" },
        { name = "PGSSLMODE", value = "require" },
      ]
      secrets = [
        { name = "PGUSER", valueFrom = "${aws_db_instance.db.master_user_secret[0].secret_arn}:username::" },
        { name = "PGPASSWORD", valueFrom = "${aws_db_instance.db.master_user_secret[0].secret_arn}:password::" },
        { name = "APP_DB_PASSWORD", valueFrom = "${aws_secretsmanager_secret.app.arn}:db_app_password::" },
      ]
    }
    # Run once after the API has loaded the seed (phase 08): replaces the public seed ADMIN password.
    "mangateca-db-harden-seed" = {
      sql = file("${path.module}/../../../sql/db-harden-seed.sql")
      environment = [
        { name = "PGHOST", value = aws_db_instance.db.address },
        { name = "PGDATABASE", value = "mangateca" },
        { name = "PGUSER", value = "mangateca_app" },
        { name = "PGSSLMODE", value = "require" },
      ]
      secrets = [
        { name = "PGPASSWORD", valueFrom = "${aws_secretsmanager_secret.app.arn}:db_app_password::" },
        { name = "SEED_ADMIN_PASSWORD", valueFrom = "${aws_secretsmanager_secret.app.arn}:seed_admin_password::" },
      ]
    }
  }
}

resource "aws_ecs_task_definition" "db_admin" {
  for_each = local.db_admin_tasks

  family                   = each.key
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = 256
  memory                   = 512
  execution_role_arn       = aws_iam_role.ecs_execution.arn
  task_role_arn            = aws_iam_role.db_admin_task.arn
  tags                     = { Name = each.key }

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = "ARM64"
  }

  container_definitions = jsonencode([{
    name        = "psql"
    image       = local.postgres_image
    essential   = true
    entryPoint  = ["sh", "-c"]
    command     = ["psql -X -f - <<'SQL'\n${each.value.sql}\nSQL"]
    environment = each.value.environment
    secrets     = each.value.secrets
    logConfiguration = {
      logDriver = "awslogs"
      options = {
        awslogs-group         = aws_cloudwatch_log_group.db_admin.name
        awslogs-region        = "us-east-1"
        awslogs-stream-prefix = each.key
      }
    }
  }])
}
