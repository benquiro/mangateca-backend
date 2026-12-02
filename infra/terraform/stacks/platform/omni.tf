# CloudWatch Omni: the application map (context graph) and the place to query every log, span and metric of the demo.
# A Space reads the whole account and Region, so the map also lists the textilcircular resources that share this account (read only).
# Two switches have no Terraform resource that fits and are set once through the API (see infra/README.md):
# Intelligence (put-intelligence-configuration) and basic OTel enrichment of AWS metrics (start-otel-enrichment, level basic = free).

locals {
  omni_region = "us-east-1"
}

# --- Domain and Space. Creating the Space already grants SPACE_ADMIN to the identity that applies this stack (a service-managed grant), so there is no grant resource here ---

data "aws_iam_policy_document" "omni_space_trust" {
  statement {
    actions = ["sts:AssumeRole", "sts:TagSession", "sts:SetSourceIdentity", "sts:SetContext"] # all four, as in the Omni documentation: assume-role alone is accepted at create time and fails when the Space is used
    principals {
      type        = "Service"
      identifiers = ["cloudwatch.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [local.account_id]
    }
    condition { # the Space id does not exist yet when the role is created, so Region and id stay wildcarded
      test     = "ArnLike"
      variable = "aws:SourceArn"
      values   = ["arn:aws:cloudwatch:*:${local.account_id}:space/*"]
    }
  }
}

resource "aws_iam_role" "omni_space_access" {
  name               = "mangateca-omni-space-access"
  assume_role_policy = data.aws_iam_policy_document.omni_space_trust.json
  tags               = { Name = "mangateca-omni-space-access" }
}

resource "aws_iam_role_policy_attachment" "omni_space_access" {
  role       = aws_iam_role.omni_space_access.name
  policy_arn = "arn:aws:iam::aws:policy/CloudWatchOmniSpaceAccessPolicy"
}

resource "aws_cloudwatchomni_domain" "main" {
  name               = "mangateca" # becomes part of the endpoint URL
  identity_providers = ["IAM"]     # people reach it through the console with their AWS role, no Identity Center sign-in
}

resource "aws_cloudwatchomni_space" "main" {
  name                 = "mangateca"
  domain_id            = aws_cloudwatchomni_domain.main.domain_id
  data_access_role_arn = aws_iam_role.omni_space_access.arn
  depends_on           = [aws_iam_role_policy_attachment.omni_space_access]
}

# --- Resource discovery: the integrations that fill the map with the account's resources ---
# AWS_CONFIG_SLREC creates the service-linked AWS Config recorder (internal scope: no AWS Config fee). AWS_INTEGRATION lets Omni read resource metadata
# and the telemetry already in the Dataset (which only holds the mangateca log groups, see below). Terraform has no resource for integrations, CloudFormation does.

data "aws_iam_policy_document" "omni_integration_trust" {
  statement {
    actions = ["sts:AssumeRole", "sts:TagSession", "sts:SetSourceIdentity", "sts:SetContext"]
    principals {
      type        = "Service"
      identifiers = ["cloudwatch.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [local.account_id]
    }
  }
}

resource "aws_iam_role" "omni_aws_integration" {
  name               = "mangateca-omni-aws-integration"
  assume_role_policy = data.aws_iam_policy_document.omni_integration_trust.json
  tags               = { Name = "mangateca-omni-aws-integration" }
}

resource "aws_iam_role_policy_attachment" "omni_aws_integration" {
  role       = aws_iam_role.omni_aws_integration.name
  policy_arn = "arn:aws:iam::aws:policy/CloudWatchOmniAWSIntegrationPolicyV2" # read-only discovery of resource metadata
}

resource "aws_cloudformation_stack" "omni_integrations" {
  name = "mangateca-omni-integrations"
  template_body = jsonencode({
    AWSTemplateFormatVersion = "2010-09-09"
    Description              = "CloudWatch Omni resource discovery for the mangateca Space"
    Resources = {
      AwsConfig = {
        Type       = "AWS::CloudWatch::Integration"
        Properties = { Name = "mangateca-aws-config", IntegrationType = "AWS_CONFIG_SLREC" }
      }
      AwsIntegration = {
        Type       = "AWS::CloudWatch::Integration"
        Properties = { Name = "mangateca-aws-integration", IntegrationType = "AWS_INTEGRATION", RoleArn = aws_iam_role.omni_aws_integration.arn }
      }
    }
  })
  depends_on = [aws_cloudwatchomni_space.main, aws_iam_role_policy_attachment.omni_aws_integration]
}

# --- Logs into the Space: only the mangateca log groups and the spans, never the textilcircular ones ---

data "aws_iam_policy_document" "omni_dataset_trust" {
  statement {
    actions = ["sts:AssumeRole"]
    principals {
      type        = "Service"
      identifiers = ["logs.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [local.account_id]
    }
    condition {
      test     = "ArnLike"
      variable = "aws:SourceArn"
      values   = ["arn:aws:observabilityadmin:${local.omni_region}:${local.account_id}:dataset-integration/default"]
    }
  }
}

resource "aws_iam_role" "omni_dataset" {
  name               = "mangateca-omni-dataset-integration"
  assume_role_policy = data.aws_iam_policy_document.omni_dataset_trust.json
  tags               = { Name = "mangateca-omni-dataset-integration" }
}

resource "aws_iam_role_policy" "omni_dataset" {
  name = "mangateca-omni-dataset-integration"
  role = aws_iam_role.omni_dataset.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect = "Allow"
        Action = "logs:IntegrateWithDataset"
        Resource = [
          "arn:aws:logs:${local.omni_region}:${local.account_id}:log-group:/ecs/mangateca/*",
          "arn:aws:logs:${local.omni_region}:${local.account_id}:log-group:aws/spans",
        ]
      },
      {
        Effect   = "Allow"
        Action   = "cloudwatch:PutRecords"
        Resource = "*" # this action admits no resource-level scoping
      },
    ]
  })
}

