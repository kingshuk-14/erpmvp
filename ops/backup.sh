#!/usr/bin/env bash
# Backup of AlphaVyne: PostgreSQL (custom-format pg_dump, consistent snapshot) + object storage + a manifest that the restore verifies.
#
#   PGHOST=... PGUSER=... PGPASSWORD=... PGDATABASE=alphavyne BACKUP_DIR=/var/backups/alphavyne ops/backup.sh
#
# Object storage (STORAGE_BACKEND as the application): local (STORAGE_LOCAL_DIR is tarred), s3 (needs the aws CLI: STORAGE_S3_BUCKET, optional STORAGE_S3_ENDPOINT for MinIO;
# credentials from the usual AWS_* variables or profile), none (database only). Blobs are immutable and content-addressed, so they are copied AFTER the database dump:
# a slightly newer blob set than the database is safe, a blob missing for a recorded hash is not.
# Optional: BACKUP_KEEP=14 (how many backup directories to keep), BACKUP_GPG_RECIPIENT (encrypts db.dump and objects with gpg; the manifest stays readable).
# Not covered here (see docs/PILOT_RUNBOOK.md): secrets and keys (JWT_SECRET, MFA_ENCRYPTION_KEY, CONFIG_TRANSPORT_KEY), the Admin Console configuration export, WAL archiving / PITR.
HERE="$(cd "$(dirname "$0")" && pwd)"; . "$HERE/common.sh"
need pg_dump; need psql; need tar; need sha256sum
DB="${PGDATABASE:?set PGDATABASE}"; BACKUP_DIR="${BACKUP_DIR:-./backups}"; KEEP="${BACKUP_KEEP:-14}"; BACKEND="${STORAGE_BACKEND:-none}"
DEST="$BACKUP_DIR/av-$(ts)"; mkdir -p "$DEST"; START=$(date +%s)
say "backup of database $DB -> $DEST"
psql -X -At -d "$DB" -c "SELECT 1" >/dev/null || die "cannot connect to database $DB"
SERVER=$(psql -X -At -d "$DB" -c "SHOW server_version")
table_counts "$DB" > "$DEST/table-counts.tsv"
ledger_head "$DB" > "$DEST/ledger-head.txt"   # one line per company code
pg_dump --format=custom --no-owner --compress=6 --file="$DEST/db.dump" "$DB"
say "database dump: $(du -h "$DEST/db.dump" | cut -f1)"
case "$BACKEND" in
  local) [ -d "${STORAGE_LOCAL_DIR:-}" ] || die "STORAGE_LOCAL_DIR is not a directory"
         tar -C "$STORAGE_LOCAL_DIR" -czf "$DEST/objects.tgz" . ; say "objects (local): $(find "$STORAGE_LOCAL_DIR" -type f | wc -l) file(s)" ;;
  s3)    need aws; mkdir -p "$DEST/objects"
         aws s3 sync ${STORAGE_S3_ENDPOINT:+--endpoint-url "$STORAGE_S3_ENDPOINT"} "s3://${STORAGE_S3_BUCKET:?set STORAGE_S3_BUCKET}" "$DEST/objects" --only-show-errors
         tar -C "$DEST/objects" -czf "$DEST/objects.tgz" . && rm -rf "$DEST/objects"; say "objects (s3 bucket $STORAGE_S3_BUCKET) archived" ;;
  none)  say "STORAGE_BACKEND=none: object storage is NOT part of this backup" ;;
  *)     die "STORAGE_BACKEND must be local, s3 or none (gcs: use gsutil rsync and keep the copy with this directory)" ;;
esac
if [ -n "${BACKUP_GPG_RECIPIENT:-}" ]; then
  need gpg
  for f in db.dump objects.tgz; do [ -f "$DEST/$f" ] && { gpg --batch --yes --encrypt --recipient "$BACKUP_GPG_RECIPIENT" --output "$DEST/$f.gpg" "$DEST/$f" && rm "$DEST/$f"; }; done
fi
{
  echo "format=alphavyne-backup-1"; echo "created=$(date -u +%Y-%m-%dT%H:%M:%SZ)"; echo "database=$DB"; echo "server_version=$SERVER"
  echo "storage_backend=$BACKEND"; echo "encrypted=$([ -n "${BACKUP_GPG_RECIPIENT:-}" ] && echo yes || echo no)"; echo "tables=$(wc -l < "$DEST/table-counts.tsv")"
  echo "ledger_chains=$(grep -vc "^none$" "$DEST/ledger-head.txt" || true)"
} > "$DEST/manifest.txt"
( cd "$DEST" && sha256sum $(ls | grep -v '^SHA256SUMS$') > SHA256SUMS )
say "manifest written; $(wc -l < "$DEST/table-counts.tsv") table(s) counted"
# retention: keep the newest $KEEP backup directories of this BACKUP_DIR
ls -1d "$BACKUP_DIR"/av-* 2>/dev/null | sort | head -n -"$KEEP" | while read -r old; do say "retention: removing $old"; rm -rf "$old"; done
say "backup finished in $(( $(date +%s) - START )) s: $DEST"
echo "$DEST"
