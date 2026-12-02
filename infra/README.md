# AWS demo deployment

Terraform and scripts that run the Mangateca API and its frontend on AWS (`us-east-1`). The long planning notes live in the local, not versioned `docs/aws/`; this file is what a maintainer needs to operate the result.

## Architecture

```
Browser --HTTPS--> CloudFront --/*-------> S3 bucket (private, origin access control)   frontend
                       |
                       '--/api/*--> VPC origin --> internal ALB --> ECS Fargate task (ARM64, 0.5 vCPU / 2 GB)
                      (x-viewer-ip written by a CloudFront Function)   |- api    Spring Boot
                                                                       '- valkey sidecar, 128 MB, noeviction
                                                  task --> RDS PostgreSQL 18 (private, encrypted, deletion protection)
```

- One CloudFront domain serves the SPA and the API, so the `SameSite=Strict` refresh cookie works and there is no CORS.
- The ALB is internal: only the managed CloudFront VPC-origin group can reach it. The task group only admits the ALB and the database group only admits the task. There are no CIDR ingress rules.
- The API takes the client IP from `x-viewer-ip`, which the viewer-request function overwrites, so rate limits cannot be dodged by spoofing it.
- The account is shared with another project. Everything here is named `mangateca*` and tagged `Project=mangateca`; never touch anything else.

## Layout

| Path | What it is |
|---|---|
| `terraform/bootstrap` | S3 bucket for remote state (`mangateca-tfstate-<account>`). Applied once, state kept locally. |
| `terraform/stacks/platform` | Network, RDS, ECR, secrets containers, SES identities, ECS cluster and roles, ALB, CloudFront, S3 frontend bucket, GitHub OIDC roles, SNS, alarms, budget, CloudWatch Omni (Domain, Space, log forwarding, Transaction Search). Publishes values to SSM under `/mangateca/...`. |
| `terraform/stacks/app` | Task definition and service of the API. Reads the platform values from SSM. This is the stack CI applies. |
| `scripts/` | `load-app-secret.sh`, `create-smtp-credentials.sh`, `run-db-task.sh`, `pause.sh`, `resume.sh`. |
| `sql/` | `db-bootstrap.sql` (roles and grants) and `db-harden-seed.sql` (new password for the seed administrators). |

State lives in S3 with native locking (`use_lockfile`), keys `platform/terraform.tfstate` and `app/terraform.tfstate`.

## First-time setup

1. `terraform -chdir=terraform/bootstrap apply`.
2. Copy `terraform/stacks/platform/terraform.tfvars.example` to `terraform.tfvars` (not versioned) and set the sender, the test recipients and the alert address. Then `terraform -chdir=terraform/stacks/platform apply`.
3. `scripts/load-app-secret.sh` (generates the `mangateca/app` values, never printed) and `scripts/create-smtp-credentials.sh`.
4. Push the first API image (CI does it), then `scripts/run-db-task.sh mangateca-db-bootstrap` and, after the first API start, `scripts/run-db-task.sh mangateca-db-harden-seed`.
5. Apply `stacks/app` (CI does it).
6. Confirm the SNS subscription email, otherwise alarms and the budget notify nobody.

## Deploying

Both repositories deploy with GitHub Actions and OIDC, no stored credentials.

| Repository | Workflow | Role |
|---|---|---|
| `mangateca-backend` | `.github/workflows/deploy-aws.yml`: builds the arm64 image with the seed, pushes it to ECR tagged with the commit SHA, applies `stacks/app`, smoke test | `mangateca-gha-backend-deploy` |
| `mangateca-frontend` | `.github/workflows/deploy-aws.yml`: builds the SPA, syncs the bucket, invalidates `/index.html`, smoke test | `mangateca-gha-frontend-deploy` |

Run them from `main` with `gh workflow run deploy-aws.yml --ref main`, or push a `v*` tag. Each repository has an `aws-demo` environment that only accepts `main` and `v*` tags and holds the variable `AWS_DEPLOY_ROLE_ARN` (the backend one also holds `ECR_API_REPOSITORY_URL`).

**The roles trust GitHub's immutable subject**, which carries numeric ids: `repo:<owner>@<owner id>/<repo>@<repo id>:environment:aws-demo`. Get the prefix with `gh api repos/<owner>/<repo>/actions/oidc/customization/sub`. A name-based subject is denied with `Not authorized to perform sts:AssumeRoleWithWebIdentity`. The ids are in `terraform/stacks/platform/cicd.tf`.

Planning `stacks/app` by hand needs the image tag in use, because CI sets it to the commit SHA:

```bash
TAG=$(aws ecs describe-task-definition --task-definition mangateca-api \
  --query "taskDefinition.containerDefinitions[?name=='api'].image | [0]" --output text | cut -d: -f2)
terraform -chdir=terraform/stacks/app plan -var "image_tag=$TAG"
```

Every deploy leaves the previous task definition revision as `INACTIVE`. That is normal and free; remove old ones with `aws ecs delete-task-definitions` if you want a tidy list. ECR keeps the 10 newest tagged images and expires untagged ones after a day, except manifests still referenced by an image index.

## Operating

