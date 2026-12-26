# ngspice integration

Pinned release: **ngspice 47** (official SourceForge source archive, SHA-256
`894e649651f1838a14095e5a5439e7d3aa63e87ede14d283173fda4fcdef675f`).
Official [download](https://ngspice.sourceforge.io/download.html) and
[shared-library documentation](https://ngspice.sourceforge.io/shared.html).
The API has been checked against this release's actual `sharedspice.h` and
`sharedspice.c`. Desktop host JNI and Android builds use the same source patch.

The app uses a [disposable native worker](adr-spice-isolation.md) for all
analyses. It links the same pinned shared library. The following in-process
JNI path remains available for independent native regression and device tests.

JNI initializes one
process-global session with startup files disabled, loads only generated netlist
lines, starts `bg_run`, polls callbacks, copies real/complex vectors after the
worker exits, and removes previous circuits/plots. All calls are serialized
by a Kotlin Mutex on a dedicated single OS thread (ngspice remembers its caller thread ID). Cancellation and limits request an interrupt through the data callback. After
the exit callback the bridge issues `bg_halt` to join the pthread. If the
engine cannot confirm termination, further runs are disabled until restart.
A native failure is not a successful simulation. Native memory is not sandboxed:
a sufficiently problematic solver path can still fail or exceed the cooperative
sample/time budget before reaching a pause check. A production release needs
device tests, stress/leak tests and preferably process isolation.

The original ngspice 47 embedding fixes covered a case label referring to an XSPICE-only enum in an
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

## Session and limit handling (B-04, B-06, B-07)

A client can suspend on `reset()` to discard the current plot after serialization
or `close()` to invalidate its handle and call `ngSpice_Reset`. A separate client
lazily reinitializes the library on the same thread. Neither call cancels an
owner's active coroutine. Cancel and join that coroutine first. JNI rejects
vector reads without a completed, joined run, including during cancellation,
after cleanup, on ignored instance lines and after a resource failure.

The 47 embedding patch propagates command and pthread creation failures, keeps
the worker joinable and joins it during background cleanup. A nonzero data
callback result sets the solver's interrupt flag on its own thread for the
next pause check. This avoids invoking ngspice commands inside callbacks.
A stop requested before worker startup is retained. The bridge waits up to
2000 one-millisecond sleeps for the exit notification and fails closed if it
is missing. In the shared build the expression evaluator leaves SIGILL alone.
The standalone application's signal handling is unchanged.

Compiled deck limit 256 KiB, up to 512 output vectors including the axis,
100000 samples per vector and 2000000 doubles copied in total (complex
values count twice). Complex data is copied in chunks of 512 doubles.
ngspice invokes its callback after appending the point. The first excess
point trips the limit and invalidates the run. The monotonic 30 s deadline
is checked on load, data, join and copy, including the final result path.
These are cooperative solver limits. A solver stuck before a callback, an
internal allocation or a stalled native call is outside the copy budget.
The app enforces those limits in its separate worker.
Do not enable raw imports or rely on in-process teardown after a fatal exit.
