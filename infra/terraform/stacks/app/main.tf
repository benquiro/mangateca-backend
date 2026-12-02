# Phase 08: API task (api + Valkey sidecar + CloudWatch agent sidecar) and its ECS service. Everything else comes from the platform stack through SSM.

locals {
  ssm_names = toset([
    "/mangateca/network/task_subnet_id",
    "/mangateca/network/sg_app_id",
    "/mangateca/data/endpoint",
    "/mangateca/registry/api_repository_url",
    "/mangateca/registry/valkey_image",
    "/mangateca/registry/cloudwatch_agent_image",
    "/mangateca/secrets/app_secret_arn",
    "/mangateca/mail/sender_email",
    "/mangateca/mail/smtp_secret_arn",
    "/mangateca/cluster/name",
    "/mangateca/cluster/execution_role_arn",
    "/mangateca/cluster/api_task_role_arn",
    "/mangateca/cluster/api_log_group",
    "/mangateca/cluster/valkey_log_group",
    "/mangateca/cluster/collector_log_group",
    "/mangateca/edge/public_base_url",
    "/mangateca/edge/target_group_arn",
  ])
}

data "aws_ssm_parameter" "p" {
  for_each = local.ssm_names
  name     = each.key
}

locals {
  p = { for name, param in data.aws_ssm_parameter.p : name => param.insecure_value }

  app_secret  = local.p["/mangateca/secrets/app_secret_arn"]
  smtp_secret = local.p["/mangateca/mail/smtp_secret_arn"]
  public_url  = local.p["/mangateca/edge/public_base_url"]

  log_options = { "awslogs-region" = "us-east-1", "mode" = "non-blocking" }

  # Written to a file, not to the process arguments, so the password is not visible in the process list.
  valkey_command = "printf 'bind 127.0.0.1 -::1\\nprotected-mode yes\\nrequirepass %s\\nmaxmemory 128mb\\nmaxmemory-policy noeviction\\nsave \"\"\\nappendonly no\\n' \"$VALKEY_PASSWORD\" > /tmp/valkey.conf && exec valkey-server /tmp/valkey.conf"

  api_environment = {
    SPRING_DATASOURCE_URL                                 = "jdbc:postgresql://${local.p["/mangateca/data/endpoint"]}:5432/mangateca?sslmode=require"
    SPRING_DATASOURCE_USERNAME                            = "mangateca_app"
    SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE            = "10"
    MANGATECA_REDIS_HOST                                  = "localhost"
    MANGATECA_REDIS_PORT                                  = "6379"
    MANGATECA_REDIS_SSL_ENABLED                           = "false"
    MANGATECA_IDENTITY_JWT_ISSUER                         = local.public_url
    MANGATECA_FRONTEND_BASE_URL                           = local.public_url
    MANGATECA_CORS_ALLOWEDORIGINS                         = local.public_url
    MANGATECA_MAIL_FROM                                   = local.p["/mangateca/mail/sender_email"]
    SPRING_MAIL_HOST                                      = "email-smtp.us-east-1.amazonaws.com"
    SPRING_MAIL_PORT                                      = "587"
    SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH                 = "true"
    SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE      = "true"
    SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_REQUIRED    = "true"
    MANGATECA_PAYMENTS_GATEWAY                            = "simulated"
    MANGATECA_SEED_ENABLED                                = "true"
    MANGATECA_FORWARD_HEADERS_STRATEGY                    = "native"
    MANGATECA_TRUSTED_PROXIES                             = "10\\.20\\.1[01]\\.\\d+" # internal ALB subnets lb-a and lb-b
    SERVER_TOMCAT_REMOTEIP_REMOTEIPHEADER                 = "x-viewer-ip"            # written by the mangateca-viewer-ip CloudFront function
    MANGATECA_SHUTDOWN_TIMEOUT                            = "30s"
    MANGATECA_TRACING_SAMPLING_PROBABILITY                = "1.0"                                  # demo traffic is low, so keep every trace for the Omni map (about 1 KB per span)
    OTEL_RESOURCE_ATTRIBUTES                              = "deployment.environment.name=aws-demo" # how the service is told apart in the Omni map
    MANAGEMENT_OPENTELEMETRY_TRACING_EXPORT_OTLP_ENDPOINT = "http://localhost:4318/v1/traces"      # Spring Boot 4 exports spans only when this is set; the agent sidecar listens there
  }

  # The API already runs the Spring Boot OpenTelemetry SDK (no Java agent needed); it sends spans over OTLP/HTTP to localhost:4318, where the agent listens.
  # The agent builds the traces, metrics and logs pipelines from this section alone; no Application Signals section.
  cloudwatch_agent_config = jsonencode({
    agent         = { region = "us-east-1" }
    opentelemetry = { collect = { otlp = { grpc_endpoint = "0.0.0.0:4317", http_endpoint = "0.0.0.0:4318" } } }
  })

  api_secrets = {
    SPRING_DATASOURCE_PASSWORD                = "${local.app_secret}:db_app_password::"
    MANGATECA_REDIS_PASSWORD                  = "${local.app_secret}:valkey_password::"
    MANGATECA_IDENTITY_JWT_PRIVATEKEYLOCATION = "${local.app_secret}:jwt_private_key_location::"
    MANGATECA_IDENTITY_JWT_PUBLICKEYLOCATION  = "${local.app_secret}:jwt_public_key_location::"
    MANGATECA_PAYMENTS_WEBHOOK_SECRET         = "${local.app_secret}:payments_webhook_secret::"
    MANGATECA_PAYMENTS_FINGERPRINT_SECRET     = "${local.app_secret}:payments_fingerprint_secret::"
    SPRING_MAIL_USERNAME                      = "${local.smtp_secret}:username::"
    SPRING_MAIL_PASSWORD                      = "${local.smtp_secret}:password::"
  }
}

