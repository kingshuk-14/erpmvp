{{- define "avb.name" -}}{{ default .Chart.Name .Values.nameOverride | trunc 40 | trimSuffix "-" }}{{- end -}}
{{- define "avb.fullname" -}}{{ printf "%s-%s" .Release.Name (include "avb.name" .) | trunc 50 | trimSuffix "-" }}{{- end -}}
{{- define "avb.labels" -}}
app.kubernetes.io/name: {{ include "avb.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end -}}
{{- define "avb.sa" -}}{{ if .Values.serviceAccount.create }}{{ default (include "avb.fullname" .) .Values.serviceAccount.name }}{{ else }}{{ default "default" .Values.serviceAccount.name }}{{ end }}{{- end -}}
{{- define "avb.corsOrigins" -}}{{ default (printf "https://%s" .Values.ingress.host) .Values.backend.corsOrigins }}{{- end -}}

{{/* Most replicas the backend can reach (HPA maximum when autoscaling, else the fixed count). The application refuses local accounts above 1. */}}
{{- define "avb.maxReplicas" -}}{{ if .Values.autoscaling.enabled }}{{ .Values.autoscaling.maxReplicas }}{{ else }}{{ .Values.backend.replicas }}{{ end }}{{- end -}}

{{/* Database credentials: the RUNTIME user (DML only) for the backend pods, the MIGRATION user (DDL) only for the migrate Job. */}}
{{- define "avb.dbEnvRuntime" -}}
- { name: DB_USER, value: {{ .Values.database.user | quote }} }
- name: DB_PASSWORD
  valueFrom: { secretKeyRef: { name: {{ .Values.database.existingSecret | quote }}, key: {{ .Values.database.passwordKey | quote }} } }
{{- end -}}
{{- define "avb.dbEnvMigrate" -}}
- { name: DB_USER, value: {{ required "database.migrationUser is required (a separate DDL-capable user for the migration Job)" .Values.database.migrationUser | quote }} }
- name: DB_PASSWORD
  valueFrom: { secretKeyRef: { name: {{ required "database.migrationExistingSecret is required" .Values.database.migrationExistingSecret | quote }}, key: {{ .Values.database.migrationPasswordKey | quote }} } }
{{- end -}}

{{/* Environment shared by the backend pods and the migration job. */}}
{{- define "avb.backendEnv" -}}
- { name: JAVA_TOOL_OPTIONS, value: {{ .Values.backend.javaToolOptions | quote }} }
- { name: DB_URL, value: {{ required "database.url is required" .Values.database.url | quote }} }
- { name: APP_REPLICAS, value: {{ include "avb.maxReplicas" . | quote }} }
- { name: INTERNET_FACING, value: {{ .Values.ingress.internetFacing | quote }} }
- { name: AUTH_MODE, value: {{ .Values.auth.mode | quote }} }
{{- range $k := list "JWT_SECRET" "BOOTSTRAP_ADMIN_PASSWORD" "MFA_ENCRYPTION_KEY" "CONFIG_TRANSPORT_KEY" }}
- name: {{ $k }}
  valueFrom: { secretKeyRef: { name: {{ $.Values.auth.existingSecret | quote }}, key: {{ $k | quote }}, optional: true } }
{{- end }}
{{- if eq .Values.auth.mode "oidc" }}
- { name: OIDC_ISSUER, value: {{ required "auth.oidc.issuer is required when auth.mode=oidc" .Values.auth.oidc.issuer | quote }} }
- { name: OIDC_JWKS_URI, value: {{ .Values.auth.oidc.jwksUri | quote }} }
- { name: OIDC_AUDIENCE, value: {{ .Values.auth.oidc.audience | quote }} }
- { name: OIDC_USERNAME_CLAIM, value: {{ .Values.auth.oidc.usernameClaim | quote }} }
- { name: OIDC_MFA_ACR_VALUES, value: {{ .Values.auth.oidc.mfaAcrValues | quote }} }
- { name: OIDC_AUTO_PROVISION, value: {{ .Values.auth.oidc.autoProvision | quote }} }
{{- end }}
- { name: CORS_ORIGINS, value: {{ include "avb.corsOrigins" . | quote }} }
- { name: DEMO_DATA, value: "false" }
- { name: STORAGE_BACKEND, value: {{ .Values.storage.backend | quote }} }
{{- if eq .Values.storage.backend "s3" }}
- { name: STORAGE_S3_BUCKET, value: {{ required "storage.s3.bucket is required" .Values.storage.s3.bucket | quote }} }
- { name: STORAGE_S3_REGION, value: {{ .Values.storage.s3.region | quote }} }
- { name: STORAGE_S3_ENDPOINT, value: {{ .Values.storage.s3.endpoint | quote }} }
- { name: STORAGE_S3_PATH_STYLE, value: {{ .Values.storage.s3.pathStyle | quote }} }
{{- if .Values.storage.s3.existingSecret }}
- { name: STORAGE_S3_ACCESS_KEY_REF, value: "env:AWS_ACCESS_KEY_ID" }
- { name: STORAGE_S3_SECRET_KEY_REF, value: "env:AWS_SECRET_ACCESS_KEY" }
- name: AWS_ACCESS_KEY_ID
  valueFrom: { secretKeyRef: { name: {{ .Values.storage.s3.existingSecret | quote }}, key: AWS_ACCESS_KEY_ID } }
- name: AWS_SECRET_ACCESS_KEY
  valueFrom: { secretKeyRef: { name: {{ .Values.storage.s3.existingSecret | quote }}, key: AWS_SECRET_ACCESS_KEY } }
{{- end }}
{{- else if eq .Values.storage.backend "gcs" }}
- { name: STORAGE_GCS_BUCKET, value: {{ required "storage.gcs.bucket is required" .Values.storage.gcs.bucket | quote }} }
{{- if .Values.storage.gcs.tokenSecret }}
- { name: STORAGE_GCS_TOKEN_REF, value: "env:GCS_TOKEN" }
- name: GCS_TOKEN
  valueFrom: { secretKeyRef: { name: {{ .Values.storage.gcs.tokenSecret | quote }}, key: GCS_TOKEN } }
{{- end }}
{{- else }}
- { name: STORAGE_LOCAL_DIR, value: /data/objects }
{{- end }}
{{- if .Values.secretsBackend.awsRegion }}
- { name: AWS_REGION, value: {{ .Values.secretsBackend.awsRegion | quote }} }
{{- end }}
{{- if .Values.secretsBackend.vaultAddress }}
- { name: VAULT_ADDR, value: {{ .Values.secretsBackend.vaultAddress | quote }} }
{{- end }}
{{- if .Values.secretsBackend.fileMount.enabled }}
- { name: SECRETS_FILE_DIR, value: {{ .Values.secretsBackend.fileMount.path | quote }} }
{{- end }}
{{- if .Values.backend.logJson }}
- { name: SPRING_PROFILES_ACTIVE, value: json-logs }
{{- end }}
- { name: SHUTDOWN_TIMEOUT, value: {{ .Values.backend.shutdownTimeout | quote }} }
- { name: JOBS_ENABLED, value: {{ .Values.backend.jobs.enabled | quote }} }
- { name: JOBS_NAMES, value: {{ .Values.backend.jobs.names | quote }} }
{{- with .Values.backend.extraEnv }}
{{ toYaml . }}
{{- end }}
{{- end -}}

{{- define "avb.backendVolumes" -}}
- { name: tmp, emptyDir: {} }
{{- if and (eq .Values.storage.backend "local") .Values.storage.local.persistence.enabled }}
- { name: objects, persistentVolumeClaim: { claimName: {{ include "avb.fullname" . }}-objects } }
{{- end }}
{{- if .Values.secretsBackend.fileMount.enabled }}
- { name: secrets, secret: { secretName: {{ .Values.secretsBackend.fileMount.secretName | quote }} } }
{{- end }}
{{- end -}}

{{- define "avb.backendMounts" -}}
- { name: tmp, mountPath: /tmp }
{{- if and (eq .Values.storage.backend "local") .Values.storage.local.persistence.enabled }}
- { name: objects, mountPath: /data/objects }
{{- end }}
{{- if .Values.secretsBackend.fileMount.enabled }}
- { name: secrets, mountPath: {{ .Values.secretsBackend.fileMount.path | quote }}, readOnly: true }
{{- end }}
{{- end -}}

{{- define "avb.cidrs" -}}
{{- range . }}
- ipBlock: { cidr: {{ . | quote }} }
{{- end }}
{{- end -}}
