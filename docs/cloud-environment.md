# Cloud environment

Use Linux x86_64 with JDK 17 and the repository Gradle wrapper (8.14).
Android requires SDK 35, build-tools 34.0.0 and 35.0.0; native work also
requires NDK 27.2.12479018. See [native build](android-native-build.md).

## Development-first default

Do not provision the full native/Android environment for every feature task.
Select capabilities on demand; use the setup and smoke scripts only when needed.
Full integration provisioning is required before merge validation, not at every
session start. See AGENTS.md for the authoritative operating modes.

## Cloud setup phase

Provision trusted Android command-line tools in the cloud image and accept
applicable SDK licenses through the environment owner before unattended setup.
Configure persistent JAVA_HOME (JDK 17), ANDROID_HOME and GRADLE_USER_HOME
in the cloud settings. Keep SDK and Gradle caches between sessions where supported.
Do not cache credentials or disable TLS. Setup reuses a valid JDK 17 or installs the pinned, checksum-verified Temurin JDK in an agent-writable tools directory without privileged commands. Missing native utilities must already be installed.

Run from repository root in the cloud setup phase:

```sh
bash scripts/setup-cloud.sh native
```

Use android for Android-only work or jvm for rootless JDK recovery. By default the JDK is installed in `/workspace/.logiclabs-tools/temurin-17.0.12` when `/workspace` is writable, otherwise under `$HOME/.logiclabs-tools`; `LOGICLABS_TOOLS_DIR` overrides the tools directory. Source `scripts/cloud-env.sh` to resolve the JDK and a writable Gradle cache in the current shell. The JDK archive hash is pinned after cross-checking the Adoptium API and official release checksum. The root
Gradle configuration may still require an Android SDK for JVM tasks.
Setup does not automatically accept licenses or download unverified tools.
Environment exports inside scripts do not persist to later shells.

## Agent execution phase

```sh
bash scripts/preflight.sh native
# Optional functional smoke check when provisioning changes or risk requires:
bash scripts/verify-environment.sh native
```

Select the narrowest applicable profile. Native smoke uses the existing pinned
ngspice build script, not a second installer. Keep verified archives using
NGSPICE_ARCHIVE when available. Reuse Gradle caches; do not force refresh or
clean builds routinely. Offline Gradle is appropriate only with populated caches.
A smoke check is not release acceptance; inspect test XML and follow testing.md.
If a prerequisite is unavailable, record the exact blocker and continue
independent work; do not repeatedly reinstall. No GitHub Actions while paused.

## Reliable shell initialization

Source `scripts/cloud-env.sh` before direct Gradle/native commands. Setup,
preflight and verification source it themselves. It resolves JDK, SDK, NDK,
Gradle cache and conservative native job count. Explicit JOBS overrides remain.
If command-line tools are absent, supply ANDROID_TOOLS_URL (official pinned
Google Linux archive) and ANDROID_TOOLS_SHA256 (independently verified digest).
SDK licenses remain an owner prerequisite. No credentials in the repository.
Native archive downloads and source extraction are staged atomically; native
builds sharing SPICE_BUILD_DIR are serialized. Gradle local build cache is enabled.
JVM preflight checks JDK capability only, not root Gradle Android configuration.
