variable "vpc_cidr" {
  description = "VPC CIDR. Must not overlap the other project's 10.0.0.0/16 in this account."
  type        = string
  default     = "10.20.0.0/16"
}
