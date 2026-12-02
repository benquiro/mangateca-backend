locals {
  az_a = "us-east-1a"
  az_b = "us-east-1b"

  # name => [zone, cidr, uses the public route table]
  subnets = {
    public-a = { az = local.az_a, cidr = "10.20.0.0/24", public = true }
    lb-a     = { az = local.az_a, cidr = "10.20.10.0/24", public = false }
    lb-b     = { az = local.az_b, cidr = "10.20.11.0/24", public = false }
    data-a   = { az = local.az_a, cidr = "10.20.20.0/24", public = false }
    data-b   = { az = local.az_b, cidr = "10.20.21.0/24", public = false }
  }
}

resource "aws_vpc" "main" {
  cidr_block           = var.vpc_cidr
  enable_dns_support   = true
  enable_dns_hostnames = true
  tags                 = { Name = "mangateca" }
}

resource "aws_internet_gateway" "main" {
  vpc_id = aws_vpc.main.id
  tags   = { Name = "mangateca" }
}

resource "aws_subnet" "this" {
  for_each = local.subnets

  vpc_id                  = aws_vpc.main.id
  availability_zone       = each.value.az
  cidr_block              = each.value.cidr
  map_public_ip_on_launch = false # ECS requests the public IP (assign_public_ip, phase 08)
  tags                    = { Name = "mangateca-${each.key}" }
}

resource "aws_route_table" "public" {
  vpc_id = aws_vpc.main.id
  tags   = { Name = "mangateca-public" }

  route {
    cidr_block = "0.0.0.0/0"
    gateway_id = aws_internet_gateway.main.id
  }
}

resource "aws_route_table" "private" {
  vpc_id = aws_vpc.main.id
  tags   = { Name = "mangateca-private" }
}

resource "aws_route_table_association" "this" {
  for_each = local.subnets

  subnet_id      = aws_subnet.this[each.key].id
  route_table_id = each.value.public ? aws_route_table.public.id : aws_route_table.private.id
}

# The VPC's main route table: unused (every subnet has an explicit association), named so it is not anonymous.
resource "aws_default_route_table" "main" {
  default_route_table_id = aws_vpc.main.default_route_table_id
  tags                   = { Name = "mangateca-main-unused" }
}

# CIS: leave the default group unusable.
resource "aws_default_security_group" "default" {
  vpc_id = aws_vpc.main.id
  tags   = { Name = "mangateca-default-unused" }
}

# The five subnets keep the VPC default network ACL (allow all; the security groups do the filtering).
# It is only tagged, never adopted: adopting would revoke and re-create its rules, cutting traffic for a moment.
data "aws_default_tags" "this" {}

resource "aws_ec2_tag" "default_network_acl" {
  for_each    = merge(data.aws_default_tags.this.tags, { Name = "mangateca-default-nacl" })
  resource_id = aws_vpc.main.default_network_acl_id
  key         = each.key
  value       = each.value
}

# --- Security groups (rules as standalone resources; no default allow-all egress) ---

resource "aws_security_group" "alb" {
  name        = "mangateca-alb"
  description = "Internal ALB"
  vpc_id      = aws_vpc.main.id
  tags        = { Name = "mangateca-alb" }
}

resource "aws_security_group" "app" {
  name        = "mangateca-app"
  description = "API task"
  vpc_id      = aws_vpc.main.id
  tags        = { Name = "mangateca-app" }
}

resource "aws_security_group" "db" {
  name        = "mangateca-db"
  description = "RDS PostgreSQL"
  vpc_id      = aws_vpc.main.id
  tags        = { Name = "mangateca-db" }
}

# ALB ingress 80 from CloudFront-VPCOrigins-Service-SG is created in phase 07.
resource "aws_vpc_security_group_egress_rule" "alb_to_app" {
  security_group_id            = aws_security_group.alb.id
  referenced_security_group_id = aws_security_group.app.id
  ip_protocol                  = "tcp"
  from_port                    = 8080
  to_port                      = 8080
}

resource "aws_vpc_security_group_ingress_rule" "app_from_alb" {
  security_group_id            = aws_security_group.app.id
  referenced_security_group_id = aws_security_group.alb.id
  ip_protocol                  = "tcp"
  from_port                    = 8080
  to_port                      = 8080
}

resource "aws_vpc_security_group_egress_rule" "app_to_db" {
  security_group_id            = aws_security_group.app.id
  referenced_security_group_id = aws_security_group.db.id
  ip_protocol                  = "tcp"
  from_port                    = 5432
  to_port                      = 5432
}

# ECR, S3 layers, Secrets Manager, CloudWatch Logs, SSM (ECS Exec)
resource "aws_vpc_security_group_egress_rule" "app_https" {
  security_group_id = aws_security_group.app.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
}

# SES SMTP
resource "aws_vpc_security_group_egress_rule" "app_smtp" {
  security_group_id = aws_security_group.app.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = 587
  to_port           = 587
}

resource "aws_vpc_security_group_ingress_rule" "db_from_app" {
  security_group_id            = aws_security_group.db.id
  referenced_security_group_id = aws_security_group.app.id
  ip_protocol                  = "tcp"
  from_port                    = 5432
  to_port                      = 5432
}
