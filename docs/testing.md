# Verification and scientific regression tests

A PASS requires actual execution. A compiled instrumentation APK is not an
Android runtime PASS; historical results are not current results. See
[development status](development-status.md) for the latest results.

## Local build and validation

Use JDK 17, SDK 35, build-tools 34/35 and NDK r27c; see
[Android native build](android-native-build.md). Do not use any GitHub Actions
while quota is paused.

```sh
bash core-spice/scripts/build-ngspice.sh host
export LOGICLABS_HOST_JNI="$PWD/core-spice/.native-build/host-jni"
bash core-spice/scripts/build-ngspice.sh android
bash gradlew --no-daemon :core-circuit:test :core-digital:test testDebugUnitTest
bash gradlew --no-daemon :app:assembleDebug lintDebug :app:assembleDebugAndroidTest
adb devices
bash gradlew --no-daemon connectedDebugAndroidTest
```

Set LOGICLABS_HOST_JNI to require native tests, not silently skip them.
Inspect all JUnit XML results and report actual counts, failures and skips.
Without an Android runtime, connected tests remain NOT RUN.

When Android plugin resolution is unavailable, the pure JVM modules and
persistence codecs can also be compiled using Kotlin 2.0.21, Java 17,
coroutines 1.8.1, serialization 1.7.1 with the Kotlin serialization compiler
plugin, SLF4J 2.0.13 and JUnit 4.13.2. This excludes Android-dependent
repositories and Compose tests. Use trusted TLS and explicit local proxy
configuration as needed; do not turn off certificate validation.

## Scientific checks

| Test | Reference |
|---|---|
| Ohm's law | 5 V / 1 kΩ = 5 mA |
| Symmetric divider | 10 V input, two 1 kΩ: 5 V midpoint |
| RC charge/discharge | At t = RC: 5(1 − e⁻¹) / 5e⁻¹ V |
| RL | At t = L/R: 1 − e⁻¹ of final current |
| RC AC cutoff | fc = 1/(2πRC), magnitude 1/√2, approximately −3.01 dB |
| Adaptive trace power | Exact product of linear interpolants; signed energy = mean power × duration |

Generic diode/LED/transistor models are not datasheet-calibrated. Verify
against model-specific numerical references, not an assumed constant Vf.
The current compiler and importer reject unsupported directives and components
before JNI. Add host and device checks for nonlinear circuits, native cleanup,
cancellation, model imports and repeated simulations before release.
