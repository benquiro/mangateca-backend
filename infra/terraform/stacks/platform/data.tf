resource "aws_db_subnet_group" "db" {
  name        = "mangateca-db"
  description = "Data subnets (RDS requires two zones even when Single-AZ)"
  subnet_ids  = [aws_subnet.this["data-a"].id, aws_subnet.this["data-b"].id]
  tags        = { Name = "mangateca-db" }
}

resource "aws_db_parameter_group" "db" {
  name        = "mangateca-db-pg18"
  description = "PostgreSQL 18: force TLS, log slow queries, UTC"
  family      = "postgres18"
  tags        = { Name = "mangateca-db-pg18" }

  parameter {
    name         = "rds.force_ssl"
    value        = "1"
    apply_method = "pending-reboot" # what RDS reports for this group; avoids a perpetual in-place diff
  }
  parameter {
    name  = "log_min_duration_statement"
    value = "1000"
  }
  parameter {
    name         = "timezone"
    value        = "UTC"
    apply_method = "pending-reboot"
  }
}

# The app user and the "mangateca" database are created in phase 06 (RDS is not reachable from outside the VPC).
resource "aws_db_instance" "db" {
  identifier = "mangateca-db"

  engine         = "postgres"
  engine_version = "18.7"
  instance_class = "db.t4g.micro"

  allocated_storage = 20 # no max_allocated_storage: fixed cost, no autoscaling
  storage_type      = "gp3"
  storage_encrypted = true # aws/rds managed key

  multi_az            = false
  availability_zone   = local.az_a
  publicly_accessible = false

  db_subnet_group_name   = aws_db_subnet_group.db.name
  parameter_group_name   = aws_db_parameter_group.db.name
  vpc_security_group_ids = [aws_security_group.db.id]

  username                    = "mangateca_admin"
  manage_master_user_password = true # RDS stores and rotates it; the API never uses it

  backup_retention_period    = 7
  backup_window              = "07:00-08:00"
  maintenance_window         = "sun:08:30-sun:09:30"
  auto_minor_version_upgrade = false
  copy_tags_to_snapshot      = true

  deletion_protection       = true
  skip_final_snapshot       = false
  final_snapshot_identifier = "mangateca-final"

  performance_insights_enabled = false
  monitoring_interval          = 0

  tags = { Name = "mangateca-db" }
}
