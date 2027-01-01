-- The copy and the row counts see the same moment: the counting transaction hands its snapshot to pg_dump.
-- Run by deploy/backup.sh. A failed pg_dump leaves no file, which backup.sh reports.
BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ, READ ONLY;
SELECT pg_export_snapshot() AS snapshot \gset
\setenv SNAPSHOT :snapshot
\! pg_dump --format=custom --no-password --snapshot="$SNAPSHOT" --file="$DUMP" || rm -f "${DUMP:?}"
\o :counts
\ir counts.sql
\o
COMMIT;
