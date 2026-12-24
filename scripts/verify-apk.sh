#!/usr/bin/env bash
set -euo pipefail
variant="${1:?Provide debug or release}"
[[ "$variant" == debug || "$variant" == release ]] || exit 2
if [[ -n "${ANDROID_HOME:-}" ]]; then
  PATH="$ANDROID_HOME/build-tools/36.0.0:$PATH"
fi
cd "app/build/outputs/apk/$variant"
badging="$(aapt2 dump badging AndDive.apk)"
grep -Fq "package: name='tech.agnisystems.anddive' versionCode='36' versionName='0.0.1'" <<<"$badging"
signer="$(apksigner verify --print-certs AndDive.apk)"
if [[ "$variant" == release ]]; then
  # Public certificate shared by the Icon and Gold Icon reference APKs.
  expected=ea47cd4378842bfa7a14e3f2b3f30a7eb6fb90d7ac5a0b6e3998df584e9bb70a
  actual="$(awk '/certificate SHA-256 digest:/ {print $NF}' <<<"$signer" | sort -u)"
  [[ "$actual" == "$expected" ]] || { echo "Unexpected release certificate" >&2; exit 1; }
fi
sha256sum AndDive.apk | tee SHA256SUMS.txt
