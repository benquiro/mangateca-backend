variable "vpc_cidr" {
  description = "VPC CIDR. Must not overlap the other project's 10.0.0.0/16 in this account."
  type        = string
  default     = "10.20.0.0/16"
}

variable "sender_email" {
  description = "Verified SES sender (From address) used by the API."
  type        = string
}

variable "test_recipients" {
  description = "Extra addresses verified in SES so the sandbox can deliver to them."
  type        = list(string)
  default     = []
}

variable "alert_email" {
  description = "Address that receives the CloudWatch alarms and the budget notices (confirm the SNS subscription link)."
  type        = string
}
