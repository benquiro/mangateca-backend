# Only values read outside this stack (app stack, scripts, CI). Never secrets.
resource "aws_ssm_parameter" "task_subnet_id" {
  name  = "/mangateca/network/task_subnet_id"
  type  = "String"
  value = aws_subnet.this["public-a"].id
}

resource "aws_ssm_parameter" "sg_app_id" {
  name  = "/mangateca/network/sg_app_id"
  type  = "String"
  value = aws_security_group.app.id
}

resource "aws_ssm_parameter" "db_endpoint" {
  name  = "/mangateca/data/endpoint"
  type  = "String"
  value = aws_db_instance.db.address
}

resource "aws_ssm_parameter" "db_instance_id" {
  name  = "/mangateca/data/instance_id"
  type  = "String"
  value = aws_db_instance.db.identifier
}
