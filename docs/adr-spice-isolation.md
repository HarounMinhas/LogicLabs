# ADR — Run each app analysis in a disposable native worker

Accepted for the app integration and Linux host tests, pending Android runtime verification.

## Context

A callback can request a pause only when the solver reaches it. The JNI path
cannot safely interrupt an infinite native loop, contain a fatal signal, or set
a process memory limit without also limiting ART and the editor. A persistent
Android service would need a separate lifecycle, large result transport and a
way to terminate a stuck solver. A single native executable allows the same
failure tests on Linux and keeps the editor out of the solver address space.

## Decision

AppContainer injects IsolatedSpiceEngine. A process-wide mutex serializes
runs, including cancellation cleanup. A fresh PIE executable linked to pinned
ngspice 47 receives one bounded binary request on stdin. The app builds it
only from SpiceNetlistCompiler output. No user command, path or executable is
accepted. The worker checks field sizes, line characters, element initials
and directive positions (including only generated `LL_SUBCKT_*` headers and X
calls) before calling ngSpice_Circ. It runs one synchronous
analysis with startup files disabled. Missing workers fail closed. Existing
JNI remains independently testable and is never an automatic fallback.

Before loading the deck the child sets hard and soft RLIMIT_AS to 256 MiB,
RLIMIT_CPU to 30 seconds, RLIMIT_FSIZE to 17 MiB and core size to zero.
It arms a 30-second alarm and requests SIGKILL on parent death. The parent
also uses a monotonic deadline from launch, forcibly destroys a stalled child,
and waits for exit before releasing the slot. CPU, address space and wall
time are distinct limits. Failure to install a guard rejects the run.
Device-specific allocator reservations can cause earlier refusal. An abnormal
exit without an identifiable limit is an engine error.

Input is limited to 256 KiB of netlist text, 1100 lines, 512 vectors and
100000 points per vector. The worker exits on the first excess callback.
Two million doubles total cover axes and both complex channels. The app
checks exit status before decoding signed little-endian lengths (negative
for complex), enforces the aggregate budget again, reads in 8 KiB chunks
and rejects nonfinite, inconsistent, truncated or trailing results. Private
cache files avoid blocked pipe writers during cancellation. They are deleted
in finally blocks. Abrupt app termination can leave cache files for OS cleanup.

## Consequences

The worker shares the app UID. This isolates process faults and resource use,
not filesystem permissions. Arbitrary decks, vendor scripts, shell commands
and external includes remain prohibited. The APK extracts packaged native
libraries so the worker can execute from nativeLibraryDir. No executable
is downloaded or copied into writable app storage. Host-only fault fixtures cover stalls, allocation, abort,
controlled exit, convergence and generic errors. Decks cannot select them.

Exit codes 20–25 distinguish data limits, solver or transport failure,
input or guard rejection, convergence, controlled exit and allocation
failure respectively. Only recognized numerical diagnostics from the
pinned solver are classified as convergence failures. Raw solver messages
stay inside the worker. The UI reports preparation and elapsed analysis
time without estimating a percentage for adaptive solves.

Before release, run installedWorkerOhmsLawAndRc and the existing JNI smoke
test on both supported ABIs. Verify executable extraction, linker namespace,
resource limits, cancellation and repeated runs under device memory pressure.
