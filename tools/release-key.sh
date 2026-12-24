#!/usr/bin/env bash
# The key that signs releases. Runs on the Cog node, whose vault keeps the key.
#
#   release-key.sh mint               make the key and put it in the vault, once
#   release-key.sh project OWNER/REPO copy it from the vault into the repository's Actions secrets
#
# Only the certificate's fingerprint is ever printed. It is public, and belongs in release-cert.sha256.
# Android accepts an update only from the key that signed the installed app, so `mint` never replaces a key.
set -euo pipefail
umask 077

item="android/myrgic-release-key"
vault="${COG_VAULT:-cog-vault}"   # cog-node's scripts/cog-vault.py
gh="${GH:-gh}"

die() { echo "release-key: $*" >&2; exit 1; }

# In memory only, and gone when the script ends.
work="$(mktemp -d /dev/shm/release-key.XXXXXX)"
trap 'rm -rf "$work"' EXIT

fingerprint() {
  RELEASE_PASS="$1" openssl pkcs12 -in "$work/key.p12" -passin env:RELEASE_PASS -nokeys 2>/dev/null |
    openssl x509 -outform DER | sha256sum | cut -d' ' -f1
}

# The vault item is one line: password:base64 of the PKCS#12 file.
fetch() {
  "$vault" get "$item" >"$work/item" || die "the vault did not give $item"
  pass="$(cut -d: -f1 "$work/item" | tr -d '\r\n')"
  cut -d: -f2 "$work/item" | base64 -d >"$work/key.p12"
  [[ -n "$pass" && -s "$work/key.p12" ]] || die "$item does not hold a key"
}

case "${1:-}" in
mint)
  # Listed first and into a file: an unreachable vault must not look like an empty one.
  "$vault" list >"$work/names" || die "the vault did not answer"
  ! grep -qF "$item" "$work/names" || die "$item is already in the vault"
  pass="$(openssl rand -hex 32)"
  openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -sha256 -nodes -days 10950 \
    -subj "/CN=Myrgic for Android/O=Myrgic" -keyout "$work/key.pem" -out "$work/cert.pem" 2>/dev/null
  RELEASE_PASS="$pass" openssl pkcs12 -export -name release -inkey "$work/key.pem" -in "$work/cert.pem" \
    -passout env:RELEASE_PASS -out "$work/key.p12"
  made="$(fingerprint "$pass")"
  printf '%s:%s' "$pass" "$(base64 -w0 "$work/key.p12")" |
    "$vault" put "$item" --note "Signs releases of the Myrgic Android app. Losing it means every phone has to reinstall." >/dev/null
  fetch
  [[ "$(fingerprint "$pass")" == "$made" ]] || die "the vault gave back something else than was put in"
  echo "$made"
  ;;
project)
  repo="${2:?usage: release-key.sh project OWNER/REPO}"
  fetch
  base64 -w0 "$work/key.p12" | "$gh" secret set STAGE_KEYSTORE_B64 --repo "$repo" --env release
  printf '%s' "$pass" | "$gh" secret set STAGE_KEYSTORE_PASSWORD --repo "$repo" --env release
  fingerprint "$pass"
  ;;
*)
  die "usage: release-key.sh mint | project OWNER/REPO"
  ;;
esac
