# ngspice integration

Pinned release: **ngspice 47** (official SourceForge source archive, SHA-256
`894e649651f1838a14095e5a5439e7d3aa63e87ede14d283173fda4fcdef675f`).
Official [download](https://ngspice.sourceforge.io/download.html) and
[shared-library documentation](https://ngspice.sourceforge.io/shared.html).
The API has been checked against this release's actual `sharedspice.h` and
`sharedspice.c`. Desktop host JNI and Android builds use the same source patch.

`:core-spice` links the generated ngspice shared library; JNI initializes one
process-global session with startup files disabled, loads only generated netlist
lines, starts `bg_run`, polls callbacks, copies real/complex vectors after the
worker exits, and removes previous circuits/plots. All calls are serialized
by a Kotlin Mutex on a dedicated single OS thread (ngspice remembers its caller thread ID). Timeout, cancellation and sample-budget limits request
`bg_halt`; if the engine does not stop, further runs are disabled until restart.
A native failure is not a successful simulation. Native memory is not sandboxed:
a sufficiently problematic solver path can still fail or exceed the cooperative
sample/time budget before the poll loop stops it. A production release needs
device tests, stress/leak tests and preferably process isolation.

Three upstream integration defects were discovered against 47 and corrected by the
small checked-in patch: a case label referring to an XSPICE-only enum in an
XSPICE-disabled build, startup suppression calls accessing simulator
tables before initialization (standalone reproduction and JVM SIGSEGV).
The latter now records flags before initialization and guards startup file
reading on both POSIX paths, and an embedded initialization signal-handler
conflict that caused a real Gradle JVM crash: the original signal() restore
lost the JVM sigaction flags. The patched embedded initialization does not
change SIGSEGV handling. XSPICE, OSDI, KLU, OpenMP, readline and external FFTW
are disabled for the initial build; the supported engine is analog only,
using ngspice's built-in solver. Do not send imported arbitrary text or
interactive shell/control commands to the JNI implementation.

## Validation

- PASS: Linux desktop ngspice shared build and JNI link (JDK 17/GCC).
- PASS: 7 host JVM JNI tests against the actual library: divider and signed
  source current, repeated loads, RC and RL transient, AC complex cutoff,
  DC sweep, invalid input and sample budget/cleanup.
- PASS: Android NDK r27c cross-compilation and JNI linkage for arm64-v8a and
  x86_64. Readelf confirms machine, unversioned SONAME/NEEDED and 16 KB LOAD
  segment alignment for libngspice, liblogiclabs_spice and libc++.
- NOT RUN: Android device execution, actual JNI on Android, leak/long-term
  stress tests, emulator, full mixed-signal and XSPICE tests. No release claim.

## 2026-12-25 host verification

Fresh checksum-verified ngspice 47 source and the pinned patch built locally
with JDK 17/GCC. Twelve mandatory host JNI tests passed, including DC current
sweep, RC discharge, a generic LED model equation/KCL reference and RLC
resonance, in addition to the prior eight tests. These results do not imply
Android loading or device execution.
