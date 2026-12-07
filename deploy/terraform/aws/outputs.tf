output "cluster_name" { value = module.eks.cluster_name }
output "db_endpoint" { value = module.db.db_instance_address }
output "db_master_secret_arn" { value = module.db.db_instance_master_user_secret_arn }
output "bucket" { value = module.bucket.s3_bucket_id }
output "app_role_arn" {
  value       = module.app_irsa.iam_role_arn
  description = "Helm: serviceAccount.annotations.\"eks.amazonaws.com/role-arn\""
}
output "helm_values_hint" {
  value = <<-EOT
    database.url: jdbc:postgresql://${module.db.db_instance_address}:5432/alphavyne?sslmode=require
    storage.backend: s3 ; storage.s3.bucket: ${module.bucket.s3_bucket_id} ; storage.s3.region: ${var.region} (no credentials: IRSA)
    serviceAccount.annotations.eks.amazonaws.com/role-arn: ${module.app_irsa.iam_role_arn}
  EOT
}
