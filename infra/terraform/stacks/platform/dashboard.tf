# One CloudWatch dashboard with every piece of the demo: edge, load balancer, API task, database and mail.
# The first three dashboards of an account are free (up to 50 metrics each); this one shows about 25.

locals {
  region = "us-east-1"

  alb_dims   = ["LoadBalancer", aws_lb.api.arn_suffix]
  tg_dims    = ["TargetGroup", aws_lb_target_group.api.arn_suffix, "LoadBalancer", aws_lb.api.arn_suffix]
  ecs_dims   = ["ClusterName", aws_ecs_cluster.main.name, "ServiceName", local.service_name]
  rds_dims   = ["DBInstanceIdentifier", aws_db_instance.db.identifier]
  cf_dims    = ["DistributionId", aws_cloudfront_distribution.main.id, "Region", "Global"]
  api_errors = "SOURCE '${aws_cloudwatch_log_group.api.name}' | fields @timestamp, @message | filter @message like /ERROR|Exception/ | sort @timestamp desc | limit 20"

  # Widgets sit on a 24-column grid; each row adds up to 24.
  dashboard_widgets = [
    {
      type = "alarm", x = 0, y = 0, width = 24, height = 3
      properties = {
        title  = "Alarms"
        alarms = [for a in aws_cloudwatch_metric_alarm.this : a.arn]
      }
    },
    {
      type = "metric", x = 0, y = 3, width = 8, height = 6
      properties = {
        title = "CloudFront: requests and error rates", region = local.region, view = "timeSeries", period = 300
        metrics = [
          concat(["AWS/CloudFront", "Requests"], local.cf_dims, [{ stat = "Sum", label = "Requests" }]),
          concat(["AWS/CloudFront", "5xxErrorRate"], local.cf_dims, [{ stat = "Average", yAxis = "right", label = "5xx %" }]),
          concat(["AWS/CloudFront", "4xxErrorRate"], local.cf_dims, [{ stat = "Average", yAxis = "right", label = "4xx %" }]),
        ]
      }
    },
    {
      type = "metric", x = 8, y = 3, width = 8, height = 6
      properties = {
        title = "Load balancer: requests and errors", region = local.region, view = "timeSeries", period = 300, stat = "Sum"
        metrics = [
          concat(["AWS/ApplicationELB", "RequestCount"], local.alb_dims),
          concat(["AWS/ApplicationELB", "HTTPCode_Target_5XX_Count"], local.alb_dims),
          concat(["AWS/ApplicationELB", "HTTPCode_ELB_5XX_Count"], local.alb_dims),
          concat(["AWS/ApplicationELB", "HTTPCode_Target_4XX_Count"], local.alb_dims),
        ]
      }
    },
    {
      type = "metric", x = 16, y = 3, width = 8, height = 6
      properties = {
        title = "API: response time and healthy tasks", region = local.region, view = "timeSeries", period = 60
        metrics = [
          concat(["AWS/ApplicationELB", "TargetResponseTime"], local.tg_dims, [{ stat = "p95", label = "Response time p95 (s)" }]),
          concat(["AWS/ApplicationELB", "HealthyHostCount"], local.tg_dims, [{ stat = "Minimum", yAxis = "right", label = "Healthy" }]),
          concat(["AWS/ApplicationELB", "UnHealthyHostCount"], local.tg_dims, [{ stat = "Maximum", yAxis = "right", label = "Unhealthy" }]),
        ]
      }
    },
    {
      type = "metric", x = 0, y = 9, width = 12, height = 6
      properties = {
        title = "API task: CPU and memory (%)", region = local.region, view = "timeSeries", period = 300, stat = "Average"
        metrics = [
          concat(["AWS/ECS", "CPUUtilization"], local.ecs_dims),
          concat(["AWS/ECS", "MemoryUtilization"], local.ecs_dims),
        ]
      }
    },
    {
      type = "metric", x = 12, y = 9, width = 12, height = 6
      properties = {
        title = "Database: CPU (%) and connections", region = local.region, view = "timeSeries", period = 300, stat = "Average"
        metrics = [
          concat(["AWS/RDS", "CPUUtilization"], local.rds_dims),
          concat(["AWS/RDS", "DatabaseConnections"], local.rds_dims, [{ yAxis = "right" }]),
        ]
      }
    },
    {
      type = "metric", x = 0, y = 15, width = 12, height = 6
      properties = {
        title = "Database: free storage and memory (bytes)", region = local.region, view = "timeSeries", period = 300, stat = "Minimum"
        metrics = [
          concat(["AWS/RDS", "FreeStorageSpace"], local.rds_dims),
          concat(["AWS/RDS", "FreeableMemory"], local.rds_dims),
        ]
      }
    },
    {
      type = "metric", x = 12, y = 15, width = 12, height = 6
      properties = {
        title = "Mail (SES): sent, delivered and reputation", region = local.region, view = "timeSeries", period = 3600
        metrics = [
          ["AWS/SES", "Send", { stat = "Sum" }],
          ["AWS/SES", "Delivery", { stat = "Sum" }],
          ["AWS/SES", "Reputation.BounceRate", { stat = "Maximum", yAxis = "right" }],
          ["AWS/SES", "Reputation.ComplaintRate", { stat = "Maximum", yAxis = "right" }],
        ]
      }
    },
    {
      type = "log", x = 0, y = 21, width = 24, height = 6
      properties = {
        title  = "API: recent errors"
        region = local.region
        view   = "table"
        query  = local.api_errors
      }
    },
  ]
}

resource "aws_cloudwatch_dashboard" "main" {
  dashboard_name = "mangateca"
  dashboard_body = jsonencode({ widgets = local.dashboard_widgets })
}
