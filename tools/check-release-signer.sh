#!/usr/bin/env bash
# Lists the signer of a release APK and fails when the APK is signed with the
# old repository certificate, with a debug key, or with any key other than the
# release key in docs/RELEASE_SIGNING.md.
#
# Usage: tools/check-release-signer.sh path/to/app-release.apk
set -euo pipefail

# The key that used to live in the repository (app/debug.keystore). It is public,
# so nothing signed with it may ship again.
OLD_SUBJECT="CN=FortniteCloudSync, OU=Dev, O=FortniteCloudSync, L=NA, ST=NA, C=US"
OLD_SHA256="4A:A3:E3:F4:73:88:5C:2B:68:D2:4A:60:37:2D:70:FA:4C:0F:81:62:5C:B1:28:00:FC:A7:2A:3C:83:0D:5F:C3"

# The one release key. After a rotation, update this value and the doc.
EXPECTED_SHA256="65:B6:EA:BF:46:F3:2D:1A:B5:83:99:7D:53:AE:D3:B8:C7:A2:BD:A7:97:EC:63:5E:C1:DE:44:C1:2B:57:ED:48"

APK="${1:-}"
if [ -z "$APK" ] || [ ! -f "$APK" ]; then
  echo "::error::No APK to check. Usage: tools/check-release-signer.sh path/to/app-release.apk"
  exit 1
fi

# apksigner reads the signature that Android reads. It ships with build-tools.
APKSIGNER=""
for dir in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}"; do
  if [ -n "$dir" ] && [ -d "$dir/build-tools" ]; then
    candidate="$(ls -1d "$dir"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1 || true)"
    if [ -n "$candidate" ]; then APKSIGNER="$candidate"; break; fi
  fi
done
if [ -z "$APKSIGNER" ]; then
  APKSIGNER="$(command -v apksigner || true)"
fi
if [ -z "$APKSIGNER" ]; then
  echo "::error::apksigner not found. Set ANDROID_HOME to an Android SDK with build-tools."
  exit 1
fi

# Read the certificate. The label in front of the DN and the digest has changed
# between build-tools versions ("Signer #1 certificate DN:", "Signer
# (minSdkVersion 24) #1 certificate DN:", ...), so match the words, not the
# prefix, and keep the reader's own words for the failure message.
set +e
READER_OUTPUT="$("$APKSIGNER" verify --print-certs "$APK" 2>&1)"
READER_STATUS=$?
set -e
if [ "$READER_STATUS" -ne 0 ] || printf '%s\n' "$READER_OUTPUT" | grep -q 'DOES NOT VERIFY'; then
  echo "::error::$APK did not verify (apksigner exit $READER_STATUS)."
  printf '%s\n' "$READER_OUTPUT" | head -10 | while IFS= read -r line; do
    echo "::error::reader said: $line"
  done
  echo "::error::reader was: $APKSIGNER"
  exit 1
fi
SUBJECT="$(printf '%s\n' "$READER_OUTPUT" | sed -n 's/.*certificate DN: //p' | head -1)"
DIGEST="$(printf '%s\n' "$READER_OUTPUT" | sed -n 's/.*certificate SHA-256 digest: //p' | head -1)"
SIGNERS="$(printf '%s\n' "$READER_OUTPUT" | grep -c 'certificate DN:' || true)"

if [ -z "$SUBJECT" ] || [ -z "$DIGEST" ]; then
  echo "::error::$APK has no signature that Android can read."
  printf '%s\n' "$READER_OUTPUT" | head -10 | while IFS= read -r line; do
    echo "::error::reader said: $line"
  done
  echo "::error::reader was: $APKSIGNER"
  exit 1
fi

# Compare with no spaces or colons and one letter case, so the forms from
# different tools match.
norm() { printf '%s' "$1" | tr -d ' :' | tr '[:upper:]' '[:lower:]'; }
SUBJECT_NORM="$(norm "$SUBJECT")"
DIGEST_NORM="$(norm "$DIGEST")"

echo "APK:        $APK"
echo "Signer:     $SUBJECT"
echo "SHA-256:    $DIGEST"
echo "Signers:    $SIGNERS"

if [ "$SIGNERS" != "1" ]; then
  echo "::error::$APK has $SIGNERS signers; a release APK must have exactly one."
  exit 1
fi

case "$SUBJECT_NORM" in
  cn=androiddebug*)
    echo "::error::Signed with an Android debug key ($SUBJECT). A release must never ship like this."
    exit 1
    ;;
esac

if [ "$SUBJECT_NORM" = "$(norm "$OLD_SUBJECT")" ] || [ "$DIGEST_NORM" = "$(norm "$OLD_SHA256")" ]; then
  echo "::error::Signed with the OLD repository key ($SUBJECT). That key is public; do not publish this APK."
  exit 1
fi

if [ "$DIGEST_NORM" != "$(norm "$EXPECTED_SHA256")" ]; then
  echo "::error::Signed with an unknown key ($DIGEST)."
  echo "Expected $EXPECTED_SHA256. If the key was rotated on purpose, update this script and docs/RELEASE_SIGNING.md."
  exit 1
fi

echo "OK: the release APK is signed with the release key in docs/RELEASE_SIGNING.md."
