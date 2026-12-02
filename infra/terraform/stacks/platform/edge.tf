# Phase 07: CloudFront -> VPC origin -> internal ALB, and the private S3 bucket for the frontend.

locals {
  frontend_bucket = "mangateca-frontend-${local.account_id}"
}

# --- Internal ALB ---

resource "aws_lb" "api" {
  name                       = "mangateca-api"
  load_balancer_type         = "application"
  internal                   = true
  subnets                    = [aws_subnet.this["lb-a"].id, aws_subnet.this["lb-b"].id]
  security_groups            = [aws_security_group.alb.id]
  drop_invalid_header_fields = true
  idle_timeout               = 60
  tags                       = { Name = "mangateca-api" }
}

resource "aws_lb_target_group" "api" {
  name                 = "mangateca-api"
  vpc_id               = aws_vpc.main.id
  target_type          = "ip" # Fargate
  protocol             = "HTTP"
  port                 = 8080
  deregistration_delay = 30 # MANGATECA_SHUTDOWN_TIMEOUT
  tags                 = { Name = "mangateca-api" }

  health_check {
    path                = "/actuator/health/readiness" # excludes Redis: losing Valkey does not drain the task
    matcher             = "200"
    interval            = 15
    timeout             = 5
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }
}

# Plain HTTP: without a domain there is no ACM certificate. The hop runs over the VPC origin, inside AWS.
resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.api.arn
  protocol          = "HTTP"
  port              = 80
  tags              = { Name = "mangateca-api-http" }

  default_action {
    type = "fixed-response"
    fixed_response {
      content_type = "text/plain"
      message_body = "Not found"
      status_code  = "404"
    }
  }
}

resource "aws_lb_listener_rule" "api" {
  listener_arn = aws_lb_listener.http.arn
  priority     = 10
  tags         = { Name = "mangateca-api-path" }

  condition {
    path_pattern { values = ["/api/*"] }
  }
  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.api.arn
  }
}

# --- VPC origin and ALB ingress ---

resource "aws_cloudfront_vpc_origin" "api" {
  tags = { Name = "mangateca-api" }

  vpc_origin_endpoint_config {
    name                   = "mangateca-api"
    arn                    = aws_lb.api.arn
    http_port              = 80
    https_port             = 443
    origin_protocol_policy = "http-only"
    origin_ssl_protocols {
      quantity = 1
      items    = ["TLSv1.2"]
    }
  }
}

# CloudFront creates this group in the VPC when the VPC origin exists.
data "aws_security_group" "vpc_origin" {
  name       = "CloudFront-VPCOrigins-Service-SG"
  vpc_id     = aws_vpc.main.id
  depends_on = [aws_cloudfront_vpc_origin.api]
}

# The group is service-managed (CloudFront owns its name and rules), so it is only tagged to be recognizable in the console.
resource "aws_ec2_tag" "vpc_origin_group" {
  for_each    = merge(data.aws_default_tags.this.tags, { Name = "mangateca-cloudfront-vpc-origin" })
  resource_id = data.aws_security_group.vpc_origin.id
  key         = each.key
  value       = each.value
}

resource "aws_vpc_security_group_ingress_rule" "alb_from_cloudfront" {
  security_group_id            = aws_security_group.alb.id
  referenced_security_group_id = data.aws_security_group.vpc_origin.id
  ip_protocol                  = "tcp"
  from_port                    = 80
  to_port                      = 80
  tags                         = { Name = "mangateca-alb-from-cloudfront" }
}

# --- Frontend bucket (private, served only through CloudFront) ---

resource "aws_s3_bucket" "frontend" {
  bucket = local.frontend_bucket
  tags   = { Name = local.frontend_bucket }
}

resource "aws_s3_bucket_public_access_block" "frontend" {
  bucket                  = aws_s3_bucket.frontend.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_ownership_controls" "frontend" {
  bucket = aws_s3_bucket.frontend.id
  rule { object_ownership = "BucketOwnerEnforced" }
}

resource "aws_s3_bucket_server_side_encryption_configuration" "frontend" {
  bucket = aws_s3_bucket.frontend.id
  rule {
    apply_server_side_encryption_by_default { sse_algorithm = "AES256" }
  }
}

resource "aws_cloudfront_origin_access_control" "frontend" {
  name                              = "mangateca-frontend"
  description                       = "Frontend bucket"
  origin_access_control_origin_type = "s3"
  signing_behavior                  = "always"
  signing_protocol                  = "sigv4"
}

