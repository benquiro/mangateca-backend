# Container only: values are loaded by infra/scripts/load-app-secret.sh so they never enter the Terraform state.
resource "aws_secretsmanager_secret" "app" {
  name                    = "mangateca/app"
  description             = "API, Valkey and admin task secrets"
  recovery_window_in_days = 7
  tags                    = { Name = "mangateca/app" }
}
