#!/usr/bin/env bash
# wait-for-service.sh HOST PORT TIMEOUT LABEL
HOST="$1"; PORT="$2"; TIMEOUT="${3:-60}"; LABEL="${4:-$HOST:$PORT}"
echo -e "\033[0;34m[WAIT]\033[0m  Waiting for ${LABEL} (${HOST}:${PORT}, timeout=${TIMEOUT}s)..."
START=$SECONDS
until nc -z "$HOST" "$PORT" 2>/dev/null; do
  if (( SECONDS - START >= TIMEOUT )); then
    echo -e "\033[0;31m[TIMEOUT]\033[0m ${LABEL} not ready after ${TIMEOUT}s" >&2
    exit 1
  fi
  sleep 2
done
echo -e "\033[0;32m[READY]\033[0m  ${LABEL} is up ($(( SECONDS - START ))s)"
