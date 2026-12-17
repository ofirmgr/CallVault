#!/usr/bin/env bash
# Install the NDK and CMake versions pinned by app/build.gradle.kts of the checked-out source (cwd).
set -euo pipefail
ndk="$(sed -n 's/^ *ndkVersion *= *"\([^"]*\)".*/\1/p' app/build.gradle.kts | head -1)"
cmake="$(grep -A3 'cmake *{' app/build.gradle.kts | sed -n 's/^ *version *= *"\([^"]*\)".*/\1/p' | head -1)"
pkgs=()
[ -n "$ndk" ] && [ ! -d "$ANDROID_HOME/ndk/$ndk" ] && pkgs+=("ndk;$ndk")
[ -n "$cmake" ] && [ ! -d "$ANDROID_HOME/cmake/$cmake" ] && pkgs+=("cmake;$cmake")
if [ ${#pkgs[@]} -gt 0 ]; then
  echo "Installing ${pkgs[*]}"
  yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --install "${pkgs[@]}" > /dev/null
else
  echo "NDK ${ndk:-?} / CMake ${cmake:-?} already present"
fi
