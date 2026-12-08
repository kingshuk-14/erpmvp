# Terraform starting points

`aws/` (VPC, EKS, RDS PostgreSQL 16, S3, IRSA) and `gcp/` (VPC, GKE Autopilot, Cloud SQL PostgreSQL 16 private IP, GCS, Workload Identity).
They are documented examples: not applied, not `terraform validate`d (no Terraform CLI where they were written). Review, pin versions,
add remote state with encryption, and run `terraform plan` with a reviewer before any apply. See docs/DEPLOYMENT.md for how the outputs feed the Helm values.
Pilot target: `aws/` only (A-240). `gcp/` is kept as an unverified starting point and is not a pilot target. Azure is not supported and not provided.
