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