| Task | How |
|---|---|
| Stop paying for compute and database | `scripts/pause.sh` (saves about 1.08 USD/day, the ALB keeps billing) and `scripts/resume.sh` (about 13 minutes, mostly RDS; expect about a minute of `502` until the target is healthy) |
| Run a database admin task | `scripts/run-db-task.sh mangateca-db-bootstrap` or `mangateca-db-harden-seed` |
| Logs | CloudWatch groups `/ecs/mangateca/api`, `/ecs/mangateca/valkey`, `/ecs/mangateca/db-admin` |
| Status at a glance | CloudWatch dashboard `mangateca` (alarms, CloudFront, load balancer, API task, database, mail, recent API errors) |
| Alarms | 10, all notify the SNS topic `mangateca-alerts`: API CPU and memory, 5xx errors, unhealthy and no healthy targets, CloudFront 5xx rate, database CPU and free storage, SES bounce and complaint rate. `pause.sh` switches off the actions of the no-healthy-targets one and `resume.sh` switches them on |
| Application map | CloudWatch console, Application Observability (CloudWatch Omni), Space `mangateca`: resources and who calls whom. See "CloudWatch Omni" below |
| Shell in a container | `aws ecs execute-command --cluster mangateca --task <id> --container valkey --interactive --command "sh"` (needs the Session Manager plugin) |
| Read the seed administrator password | Secrets Manager `mangateca/app`, key `seed_admin_password`. Do not paste it anywhere. |

Rate limits (per client IP unless noted): 10 authentication requests per minute, 5 failed logins per IP and email in 15 minutes, 120 general requests per minute per account or IP, 10 password recovery requests per hour.

## CloudWatch Omni (application map)

Defined in `terraform/stacks/platform/omni.tf`: Domain `mangateca` (IAM sign-in only) and Space `mangateca`, a log forwarding integration, and Transaction Search. Creating the Space gives the identity that applied the stack `SPACE_ADMIN` (a service-managed grant). The resource map is fed by two integrations, created through the CloudFormation stack `mangateca-omni-integrations` because Terraform has no resource for them: `AWS_CONFIG_SLREC` (makes the service-linked AWS Config recorder, internal scope, no AWS Config fee) and `AWS_INTEGRATION` (role `mangateca-omni-aws-integration`, read-only discovery policy).

| Piece | What it does |
|---|---|
| Logs | The dataset integration forwards only `/ecs/mangateca/*` and `aws/spans`. The `textilcircular` log groups are not forwarded. |
| Spans | The API already runs the Spring Boot OpenTelemetry SDK. The `cloudwatch-agent` sidecar in the API task listens on `localhost:4318` and sends the spans to CloudWatch; sampling is 1.0 (`MANGATECA_TRACING_SAMPLING_PROBABILITY`). No Java agent and no change to the application image. The task role gets `xray:PutTraceSegments` and `xray:PutTelemetryRecords` only. |
| Transaction Search | Account and Region wide: spans land in the `aws/spans` log group. Nothing else in the account sent X-Ray traces when it was enabled (checked 2026-12-02). |

Set once through the API, because no Terraform resource fits them (repeat after rebuilding the account):

```bash
aws cloudwatchomni put-intelligence-configuration --intelligence-enabled        # builds the observations and the map
aws cloudwatch start-otel-enrichment --no-enable-tag-enrichment                 # AWS metrics in PromQL, basic level is free (the default level is charged)
aws logs put-retention-policy --log-group-name aws/spans --retention-in-days 7  # X-Ray creates the group with 30 days; names starting with aws/ are reserved
```

Limits to know: a Space reads the whole account and Region, so the map also shows the `textilcircular` resources (read only; nothing of theirs is changed). Omni has no platform fee; logs, spans and OTel metrics are billed per GB ingested and queries beyond 5 times the monthly ingestion per GB scanned. At demo traffic that is cents per month. The AWS Config recorder belongs to the service and is not in Terraform; it exists while the `AWS_CONFIG_SLREC` integration does.

## Verifying a deployment

```bash
BASE=$(aws ssm get-parameter --name /mangateca/edge/public_base_url --query Parameter.Value --output text)
curl -s -o /dev/null -w '%{http_code}\n' "$BASE/api/v1/series"            # 200
curl -s -o /dev/null -w '%{http_code}\n' "$BASE/"                         # 200, the SPA
curl -s -o /dev/null -w '%{http_code}\n' "$BASE/api/v1/series/00000000-0000-0000-0000-000000000000"  # 404 JSON, not index.html
```

The full checklist and the results of the 2026-12-02 run are in `docs/aws/11-verificacion-e2e.md` (local).

## Cost and known limits

- About 1.8 USD/day running. The monthly budget is 20 USD, filtered by the `Project` cost allocation tag, with notices at 50, 80 and 100 percent and a forecast at 100.
- SES is in the sandbox and sends from an address-verified identity without DKIM for its domain, so mailbox providers may drop or spam the messages. A proper fix needs an own domain with DKIM.
- The SNS topic is not encrypted on purpose: CloudWatch and Budgets cannot publish to a topic encrypted with the AWS managed key.
- Each CI deploy replaces the single task (rolling, minimum healthy 100 percent). A revision that cannot start is rolled back by the circuit breaker; a missing image tag takes about 13 minutes to give up.
- The `Project` tag key is used only by this project; activating it as a cost allocation tag is an account-level setting.
