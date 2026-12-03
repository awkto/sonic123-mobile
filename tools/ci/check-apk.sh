#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Verify an APK's signature and show its package, version and signing certificate.
# With RELEASE_CERT_SHA256 set: a tag build (GITHUB_REF_TYPE=tag) that was signed with the release secrets
# (S123_SIGNED=1, or S123_SIGNED unset) must be signed with that certificate; other builds (a fork without the
# secrets: S123_SIGNED=0) only say which key signed them.
#   tools/ci/check-apk.sh app.apk
set -euo pipefail
APK=$1
BT=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -n1)
"$BT/aapt2" dump badging "$APK" | grep -E "^package|^native-code" || true
certs=$("$BT/apksigner" verify --print-certs "$APK" 2>&1)
grep -iE "digest|verif|signer" <<<"$certs" | grep -v "^WARNING" || true
# "Signer #1 certificate SHA-256 digest: ..." (the line's prefix differs between apksigner versions)
sha=$(grep -m1 -oiE 'certificate SHA-256 digest: [0-9a-f]+' <<<"$certs" | awk '{print $NF}' || true)
echo "signer SHA-256: $sha"
if [[ -n "${RELEASE_CERT_SHA256:-}" ]]; then
    if [[ "$sha" == "$RELEASE_CERT_SHA256" ]]; then
        echo "signed with the release key"
    elif [[ "${GITHUB_REF_TYPE:-}" == tag && "${S123_SIGNED:-1}" == 1 ]]; then
        echo "::error::$APK is not signed with the release key"; exit 1
    else
        echo "::warning::$APK is not signed with the release key (debug key?)"
    fi
fi
