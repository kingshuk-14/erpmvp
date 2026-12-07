#!/usr/bin/env bash
# Restores an ops/backup.sh backup into a database and verifies it: checksums, exact row counts per table, ledger head, ledger hash-chain links, immutability triggers.
#
#   ops/restore.sh --from /var/backups/alphavyne/av-20261201T020000Z --target-db alphavyne_restore [--objects-to /srv/alphavyne/objects] [--replace]
#
# The target database must not exist (restore into a scratch instance first: that is the quarterly restore test). --replace drops an existing target database and
# therefore needs AV_CONFIRM_REPLACE=yes in the environment as well: it destroys that database's current content.
# For an encrypted backup (BACKUP_GPG_RECIPIENT at backup time) the matching private key must be available to gpg.
HERE="$(cd "$(dirname "$0")" && pwd)"; . "$HERE/common.sh"
need pg_restore; need psql; need createdb; need tar; need sha256sum
FROM=""; TARGET=""; OBJECTS_TO=""; REPLACE=no
while [ $# -gt 0 ]; do case "$1" in --from) FROM="$2"; shift 2;; --target-db) TARGET="$2"; shift 2;; --objects-to) OBJECTS_TO="$2"; shift 2;; --replace) REPLACE=yes; shift;; *) die "unknown argument $1";; esac; done
[ -d "$FROM" ] || die "--from must be a backup directory"; [ -n "$TARGET" ] || die "--target-db is required"
START=$(date +%s); WORK=""; trap '[ -n "$WORK" ] && rm -rf "$WORK"' EXIT
say "verifying checksums in $FROM"
( cd "$FROM" && sha256sum --check --quiet SHA256SUMS ) || die "checksum mismatch: the backup is damaged or incomplete"
mf() { grep "^$1=" "$FROM/manifest.txt" | cut -d= -f2-; }
DUMP="$FROM/db.dump"
if [ -f "$FROM/db.dump.gpg" ]; then need gpg; WORK=$(mktemp -d); gpg --batch --yes --decrypt --output "$WORK/db.dump" "$FROM/db.dump.gpg"; DUMP="$WORK/db.dump"; fi
EXISTS=$(psql -X -At -d postgres -c "SELECT 1 FROM pg_database WHERE datname = '$TARGET'")
if [ -n "$EXISTS" ]; then
  [ "$REPLACE" = yes ] && [ "${AV_CONFIRM_REPLACE:-}" = yes ] || die "database $TARGET exists. Restore into a new name, or pass --replace with AV_CONFIRM_REPLACE=yes to DROP it"
  say "dropping existing database $TARGET (--replace)"; psql -X -q -d postgres -c "DROP DATABASE \"$TARGET\" WITH (FORCE)"
fi
createdb "$TARGET"
say "restoring database ($(du -h "$DUMP" | cut -f1))"
pg_restore --no-owner --exit-on-error --dbname="$TARGET" "$DUMP"
FAILS=0
bad() { say "VERIFY FAIL: $*"; FAILS=$((FAILS+1)); }
table_counts "$TARGET" > "${TMPDIR:-/tmp}/restore-counts.$$"
if diff -q "$FROM/table-counts.tsv" "${TMPDIR:-/tmp}/restore-counts.$$" >/dev/null; then say "verify: row counts of $(wc -l < "$FROM/table-counts.tsv") tables match the backup"
else bad "row counts differ from the backup:"; diff "$FROM/table-counts.tsv" "${TMPDIR:-/tmp}/restore-counts.$$" | head -10; fi
rm -f "${TMPDIR:-/tmp}/restore-counts.$$"
HEAD=$(ledger_head "$TARGET"); [ "$HEAD" = "$(cat "$FROM/ledger-head.txt")" ] && say "verify: ledger chain head(s) identical: $(echo "$HEAD" | tr "\n" ";" | cut -c1-90)" || bad "ledger chain head(s) differ: $HEAD"
BR=$(chain_breaks "$TARGET"); if [ "$BR" = "0" ]; then say "verify: ledger hash chain links up"; elif [ "$BR" = "-1" ]; then say "verify: no ledger in this database"; else bad "$BR ledger link(s) are broken"; fi
if [ "$HEAD" != none ] && [ -n "$(psql -X -At -d "$TARGET" -c "SELECT 1 FROM fi.journal_entry LIMIT 1")" ]; then
  # a no-op UPDATE of a posted entry must be refused by the immutability trigger (if the trigger were missing, the statement is harmless: it sets a column to itself)
  if psql -X -q -v ON_ERROR_STOP=1 -d "$TARGET" -c "UPDATE fi.journal_entry SET narration = narration WHERE seq = (SELECT min(seq) FROM fi.journal_entry) AND company_code = (SELECT company_code FROM fi.journal_entry ORDER BY seq LIMIT 1)" >/dev/null 2>&1; then
    bad "posted ledger rows can be modified: the immutability triggers did not survive the restore"
  else say "verify: posted ledger rows are immutable (triggers present)"; fi
fi
if [ -f "$FROM/objects.tgz" ] || [ -f "$FROM/objects.tgz.gpg" ]; then
  if [ -n "$OBJECTS_TO" ]; then
    mkdir -p "$OBJECTS_TO"; OBJ="$FROM/objects.tgz"; [ -f "$OBJ" ] || { WORK="${WORK:-$(mktemp -d)}"; gpg --batch --yes --decrypt --output "$WORK/objects.tgz" "$FROM/objects.tgz.gpg"; OBJ="$WORK/objects.tgz"; }
    tar -C "$OBJECTS_TO" -xzf "$OBJ"; say "verify: objects restored to $OBJECTS_TO ($(find "$OBJECTS_TO" -type f | wc -l) file(s))"
  else say "objects are in the backup; pass --objects-to DIR to restore them (S3/GCS: upload the extracted files with aws s3 sync / gsutil rsync)"; fi
fi
say "restore of $TARGET finished in $(( $(date +%s) - START )) s (measured RTO for the database part)"
[ $FAILS -eq 0 ] && say "RESTORE VERIFIED" || { say "RESTORE FAILED $FAILS CHECK(S)"; exit 1; }
