# LibreOffice Office Engine installation failure — root cause and fix

**Date:** 2026-12-08
**Branch:** `bugfix/office-engine-install-memory-diagnostic`
**Base:** verified Phase 7 tip `e4e8540dff39983a76e1bc75e7f4235357f8a33a`
**Status:** implemented and validated on the bug-fix branch; cloud CI passed

## Executive summary

The exact user-facing message had two possible code paths, neither of which consulted free system
RAM or disk:

```kotlin
if (Runtime.getRuntime().maxMemory() < 290L * 1024 * 1024) {
    throw IOException("Not enough memory to unpack the engine on this device")
}
```

`Runtime.maxMemory()` is the Java heap ceiling for the current app process. It is neither free
system RAM nor free app heap. The explicit check used one 290 MiB threshold for both supported
packages. That threshold is unrelated to ARMv7's verified 193 MiB XZ decoder requirement and
rejected devices even when available system RAM and storage were adequate. A second path caught
any `OutOfMemoryError` and returned the same text, even if it occurred outside extraction. Because
the report from the other device contains only the shared string and no installer diagnostics, it
is not possible to prove which branch that particular run took. New logs distinguish the
preflight rejection (`resource_check`) from an actual OOM (`install_oom`, with phase).

The two pinned release artifacts were downloaded and independently checked during this
investigation. Their byte sizes and SHA-256 hashes match `OfficeEngineManifest`; both pass the XZ
integrity test. The ARM64 and ARMv7 streams need different decoder budgets. The implementation now
uses those measured profiles, checks current heap headroom and `ActivityManager.MemoryInfo.availMem`
separately, uses measured extraction sizes for storage preflight, and gives distinct, actionable
errors. Extraction remains streaming; no archive-sized byte array is created.

## Exact artifact and device findings

| Process ABI | Archive | Archive size | SHA-256 | XZ format/check | XZ decoder memory | Full decoded tar | Regular files extracted |
|---|---|---:|---|---|---:|---:|---:|
| `arm64-v8a` | `LibreOffice-arm64.tar.xz` | 47,521,152 bytes | `6665ad47db41d116248c40e6fc608a3425b9eb4a304f5ad5e5d5c80dbea61e30` | XZ / CRC32 | 257 MiB (`dict=256MiB`) | 238,840,832 bytes | 237,430,557 bytes |
| `armeabi-v7a` | `LibreOffice-arm.tar.xz` | 46,666,612 bytes | `7546e244f66c8c1b5a5a4ede7cb26c8f7e767879bbf3b39d405a5d8fa148b045` | XZ / CRC32 | 193 MiB (`dict=192MiB`) | 180,452,352 bytes | 179,042,213 bytes |

The values were read from the actual v2.0 archives using `xz --list --verbose --verbose`;
`sha256sum` matched the manifest and `xz -t` succeeded for both archives. A streaming tar listing
counted 1,773 regular files in each bundle and verified the extracted-byte totals above. The
profiles are pinned in the manifest and covered by JVM tests.

### Storage and temporary directory

- Download part: `noBackupFilesDir/office-engine/download/<sha256>.part`.
- Extraction staging: `noBackupFilesDir/office-engine/staging/`.
- Both paths are on internal app storage. The installer does not extract into `cacheDir`; therefore
  cache-directory free space is not the relevant storage measurement.
- `StatFs.availableBytes` is queried on the engine root's filesystem. The budget is remaining
  archive bytes + measured extracted regular-file bytes with 5% filesystem slack. The existing
  engine is already reflected in `availableBytes`; adding its size again would double-count it.
  It stays on disk during extraction and is removed only after the new engine commits.
- Extraction writes one file at a time with a shared 64 KiB buffer. The compressed archive is never
  loaded into memory.

### Memory signals

Before the fix, the 290 MiB guard read only `Runtime.maxMemory()`. It did not inspect `freeMemory()`,
current heap headroom, `ActivityManager.MemoryInfo`, or storage. It could reject ARMv7 despite its
smaller 193 MiB verified dictionary, while also failing to detect a nearly exhausted heap whose
maximum happened to be over 290 MiB. The broad `OutOfMemoryError` catch reused that same message
for any phase, so the original user string alone cannot distinguish the branches.

The new preflight logs only non-identifying technical values: ABI, pinned archive length, decoder
budget, Java heap ceiling/headroom, available system RAM, and available/required storage. An actual
OOM is logged separately with phase and ABI. Logs contain no source document names, URIs, document
contents, or account data. The log tag is
`OfficeEngineInstall`.

Android chooses the bundle for the ABI of the current app process: only `arm64-v8a` and
`armeabi-v7a` packages are pinned. x86/x86_64 processes have no compatible bundle and receive an
unsupported-architecture state/message. A device advertising ARM translation ABIs does not make an
ARM library loadable in an x86 process.

## Changes

- Replaced the universal `maxMemory() < 290 MiB` rejection with a per-bundle, archive-derived XZ
  memory limit, bounded Java-heap headroom check, and separate available-system-RAM check.
- Replaced the generic “not enough memory” text with distinct messages for app heap limit, current
  system RAM, internal storage, archive verification, download, extraction, interruption, and
  unsupported architecture. Errors include recovery guidance; the existing Compose/Liquid Glass
  surface is unchanged.
- Replaced the estimated 256 MiB storage extraction constant with measured per-ABI output plus
  5% filesystem slack.
- Made tar extraction enforce the manifest's full expanded size and extracted regular-file total,
  a maximum entry count and long-name length, path containment, cancellation, and complete stream
  consumption. Consuming the stream also checks the XZ trailer; pinned SHA-256 is still verified
  before decoding.
- Preserved resumable archive parts on interruption, but clean incomplete staging on cancellation
  and failure. Resource preflight is repeated immediately before extraction.
- Changed engine commit to extract into a fresh versioned directory and switch the `current`
  pointer only after validation. A failed update cannot move or delete the active engine.
- Kept WorkManager unique work (`KEEP`) as the single-install concurrency guard.

## Tests and validation

New JVM coverage includes:

- Verified per-ABI archive profiles and heap/RAM/storage budget arithmetic.
- Heap headroom calculation uses the configured ceiling and currently free heap, rather than the
  ceiling alone.
- Streaming extraction, exact expanded/extracted size limits, truncated input, and cancellation.
- Successful reinstall pointer swap and failed-update preservation of the existing engine.
- Cancelled work mapping to an actionable interrupted state.

**Cloud CI:** passed on the final installer/test changes in
[Android workflow run 48089846082](https://github.com/tanishka1233/HMXPDF/actions/runs/48089846082).
The run passed the JVM unit suite, Android lint, debug APK build, instrumentation-test APK build,
and the release-signing guard. APKs were built in GitHub Actions only; no local APK build was run.

**Device testing:** no physical device or emulator for the affected user was available. Consequently,
the user's exact `Runtime.maxMemory()` value and OEM behavior cannot be confirmed. The source-level
message path and both pinned archives were independently verified; physical-device tests across
Android versions and ARM ABIs remain outstanding.

## Remaining limit

The ARM64 upstream archive intrinsically declares a 256 MiB LZMA2 dictionary and requires 257 MiB
decoder memory. The pure-Java XZ decoder allocates that dictionary on the app heap. The change
removes the incorrect global cutoff and reports app-heap and system-RAM conditions independently;
it does not pretend that a Java process whose actual heap headroom is below the archive's required
decoder memory can decode that stream. Lowering the intrinsic ARM64 decoder footprint would require
a newly produced lower-dictionary archive or a native/memory-mapped decoder, neither of which is
silently substituted for the pinned upstream binary here.