resource "aws_ecs_task_definition" "api" {
  family                   = "mangateca-api"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = 512
  memory                   = 2048
  execution_role_arn       = local.p["/mangateca/cluster/execution_role_arn"]
  task_role_arn            = local.p["/mangateca/cluster/api_task_role_arn"]
  tags                     = { Name = "mangateca-api" }

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = "ARM64"
  }

  container_definitions = jsonencode([
    {
      name        = "valkey"
      image       = local.p["/mangateca/registry/valkey_image"]
      essential   = true
      cpu         = 64
      memory      = 256
      entryPoint  = ["sh", "-c"]
      command     = [local.valkey_command]
      stopTimeout = 10
      secrets     = [{ name = "VALKEY_PASSWORD", valueFrom = "${local.app_secret}:valkey_password::" }]
      healthCheck = {
        command     = ["CMD-SHELL", "REDISCLI_AUTH=\"$VALKEY_PASSWORD\" valkey-cli ping | grep -q PONG"]
        interval    = 10
        timeout     = 3
        retries     = 3
        startPeriod = 10
      }
      logConfiguration = {
        logDriver = "awslogs"
        options = merge(local.log_options, {
          "awslogs-group"         = local.p["/mangateca/cluster/valkey_log_group"]
          "awslogs-stream-prefix" = "valkey"
        })
      }
    },
    {
      name         = "api"
      image        = "${local.p["/mangateca/registry/api_repository_url"]}:${var.image_tag}"
      essential    = true
      cpu          = 384  # 64 valkey + 384 api + 64 agent = the 512 of the task
      memory       = 1664 # hard limit: the JVM sizes its heap (75%) from this, not from the whole task; 256 valkey + 1664 api leaves 128 for the agent
      stopTimeout  = 45   # above MANGATECA_SHUTDOWN_TIMEOUT
      portMappings = [{ containerPort = 8080, protocol = "tcp" }]
      dependsOn    = [{ containerName = "valkey", condition = "HEALTHY" }]
      environment  = [for k, v in local.api_environment : { name = k, value = v }]
      secrets      = [for k, v in local.api_secrets : { name = k, valueFrom = v }]
      healthCheck = {
        command     = ["CMD", "/opt/mangateca/healthcheck.sh"]
        interval    = 15
        timeout     = 5
        retries     = 3
        startPeriod = 240 # measured start: ~70 s at 0.5 vCPU (phase 05)
      }
      linuxParameters = { initProcessEnabled = true } # ECS Exec
      logConfiguration = {
        logDriver = "awslogs"
        options = merge(local.log_options, {
          "awslogs-group"         = local.p["/mangateca/cluster/api_log_group"]
          "awslogs-stream-prefix" = "api"
          "max-buffer-size"       = "25m"
        })
      }
    },
    {
      # Receives the API's spans on localhost:4318 and sends them to CloudWatch. Not essential: if it stops, the API keeps serving and spans are dropped.
      name              = "cloudwatch-agent"
      image             = local.p["/mangateca/registry/cloudwatch_agent_image"]
      essential         = false
      cpu               = 64
      memoryReservation = 128
      environment       = [{ name = "CW_CONFIG_CONTENT", value = local.cloudwatch_agent_config }]
      logConfiguration = {
        logDriver = "awslogs"
        options = merge(local.log_options, {
          "awslogs-group"         = local.p["/mangateca/cluster/collector_log_group"]
          "awslogs-stream-prefix" = "cwagent"
        })
      }
    },
  ])
}

resource "aws_ecs_service" "api" {
  name                               = "mangateca-api"
  cluster                            = local.p["/mangateca/cluster/name"]
  task_definition                    = aws_ecs_task_definition.api.arn
  desired_count                      = 1
  launch_type                        = "FARGATE"
  platform_version                   = "LATEST"
  health_check_grace_period_seconds  = 300 # API start + seed load
  deployment_minimum_healthy_percent = 100
  deployment_maximum_percent         = 200
  enable_execute_command             = true
  propagate_tags                     = "SERVICE"
  wait_for_steady_state              = true
  tags                               = { Name = "mangateca-api" }

  network_configuration {
    subnets          = [local.p["/mangateca/network/task_subnet_id"]]
    security_groups  = [local.p["/mangateca/network/sg_app_id"]]
    assign_public_ip = true # outbound to ECR, Secrets Manager, CloudWatch and SES without NAT; the group admits no inbound from the internet
  }

  load_balancer {
    target_group_arn = local.p["/mangateca/edge/target_group_arn"]
    container_name   = "api"
    container_port   = 8080
  }

  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }

  lifecycle {
    ignore_changes = [desired_count] # pause.sh and resume.sh change it (phase 10)
  }
}

resource "aws_ssm_parameter" "service_name" {
  name  = "/mangateca/app/service_name"
  type  = "String"
  value = aws_ecs_service.api.name
}
