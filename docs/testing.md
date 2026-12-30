# Verification and scientific regression tests

A PASS requires actual execution. A compiled instrumentation APK is not an
Android runtime PASS; historical results are not current results. See
[development status](development-status.md) for the latest results.

## Validation timing

DEVELOPMENT: focused tests and necessary compilation only. Defer unrelated full
APK/native/device checks and record NOT RUN or BLOCKED. INTEGRATION: before
merge to main, execute all applicable mandatory gates on the exact candidate,
fix failures on the feature branch and revalidate. Do not merge on failed or
blocked mandatory gates. See AGENTS.md and release-checklist.md.

## Lightweight JVM development

Run `bash scripts/test-jvm.sh :core-circuit:test` or
`bash scripts/test-jvm.sh :core-digital:test` (optional Gradle test filters).
With no arguments both modules run. The standalone settings reuse the canonical
module scripts and version catalog, without Android plugin resolution.
Root integration tests remain mandatory. Standalone outputs are isolated under jvm-build/build. Avoid concurrent builds
in the same checkout while editing shared sources.

For concise Gradle output use `bash scripts/gradle-compact.sh <tasks>`.
Full logs remain under ignored .gradle/logiclabs-logs; completed logs older than
14 days are removed on the next invocation. Exit codes are preserved.
Gradle workers default to the resource-aware JOBS value; override with GRADLE_WORKERS.
Inspect JUnit XML for test evidence; do not treat a successful command alone
as proof that all acceptance tests ran.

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
before JNI. Restricted `.SUBCKT`/`.ENDS` calls compile to generated
`LL_SUBCKT_*` definitions; host JNI and isolated worker checks cover an
imported subcircuit divider against the analytical endpoint. Add host and
device checks for nonlinear circuits, native cleanup, cancellation, broader
model imports and repeated simulations before release.

## 2026-12-25 verification

See the [development status](development-status.md) for the exact revision.
The Gradle JUnit XML recorded 351 total tests, 339 passing, 12 skipped
(native variable unset), and zero failures/errors. All 12 host JNI tests
passed separately with the freshly compiled native engine; these same
tests are already represented in the Gradle total. Do not add them twice.
The debug app compiled and packaged successfully. APK integrity, v2 debug
signature, 16 KiB ZIP alignment and 16 KiB ELF LOAD alignment for all
packaged native libraries were verified. Connected Android tests remain
NOT RUN, so this does not establish Android JNI runtime correctness.

A dedicated required Gradle JNI rerun then passed all 12 tests (zero skips),
so all 351 distinct Gradle tests passed across the two invocations.

Final offline Gradle verification after the theme and haptic manifest
corrections succeeded, with unchanged test tasks up-to-date and app tests
re-executed. Aggregate XML: 351 tests, zero failures/errors/skips. All
current module lint reports have zero errors (warnings remain), and both
debug and instrumentation APK builds pass. Android runtime NOT RUN.
