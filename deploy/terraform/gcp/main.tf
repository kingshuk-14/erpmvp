# AlphaVyne on Google Cloud: VPC + GKE Autopilot + Cloud SQL PostgreSQL 16 (private IP) + GCS, with Workload Identity (no key files).
# STARTING POINT, NOT APPLIED and NOT `terraform validate`d (the CLI was unavailable where this was written). Review before use.
terraform {
  required_version = ">= 1.6"
  required_providers {
    google = { source = "hashicorp/google", version = "~> 6.0" }
    random = { source = "hashicorp/random", version = "~> 3.6" }
  }
}

provider "google" {
  project = var.project_id
  region  = var.region
}

resource "google_project_service" "apis" {
  for_each           = toset(["container.googleapis.com", "sqladmin.googleapis.com", "servicenetworking.googleapis.com", "compute.googleapis.com"])
  service            = each.key
  disable_on_destroy = false
}

resource "google_compute_network" "vpc" {
  name                    = "${var.name}-${var.environment}"
  auto_create_subnetworks = false
  depends_on              = [google_project_service.apis]
}

resource "google_compute_subnetwork" "nodes" {
  name          = "${var.name}-${var.environment}-nodes"
  network       = google_compute_network.vpc.id
  region        = var.region
  ip_cidr_range = "10.50.0.0/20"
  secondary_ip_range {
    range_name    = "pods"
    ip_cidr_range = "10.60.0.0/16"
  }
  secondary_ip_range {
    range_name    = "services"
    ip_cidr_range = "10.70.0.0/20"
  }
  private_ip_google_access = true
}

# Private services access for Cloud SQL
resource "google_compute_global_address" "sql_range" {
  name          = "${var.name}-${var.environment}-sql"
  purpose       = "VPC_PEERING"
  address_type  = "INTERNAL"
  prefix_length = 20
  network       = google_compute_network.vpc.id
}

resource "google_service_networking_connection" "sql" {
  network                 = google_compute_network.vpc.id
  service                 = "servicenetworking.googleapis.com"
  reserved_peering_ranges = [google_compute_global_address.sql_range.name]
}

resource "google_container_cluster" "gke" {
  name                = "${var.name}-${var.environment}"
  location            = var.region
  enable_autopilot    = true                       # Workload Identity is always on in Autopilot
  network             = google_compute_network.vpc.id
  subnetwork          = google_compute_subnetwork.nodes.id
  deletion_protection = var.environment == "prod"
  ip_allocation_policy {
    cluster_secondary_range_name  = "pods"
    services_secondary_range_name = "services"
  }
  private_cluster_config {
    enable_private_nodes    = true
    enable_private_endpoint = !var.cluster_public_access
  }
  depends_on = [google_project_service.apis]
}

resource "random_password" "db" {
  length  = 32
  special = false
}

resource "google_sql_database_instance" "pg" {
  name                = "${var.name}-${var.environment}"
  database_version    = "POSTGRES_16"
  region              = var.region
  deletion_protection = var.environment == "prod"
  settings {
    tier              = var.db_tier
    edition           = "ENTERPRISE"
    availability_type = var.environment == "prod" ? "REGIONAL" : "ZONAL"
    disk_size         = var.db_storage_gb
    disk_autoresize   = true
    backup_configuration {
      enabled                        = true
      point_in_time_recovery_enabled = true
      transaction_log_retention_days = 7
      backup_retention_settings { retained_backups = 14 }
    }
    ip_configuration {
      ipv4_enabled    = false
      private_network = google_compute_network.vpc.id
      ssl_mode        = "ENCRYPTED_ONLY"
    }
    insights_config { query_insights_enabled = true }
  }
  depends_on = [google_service_networking_connection.sql]
}

resource "google_sql_database" "app" {
  name     = "alphavyne"
  instance = google_sql_database_instance.pg.name
}

resource "google_sql_user" "app" {
  name     = "alphavyne"
  instance = google_sql_database_instance.pg.name
  password = random_password.db.result     # lands in Terraform state: protect the state, or create the user outside Terraform
}
# After the first connection as the postgres user run: CREATE EXTENSION IF NOT EXISTS vector;   (pgvector, AI retrieval store)

resource "google_storage_bucket" "objects" {
  name                        = "${var.name}-${var.environment}-${var.bucket_suffix}"
  location                    = var.region
  uniform_bucket_level_access = true
  public_access_prevention    = "enforced"
  versioning { enabled = true }
  lifecycle_rule {
    condition { days_since_noncurrent_time = 90 }
    action { type = "Delete" }
  }
}

resource "google_service_account" "app" {
  account_id   = "${var.name}-${var.environment}-app"
  display_name = "AlphaVyne back end"
}

resource "google_storage_bucket_iam_member" "app" {
  bucket = google_storage_bucket.objects.name
  role   = "roles/storage.objectAdmin"
  member = "serviceAccount:${google_service_account.app.email}"
}

# Workload Identity: the Kubernetes service account may act as the Google service account.
resource "google_service_account_iam_member" "wi" {
  service_account_id = google_service_account.app.name
  role               = "roles/iam.workloadIdentityUser"
  member             = "serviceAccount:${var.project_id}.svc.id.goog[${var.k8s_namespace}/${var.k8s_service_account}]"
  depends_on         = [google_container_cluster.gke]
}
