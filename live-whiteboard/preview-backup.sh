#!/usr/bin/env bash
# Backup / restore the separate DEBUG USB Preview app before changing APK signing keys.
# Never uninstalls anything or touches the original dev.fastnotes package.
set -euo pipefail
PACKAGE="dev.fastnotes.usbpreview"

usage() {
  printf 'Usage:\n  bash %s backup [~/Desktop/fastnotes-preview-backup.tar]\n  bash %s restore <backup.tar>\n' "$0" "$0" >&2
  exit 2
}

[ "${1:-}" ] || usage
ACTION="$1"
adb -d get-state >/dev/null
case "$ACTION" in
  backup)
    OUTPUT="${2:-$HOME/Desktop/fastnotes-preview-backup-$(date +%Y%m%d-%H%M%S).tar}"
    if [ -e "$OUTPUT" ]; then
      echo "Refusing to overwrite an existing backup: $OUTPUT" >&2
      exit 1
    fi
    # Flush open files and prevent new writes during backup.
    adb -d shell am force-stop "$PACKAGE"
    if ! adb -d exec-out run-as "$PACKAGE" tar -cf - files/sheets >"$OUTPUT"; then
      rm -f "$OUTPUT"
      echo "Backup failed. USB Preview must be a debuggable build with saved sheets." >&2
      exit 1
    fi
    if ! tar -tf "$OUTPUT" >/dev/null || [ ! -s "$OUTPUT" ]; then
      rm -f "$OUTPUT"
      echo "Backup archive is invalid; the file was removed." >&2
      exit 1
    fi
    echo "Backup verified at: $OUTPUT"
    echo "Keep this file before uninstalling the old USB Preview."
    ;;
  restore)
    [ -n "${2:-}" ] || usage
    ARCHIVE="$2"
    [ -s "$ARCHIVE" ] || { echo "Backup file missing or empty" >&2; exit 1; }
    tar -tf "$ARCHIVE" >/dev/null
    # Only import our own sheet directory; reject absolute and traversal paths.
    if tar -tf "$ARCHIVE" | grep -Ev '^files/sheets(/|$)' | grep -q .; then
      echo "Archive contains unexpected paths; refusing restore" >&2
      exit 1
    fi
    adb -d shell am force-stop "$PACKAGE"
    adb -d shell -T run-as "$PACKAGE" tar -xf - <"$ARCHIVE"
    echo "Sheets restored to USB Preview. Open Fastnotes USB Preview on the AiPaper."
    ;;
  *) usage ;;
esac