data "aws_iam_policy_document" "frontend_bucket" {
  statement {
    actions   = ["s3:GetObject"]
    resources = ["${aws_s3_bucket.frontend.arn}/*"]
    principals {
      type        = "Service"
      identifiers = ["cloudfront.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "AWS:SourceArn"
      values   = [aws_cloudfront_distribution.main.arn]
    }
  }
}

resource "aws_s3_bucket_policy" "frontend" {
  bucket     = aws_s3_bucket.frontend.id
  policy     = data.aws_iam_policy_document.frontend_bucket.json
  depends_on = [aws_s3_bucket_public_access_block.frontend]
}

# --- CloudFront ---

resource "aws_cloudfront_function" "viewer_ip" {
  name    = "mangateca-viewer-ip"
  comment = "Writes the visitor IP in x-viewer-ip, overwriting any client value"
  runtime = "cloudfront-js-2.0"
  publish = true
  code    = <<-JS
    function handler(event) {
      var request = event.request;
      request.headers['x-viewer-ip'] = { value: event.viewer.ip };
      return request;
    }
  JS
}

resource "aws_cloudfront_function" "spa_rewrite" {
  name    = "mangateca-spa-rewrite"
  comment = "Serves index.html for every route that is not a static file"
  runtime = "cloudfront-js-2.0"
  publish = true
  code    = <<-JS
    var STATIC = /\.(js|mjs|css|map|html|json|txt|xml|svg|png|jpe?g|gif|webp|avif|ico|woff2?|ttf|webmanifest)$/i;

    function handler(event) {
      var request = event.request;
      if (!request.uri.startsWith('/assets/') && !STATIC.test(request.uri)) {
        request.uri = '/index.html';
      }
      return request;
    }
  JS
}

data "aws_cloudfront_cache_policy" "optimized" {
  name = "Managed-CachingOptimized"
}

data "aws_cloudfront_cache_policy" "disabled" {
  name = "Managed-CachingDisabled"
}

data "aws_cloudfront_origin_request_policy" "all_viewer_except_host" {
  name = "Managed-AllViewerExceptHostHeader"
}

data "aws_cloudfront_response_headers_policy" "security" {
  name = "Managed-SecurityHeadersPolicy"
}

# One distribution for frontend (/*) and API (/api/*): same origin, so the SameSite=Strict refresh cookie works.
# No custom error responses: they apply to the whole distribution and would turn API 403/404 into index.html.
resource "aws_cloudfront_distribution" "main" {
  enabled             = true
  is_ipv6_enabled     = true
  comment             = "mangateca-frontend-api"
  default_root_object = "index.html"
  price_class         = "PriceClass_All"
  http_version        = "http2and3"
  tags                = { Name = "mangateca" }

  origin {
    origin_id                = "frontend"
    domain_name              = aws_s3_bucket.frontend.bucket_regional_domain_name
    origin_access_control_id = aws_cloudfront_origin_access_control.frontend.id
  }

  origin {
    origin_id   = "api"
    domain_name = aws_lb.api.dns_name
    vpc_origin_config {
      vpc_origin_id            = aws_cloudfront_vpc_origin.api.id
      origin_read_timeout      = 30
      origin_keepalive_timeout = 5
    }
  }

  default_cache_behavior {
    target_origin_id           = "frontend"
    viewer_protocol_policy     = "redirect-to-https"
    allowed_methods            = ["GET", "HEAD", "OPTIONS"]
    cached_methods             = ["GET", "HEAD"]
    compress                   = true
    cache_policy_id            = data.aws_cloudfront_cache_policy.optimized.id
    response_headers_policy_id = data.aws_cloudfront_response_headers_policy.security.id

    function_association {
      event_type   = "viewer-request"
      function_arn = aws_cloudfront_function.spa_rewrite.arn
    }
  }

  ordered_cache_behavior {
    path_pattern             = "/api/*"
    target_origin_id         = "api"
    viewer_protocol_policy   = "https-only" # a redirect would break POST
    allowed_methods          = ["GET", "HEAD", "OPTIONS", "PUT", "POST", "PATCH", "DELETE"]
    cached_methods           = ["GET", "HEAD"]
    cache_policy_id          = data.aws_cloudfront_cache_policy.disabled.id
    origin_request_policy_id = data.aws_cloudfront_origin_request_policy.all_viewer_except_host.id

    function_association {
      event_type   = "viewer-request"
      function_arn = aws_cloudfront_function.viewer_ip.arn
    }
  }

  restrictions {
    geo_restriction { restriction_type = "none" }
  }

  viewer_certificate {
    cloudfront_default_certificate = true
  }
}

# --- Values read outside this stack ---

resource "aws_ssm_parameter" "public_base_url" {
  name  = "/mangateca/edge/public_base_url"
  type  = "String"
  value = "https://${aws_cloudfront_distribution.main.domain_name}"
}

resource "aws_ssm_parameter" "target_group_arn" {
  name  = "/mangateca/edge/target_group_arn"
  type  = "String"
  value = aws_lb_target_group.api.arn
}

resource "aws_ssm_parameter" "distribution_id" {
  name  = "/mangateca/edge/distribution_id"
  type  = "String"
  value = aws_cloudfront_distribution.main.id
}

resource "aws_ssm_parameter" "frontend_bucket" {
  name  = "/mangateca/edge/frontend_bucket"
  type  = "String"
  value = aws_s3_bucket.frontend.bucket
}
