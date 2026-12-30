#!/bin/sh
# Copies documents and photos to the backup machine, encrypted, when it starts and each night at 02:30 in Addis Ababa.
# What was deleted or replaced stays there for 30 days, like the database's backups (runbooks §8).
set -u
[ "$RCLONE_CONFIG_THERE_TYPE" != posix ] || export RCLONE_CONFIG_THERE_TYPE=local
RCLONE_CONFIG_SAFE_PASSWORD="$(rclone obscure "$BACKUP_PASSPHRASE")"
export RCLONE_CONFIG_SAFE_PASSWORD

copy() {
  rclone sync files:condoride-private safe:now --backup-dir "safe:gone/$(date -u +%F)" || return 1
  oldest="$(date -u -d "@$(($(date +%s) - 30 * 86400))" +%F)"
  rclone lsf --dirs-only safe:gone 2>/dev/null | tr -d / | while read -r day; do
    if expr "$day" \< "$oldest" >/dev/null; then rclone purge "safe:gone/$day"; fi
  done
}

while :; do
  if copy; then
    echo "Backup finished: files"
    now=$(date +%s)
    sleep $(((23 * 3600 + 1800 - now % 86400 + 86400 - 1) % 86400 + 1))
  else
    echo "BACKUP FAILED: files"
    sleep 300
  fi
done
