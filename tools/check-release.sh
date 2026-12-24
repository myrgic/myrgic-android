#!/usr/bin/env bash
# check-release.sh APK VERSION: refuses an APK that a phone with the app installed would refuse too.
set -euo pipefail
apk="$1" version="$2"
here="$(cd "$(dirname "$0")/.." && pwd)"
tools="$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -1)"

want="$(tr -d ' \n' <"$here/release-cert.sha256")"
[[ "$want" =~ ^[0-9a-f]{64}$ ]] || { echo "release-cert.sha256 does not hold a fingerprint" >&2; exit 1; }
signers="$("$tools/apksigner" verify --min-sdk-version 26 --print-certs "$apk" | sed -n 's/.*certificate SHA-256 digest: //p' | sort -u)"
[[ "$signers" == "$want" ]] || { echo "signed with another key: $signers" >&2; exit 1; }

badging="$("$tools/aapt2" dump badging "$apk")"
grep -qF "package: name='com.myrgic.stage' " <<<"$badging" || { echo "not this app" >&2; exit 1; }
grep -qF " versionName='$version' " <<<"$badging" || { echo "not version $version" >&2; exit 1; }
if grep -q '^application-debuggable' <<<"$badging"; then echo "a debug build" >&2; exit 1; fi
echo "$apk is $version, signed with the release key"
