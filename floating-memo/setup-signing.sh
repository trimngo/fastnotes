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
# Push a no-content-change commit to the dedicated branch. workflow_dispatch
# is not reliable for a workflow absent from the default branch.
api="repos/trimngo/fastnotes/git"
head="$(gh api "$api/ref/heads/floating-memo" --jq .object.sha)"
tree="$(gh api "$api/commits/$head" --jq .tree.sha)"
next="$(gh api --method POST "$api/commits" -f message="Trigger signed Floating Memo build" -f tree="$tree" -f "parents[]=$head" --jq .sha)"
gh api --method PATCH "$api/refs/heads/floating-memo" -f sha="$next" -F force=false >/dev/null
echo "Build: https://github.com/trimngo/fastnotes/actions"
