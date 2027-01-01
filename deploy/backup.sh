#!/usr/bin/env bash
# Copies a hosted database with pg_dump, and tries that copy in an empty database. See docs/runbook.md.
# Use:  bash deploy/backup.sh dump <staging|production>      Gayashan runs it, in a terminal: it asks for the database password.
#       bash deploy/backup.sh restore <file.dump>           Restores into a throwaway PostgreSQL on this PC and compares the row counts.
# The copy goes to the folder VATMATCH_BACKUPS, or to vatmatch-backups in the home folder, never into the repository. It is on
# this PC only. No workflow makes it: that would need the database password stored in GitHub.
# The password is typed into a prompt inside the container. It is never on a command line, in a file or in a log.
# Needs Docker. postgres:18 is the version of compose.yaml, and pg_dump must not be older than the server.
set -euo pipefail
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1
export MSYS2_ENV_CONV_EXCL='*'
native_path() { if command -v cygpath > /dev/null; then cygpath -m "$1"; else printf '%s\n' "$1"; fi; }
image="postgres:18"
sql="$(native_path "$PWD/deploy")"

case "${1:-}" in
  dump)
    environment="${2:?Use: backup.sh dump <staging|production>}"
    address="$(node deploy/config.mjs database "$environment")"
    read -r host port database user <<< "$address"
    folder="${VATMATCH_BACKUPS:-$HOME/vatmatch-backups}"
    mkdir -p "$folder"
    name="$environment-$(date -u +%Y%m%dT%H%M%SZ)"
    # The terminal of Git Bash (mintty) gives Windows programs no real keyboard without winpty.
    tty=(); if [[ "${TERM_PROGRAM:-}" == mintty ]] && command -v winpty > /dev/null; then tty=(winpty); fi
    ended=0
    "${tty[@]}" docker run --rm -it -v "$(native_path "$folder"):/backup" -v "$sql:/deploy:ro" \
      -e PGHOST="$host" -e PGPORT="$port" -e PGDATABASE="$database" -e PGUSER="$user" -e PGSSLMODE=require \
      -e DUMP="/backup/$name.dump" -e COUNTS="/backup/$name.counts" "$image" bash -c '
        set -euo pipefail
        read -r -s -p "Database password (not shown, not kept): " PGPASSWORD; echo
        export PGPASSWORD
        psql -X -q -At --no-password -v ON_ERROR_STOP=1 -v counts="$COUNTS" -f /deploy/dump.sql' || ended=$?
    # A connection that is lost while the rows are counted leaves a whole dump beside half of the counts.
    if [[ "$ended" != 0 || ! -s "$folder/$name.dump" || ! -s "$folder/$name.counts" ]]; then
      rm -f "${folder:?}/${name:?}.dump" "${folder:?}/${name:?}.counts"
      echo "FAIL No copy was made. Do not release"; exit 1
    fi
    echo "Copy: $folder/$name.dump"
    echo "Try it: bash deploy/backup.sh restore \"$folder/$name.dump\""
    ;;
  restore)
    file="${2:?Use: backup.sh restore <file.dump>}"
    counts="${file%.dump}.counts"
    [[ "$file" == *.dump && -s "$file" && -s "$counts" ]] || { echo "FAIL Give a .dump file that has its .counts file beside it"; exit 1; }
    folder="$(native_path "$(cd "$(dirname "$file")" && pwd)")"
    container="vatmatch-restore-$$"
    # An empty server with no network at all, so it needs no password. It is removed when the script ends.
    docker run -d --name "$container" --network none -e POSTGRES_HOST_AUTH_METHOD=trust -e POSTGRES_DB=restored \
      -v "$folder:/backup:ro" -v "$sql:/deploy:ro" "$image" > /dev/null
    trap 'docker rm -f -v "$container" > /dev/null' EXIT
    # Asked over TCP: the server that sets the database up at the first start only listens on the socket.
    ready=""
    for _ in $(seq 60); do
      if docker exec "$container" pg_isready -q -h 127.0.0.1 -U postgres -d restored; then ready=yes; break; fi
      sleep 1
    done
    [[ -n "$ready" ]] || { echo "FAIL The empty database did not start"; exit 1; }
    docker exec "$container" pg_restore --exit-on-error --single-transaction --no-owner --no-privileges -U postgres -d restored "/backup/$(basename "$file")"
    restored="$(docker exec "$container" psql -X -q -At -v ON_ERROR_STOP=1 -U postgres -d restored -f /deploy/counts.sql | tr -d '\r')"
    expected="$(tr -d '\r' < "$counts")"
    echo "table|rows"
    echo "$restored"
    [[ "$expected" == *"flyway_schema_history|"* ]] || { echo "FAIL The counts file does not list the tables of the application"; exit 1; }
    [[ "$restored" == "$expected" ]] || { echo "FAIL The row counts differ from those of the source:"; diff <(echo "$expected") <(echo "$restored") || true; exit 1; }
    echo "ok the restored database has the row counts of the source"
    ;;
  *) echo "Use: backup.sh dump <staging|production> | backup.sh restore <file.dump>"; exit 1 ;;
esac
