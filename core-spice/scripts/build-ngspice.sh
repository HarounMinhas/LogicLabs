#!/usr/bin/env bash
# Build the pinned shared library + JNI for Linux host or Android (development only).
set -euo pipefail
module="$(cd "$(dirname "$0")/.." && pwd)"
version=47
checksum=894e649651f1838a14095e5a5439e7d3aa63e87ede14d283173fda4fcdef675f
build="${SPICE_BUILD_DIR:-$module/.native-build}"
mkdir -p "$build"
build="$(cd "$build" && pwd)"
command -v flock >/dev/null || { echo "flock required" >&2; exit 1; }
exec 9>"$build/.build.lock"
flock -x 9
export TMPDIR="$build/tmp"
mkdir -p "$TMPDIR"
archive="${NGSPICE_ARCHIVE:-$build/ngspice-$version.tar.gz}"
if [[ ! -f "$archive" ]]; then
    tmp_archive=$(mktemp "$archive.part.XXXXXX")
    trap 'rm -f "$tmp_archive"' EXIT
    curl -fL --proto '=https' --proto-redir '=https' --connect-timeout 20 --max-time 600 "https://downloads.sourceforge.net/project/ngspice/ng-spice-rework/$version/ngspice-$version.tar.gz" -o "$tmp_archive"
    echo "$checksum  $tmp_archive" | sha256sum --check
    mv "$tmp_archive" "$archive"
    trap - EXIT
fi
echo "$checksum  $archive" | sha256sum --check
source="$build/ngspice-$version"
patch_hash="$(sha256sum "$module/third_party/ngspice-47-android.patch" | cut -d" " -f1)"
if [[ -f "$source/.logiclabs-patched" && "$(cat "$source/.logiclabs-patched")" != "$patch_hash" ]]; then
    echo "Source patch changed: use a fresh SPICE_BUILD_DIR, or remove the old build directory." >&2; exit 1
fi
if [[ ! -f "$source/.logiclabs-patched" ]]; then
    if [[ -e "$source" ]]; then echo "Remove incomplete source directory: $source" >&2; exit 1; fi
    stage=$(mktemp -d "$build/.source.XXXXXX")
    trap 'rm -rf "$stage"' EXIT
    tar -xzf "$archive" --strip-components=1 -C "$stage"
    (cd "$stage"; patch -p1 < "$module/third_party/ngspice-47-android.patch")
    printf "%s\n" "$patch_hash" > "$stage/.logiclabs-patched"
    mv "$stage" "$source"
    trap - EXIT
fi

target="${1:-android}"
jobs="${JOBS:-4}"
common=(--with-ngshared --disable-xspice --disable-osdi --disable-klu --disable-openmp --with-readline=no --with-fftw3=no --disable-debug)
if [[ "$target" == host ]]; then
    : "${JAVA_HOME:?Set JAVA_HOME to JDK 17}"
    mkdir -p "$build/host"
    (cd "$build/host"; "$source/configure" "${common[@]}" CFLAGS="-O1 -fPIC"; make -j"$jobs")
    mkdir -p "$build/host-jni"
    g++ -std=c++17 -Wall -Wextra -Werror -fPIC -shared -pthread \
        -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" -I"$source/src/include" \
        "$module/src/main/cpp/spice_jni.cpp" -L"$build/host/src/.libs" -lngspice \
        -Wl,-rpath,"$build/host/src/.libs" -o "$build/host-jni/liblogiclabs_spice.so"
    for fault in 0 1 2 3 4 5 6; do
        g++ -std=c++17 -Wall -Wextra -Werror -fPIE -pie -DLOGICLABS_TEST_FAULT="$fault" \
            -I"$source/src/include" "$module/src/main/cpp/spice_worker.cpp" \
            -L"$build/host/src/.libs" -lngspice -Wl,-rpath,"$build/host/src/.libs" \
            -o "$build/host-jni/worker-$fault"
    done
    echo "Host JNI: $build/host-jni"
    exit
fi
[[ "$target" == android ]] || { echo "Use host or android" >&2; exit 2; }
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to NDK 27.2.12479018}"
grep -q 'Pkg.Revision = 27.2.12479018' "$ANDROID_NDK_HOME/source.properties" || {
    echo "Expected Android NDK r27c (27.2.12479018)" >&2; exit 2;
}
bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
sysroot="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/sysroot"
mkdir -p "$build/android-compat"
# Android pthread functions live in libc. An empty archive lets the upstream
# configure probe for -lpthread succeed without shipping an extra runtime.
"$bin/llvm-ar" rcs "$build/android-compat/libpthread.a"
for abi in arm64-v8a x86_64; do
    case "$abi" in arm64-v8a) triple=aarch64-linux-android;; x86_64) triple=x86_64-linux-android;; esac
    work="$build/$abi"
    mkdir -p "$work"
    (
        export CC="$bin/${triple}26-clang" CXX="$bin/${triple}26-clang++"
        export AR="$bin/llvm-ar" RANLIB="$bin/llvm-ranlib" STRIP="$bin/llvm-strip"
        cd "$work"
        "$source/configure" --host="$triple" --build=x86_64-pc-linux-gnu "${common[@]}" \
            CFLAGS="-O1 -fPIC" LDFLAGS="-L$build/android-compat -Wl,-z,max-page-size=16384"
        grep -q '^#define HAVE_LIBPTHREAD 1' src/include/ngspice/config.h
        # Android packages unversioned .so names; do not emit a .so.0 SONAME.
        sed -i 's/-version-info $(LT_NGSPICE_CURRENT):$(LT_NGSPICE_REVISION):$(LT_NGSPICE_AGE)/-avoid-version/' src/Makefile
        make -j"$jobs"
        dist="$module/src/main/jniLibs/$abi"
        mkdir -p "$dist"
        cp src/.libs/libngspice.so "$dist/"
        cp "$sysroot/usr/lib/$triple/libc++_shared.so" "$dist/"
        "$CXX" -std=c++17 -Wall -Wextra -Werror -shared -fPIC -pthread \
            -I"$source/src/include" "$module/src/main/cpp/spice_jni.cpp" \
            -L"$dist" -lngspice -Wl,-z,max-page-size=16384 -Wl,-soname,liblogiclabs_spice.so \
            -o "$dist/liblogiclabs_spice.so"
        "$CXX" -std=c++17 -Wall -Wextra -Werror -fPIE -pie -I"$source/src/include" \
            "$module/src/main/cpp/spice_worker.cpp" -L"$dist" -lngspice \
            -Wl,-z,max-page-size=16384 -Wl,-rpath,'$ORIGIN' -o "$dist/liblogiclabs_worker.so"
        for lib in "$dist"/*.so; do
            "$bin/llvm-readelf" -h -d -lW "$lib"
        done
    )
done
# The APK must retain the notices for the exact distributed source/runtime.
notices="$module/src/main/assets/logiclabs-native-licenses"
mkdir -p "$notices"
cp "$source/COPYING" "$notices/ngspice-47-COPYING.txt"
cp "$source/AUTHORS" "$notices/ngspice-47-AUTHORS.txt"
cp "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/NOTICE" "$notices/ndk-r27c-LLVM-NOTICE.txt"
