#!/bin/bash
# A full backup each night, 02:00 in Addis Ababa, and at once when the last one is too old. The monitoring looks for the
# lines "BACKUP FAILED" and "Backup finished" (log-alerts.yml).
set -u
AT="23:00" # UTC
backrest() { pgbackrest --stanza=condoride "$@"; }

until backrest stanza-create && backrest check; do
  echo "BACKUP FAILED: database, the backup machine cannot be used"
  sleep 60
done
while :; do
  now=$(date +%s)
  last=$(backrest info | sed -n 's/.*full backup: \([0-9]\{8\}\)-\([0-9][0-9]\)\([0-9][0-9]\).*/\1 \2:\3/p' | tail -1)
  if [ -n "$last" ] && [ $((now - $(date -ud "$last" +%s))) -lt 90000 ]; then
    next=$(date -ud "today $AT" +%s)
    [ "$next" -gt "$now" ] || next=$((next + 86400))
    sleep $((next - now))
  fi
  if backrest --type=full backup; then
    echo "Backup finished: database"
  else
    echo "BACKUP FAILED: database"
    sleep 900
  fi
done
