variable "project_id" { type = string }
variable "region" {
  type    = string
  default = "europe-west1"
}
variable "name" {
  type    = string
  default = "alphavyne"
}
variable "environment" {
  type    = string
  default = "dev"
}
variable "cluster_public_access" {
  type    = bool
  default = false
}
variable "db_tier" {
  type    = string
  default = "db-custom-2-8192"
}
variable "db_storage_gb" {
  type    = number
  default = 100
}
variable "bucket_suffix" {
  type        = string
  description = "Makes the bucket name globally unique"
}
variable "k8s_namespace" {
  type    = string
  default = "alphavyne"
}
variable "k8s_service_account" {
  type    = string
  default = "alphavyne-alphavyne"
}
