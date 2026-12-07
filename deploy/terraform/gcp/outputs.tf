output "cluster_name" { value = google_container_cluster.gke.name }
output "db_private_ip" { value = google_sql_database_instance.pg.private_ip_address }
output "db_password" {
  value     = random_password.db.result
  sensitive = true
}
output "bucket" { value = google_storage_bucket.objects.name }
output "app_service_account" {
  value       = google_service_account.app.email
  description = "Helm: serviceAccount.annotations.\"iam.gke.io/gcp-service-account\""
}
