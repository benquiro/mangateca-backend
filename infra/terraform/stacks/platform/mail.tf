# SES sandbox: sending is only possible from and to verified identities. AWS emails a confirmation link to each one.
resource "aws_sesv2_email_identity" "this" {
  for_each       = toset(concat([var.sender_email], var.test_recipients))
  email_identity = each.value
}

# Technical user for the SMTP interface. Its access key is created by infra/scripts/create-smtp-credentials.sh
# so the secret never enters the Terraform state.
resource "aws_iam_user" "ses_smtp" {
  name = "mangateca-ses-smtp"
  tags = { Name = "mangateca-ses-smtp" }
}

resource "aws_iam_user_policy" "ses_smtp" {
  name = "mangateca-ses-smtp-send"
  user = aws_iam_user.ses_smtp.name
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "ses:SendRawEmail"
      Resource  = "*"
      Condition = { StringEquals = { "ses:FromAddress" = var.sender_email } }
    }]
  })
}

# Container only: the script loads {"username","password"}.
resource "aws_secretsmanager_secret" "smtp" {
  name                    = "mangateca/smtp"
  description             = "SES SMTP credentials for the API"
  recovery_window_in_days = 7
  tags                    = { Name = "mangateca/smtp" }
}
