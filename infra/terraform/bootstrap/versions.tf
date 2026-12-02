terraform {
  required_version = ">= 1.11"
  required_providers {
    aws = { source = "hashicorp/aws", version = "~> 6.0" }
  }
  # This stack created the bucket with local state first, then migrated here (phase 00, step 2).
  backend "s3" {
    bucket       = "mangateca-tfstate-915532662928"
    key          = "bootstrap/terraform.tfstate"
    region       = "us-east-1"
    use_lockfile = true
    encrypt      = true
  }
}
