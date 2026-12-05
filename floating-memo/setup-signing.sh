#!/usr/bin/env bash
set -euo pipefail
umask 077
command -v gh >/dev/null || { echo "Install GitHub CLI (brew install gh) and run gh auth login first."; exit 1; }
command -v keytool >/dev/null || { echo "Java keytool is required."; exit 1; }
gh auth status
folder="$HOME/.floating-memo-signing"
mkdir -p "$folder"
chmod 700 "$folder"
key="$folder/floating-memo.p12"
passfile="$folder/password"
if [ -f "$key" ] || [ -f "$passfile" ]; then
  [ -f "$key" ] && [ -f "$passfile" ] || { echo "Incomplete signing backup. Restore both files before proceeding."; exit 1; }
else
  openssl rand -hex 24 > "$passfile"
  chmod 600 "$passfile"
  password="$(cat "$passfile")"
  keytool -genkeypair -storetype PKCS12 -keystore "$key" -storepass "$password" -keypass "$password" -alias floatingmemo -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Floating Memo"
fi
base64 < "$key" | tr -d '\n' | gh secret set FLOATING_MEMO_KEYSTORE --repo trimngo/fastnotes
gh secret set FLOATING_MEMO_KEY_PASSWORD --repo trimngo/fastnotes < "$passfile"
echo "Signing secrets saved. Keep $folder backed up privately. Never share these files."
gh workflow run floating-memo.yml --repo trimngo/fastnotes --ref floating-memo
