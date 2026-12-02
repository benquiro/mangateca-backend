# Phase 09: GitHub Actions deploys the API without stored credentials (OIDC). The role can only publish the image and apply the app stack.

locals {
  state_bucket = "mangateca-tfstate-${local.account_id}"
  github_repo  = "benquiro/mangateca-backend"
  ecs_arn      = "arn:aws:ecs:us-east-1:${local.account_id}"
}

resource "aws_iam_openid_connect_provider" "github" {
  url            = "https://token.actions.githubusercontent.com"
  client_id_list = ["sts.amazonaws.com"]
  tags           = { Name = "mangateca-github-actions" }
}

data "aws_iam_policy_document" "gha_backend_trust" {
  statement {
    actions = ["sts:AssumeRoleWithWebIdentity"]
    principals {
      type        = "Federated"
      identifiers = [aws_iam_openid_connect_provider.github.arn]
    }
    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:aud"
      values   = ["sts.amazonaws.com"]
    }
    condition { # only jobs of the aws-demo environment of this repository, no wildcards
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:sub"
      values   = ["repo:${local.github_repo}:environment:aws-demo"]
    }
  }
}

resource "aws_iam_role" "gha_backend_deploy" {
  name                 = "mangateca-gha-backend-deploy"
  assume_role_policy   = data.aws_iam_policy_document.gha_backend_trust.json
  max_session_duration = 3600
  tags                 = { Name = "mangateca-gha-backend-deploy" }
}

resource "aws_iam_role_policy" "gha_backend_deploy" {
  name = "mangateca-gha-backend-deploy"
  role = aws_iam_role.gha_backend_deploy.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid      = "EcrLogin"
        Effect   = "Allow"
        Action   = "ecr:GetAuthorizationToken"
        Resource = "*" # the API admits no other resource
      },
      {
        Sid    = "EcrPush"
        Effect = "Allow"
        Action = [
          "ecr:BatchCheckLayerAvailability", "ecr:InitiateLayerUpload", "ecr:UploadLayerPart",
          "ecr:CompleteLayerUpload", "ecr:PutImage", "ecr:BatchGetImage", "ecr:DescribeImages",
        ]
        Resource = aws_ecr_repository.api.arn
      },
      {
        Sid      = "StateList"
        Effect   = "Allow"
        Action   = "s3:ListBucket"
        Resource = "arn:aws:s3:::${local.state_bucket}"
        Condition = {
          StringLike = { "s3:prefix" = ["app/*"] }
        }
      },
      {
        Sid      = "StateRead"
        Effect   = "Allow"
        Action   = ["s3:GetObject", "s3:PutObject"]
        Resource = "arn:aws:s3:::${local.state_bucket}/app/terraform.tfstate"
      },
      {
        Sid      = "StateLock"
        Effect   = "Allow"
        Action   = ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"]
        Resource = "arn:aws:s3:::${local.state_bucket}/app/terraform.tfstate.tflock"
      },
      {
        Sid      = "ReadPlatformValues"
        Effect   = "Allow"
        Action   = ["ssm:GetParameter", "ssm:GetParameters"]
        Resource = "arn:aws:ssm:us-east-1:${local.account_id}:parameter/mangateca/*"
      },
      {
        Sid      = "TaskDefinitionAnyResource"
        Effect   = "Allow"
        Action   = ["ecs:RegisterTaskDefinition", "ecs:DescribeTaskDefinition"]
        Resource = "*" # these two actions admit no resource-level scoping
      },
      {
        Sid      = "TaskDefinitionFamily"
        Effect   = "Allow"
        Action   = ["ecs:DeregisterTaskDefinition", "ecs:TagResource", "ecs:ListTagsForResource"]
        Resource = "${local.ecs_arn}:task-definition/mangateca-api:*"
      },
      {
        Sid    = "Service"
        Effect = "Allow"
        Action = ["ecs:DescribeServices", "ecs:UpdateService", "ecs:TagResource", "ecs:ListTagsForResource"]
        Resource = [
          "${local.ecs_arn}:service/${aws_ecs_cluster.main.name}/mangateca-api",
        ]
      },
      {
        Sid      = "WaitForTasks"
        Effect   = "Allow"
        Action   = ["ecs:ListTasks", "ecs:DescribeTasks"]
        Resource = "*"
        Condition = {
          ArnEquals = { "ecs:cluster" = aws_ecs_cluster.main.arn }
        }
      },
      {
        Sid    = "PassTaskRoles"
        Effect = "Allow"
        Action = "iam:PassRole"
        Resource = [
          aws_iam_role.ecs_execution.arn,
          aws_iam_role.api_task.arn,
        ]
        Condition = {
          StringEquals = { "iam:PassedToService" = "ecs-tasks.amazonaws.com" }
        }
      },
    ]
  })
}

# Values the workflow needs as GitHub environment variables (aws-demo).
output "gha_backend_deploy_role_arn" {
  value = aws_iam_role.gha_backend_deploy.arn
}
