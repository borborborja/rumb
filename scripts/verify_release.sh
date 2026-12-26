#!/usr/bin/env bash
# Verify the built files themselves before they may reach a GitHub Release.
set -euo pipefail

tools="$ANDROID_HOME/build-tools/35.0.0"
certificate=ae63a9d06c558a74e039bb5b1c86b0b14ccc684e9c57cbaad971696ae23eb4fd
name=$(sed -nE 's/^[[:space:]]*versionName = "([0-9]+\.[0-9]+\.[0-9]+)".*/\1/p' app/build.gradle.kts)
code=$(sed -nE 's/^[[:space:]]*versionCode = ([0-9]+)$/\1/p' app/build.gradle.kts)
test -n "$name" && test -n "$code" || exit 1
tag="v$name"
if [[ "${GITHUB_REF_TYPE:-}" == tag && "${GITHUB_REF_NAME:-}" != "$tag" ]]; then
    echo "L'etiqueta no coincideix amb la versió de l'aplicació" >&2
    exit 1
fi

verify_apk() {
    local apk=$1 expected_code=$2 min_sdk=$3 device=$4 metadata signatures actual
    signatures=$("$tools/apksigner" verify --print-certs "$apk")
    actual=$(sed -nE 's/^Signer #[0-9]+ certificate SHA-256 digest: (.*)$/\1/p' <<<"$signatures")
    if [[ "$actual" != "$certificate" ]]; then
        echo "Certificat de publicació incorrecte: $apk" >&2
        exit 1
    fi
    metadata=$("$tools/aapt" dump badging "$apk")
    grep -Fq "package: name='cat.rumb.app' versionCode='$expected_code' versionName='$name'" <<<"$metadata"
    grep -Fqx "sdkVersion:'$min_sdk'" <<<"$metadata"
    grep -Fqx "targetSdkVersion:'36'" <<<"$metadata"
    if grep -Fq "uses-feature: name='android.hardware.type.watch'" <<<"$metadata"; then
        test "$device" = watch
    else
        test "$device" = phone
    fi
    echo "$device: cat.rumb.app $name ($expected_code) · $actual"
}

phone=app/build/outputs/apk/github/release/app-github-release.apk
watch=wear/build/outputs/apk/release/wear-release.apk
verify_apk "$phone" "$code" 26 phone
verify_apk "$watch" "$((1000000+code))" 30 watch
mkdir -p dist
cp "$phone" "dist/Rumb-$tag.apk"
cp "$watch" "dist/WearOS-Rumb-$tag.apk"
(cd dist && sha256sum "Rumb-$tag.apk" "WearOS-Rumb-$tag.apk" > SHA256SUMS)
