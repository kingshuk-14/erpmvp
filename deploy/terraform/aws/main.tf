# AlphaVyne on AWS: VPC + EKS + RDS PostgreSQL 16 + S3, with IRSA for the back end (no static keys).
# STARTING POINT, NOT APPLIED and NOT `terraform validate`d (the CLI was unavailable where this was written). Review sizing, CIDRs, backup,
# deletion protection and cost before use. Module versions are pinned to ranges that existed when written; re-check them.
terraform {
  required_version = ">= 1.6"
  required_providers { aws = { source = "hashicorp/aws", version = "~> 5.60" } }
}

provider "aws" { region = var.region }

data "aws_availability_zones" "available" { state = "available" }
locals {
  azs  = slice(data.aws_availability_zones.available.names, 0, 3)
  tags = { Project = "alphavyne", Environment = var.environment }
}

module "vpc" {
  source  = "terraform-aws-modules/vpc/aws"
  version = "~> 5.13"
  name    = "${var.name}-${var.environment}"
  cidr    = var.vpc_cidr
  azs     = local.azs
  private_subnets  = [for i, _ in local.azs : cidrsubnet(var.vpc_cidr, 4, i)]
  public_subnets   = [for i, _ in local.azs : cidrsubnet(var.vpc_cidr, 8, 200 + i)]
  database_subnets = [for i, _ in local.azs : cidrsubnet(var.vpc_cidr, 8, 100 + i)]
  create_database_subnet_group = true
  enable_nat_gateway = true
  single_nat_gateway = var.environment != "prod"
  public_subnet_tags  = { "kubernetes.io/role/elb" = 1 }
  private_subnet_tags = { "kubernetes.io/role/internal-elb" = 1 }
  tags = local.tags
}

module "eks" {
  source          = "terraform-aws-modules/eks/aws"
  version         = "~> 20.24"
  cluster_name    = "${var.name}-${var.environment}"
  cluster_version = var.kubernetes_version
  vpc_id          = module.vpc.vpc_id
  subnet_ids      = module.vpc.private_subnets
  enable_irsa     = true
  cluster_endpoint_public_access = var.cluster_public_access
  enable_cluster_creator_admin_permissions = true
  eks_managed_node_groups = {
    default = {
      instance_types = var.node_instance_types
      min_size       = var.node_min
      max_size       = var.node_max
      desired_size   = var.node_min
    }
  }
  tags = local.tags
}

resource "aws_security_group" "db" {
  name_prefix = "${var.name}-db-"
  vpc_id      = module.vpc.vpc_id
  ingress {
    description     = "PostgreSQL from the EKS nodes"
    from_port       = 5432
    to_port         = 5432
    protocol        = "tcp"
    security_groups = [module.eks.node_security_group_id]
  }
  tags = local.tags
}

module "db" {
  source  = "terraform-aws-modules/rds/aws"
  version = "~> 6.9"
  identifier = "${var.name}-${var.environment}"
  engine               = "postgres"
  engine_version       = "16"
  family               = "postgres16"
  major_engine_version = "16"
  instance_class       = var.db_instance_class
  allocated_storage     = var.db_storage_gb
  max_allocated_storage = var.db_storage_gb * 4
  storage_encrypted     = true
  db_name  = "alphavyne"
  username = "alphavyne"
  manage_master_user_password = true       # password lives in AWS Secrets Manager (sync it to the db Secret with External Secrets)
  port     = 5432
  multi_az = var.environment == "prod"
  db_subnet_group_name   = module.vpc.database_subnet_group_name
  vpc_security_group_ids = [aws_security_group.db.id]
  backup_retention_period = 14
  deletion_protection     = var.environment == "prod"
  skip_final_snapshot     = var.environment != "prod"
  performance_insights_enabled = true
  # After the first connection as the master user run: CREATE EXTENSION IF NOT EXISTS vector;   (pgvector, needed by the AI retrieval store)
  tags = local.tags
}

module "bucket" {
  source  = "terraform-aws-modules/s3-bucket/aws"
  version = "~> 4.2"
  bucket  = "${var.name}-${var.environment}-${var.bucket_suffix}"
  versioning = { enabled = true }
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
  server_side_encryption_configuration = { rule = { apply_server_side_encryption_by_default = { sse_algorithm = "AES256" } } }
  lifecycle_rule = [{ id = "expire-old-versions", enabled = true, noncurrent_version_expiration = { days = 90 } }]
  tags = local.tags
}

data "aws_iam_policy_document" "app" {
  statement {
    actions   = ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"]
    resources = ["${module.bucket.s3_bucket_arn}/*"]
  }
  statement {
    actions   = ["s3:ListBucket"]
    resources = [module.bucket.s3_bucket_arn]
  }
}

resource "aws_iam_policy" "app" {
  name_prefix = "${var.name}-app-"
  policy      = data.aws_iam_policy_document.app.json
}

module "app_irsa" {
  source  = "terraform-aws-modules/iam/aws//modules/iam-role-for-service-accounts-eks"
  version = "~> 5.44"
  role_name = "${var.name}-${var.environment}-app"
  role_policy_arns = { app = aws_iam_policy.app.arn }
  oidc_providers = {
    main = {
      provider_arn               = module.eks.oidc_provider_arn
      namespace_service_accounts = ["${var.k8s_namespace}:${var.k8s_service_account}"]
    }
  }
  tags = local.tags
}
