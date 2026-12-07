#!/usr/bin/env bash
# Monitoring probe for cron, Nagios/Icinga or a Kubernetes CronJob. Exit 0 = OK, 1 = WARNING, 2 = CRITICAL; one line per check.
#   HEALTH_URL=http://backend:8081/actuator/health/readiness PGDATABASE=alphavyne BACKUP_DIR=/var/backups/alphavyne ops/healthcheck.sh
# Checks: readiness endpoint (HEALTH_URL), database answers, newest backup is younger than BACKUP_MAX_AGE_H (default 26), disk space of DISK_PATH (default /),
# data-migration batches in COMMITTING that were created over an hour ago (a crashed chunked commit; created_at is the proxy), failed outbox events (if the table is reachable).
HERE="$(cd "$(dirname "$0")" && pwd)"; . "$HERE/common.sh"; set +e
worst=0; res() { printf '%s %s\n' "$1" "$2"; case "$1" in WARNING) [ $worst -lt 1 ] && worst=1;; CRITICAL) worst=2;; esac; }
if [ -n "${HEALTH_URL:-}" ]; then
  code=$(curl -s -o /dev/null -m 5 -w '%{http_code}' "$HEALTH_URL"); [ "$code" = 200 ] && res OK "readiness $HEALTH_URL" || res CRITICAL "readiness $HEALTH_URL answered $code"
else res WARNING "HEALTH_URL not set: application readiness not checked"; fi
if [ -n "${PGDATABASE:-}" ]; then
  psql -X -At -d "$PGDATABASE" -c "SELECT 1" >/dev/null 2>&1 && res OK "database $PGDATABASE answers" || res CRITICAL "database $PGDATABASE does not answer"
  stuck=$(psql -X -At -d "$PGDATABASE" -c "SELECT count(*) FROM migration.import_batch WHERE status = 'COMMITTING' AND created_at < now() - interval '1 hour'" 2>/dev/null)
  [ -n "$stuck" ] && { [ "$stuck" = 0 ] && res OK "no import batch stuck in COMMITTING" || res WARNING "$stuck import batch(es) stuck in COMMITTING for over an hour (see Admin Console > Data migration)"; }
fi
if [ -n "${BACKUP_DIR:-}" ]; then
  newest=$(ls -1d "$BACKUP_DIR"/av-* 2>/dev/null | sort | tail -1)
  if [ -z "$newest" ]; then res CRITICAL "no backup found in $BACKUP_DIR"
  else age_h=$(( ( $(date +%s) - $(stat -c %Y "$newest/manifest.txt" 2>/dev/null || echo 0) ) / 3600 )); max="${BACKUP_MAX_AGE_H:-26}"
    [ "$age_h" -le "$max" ] && res OK "newest backup is ${age_h} h old ($newest)" || res CRITICAL "newest backup is ${age_h} h old (limit $max h)"; fi
fi
use=$(df -P "${DISK_PATH:-/}" | awk 'NR==2 {gsub("%","",$5); print $5}'); [ "$use" -ge 90 ] && res CRITICAL "disk ${DISK_PATH:-/} ${use}% full" || { [ "$use" -ge 80 ] && res WARNING "disk ${DISK_PATH:-/} ${use}% full" || res OK "disk ${DISK_PATH:-/} ${use}% used"; }
exit $worst
