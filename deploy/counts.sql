-- One line "table|rows" for every table of the application, in the order of the names. Used by deploy/backup.sh.
SELECT format('SELECT %L, count(*) FROM %I.%I', tablename, schemaname, tablename)
FROM pg_tables WHERE schemaname = 'public' ORDER BY tablename \gexec
