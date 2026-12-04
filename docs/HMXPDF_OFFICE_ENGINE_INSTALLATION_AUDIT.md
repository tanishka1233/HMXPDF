# HMXPDF — Office Engine Installation: Failure Audit, Multi-ABI Compatibility & Fix

**Repo:** `tanishka1233/HMXPDF`, branch `feature/hmxpdf-backend-integration`.
**Scope:** optional LibreOffice Office engine only. Built-in DOCX/XLSX/PPTX renderers, the PDF
editor and the image editor are untouched. No package name, signing identity, versionCode/
versionName or release configuration changed. No production backend or release was deployed.
All building/testing is in GitHub Actions; no local Android/Gradle/APK build was run.

---

## 1. Executive summary

The reported message

> Install failed: Not enough memory to unpack the engine on this device.

was **not** a free-RAM failure. It came from this pre-check in
`OfficeEngineDownloadWorker.install()` (pre-fix revision `9a2ed7b`):

```kotlin
if (Runtime.getRuntime().maxMemory() < 290L * 1024 * 1024) {
    throw IOException("Not enough memory to unpack the engine on this device")
}
```

`Runtime.maxMemory()` is the **Java heap ceiling of the app process**, not the device's free
RAM. The Play flavor (and therefore the `playStaging` APK used for acceptance testing) did not
request `largeHeap`; only `foss` did. A normal-heap process commonly gets 192-256 MiB even on a
phone with several GB of free RAM, so the 290 MiB check rejected the install **before reading
the archive**, deterministically, while blaming the device's memory.

The fix therefore does not simply delete the check. It:

1. requests `largeHeap` for Play/staging (FOSS already had it);
2. replaces the arbitrary shared 290 MiB "RAM" check with a **per-package decoder requirement**
   measured from the actual `.tar.xz` (`xz --list`);
3. detects ABI, Android API, heap and storage independently and explains the real blocker;
4. verifies the downloaded archive's **ELF architecture** before extraction and again before
   activation;
5. keeps the previous working engine intact until a new one is fully verified and atomically
   activated;
6. keeps the built-in renderers as the fallback for every failure.

The largest remaining limitation is honest: devices whose *large-heap ceiling* is still below a
package's decoder window cannot decode that package, regardless of free RAM. This is a package
property, not device model support; see §11.

---

## 2. Evidence

### 2.1 Exact source of the displayed string (pre-fix `9a2ed7b`)

`app/src/main/java/com/hmx/pdf/office/OfficeEngineDownloadWorker.kt`:

| Line | Code | Meaning |
|---|---|---|
| 73-75 | `catch (e: OutOfMemoryError)` → `"Not enough memory to unpack ..."` | real decoder OOM |
| 158-160 | `if (Runtime.getRuntime().maxMemory() < 290L * 1024 * 1024)` → same message | **deterministic pre-check before extraction** |

The second branch matches "RAM and storage are available": it never tries to unpack, so it cannot
be explained by actual free memory or disk.

### 2.2 The archives' real decoder requirements

