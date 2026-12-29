#!/usr/bin/env bash
# Sign test copies only. Never change the unsigned release artifact.
set -euo pipefail

tools="${ANDROID_HOME:?}/build-tools/35.0.0"
work="${RUNNER_TEMP:?}"
apk=app/build/outputs/apk/release/app-release-unsigned.apk
previous="$work/baseline/$apk"

read_version() {
  local info pattern
  info=$("$tools/aapt2" dump badging "$1")
  pattern="^package: name='app\.jiujian' versionCode='([0-9]+)' versionName='([0-9]+\.[0-9]+\.[0-9]+)'"
  if [[ ! $info =~ $pattern ]]; then
    echo "Expected a Jiujian release APK with a three-part version" >&2
    exit 1
  fi
  code=${BASH_REMATCH[1]}
  version=${BASH_REMATCH[2]}
}

read_version "$previous"
old_code=$code
old_version=$version
read_version "$apk"
echo "Checking $old_version ($old_code) -> $version ($code)"
if (( code <= old_code )) || [[ $old_version == "$version" ]] ||
   ! printf '%s\n' "$old_version" "$version" | sort -V -C; then
  echo "Both versionName and versionCode must increase" >&2
  exit 1
fi

key="$work/emulator.p12"
trap 'rm -f "$key"' EXIT
TEST_STORE_PASS=$(openssl rand -hex 24)
export TEST_STORE_PASS
echo "::add-mask::$TEST_STORE_PASS"
keytool -genkeypair -storetype PKCS12 -keystore "$key" -storepass:env TEST_STORE_PASS \
  -alias test -keyalg RSA -keysize 2048 -validity 2 -dname "CN=Disposable emulator"

sign_copy() {
  "$tools/apksigner" sign --ks "$key" --ks-pass env:TEST_STORE_PASS --out "$2" "$1"
  "$tools/apksigner" verify "$2"
}

sign_copy "$previous" "$work/baseline.apk"
sign_copy "$apk" "$work/candidate.apk"
