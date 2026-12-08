#!/usr/bin/env bash
# INF-07: release gate for the debug APK. CI runs it on the exact file it is about to publish to
# debug-latest and publishes nothing if any check fails. Usage: check_apk.sh <apk>
# Needs ANDROID_HOME with build-tools (apksigner, aapt2, zipalign). Writes a short report to apk-check.md.
set -uo pipefail

APK="${1:?usage: check_apk.sh <apk>}"
BT=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)
# SHA-256 of the certificate in keystore/vedit-debug.keystore. Every build must carry it, or the
# phone refuses the update (CLAUDE.md: never switch keys without the owner's approval).
CERT_SHA256="c64d5d276ae2c597eeaed9d30091caec748990e1dbdec609e98ba94efd3aad7f"
PACKAGE="com.vedit.studio"
MIN_SDK="35"

fail=0
report=()
ok()  { echo "OK   $1"; report+=("- ✅ $1"); }
bad() { echo "::error::APK check failed: $1"; report+=("- ❌ $1"); fail=1; }

[ -s "$APK" ] || { echo "::error::$APK is missing or empty"; exit 1; }

# 1. Zip integrity: every entry's CRC matches.
if unzip -tq "$APK" > zip-test.txt 2>&1; then ok "zip integrity (all CRCs match)"; else cat zip-test.txt; bad "zip integrity"; fi

# 2. Signature: verifies, v2 or v3, exactly one signer, the project's certificate.
"$BT/apksigner" verify --verbose --print-certs "$APK" > apksigner.txt 2>&1; rc=$?
cat apksigner.txt
if [ $rc -ne 0 ] || ! grep -qx "Verifies" apksigner.txt; then
  bad "apksigner verify (exit $rc)"
else
  schemes=$(grep -E "^Verified using v[0-9.]+ scheme" apksigner.txt | grep -E ": true$" | sed -E 's/^Verified using (v[0-9.]+) scheme.*/\1/' | tr '\n' ' ')
  if grep -qE "^Verified using v(2|3) scheme .*: true$" apksigner.txt; then ok "apksigner verify: schemes ${schemes}"; else bad "no v2 or v3 signature (schemes: ${schemes:-none})"; fi
  if grep -qx "Number of signers: 1" apksigner.txt; then ok "one signer"; else bad "expected exactly one signer"; fi
  digests=$(grep -E "certificate SHA-256 digest: " apksigner.txt | sed -E 's/.*digest: //' | sort -u)
  if [ "$digests" = "$CERT_SHA256" ]; then
    ok "signed with the project debug certificate (${CERT_SHA256:0:16}…)"
  else
    bad "certificate SHA-256 is not the project debug key's ${CERT_SHA256}"
  fi
fi

# 3. Badging: the package parses, with the expected name and minSdk.
"$BT/aapt2" dump badging "$APK" > badging.txt 2>&1; rc=$?
if [ $rc -ne 0 ]; then
  cat badging.txt; bad "aapt2 dump badging (exit $rc)"
else
  head -3 badging.txt
  if grep -q "^package: name='${PACKAGE}' " badging.txt; then ok "badging: $(head -1 badging.txt | grep -oE "versionCode='[0-9]+' versionName='[^']*'")"; else bad "package name is not ${PACKAGE}"; fi
  if grep -qx "minSdkVersion:'${MIN_SDK}'" badging.txt; then ok "minSdkVersion ${MIN_SDK}"; else bad "minSdkVersion is not ${MIN_SDK}"; fi
  if grep -qi "testOnly" badging.txt; then bad "badging reports testOnly"; fi
fi

# 4. Manifest: android:testOnly must be absent (a testOnly APK can't be installed from a browser).
"$BT/aapt2" dump xmltree --file AndroidManifest.xml "$APK" > manifest-tree.txt 2>&1; rc=$?
if [ $rc -ne 0 ]; then
  cat manifest-tree.txt; bad "aapt2 dump xmltree AndroidManifest.xml (exit $rc)"
elif grep -q "testOnly" manifest-tree.txt; then
  grep "testOnly" manifest-tree.txt; bad "manifest contains android:testOnly"
else
  ok "manifest has no android:testOnly"
fi

# 5. Alignment: 4-byte zip alignment, and 16 KB pages for uncompressed native libraries.
"$BT/zipalign" -c -P 16 -v 4 "$APK" > zipalign.txt 2>&1; rc=$?
tail -1 zipalign.txt
if [ $rc -eq 0 ]; then ok "zipalign -c -P 16 4"; else grep -v "(OK" zipalign.txt | head -20; bad "zipalign -c -P 16 4 (exit $rc)"; fi

{
  echo "**APK checks:** $([ $fail -eq 0 ] && echo passed || echo FAILED)"
  echo
  printf '%s\n' "${report[@]}"
} > apk-check.md
cat apk-check.md
exit $fail
