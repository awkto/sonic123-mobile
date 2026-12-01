#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Verify an APK's signature and show its package, version and signing certificate.
# With RELEASE_CERT_SHA256 set: a tag build (GITHUB_REF_TYPE=tag) must be signed with that certificate,
# other builds only say which key signed them.
#   tools/ci/check-apk.sh app.apk
set -euo pipefail
APK=$1
BT=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -n1)
"$BT/aapt2" dump badging "$APK" | grep -E "^package|^native-code" || true
certs=$("$BT/apksigner" verify --print-certs "$APK")
sha=$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' <<<"$certs")
echo "signer SHA-256: $sha"
if [[ -n "${RELEASE_CERT_SHA256:-}" ]]; then
    if [[ "$sha" == "$RELEASE_CERT_SHA256" ]]; then
        echo "signed with the release key"
    elif [[ "${GITHUB_REF_TYPE:-}" == tag ]]; then
        echo "::error::$APK is not signed with the release key"; exit 1
    else
        echo "::warning::$APK is not signed with the release key (debug key?)"
    fi
fi