# One per account and Region. The first one copies the previous week of the allowed log groups, once.
resource "aws_observabilityadmin_dataset_integration" "main" {
  role_arn   = aws_iam_role.omni_dataset.arn
  depends_on = [aws_iam_role_policy.omni_dataset, aws_cloudwatchomni_space.main]
}

# --- Transaction Search: spans land in the aws/spans log group, which is what Omni reads ---
# X-Ray creates that group itself (names starting with aws/ are reserved), so its 7-day retention is set once through the API (infra/README.md).

resource "aws_cloudwatch_log_resource_policy" "xray_spans" {
  policy_name = "mangateca-xray-transaction-search"
  policy_document = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Sid       = "TransactionSearchXRayAccess"
      Effect    = "Allow"
      Principal = { Service = "xray.amazonaws.com" }
      Action    = "logs:PutLogEvents"
      Resource = [ # the X-Ray check of the destination change asks for both groups, as in the Transaction Search documentation
        "arn:aws:logs:${local.omni_region}:${local.account_id}:log-group:aws/spans:*",
        "arn:aws:logs:${local.omni_region}:${local.account_id}:log-group:/aws/application-signals/data:*",
      ]
      Condition = {
        StringEquals = { "aws:SourceAccount" = local.account_id }
        ArnLike      = { "aws:SourceArn" = "arn:aws:xray:${local.omni_region}:${local.account_id}:*" }
      }
    }]
  })
}

# Account-wide and per Region. Checked before enabling: nothing else in the account sends X-Ray traces (0 in the last 23 hours).
resource "aws_xray_trace_segment_destination" "main" {
  destination = "CloudWatchLogs"
  depends_on  = [aws_cloudwatch_log_resource_policy.xray_spans]
}

output "omni_domain_endpoint_url" {
  value = aws_cloudwatchomni_domain.main.domain_endpoint_url
}

output "omni_space_id" {
  value = aws_cloudwatchomni_space.main.space_id
}
