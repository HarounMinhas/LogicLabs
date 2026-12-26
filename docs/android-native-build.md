# Local Android native build

Use Linux x86_64, JDK 17, Android SDK platform 35, Gradle wrapper 8.14,
build-tools 34.0.0 (AGP 8.5.2 default) and 35.0.0, NDK **27.2.12479018** (r27c),
GNU Make, patch, GCC/G++, curl, tar and sha256sum. No cloud API or Actions.
CMake 3.22.1 and Ninja are optional for development; the ngspice release
uses its own Autotools configure/Makefiles and the JNI script uses NDK clang.
ABI targets: arm64-v8a and x86_64, min SDK 26, 16 KB aligned ELF segments.
The native source archive and output binaries are deliberately not committed.

```sh
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
# Fetch and verify source, apply the pinned patch, then compile both Android ABIs.
bash core-spice/scripts/build-ngspice.sh android
bash gradlew --no-daemon :core-circuit:test :core-digital:test \
  :core-bridge:testDebugUnitTest :core-data:testDebugUnitTest \
  :feature-breadboard:testDebugUnitTest :app:assembleDebug
```

Source acquisition is a development-time network operation only. An existing
archive can be passed via `NGSPICE_ARCHIVE`; the checksum is verified regardless.
If building without the libraries, the original app remains usable but the
SPICE analysis dialog explicitly reports unavailable. Build native libraries
before creating a SPICE-capable APK. APK packaging, zip alignment, actual
device loading, and license-display access must be verified before release.

Host native verification:
```sh
bash core-spice/scripts/build-ngspice.sh host
export LOGICLABS_HOST_JNI="$PWD/core-spice/.native-build/host-jni"
bash gradlew --no-daemon :core-spice:testDebugUnitTest
```
The environment variable makes native absence a test failure, not a skip.
Without it native tests on a plain JVM are skipped if the host library is absent.

On Android check `unzip -l app/build/outputs/apk/debug/app-debug.apk` for all
three libraries per ABI, and run `zipalign -c -P 16 4` on the APK.
The Linux host tests do not establish device runtime correctness.

The same commands also build the [disposable worker](adr-spice-isolation.md).
Host JNI output contains worker-0 and three fault fixtures. Only the production
PIE named liblogiclabs_worker.so goes into each Android ABI directory. Verify
its interpreter, $ORIGIN RUNPATH, NEEDED closure and 16 KiB LOAD alignment.
The app uses legacy JNI packaging for install-time extraction. Verify
android:extractNativeLibs, then run the installed-worker smoke test on device.
