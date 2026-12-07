#!/usr/bin/env bash
# Removes the DEMO data set by restoring the baseline backup taken BEFORE it was loaded. Posted accounting documents are immutable and number ranges are global,
# so there is no supported "delete the demo rows" operation: the supported way back is the baseline restore. Everything created after the baseline is lost.
#
#   1. before the first load:   PGDATABASE=alphavyne_sandbox BACKUP_DIR=/var/backups/av-baseline ops/backup.sh      (keep the printed directory)
#   2. load:                    AV_ADMIN_PASSWORD=... AV_DEMO_APPROVER_PASSWORD=... node ops/demo/demo-data.mjs load --base https://sandbox...
#   3. remove (stop the back end first):
#        AV_CONFIRM_REPLACE=yes ops/demo/remove-demo.sh --baseline /var/backups/av-baseline/av-2026... --database alphavyne_sandbox
# Sandbox only. Never run against a database that holds real data: it is dropped and recreated.
HERE="$(cd "$(dirname "$0")" && pwd)"
BASE=""; DB=""
while [ $# -gt 0 ]; do case "$1" in --baseline) BASE="$2"; shift 2;; --database) DB="$2"; shift 2;; *) echo "unknown argument $1" >&2; exit 2;; esac; done
[ -n "$BASE" ] && [ -n "$DB" ] || { echo "usage: AV_CONFIRM_REPLACE=yes $0 --baseline BACKUP_DIR --database NAME" >&2; exit 2; }
[ "${AV_CONFIRM_REPLACE:-}" = yes ] || { echo "Refusing: this DROPS database $DB. Set AV_CONFIRM_REPLACE=yes to confirm it is a sandbox." >&2; exit 2; }
exec "$HERE/../restore.sh" --from "$BASE" --target-db "$DB" --replace
