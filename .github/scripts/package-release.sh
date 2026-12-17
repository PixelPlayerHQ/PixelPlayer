set -euo pipefail

tools=$1
version=$2
code=$3
: "${RELEASE_KEYSTORE_B64:?Missing release keystore}"
: "${RELEASE_STORE_PASSWORD:?Missing store password}"
: "${RELEASE_KEY_ALIAS:?Missing signing alias}"
: "${RELEASE_KEY_PASSWORD:?Missing key password}"
: "${RELEASE_CERT_SHA256:?Missing expected signing fingerprint}"

umask 077
keystore=$(mktemp)
trap 'rm -f "$keystore"' EXIT
printf '%s' "$RELEASE_KEYSTORE_B64" | base64 -d > "$keystore"
unset RELEASE_KEYSTORE_B64
expected=$(printf '%s' "$RELEASE_CERT_SHA256" | tr -d ':' | tr '[:upper:]' '[:lower:]')
[[ "$expected" =~ ^[0-9a-f]{64}$ ]]
mkdir release-apks
for abi in arm64-v8a armeabi-v7a; do
  source="app/build/outputs/apk/release/app-$abi-release-unsigned.apk"
  apk="release-apks/PixelPlayer-$version-$code-$abi.apk"
  "$tools/apksigner" sign --ks "$keystore" --ks-key-alias "$RELEASE_KEY_ALIAS" \
    --ks-pass env:RELEASE_STORE_PASSWORD --key-pass env:RELEASE_KEY_PASSWORD \
    --out "$apk" "$source"
  signer=$("$tools/apksigner" verify --print-certs "$apk")
  grep -Fxq "Signer #1 certificate SHA-256 digest: $expected" <<< "$signer"
  metadata=$("$tools/aapt2" dump badging "$apk")
  grep -Fq "package: name='com.pixel.player' versionCode='$code' versionName='$version'" <<< "$metadata"
  grep -Fq "native-code: '$abi'" <<< "$metadata"
done

mapping=app/build/outputs/mapping/release/mapping.txt
test -s "$mapping"
gzip -9 -c "$mapping" > "release-apks/PixelPlayer-$version-mapping.txt.gz"
