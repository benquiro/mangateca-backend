data "aws_caller_identity" "current" {}

resource "aws_ecr_repository" "api" {
  name                 = "mangateca/api"
  image_tag_mutability = "IMMUTABLE" # one tag = one commit
  force_delete         = false
  tags                 = { Name = "mangateca/api" }

  image_scanning_configuration {
    scan_on_push = true
  }
  encryption_configuration {
    encryption_type = "AES256"
  }
}

resource "aws_ecr_lifecycle_policy" "api" {
  repository = aws_ecr_repository.api.name
  policy = jsonencode({
    rules = [
      {
        rulePriority = 1
        description  = "Expire untagged images after 1 day"
        selection    = { tagStatus = "untagged", countType = "sinceImagePushed", countUnit = "days", countNumber = 1 }
        action       = { type = "expire" }
      },
      {
        rulePriority = 2
        description  = "Keep the last 10 tagged images"
        selection    = { tagStatus = "tagged", tagPatternList = ["*"], countType = "imageCountMoreThan", countNumber = 10 }
        action       = { type = "expire" }
      },
    ]
  })
}

# Third-party images (Valkey, psql) come through ECR instead of Docker Hub (anonymous pull limits per IP).
resource "aws_ecr_pull_through_cache_rule" "ecr_public" {
  ecr_repository_prefix = "ecr-public"
  upstream_registry_url = "public.ecr.aws"
}

# Settings for the repositories the cache creates on first pull. The ECS execution role needs
# ecr:CreateRepository and ecr:BatchImportUpstreamImage on ecr-public/* (phase 06).
resource "aws_ecr_repository_creation_template" "ecr_public" {
  prefix               = "ecr-public"
  applied_for          = ["PULL_THROUGH_CACHE"]
  description          = "Repositories created by the ecr-public pull-through cache"
  image_tag_mutability = "MUTABLE" # upstream tags move

  encryption_configuration {
    encryption_type = "AES256"
  }
  lifecycle_policy = jsonencode({
    rules = [{
      rulePriority = 1
      description  = "Keep the last 5 images"
      selection    = { tagStatus = "any", countType = "imageCountMoreThan", countNumber = 5 }
      action       = { type = "expire" }
    }]
  })
  # No resource_tags: the ECR template service-linked role lacks ecr:TagResource, so tagging makes every import fail.
}