Both assets of upstream release
[`vasuki-re/LibreOffice-Lite` v2.0](https://github.com/vasuki-re/LibreOffice-Lite/releases/tag/v2.0)
were downloaded and measured:

```
$ xz --list LibreOffice-arm64.tar.xz
1 block, 1 stream, 47,521,152 file bytes, 238,840,832 uncompressed
Filters: --lzma2=dict=256MiB
Memory needed: 257 MiB

$ xz --list LibreOffice-arm.tar.xz
1 block, 1 stream, 46,666,612 file bytes, 180,452,352 uncompressed
Filters: --lzma2=dict=192MiB
Memory needed: 193 MiB
```

Measured mapped tree (regular files only; directory entries ignored by the installer):

| Package | Files | Extracted bytes | MiB |
|---|---:|---:|---:|
| `LibreOffice-arm64.tar.xz` | 1,773 | 237,430,557 | 226.4 |
| `LibreOffice-arm.tar.xz` | 1,773 | 179,042,213 | 170.7 |

SHA-256 values match the GitHub release API exactly:

| Asset | SHA-256 |
|---|---|
| `LibreOffice-arm64.tar.xz` | `6665ad47db41d116248c40e6fc608a3425b9eb4a304f5ad5e5d5c80dbea61e30` |
| `LibreOffice-arm.tar.xz` | `7546e244f66c8c1b5a5a4ede7cb26c8f7e767879bbf3b39d405a5d8fa148b045` |

### 2.3 ELF and Android API proof

`readelf` on the actual native libraries:

| Package | Library | ELF | Machine |
|---|---|---|---|
| arm64-v8a | `liblo-native-code.so` | ELF64 | AArch64 (183) |
| arm64-v8a | `libc++_shared.so` | ELF64 | AArch64 (183) |
| armeabi-v7a | `liblo-native-code.so` | ELF32 | ARM (40) |
| armeabi-v7a | `libc++_shared.so` | ELF32 | ARM (40) |

Both `liblo-native-code.so` files contain `.note.android.ident` with API level **21** and NDK
`14206865` (r29). Their `DT_NEEDED` entries are:

```
libGLESv2.so libandroid.so libjnigraphics.so liblog.so libz.so
libc++_shared.so libm.so libdl.so libc.so
```

`libc++_shared.so` is bundled (and is the only non-platform dependency); the other libraries
are platform-provided since API 21. The ELF header is the authoritative architecture proof; the
ABI directory name alone is not trusted.

### 2.4 Why the Play/staging build hit it

`app/src/foss/AndroidManifest.xml` already had:

```xml
<application android:largeHeap="true" />
```

`app/src/play/AndroidManifest.xml` did not exist, and `app/src/main/AndroidManifest.xml` does
not request a large heap. `app/build.gradle.kts` states that **every flavor** installs the
engine through `DownloadOfficeEngineInstaller`, and CI's staging job builds `playStaging`.
Therefore:

- Play release and `playStaging` get a normal heap (commonly 192-256 MiB);
- 256 MiB `<` 290 MiB → the pre-check throws immediately;
- the user sees "Not enough memory…" while RAM and storage are both free.

This is a code-level, deterministic explanation; it does not depend on OEM behaviour or a
particular device.

### 2.5 What was ruled out

| Candidate | Evidence |
|---|---|
| Incorrect free-space calculation | `StatFs.availableBytes` preflight is separate and reports `InsufficientStorage`, not the memory string. |
| Checking RAM instead of disk | The failing expression is `maxMemory()` (heap), not `StatFs`. |
| Incomplete/corrupted download | Size + SHA-256 are verified before extraction; different failure code. |
| Checksum mismatch | Explicit `CHECKSUM` failure. |
| ZIP/tar extraction failure | Those used different raw messages, now classified. |
| File-descriptor/permission error | Different raw message, now `PERMISSION`. |
| Missing temp directory cleanup | `resetStaging()` created it; unrelated to the immediate rejection. |
| OEM restriction | Could affect WorkManager scheduling, but not this in-worker check. |
| Existing engine replacement | A real separate defect (fixed): the old active directory was renamed away before the new rename, so a failed replacement could leave `current` dangling. |

---

## 3. Multi-ABI compatibility system

### 3.1 Central manifest

`OfficeEngineManifest` is the single source of truth. Each `Bundle` declares:

- engine version (currently `lo-lite-2.0` / `2.0`);
- ABI;
- minimum Android API;
- compressed size and SHA-256;
- bundled native libraries (`libc++_shared.so`, `liblo-native-code.so`);
- platform native dependencies;
- decoder working set (`decoderBytes`, measured with `xz --list`);
- extracted tree size (`extractedBytes`, measured from the tar);
- `verified` flag (unverified entries are never selected).

Adding a new ABI or raising an Android minimum is a manifest data change, not an installer
rewrite. The selection policy lives in `EngineCompatibility` and takes a pure `DeviceProfile`
(API level, 64/32-bit process, both ABI lists, heap ceiling, free storage, resumable bytes,
existing engine bytes), so every combination is unit-testable on the JVM.

### 3.2 ABI detection

Detection uses Android's own data, never device model names:

```kotlin
val processAbi = EngineAbiSelection.availableAbi(
    is64Bit = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Process.is64Bit(),
    abis64 = Build.SUPPORTED_64_BIT_ABIS.toList(),
    abis32 = Build.SUPPORTED_32_BIT_ABIS.toList(),
    availableAbis = OfficeEngineManifest.availableAbis(),
)
```

Only the **first ABI of the process's own 64/32-bit list** is considered. An x86_64 process
that also lists an ARM translation ABI is *not* treated as ARM-native: installing ARM libraries
there would fail at `dlopen`. Returning "unsupported" is the safe result.

### 3.3 Supported package matrix

| ABI | Package | Min API | Decoder working set | Extracted tree | Download | Status |
|---|---|---:|---:|---:|---:|---|
| `arm64-v8a` | `LibreOffice-arm64.tar.xz` | 21 | 257 MiB | 237,430,557 B | 47,521,152 B | Verified binaries (SHA/ELF/API); no physical-device run |
| `armeabi-v7a` | `LibreOffice-arm.tar.xz` | 21 | 193 MiB | 179,042,213 B | 46,666,612 B | Verified binaries (SHA/ELF/API); no physical-device run |
| `x86_64` | — | — | — | — | — | **Not available**: upstream has no x86_64 engine package |
| `x86` | — | — | — | — | — | **Not available**: upstream has no x86 engine package |

The upstream v2.0 release contains exactly two assets (arm and arm64), confirmed through the
GitHub release API. No x86 package is invented, downloaded or advertised.

### 3.4 Selection rules

1. No verified package for the process ABI → `Unsupported(ABI)`.
2. Package exists but device API < package `minApi` → `Unsupported(ANDROID_VERSION)`.
3. Heap ceiling < package decoder requirement → `InsufficientMemory`, with the required bytes.
4. Free storage < remaining download + extracted tree + 32 MiB headroom + existing engine →
   `InsufficientStorage(requiredBytes)`.
5. Otherwise the package is downloaded. The ABI directory name is verified against the actual
   ELF class/machine **before extraction** (streaming tar scan) and again before activation.

Matching ABI is therefore necessary but not sufficient.

---

## 4. Why two arm64-v8a devices can install differently

Both devices may report `arm64-v8a`, but the installer's outcome depends on several independent
properties:

| Factor | Why it can differ between two arm64 devices | How it is handled now |
|---|---|---|
| **Process heap ceiling** | `Runtime.maxMemory()` varies with `largeHeap`, Android version, OEM heap policy and total RAM. The old fixed 290 MiB check failed on 192-256 MiB processes even with ample RAM. | Per-package decoder requirement; Play/staging requests `largeHeap`; a real OOM is classified as `MEMORY`. |
| **App bitness** | A 64-bit device can run a 32-bit app process. `Build.SUPPORTED_64_BIT_ABIS` is not the process ABI. | `Process.is64Bit()` + the matching ABI list; only the primary process ABI is used. |
| **Large-heap availability** | One device's large heap may be 256 MiB, another's 512 MiB. 256 MiB cannot hold the arm64 256 MiB dictionary. | Decoder floor is compared per package (257+7 MiB for arm64, 193+7 MiB for armv7). |
| **Free storage** | Archive + 226 MiB extracted tree + existing engine + headroom differs by user data. | Independent `StatFs` preflight in UI and again before extraction. |
| **Existing engine** | An update must keep the old engine until the atomic swap. | Old engine bytes are included in the budget and preserved on any failure. |
| **Memory pressure / other apps** | `maxMemory` is a ceiling, but the allocator can still fail under pressure. | `OutOfMemoryError`/`MemoryLimitException` become `MEMORY`, never a false storage/ABI message. |
| **Android API / OEM scheduler** | WorkManager may defer differently, and API level changes heap behaviour. | API is part of selection; pending rows are labelled honestly. |

The original message could only be produced by the heap pre-check or a real decoder OOM, so the
actual cause was **heap ceiling vs the old 290 MiB threshold** (and, after that was passed, the
257 MiB dictionary need), not ABI. Two devices with the same ABI can therefore have different
outcomes; two devices with different ABIs can both succeed when each has its own verified
package and enough heap/storage.

---

## 5. Installation pipeline (post-fix)

```
OfficeEngineSettingsSection (Compose)
  └─ Download/Retry tap
       ├─ flavor offer check (F-Droid hides the section)
       ├─ EngineCompatibility.evaluate(DeviceProfile)
       │    ├─ no ABI/API package → Unsupported(reason) + explanation
       │    ├─ heap short          → InsufficientMemory + Retry
       │    └─ storage short       → InsufficientStorage(requiredBytes) + Retry
       └─ installer.install()
            └─ WorkManager unique work "office-engine-install" (KEEP, CONNECTED)

OfficeEngineDownloadWorker.doWork() [Dispatchers.IO]
  ├─ OfficeEngineInstallLock.tryAcquire()        (cross-process file lock)
  ├─ download:
  │    ├─ resumable <sha256>.part, Range request
  │    ├─ HTTP 200/206/416 handling + Content-Length check
  │    ├─ exact size + SHA-256 (OfficeEngineArchiveVerifier)
  │    └─ only on mismatch: delete the part
  ├─ install:
  │    ├─ per-package heap floor check
  │    ├─ pre-extraction ELF architecture scan (streaming, no writes)
  │    ├─ free-space check again (StatFs) before writing the tree
  │    ├─ streaming XZ + tar extraction with the package's measured cap
  │    ├─ validate required files, verify ELF again, relocate paths, write .abi/.ready
  │    └─ commit:
  │         unique <version>-<abi>-<id> rename
  │         → write current.tmp → rename to current (old engine stays until now)
  │         → delete older trees
  └─ success only after commit verification
```

The archive is kept on extraction failure so Retry does not re-download; staging is wiped on
failure/cancel. The old engine stays active until the final `current` rename.

---

## 6. Memory and storage handling

### 6.1 Memory (independent from storage and from device RAM)

- `Runtime.maxMemory()` is treated strictly as the **process heap ceiling**.
- Required heap is `bundle.decoderBytes + 7 MiB` (257 + 7 = 264 MiB for arm64; 193 + 7 = 200
  MiB for armv7).
- `OfficeEngineMemory.canAttempt(maxHeap, decoderBytes)` is the only heap gate.
- During verification/extraction, `OutOfMemoryError` and
  `org.tukaani.xz.MemoryLimitException` become `MEMORY`.
- Play/staging requests `largeHeap`; F-Droid does not offer the engine at all.
- The XZ decoder limit is derived from the selected package's `decoderBytes` plus 16 MiB, not a
  single hard-coded number.

### 6.2 Storage

- Budget = remaining archive bytes + `bundle.extractedBytes` + 32 MiB headroom + existing engine
  bytes. The existing engine is counted because it must coexist until the atomic swap.
- UI preflight and worker preflight both use `StatFs.availableBytes`.
- `ENOSPC`/`No space left` anywhere is classified `STORAGE`.
- Resumable `.part` files survive network interruption and extraction failure; they are deleted
  only when larger than expected, un-resumable (HTTP 416), or size/checksum-failing.
- Staging is deleted on failure/cancel; orphan activation directories are cleaned at the next
  install start; `download/` is preserved.

### 6.3 Atomicity / replacement

`OfficeEngineStore.commitInto`:

1. validates core files and non-zero sizes;
2. verifies both `.so` files' ELF class/machine against the package ABI;
3. patches hard-coded paths, writes `.abi` and `.ready`;
4. renames staging to a **unique** `<version>-<abi>-<nanoTime>` directory;
5. writes/renames `current` atomically;
6. deletes older engine directories only after `current` points at the new tree.

Any earlier failure leaves the old `current` and its directory untouched. `installedDir` also
rejects an engine whose recorded `.abi` does not match the current process ABI, so the UI offers
the correct download instead of advertising an unloadable engine.

---

## 7. Error and unsupported explanations

The worker stores only a stable enum name; the UI never renders exception text, paths or archive
entries.

| Reason | User-visible message |
|---|---|
| `STORAGE` | Not enough internal storage. Free up space and try again. |
| `MEMORY` | Not enough app memory to unpack the engine. Close other apps and try again. |
| `DOWNLOAD_INCOMPLETE` | The download was incomplete. Retry to resume it. |
| `CHECKSUM` | The downloaded archive failed verification. Retry to download it again. |
| `PERMISSION` | The app could not write the engine files. Check storage access and retry. |
| `UNSUPPORTED_ARCHIVE` | The engine archive is not supported on this device. |
| `WRONG_ARCHITECTURE` | The downloaded engine package is not compatible with this device. Built-in renderers still work. |
| `EXTRACTION` | The engine archive could not be unpacked. Retry. |
| `VERIFICATION` | The installed engine did not pass verification. Retry. |
| `NETWORK` | The download could not be completed. Check your connection and retry. |
| `ALREADY_RUNNING` | An engine installation is already running. |
| `UNKNOWN` | The engine could not be installed. Retry. |

Unsupported-device reasons:

| `OfficeEngineUnavailable` | Meaning |
|---|---|
| `BUILD` | This build does not include the downloader (F-Droid); the section stays hidden. |
| `ABI` | No verified engine package for this process ABI (x86/x86_64 today). |
| `ANDROID_VERSION` | A package exists but requires a newer Android API. |
| `MEMORY` | Heap is below the package's decoder requirement. |
| `STORAGE` | Free storage is below the package's download + extraction budget. |

Memory and storage remain separate states with separate budgets and separate Retry actions.

---

## 8. Tests

### 8.1 Automated (JVM, no Android device)

| Test class | Coverage |
|---|---|
| `EngineCompatibilityTest` | ABI selection (arm64, armv7, x86, x86_64, translation ordering); API minimum and the 21-35 range for every supported package; per-package heap floors; independent memory/storage; resumable bytes and existing engine in the budget; unverified packages rejected; manifest integrity; ELF class/machine identification. |
| `EngineArchiveLayoutExtractionTest` | Real XZ + real streaming tar: ABI mapping, ignored entries, exact file/byte counts, zip-slip rejection, tree-size cap, truncated XZ stream, empty archive, pre-extraction ELF acceptance/rejection/missing-library cases. |
| `OfficeEngineStoreCommitTest` | Fresh activation, old-version removal, failed validation keeps the old engine, missing `.ready`, staging reset, install-lock exclusivity/reuse, lock failure, wrong-ELF rejection preserving the old engine, `.abi` mismatch rejected by `installedDir`. |
| `OfficeEngineInstallErrorTest` | OOM vs ENOSPC vs EACCES/EPERM vs network vs EOF vs unsupported archive vs wrong architecture vs verification; enum wire round-trip; size/checksum verifier; arm64 heap floor. |
| `OfficeEngineStateMapperTest` | Pending/running/terminal labels, classified failures, storage arithmetic, shortfall, memory floor. |
| Existing `OfficeEngineRelocationTest` | Relocation alias length (unchanged). |

### 8.2 Scenario matrix

| Scenario | Automated | Physical device |
|---|---|---|
| ABI selection for arm64-v8a | Yes | Not run |
| ABI selection for armeabi-v7a | Yes | Not run |
| x86 / x86_64 unsupported | Yes | Not run |
| Android API below package minimum | Yes | Not run |
| Low available storage | Yes | Not run |
| Low heap / memory | Yes | Not run |
| Large archive extraction | Yes (synthetic) + measured pinned sizes | Not run against the real 47 MB bundle |
| Corrupted archive | Yes | Not run |
| Interrupted download | Yes (classification); resume path code-reviewed | Not run |
| Network failure | Yes | Not run |
| Missing temporary directory | Yes | Not run |
| Permission failure | Yes | Not run |
| Repeated installation | Yes (KEEP + file lock + unique target) | Not run |
| Existing installation replacement | Yes | Not run |
| Recovery after failed extraction | Yes (old engine preserved) | Not run |
| Wrong architecture downloaded | Yes (pre-extraction + commit) | Not run |
| Two arm64 devices with different heaps | Yes (pure compatibility test) | Not run |

No Android emulator or physical-device farm is configured in this repository, and this
environment has no ADB/emulator. Therefore **no physical-device compatibility is claimed**.
CI compiles the Play debug/staging variants and runs the full JVM suite.

---

## 9. CI

All builds and tests were run on GitHub Actions; no local Android/Gradle build was executed.

| Run | Commit | Jobs | Result |
|---|---|---|---|
| [`47242511638`](https://github.com/tanishka1233/HMXPDF/actions/runs/47242511638) | `9eb3053` | release-guard, build, staging | build failed |
| [`47245717137`](https://github.com/tanishka1233/HMXPDF/actions/runs/47245717137) | `2e0b5b2` | release-guard, build, staging | build failed |
| [`47247061503`](https://github.com/tanishka1233/HMXPDF/actions/runs/47247061503) | `deb0a88` | release-guard, build, staging | **all green** |

The first two failures are test/lint details, not product behaviour:

- `47242511638`: four synthetic-tar tests passed raw compressed bytes to the tar extractor
  instead of wrapping them in `XZInputStream`. The parser was correct; the test fixture was not.
  Fixed in `2e0b5b2`.
- `47245717137`: the 495 app unit tests **all passed** (0 failures, 0 errors, 42 skipped
  Android-dependent tests), but lint failed because the new install-error strings had no
  translations in `ar`, `es`, `it`, `pt`/`pt-rBR`, `ru`. Fixed in `deb0a88` by translating every
  new string.

Final green run `47247061503` (`deb0a88`):

- `release-guard`: success.
- `build`: success — `testPlayDebugUnitTest`, `:pdf-core:test`, `:ocr-core:test`, lint and
  `assemblePlayDebug` all passed.
- `staging`: success — `playStaging` built and its DEX inspected for forbidden
  admin/production/credential strings.
- App unit tests: **495 tests, 0 failures, 0 errors, 42 skipped** (the skips are pre-existing
  Android-only tests). Office-related classes: `EngineCompatibilityTest` 13/13,
  `EngineArchiveLayoutExtractionTest` 9/9, `OfficeEngineStoreCommitTest` 8/8,
  `OfficeEngineInstallErrorTest` 11/11, `OfficeEngineStateMapperTest` 21/21.
- Artifacts: `hmx-pdf-debug-apk`, `hmxpdf-staging-apk`, `app-unit-test-results`.
- `release` is intentionally skipped because `build_signed_release=false`; nothing was
  published.

---

## 10. File inventory

New:

- `app/src/play/AndroidManifest.xml`
- `office/EngineAbi.kt`
- `office/EngineCompatibility.kt`
- `office/OfficeEngineMemory.kt`
- `office/OfficeEngineInstallError.kt`
- `office/OfficeEngineArchiveVerifier.kt`
- `office/OfficeEngineInstallLock.kt`
- `test/.../EngineCompatibilityTest.kt`
- `test/.../EngineArchiveLayoutExtractionTest.kt`
- `test/.../OfficeEngineInstallErrorTest.kt`
- `test/.../OfficeEngineStoreCommitTest.kt`

Modified:

- `office/OfficeEngineManifest.kt` (central package/compatibility manifest)
- `office/OfficeEngineDownloadWorker.kt`
- `office/DownloadOfficeEngineInstaller.kt`
- `office/EngineArchiveLayout.kt`
- `office/OfficeEngineStateMapper.kt`
- `office/OfficeEngineInstaller.kt`
- `office/OfficeEngineStore.kt`
- `office/OfficeEngineRuntime.kt`
- `office/OfficeEngine.kt`
- `fdroid/.../OfficeEngineFlavor.kt`
- `ui/screen/OfficeEngineSettingsSection.kt`
- `res/values/strings_office_engine.xml`
- `res/values-{ar,es,it,pt,pt-rBR,ru}/strings_office_engine.xml` (translations for the new
  failure and unsupported-device strings)
- `test/.../OfficeEngineStateMapperTest.kt`

No PDF, image editor, package, signing, version or production backend files were changed.

---

## 11. Verified limitations

1. **No physical-device run.** Binary verification is SHA-256 + tar layout + ELF + Android API
   note. It proves the packages are what they claim to be, not that every OEM runs LibreOffice
  Kit identically.
2. **No x86/x86_64 package exists upstream.** Those devices are correctly reported as
   unsupported. Supporting them requires a real LibreOffice build for those ABIs and its own
   verification; it was not invented or downloaded speculatively.
3. **256 MiB dictionary ceiling (arm64).** A device whose large-heap ceiling is still below
   264 MiB cannot decode the arm64 bundle. The app now reports an accurate memory reason instead
   of blaming free RAM. A true fix would be a repacked asset with a smaller dictionary
   (`xz --lzma2=dict=…`) or a native/disk-backed decoder, which would change the pinned binary
   distribution and is outside this task.
4. **No LibreOffice runtime conversion test.** Installation is verified structurally; document
   conversion through the engine is not exercised by these JVM tests.
5. **One pinned engine version.** The manifest currently binds `lo-lite-2.0`; adding a version is
   a data change, but old/new engine migration UI is not part of this work.
6. **Network resume on a flaky real network** is code-reviewed and classified, not device-tested.

Nothing was deployed to production; no release artifact was published.
