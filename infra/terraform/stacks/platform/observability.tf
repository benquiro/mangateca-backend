# Phase 10: alarms, notices and the budget. Everything notifies one SNS topic.

# Not encrypted on purpose: CloudWatch alarms and Budgets cannot publish to a topic encrypted with the AWS managed
# key (aws/sns), and the messages only name an alarm. A customer managed key would cost 1 USD/month.
resource "aws_sns_topic" "alerts" {
  name = "mangateca-alerts"
  tags = { Name = "mangateca-alerts" }
}

data "aws_iam_policy_document" "alerts" {
  statement {
    sid       = "AccountOwner"
    actions   = ["sns:Publish", "sns:Subscribe", "sns:GetTopicAttributes", "sns:ListSubscriptionsByTopic"]
    resources = [aws_sns_topic.alerts.arn]
    principals {
      type        = "AWS"
      identifiers = ["*"]
    }
    condition {
      test     = "StringEquals"
      variable = "AWS:SourceOwner"
      values   = [local.account_id]
    }
  }
  statement {
    sid       = "Budgets"
    actions   = ["sns:Publish"]
    resources = [aws_sns_topic.alerts.arn]
    principals {
      type        = "Service"
      identifiers = ["budgets.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [local.account_id]
    }
  }
}

resource "aws_sns_topic_policy" "alerts" {
  arn    = aws_sns_topic.alerts.arn
  policy = data.aws_iam_policy_document.alerts.json
}

resource "aws_sns_topic_subscription" "email" {
  topic_arn = aws_sns_topic.alerts.arn
  protocol  = "email"
  endpoint  = var.alert_email
}

# --- Alarms (10, the free tier). Missing data does not breach, so nothing alerts while the environment is paused; the one
# exception is the no-healthy-targets alarm, whose job is to notice that the metric disappeared (pause.sh switches its actions off). ---

locals {
  service_name = "mangateca-api" # the service lives in the app stack; its name is fixed
  alarms = {
    "mangateca-api-cpu" = {
      namespace  = "AWS/ECS", metric = "CPUUtilization", statistic = "Average", period = 300, periods = 3
      operator   = "GreaterThanThreshold", threshold = 85
      dimensions = { ClusterName = aws_ecs_cluster.main.name, ServiceName = local.service_name }
    }
    "mangateca-api-memory" = {
      namespace  = "AWS/ECS", metric = "MemoryUtilization", statistic = "Average", period = 300, periods = 3
      operator   = "GreaterThanThreshold", threshold = 90
      dimensions = { ClusterName = aws_ecs_cluster.main.name, ServiceName = local.service_name }
    }
    "mangateca-api-5xx" = {
      namespace  = "AWS/ApplicationELB", metric = "HTTPCode_Target_5XX_Count", statistic = "Sum", period = 300, periods = 1
      operator   = "GreaterThanThreshold", threshold = 10
      dimensions = { LoadBalancer = aws_lb.api.arn_suffix }
    }
    "mangateca-api-unhealthy" = {
      namespace  = "AWS/ApplicationELB", metric = "UnHealthyHostCount", statistic = "Maximum", period = 60, periods = 5
      operator   = "GreaterThanOrEqualToThreshold", threshold = 1
      dimensions = { TargetGroup = aws_lb_target_group.api.arn_suffix, LoadBalancer = aws_lb.api.arn_suffix }
    }
    "mangateca-db-cpu" = {
      namespace  = "AWS/RDS", metric = "CPUUtilization", statistic = "Average", period = 300, periods = 3
      operator   = "GreaterThanThreshold", threshold = 80
      dimensions = { DBInstanceIdentifier = aws_db_instance.db.identifier }
    }
    "mangateca-db-storage" = {
      namespace  = "AWS/RDS", metric = "FreeStorageSpace", statistic = "Minimum", period = 300, periods = 1
      operator   = "LessThanThreshold", threshold = 2147483648 # 2 GiB
      dimensions = { DBInstanceIdentifier = aws_db_instance.db.identifier }
    }
    "mangateca-api-no-healthy-targets" = {
      namespace   = "AWS/ApplicationELB", metric = "HealthyHostCount", statistic = "Minimum", period = 60, periods = 3
      operator    = "LessThanThreshold", threshold = 1, missing = "breaching"
      dimensions  = { TargetGroup = aws_lb_target_group.api.arn_suffix, LoadBalancer = aws_lb.api.arn_suffix }
      description = "No healthy API task behind the load balancer (also fires when the metric stops, e.g. zero tasks). pause.sh switches its actions off."
    }
    "mangateca-cdn-5xx" = {
      namespace   = "AWS/CloudFront", metric = "5xxErrorRate", statistic = "Average", period = 300, periods = 2
      operator    = "GreaterThanThreshold", threshold = 5
      dimensions  = { DistributionId = aws_cloudfront_distribution.main.id, Region = "Global" }
      description = "More than 5 percent of the requests answered through CloudFront ended in a 5xx error."
    }
    "mangateca-ses-bounce-rate" = {
      namespace   = "AWS/SES", metric = "Reputation.BounceRate", statistic = "Maximum", period = 3600, periods = 1
      operator    = "GreaterThanThreshold", threshold = 0.05
      dimensions  = {}
      description = "SES bounce rate above 5 percent: the account goes under review."
    }
    "mangateca-ses-complaint-rate" = {
      namespace   = "AWS/SES", metric = "Reputation.ComplaintRate", statistic = "Maximum", period = 3600, periods = 1
      operator    = "GreaterThanThreshold", threshold = 0.001
      dimensions  = {}
      description = "SES complaint rate above 0.1 percent: the account goes under review."
    }
  }
}

resource "aws_cloudwatch_metric_alarm" "this" {
  for_each = local.alarms

  alarm_name          = each.key
  namespace           = each.value.namespace
  metric_name         = each.value.metric
  statistic           = each.value.statistic
  period              = each.value.period
  evaluation_periods  = each.value.periods
  comparison_operator = each.value.operator
  threshold           = each.value.threshold
  dimensions          = each.value.dimensions
  alarm_description   = try(each.value.description, null)
  treat_missing_data  = try(each.value.missing, "notBreaching")
  alarm_actions       = [aws_sns_topic.alerts.arn]
  tags                = { Name = each.key }

  lifecycle {
    ignore_changes = [actions_enabled] # pause.sh and resume.sh switch the actions of one alarm
  }
}

# --- Budget filtered by the Project tag ---

# Account-level setting: it does not affect the other project. Cost Explorer only knows a tag key 24-48 h after the first
# tagged resource bills: before that, this apply fails with "Tag keys not found: Project". Re-run `terraform apply` later;
# the budget depends on it because a tag-filtered budget measures nothing until the tag is active.
resource "aws_ce_cost_allocation_tag" "project" {
  tag_key = "Project"
  status  = "Active"
}

resource "aws_budgets_budget" "monthly" {
  name         = "mangateca-monthly"
  budget_type  = "COST"
  limit_amount = "20"
  limit_unit   = "USD"
  time_unit    = "MONTHLY"
  tags         = { Name = "mangateca-monthly" }

  cost_filter {
    name   = "TagKeyValue"
    values = ["user:Project$mangateca"]
  }

  dynamic "notification" {
    for_each = [
      { type = "ACTUAL", threshold = 50 },
      { type = "ACTUAL", threshold = 80 },
      { type = "ACTUAL", threshold = 100 },
      { type = "FORECASTED", threshold = 100 },
    ]
    content {
      comparison_operator        = "GREATER_THAN"
      threshold                  = notification.value.threshold
      threshold_type             = "PERCENTAGE"
      notification_type          = notification.value.type
      subscriber_email_addresses = [var.alert_email]
      subscriber_sns_topic_arns  = [aws_sns_topic.alerts.arn]
    }
  }

  depends_on = [aws_sns_topic_policy.alerts, aws_ce_cost_allocation_tag.project]
}
