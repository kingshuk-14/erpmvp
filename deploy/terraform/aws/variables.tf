variable "region" { type = string }
variable "name" {
  type    = string
  default = "alphavyne"
}
variable "environment" {
  type    = string
  default = "dev"
}
variable "vpc_cidr" {
  type    = string
  default = "10.40.0.0/16"
}
variable "kubernetes_version" {
  type    = string
  default = "1.30"
}
variable "cluster_public_access" {
  type    = bool
  default = false
}
variable "node_instance_types" {
  type    = list(string)
  default = ["m6i.large"]
}
variable "node_min" {
  type    = number
  default = 2
}
variable "node_max" {
  type    = number
  default = 6
}
variable "db_instance_class" {
  type    = string
  default = "db.m6g.large"
}
variable "db_storage_gb" {
  type    = number
  default = 100
}
variable "bucket_suffix" {
  type        = string
  description = "Makes the bucket name globally unique, e.g. your account id"
}
variable "k8s_namespace" {
  type    = string
  default = "alphavyne"
}
variable "k8s_service_account" {
  type        = string
  default     = "alphavyne-alphavyne"
  description = "Must equal the Helm release's service account name (<release>-<chart name> by default)"
}
