#!/usr/bin/env bash
# wait-for-http.sh URL TIMEOUT LABEL
URL="$1"; TIMEOUT="${2:-60}"; LABEL="${3:-$URL}"
echo -e "\033[0;34m[WAIT]\033[0m  Waiting for ${LABEL} at ${URL}..."
START=$SECONDS
until curl -sf "$URL" -o /dev/null 2>/dev/null; do
  if (( SECONDS - START >= TIMEOUT )); then
    echo -e "\033[0;31m[TIMEOUT]\033[0m ${LABEL} not ready after ${TIMEOUT}s" >&2
    exit 1
  fi
  sleep 3
done
echo -e "\033[0;32m[READY]\033[0m  ${LABEL} is responding ($(( SECONDS - START ))s)"
