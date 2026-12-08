#!/usr/bin/env bash
set -euo pipefail
set +x
umask 077

if [[ "$#" -ne 2 ]]; then
  echo 'Usage: sign-personal-apk.sh INPUT.apk OUTPUT.apk' >&2
  exit 2
fi
input=$1
output=$2
[[ -s "$input" && ! -e "$output" ]] || { echo 'Invalid input or existing output APK' >&2; exit 1; }
: "${YAMMI_SIGNING_KEYSTORE_B64:?Set the keystore secret}"
: "${YAMMI_SIGNING_PASSWORD:?Set the signing password secret}"
: "${YAMMI_SIGNING_CERT_SHA256:?Set the expected signing certificate fingerprint}"
expected=${YAMMI_SIGNING_CERT_SHA256,,}
[[ "$expected" =~ ^[0-9a-f]{64}$ ]] || { echo 'Invalid certificate fingerprint' >&2; exit 1; }
signer="${ANDROID_HOME:?Android SDK is required}/build-tools/36.0.0/lib/apksigner.jar"
test -f "$signer"
work=$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/yammi-sign.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
printf '%s' "$YAMMI_SIGNING_KEYSTORE_B64" | base64 --decode > "$work/key.p12"
unset YAMMI_SIGNING_KEYSTORE_B64
java -jar "$signer" sign --ks "$work/key.p12" --ks-type PKCS12 --ks-key-alias yammi \
  --ks-pass env:YAMMI_SIGNING_PASSWORD --key-pass env:YAMMI_SIGNING_PASSWORD \
  --out "$work/signed.apk" "$input"
unset YAMMI_SIGNING_PASSWORD
java -jar "$signer" verify --verbose --print-certs "$work/signed.apk" > "$work/signature.txt"
grep -Eq '^Verified using v[23].*scheme.*: true$' "$work/signature.txt"
grep -Eq '^Number of signers: 1$' "$work/signature.txt"
if grep -Eiq '^Signer #1 certificate DN:.*CN=Android Debug([, ]|$)' "$work/signature.txt"; then
  echo 'Debug signing certificate is not allowed' >&2
  exit 1
fi
actual=$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' "$work/signature.txt")
[[ "$actual" == "$expected" ]] || { echo 'Signing certificate fingerprint mismatch' >&2; exit 1; }
mkdir -p "$(dirname "$output")"
mv -- "$work/signed.apk" "$output"
printf 'APK signature verified: %s\n' "$actual"
