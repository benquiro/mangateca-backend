output "state_bucket" {
  description = "S3 bucket that stores the state of every stack."
  value       = aws_s3_bucket.tfstate.bucket
}
