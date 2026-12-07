# Terraform starting points

`aws/` (VPC, EKS, RDS PostgreSQL 16, S3, IRSA) and `gcp/` (VPC, GKE Autopilot, Cloud SQL PostgreSQL 16 private IP, GCS, Workload Identity).
They are documented examples: not applied, not `terraform validate`d (no Terraform CLI where they were written). Review, pin versions,
add remote state with encryption, and run `terraform plan` with a reviewer before any apply. See docs/DEPLOYMENT.md for how the outputs feed the Helm values.
Azure (AKS + Azure Database for PostgreSQL + Blob) is not provided: the application has no Azure Blob backend yet (use the S3 API through MinIO or a gateway), see approval A-240.
