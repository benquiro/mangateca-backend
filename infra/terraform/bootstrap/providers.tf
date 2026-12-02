provider "aws" {
  region = "us-east-1"
  default_tags {
    tags = {
      Project     = "mangateca"
      Environment = "demo"
      ManagedBy   = "terraform"
      Stack       = "bootstrap"
    }
  }
}
