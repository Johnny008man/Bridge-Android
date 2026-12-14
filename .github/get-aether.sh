#!/usr/bin/env bash
# Puts Aether (Free WARP, AGPL-3.0, github.com/CluvexStudio/Aether) and the Psiphon client it
# carries (GPL-3.0) in app/src/main/jniLibs as libaether.so and libpsiphon.so, from Aether's
# official Android builds, checked against known hashes. Android runs programs only from the
# app's library folder, so they go there under a library's name, like Xray. Their licenses go
# in the APK's assets. Aether's Android builds need Android 10; Bridge offers WARP from there.
set -euo pipefail
version=2.5.0
jni=app/src/main/jniLibs
licenses=app/src/main/assets/licenses
tmp=$(mktemp -d)
while read -r abi file sha; do
  curl -fsSL -o "$tmp/$file" "https://github.com/CluvexStudio/Aether/releases/download/v$version/$file"
  echo "$sha  $tmp/$file" | sha256sum -c -
  rm -rf "$tmp/x" && mkdir "$tmp/x"
  tar xzf "$tmp/$file" -C "$tmp/x" aether pt/psiphon-tunnel-core LICENSES
  mkdir -p "$jni/$abi" "$licenses"
  install -m 755 "$tmp/x/aether" "$jni/$abi/libaether.so"
  install -m 755 "$tmp/x/pt/psiphon-tunnel-core" "$jni/$abi/libpsiphon.so"
  for l in aether-LICENSE.txt THIRD-PARTY-NOTICES.txt psiphon-tunnel-core-LICENSE.txt psiphon-tunnel-core-THIRD-PARTY-NOTICES.txt; do
    cp "$tmp/x/LICENSES/$l" "$licenses/$l"
  done
done <<EOF
arm64-v8a aether-android-arm64.tar.gz 24e5ada7cab528da4c876c6686c3b67f3500a70e4a146139f18a620800c12c5f
armeabi-v7a aether-android-armv7.tar.gz 15b30531c8357da2181f693cd4d5cc99f17db03b1b8c0f1f3493b41e73ea4581
x86_64 aether-android-x86_64.tar.gz 5e821701ff77fb083f36101e3a7ed8417a38c407e204e5ff4b270c08221652df
EOF
echo "Aether $version (github.com/CluvexStudio/Aether/releases/tag/v$version), unmodified" > "$licenses/AETHER-SOURCE.txt"
rm -rf "$tmp"
ls -l "$jni"/*/libaether.so "$jni"/*/libpsiphon.so
