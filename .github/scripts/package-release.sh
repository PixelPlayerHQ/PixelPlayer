set -euo pipefail

tools=$1
version=$2
code=$3
: "${RELEASE_KEYSTORE_B64:?Missing release keystore}"
: "${RELEASE_STORE_PASSWORD:?Missing store password}"
: "${RELEASE_KEY_ALIAS:?Missing signing alias}"
: "${RELEASE_KEY_PASSWORD:?Missing key password}"
: "${RELEASE_CERT_SHA256:?Missing expected signing fingerprint}"

fail() {
  echo "::error::$1"
  exit 1
}

umask 077
keystore=$(mktemp)
trap 'rm -f "$keystore"' EXIT
printf '%s' "$RELEASE_KEYSTORE_B64" | base64 -d > "$keystore"
unset RELEASE_KEYSTORE_B64
expected=$(printf '%s' "$RELEASE_CERT_SHA256" | tr -d ':' | tr '[:upper:]' '[:lower:]')
[[ "$expected" =~ ^[0-9a-f]{64}$ ]] || fail "RELEASE_CERT_SHA256 is not a SHA-256 digest."
mkdir release-apks
for abi in arm64-v8a armeabi-v7a; do
  source="app/build/outputs/apk/release/app-$abi-release-unsigned.apk"
  apk="release-apks/PixelPlayer-$version-$code-$abi.apk"
  "$tools/apksigner" sign --ks "$keystore" --ks-key-alias "$RELEASE_KEY_ALIAS" \
    --ks-pass env:RELEASE_STORE_PASSWORD --key-pass env:RELEASE_KEY_PASSWORD \
    --out "$apk" "$source"
  # "Signer #1 certificate …" up to build-tools 36, "V3.0 Signer: certificate …" since 37.
  signers=$("$tools/apksigner" verify --print-certs "$apk" | sed -n 's/^.*certificate SHA-256 digest: //p' | sort -u)
  [[ "$signers" == "$expected" ]] || fail "$apk is signed by '$signers', expected $expected."
  metadata=$("$tools/aapt2" dump badging "$apk")
  grep -Fq "package: name='com.pixel.player' versionCode='$code' versionName='$version'" <<< "$metadata" ||
    fail "$apk has another package or version: $(head -n 1 <<< "$metadata")"
  grep -Fxq "native-code: '$abi'" <<< "$metadata" ||
    fail "$apk is not only for $abi: $(grep '^native-code' <<< "$metadata")"
done

mapping=app/build/outputs/mapping/release/mapping.txt
test -s "$mapping" || fail "$mapping is missing."
gzip -9 -c "$mapping" > "release-apks/PixelPlayer-$version-mapping.txt.gz"
