package com.hmx.pdf.office

/** Why the optional engine is not offered. Fixed copy is shown for each value. */
enum class OfficeEngineUnavailable {
    /** This distribution does not ship the downloader (F-Droid). */
    BUILD,

    /** No verified engine package exists for the process ABI (currently x86/x86_64). */
    ABI,

    /** A package exists, but its verified minimum Android API is newer than this device. */
    ANDROID_VERSION,

    /** The process heap ceiling is below the package's real decoder working set. */
    MEMORY,

    /** Free internal storage is below the package's download + extraction budget. */
    STORAGE,
}

/**
 * Everything the compatibility decision needs, captured from Android once per evaluation. Pure
 * data so every ABI/API/memory/storage combination can be tested on the JVM.
 */
data class DeviceProfile(
    val apiLevel: Int,
    val is64Bit: Boolean,
    val abis64: List<String>,
    val abis32: List<String>,
    val maxHeapBytes: Long,
    val freeStorageBytes: Long,
    val alreadyDownloadedBytes: Long = 0L,
    val installedEngineBytes: Long = 0L,
)

/**
 * Result of evaluating one device against the central manifest.
 *
 * [requiredHeapBytes] and [requiredStorageBytes] are both populated when short, so memory and
 * storage are detected independently (one can be fixed while the other is still insufficient).
 * ABI and API are structural and are reported first.
 */
data class CompatibilityReport(
    val processAbi: String?,
    val bundle: OfficeEngineManifest.Bundle?,
    val unavailable: OfficeEngineUnavailable?,
    val requiredHeapBytes: Long?,
    val requiredStorageBytes: Long?,
) {
    val supported: Boolean
        get() = unavailable == null && bundle != null
}

/**
 * Device-independent compatibility engine. Selection is data-driven from
 * [OfficeEngineManifest.bundles]; adding a verified package for a new ABI or raising an Android
 * minimum is a manifest change, not a rewrite of the installer.
 *
 * A matching ABI is necessary but not sufficient: a bundle is usable only when it is verified,
 * the process ABI has a package, the device meets the package's minimum API, the heap can hold
 * the package's decoder dictionary, and free storage covers the remaining download plus the
 * measured extraction tree. This is exactly why two arm64-v8a devices can behave differently.
 */
object EngineCompatibility {

    fun evaluate(
        profile: DeviceProfile,
        packages: List<OfficeEngineManifest.Bundle> = OfficeEngineManifest.bundles,
    ): CompatibilityReport {
        val verified = packages.filter { it.verified }
        val availableAbis = verified.map { it.abi }.toSet()
        val processAbi = EngineAbiSelection.availableAbi(
            is64Bit = profile.is64Bit,
            abis64 = profile.abis64,
            abis32 = profile.abis32,
            availableAbis = availableAbis,
        ) ?: return CompatibilityReport(
            processAbi = null,
            bundle = null,
            unavailable = OfficeEngineUnavailable.ABI,
            requiredHeapBytes = null,
            requiredStorageBytes = null,
        )

        val bundle = verified.firstOrNull { it.abi == processAbi }
            ?: return CompatibilityReport(
                processAbi = processAbi,
                bundle = null,
                unavailable = OfficeEngineUnavailable.ABI,
                requiredHeapBytes = null,
                requiredStorageBytes = null,
            )

        if (profile.apiLevel < bundle.minApi) {
            return CompatibilityReport(
                processAbi = processAbi,
                bundle = bundle,
                unavailable = OfficeEngineUnavailable.ANDROID_VERSION,
                requiredHeapBytes = null,
                requiredStorageBytes = null,
            )
        }

        val requiredHeap = OfficeEngineMemory.minimumHeapBytes(bundle.decoderBytes)
        val heapShort = requiredHeap.takeIf { profile.maxHeapBytes < it }

        val requiredStorage = OfficeEngineStateMapper.requiredFreeBytes(
            archiveBytes = bundle.sizeBytes,
            alreadyHaveBytes = profile.alreadyDownloadedBytes,
            existingEngineBytes = profile.installedEngineBytes,
            extractedBytes = bundle.extractedBytes,
        )
        val storageShort = requiredStorage.takeIf { profile.freeStorageBytes < it }

        return CompatibilityReport(
            processAbi = processAbi,
            bundle = bundle,
            unavailable = when {
                heapShort != null -> OfficeEngineUnavailable.MEMORY
                storageShort != null -> OfficeEngineUnavailable.STORAGE
                else -> null
            },
            requiredHeapBytes = heapShort,
            requiredStorageBytes = storageShort,
        )
    }

    /** Structural selection only (ignores memory/storage), useful for tests and diagnostics. */
    fun selectPackage(
        apiLevel: Int,
        is64Bit: Boolean,
        abis64: List<String>,
        abis32: List<String>,
        packages: List<OfficeEngineManifest.Bundle> = OfficeEngineManifest.bundles,
    ): CompatibilityReport = evaluate(
        DeviceProfile(
            apiLevel = apiLevel,
            is64Bit = is64Bit,
            abis64 = abis64,
            abis32 = abis32,
            maxHeapBytes = Long.MAX_VALUE,
            freeStorageBytes = Long.MAX_VALUE,
        ),
        packages,
    )
}
