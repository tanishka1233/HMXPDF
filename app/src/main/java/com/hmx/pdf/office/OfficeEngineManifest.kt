package com.hmx.pdf.office

import android.os.Build
import android.os.Process

/**
 * Central, pinned compatibility manifest for the optional Office engine (powered by LibreOffice).
 *
 * Nothing about a downloaded engine is trusted at runtime except what is listed here. Each
 * [Bundle] is one redistributable package: its ABI, the minimum Android API it was built for, its
 * bundled and system native dependencies, its compressed size, its SHA-256 and the memory/disk
 * cost of unpacking it. Values were measured from the upstream v2.0 release, not guessed:
 *
 *  * ELF headers: arm64-v8a = ELF64/AArch64, armeabi-v7a = ELF32/ARM.
 *  * `.note.android.ident` in both bundles: API 21, NDK r29 (14206865).
 *  * `xz --list`: arm64-v8a needs 257 MiB to decode (256 MiB LZMA2 dictionary);
 *    armeabi-v7a needs 193 MiB (192 MiB dictionary).
 *  * Extract tree: arm64-v8a 1,773 files / 237,430,557 B; armeabi-v7a 1,773 files /
 *    179,042,213 B.
 *
 * x86 and x86_64 are deliberately absent: the upstream release has no such LibreOffice
 * binaries. They must not be advertised until real packages exist and their ELF/API/dependency
 * requirements have been verified the same way.
 *
 * Adding an Android version or ABI is a data change here (plus a new verified [Bundle]), not an
 * installer redesign. See [EngineCompatibility].
 *
 * Source: https://github.com/vasuki-re/LibreOffice-Lite release v2.0, a LibreOffice core build
 * (MPL-2.0; see THIRD_PARTY_NOTICES.md).
 */
object OfficeEngineManifest {

    /** Bumping this makes installed engines report "update available". */
    const val VERSION = "lo-lite-2.0"
    const val DISPLAY_VERSION = "2.0"

    /** Human-friendly approximate size for the "Not installed" row when no ABI is known. */
    const val APPROX_DOWNLOAD_BYTES = 47_521_152L

    /** Verified from `.note.android.ident` in both published bundles. */
    const val MIN_API = 21

    /** Libraries shipped inside every bundle and loaded before LibreOfficeKit initialises. */
    val BUNDLED_LIBRARIES: List<String> = listOf(
        "libc++_shared.so",
        "liblo-native-code.so",
    )

    /**
     * Platform libraries `liblo-native-code.so` links against. They are part of Android since
     * API 21 (the bundle's own build target); a device below [MIN_API] is rejected before
     * download rather than after a failed `dlopen`.
     */
    val SYSTEM_LIBRARIES: List<String> = listOf(
        "libGLESv2.so",
        "libandroid.so",
        "libjnigraphics.so",
        "liblog.so",
        "libz.so",
        "libm.so",
        "libdl.so",
        "libc.so",
    )

    /**
     * @property decoderBytes peak decoder working set reported by `xz --list` (LZMA2 dictionary
     *   dominates; streaming cannot avoid it).
     * @property extractedBytes exact bytes written by the installer's mapped entries; used for
     *   the independent storage preflight.
     * @property verified whether the actual binaries were inspected (SHA-256, tar layout, ELF
     *   class/machine, Android API note). Unverified entries are never selected.
     */
    data class Bundle(
        val abi: String,
        val url: String,
        val sizeBytes: Long,
        val sha256: String,
        val engineVersion: String = VERSION,
        val displayVersion: String = DISPLAY_VERSION,
        val minApi: Int = MIN_API,
        val decoderBytes: Long,
        val extractedBytes: Long,
        val bundleLibraries: List<String> = BUNDLED_LIBRARIES,
        val systemLibraries: List<String> = SYSTEM_LIBRARIES,
        val verified: Boolean = true,
    )

    val bundles: List<Bundle> = listOf(
        Bundle(
            abi = "arm64-v8a",
            url = "https://github.com/vasuki-re/LibreOffice-Lite/releases/download/v2.0/LibreOffice-arm64.tar.xz",
            sizeBytes = 47_521_152L,
            sha256 = "6665ad47db41d116248c40e6fc608a3425b9eb4a304f5ad5e5d5c80dbea61e30",
            decoderBytes = 257L * 1024 * 1024,
            extractedBytes = 237_430_557L,
        ),
        Bundle(
            abi = "armeabi-v7a",
            url = "https://github.com/vasuki-re/LibreOffice-Lite/releases/download/v2.0/LibreOffice-arm.tar.xz",
            sizeBytes = 46_666_612L,
            sha256 = "7546e244f66c8c1b5a5a4ede7cb26c8f7e767879bbf3b39d405a5d8fa148b045",
            decoderBytes = 193L * 1024 * 1024,
            extractedBytes = 179_042_213L,
        ),
    )

    /**
     * This particular build hard-codes its original host app's data directory in a few bootstrap
     * paths (e.g. `file:///data/data/vasuki.istanpdf/files/program/unorc`), which ClearPDF cannot
     * access. Those bytes are rewritten, at install time, to an equal-length alias that the
     * `:office` process points at the engine directory — see [OfficeEngineRelocation].
     * Set to null for a bundle built without hard-coded paths.
     */
    const val RELOCATE_FROM: String = "/data/data/vasuki.istanpdf/files"

    /** ABI set with at least one verified package. Used by selection and tests. */
    fun availableAbis(): Set<String> = bundles.filter { it.verified }.map { it.abi }.toSet()

    /**
     * The process ABI: the first ABI of the 64- or 32-bit list Android reports. Only that ABI's
     * libraries can be loaded into this process; ARM translation on x86 must not be treated as
     * native support.
     */
    fun processAbi(): String? = EngineAbiSelection.availableAbi(
        is64Bit = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Process.is64Bit(),
        abis64 = Build.SUPPORTED_64_BIT_ABIS.toList(),
        abis32 = Build.SUPPORTED_32_BIT_ABIS.toList(),
        availableAbis = availableAbis(),
    )

    /** The verified package for an explicit ABI, or null. */
    fun bundleForAbi(abi: String?): Bundle? =
        bundles.firstOrNull { it.verified && it.abi == abi }

    /** A package this process can load and that supports this Android level, else null. */
    fun bundleForDevice(): Bundle? =
        bundleForAbi(processAbi())?.takeIf { Build.VERSION.SDK_INT >= it.minApi }

    /** Why [bundleForDevice] is null, for the Settings explanation. */
    fun unsupportedReason(): OfficeEngineUnavailable? {
        if (!OfficeEngineFlavor.available) return OfficeEngineUnavailable.BUILD
        val processAbi = EngineAbiSelection.availableAbi(
            is64Bit = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Process.is64Bit(),
            abis64 = Build.SUPPORTED_64_BIT_ABIS.toList(),
            abis32 = Build.SUPPORTED_32_BIT_ABIS.toList(),
            availableAbis = availableAbis(),
        ) ?: return OfficeEngineUnavailable.ABI
        val bundle = bundleForAbi(processAbi) ?: return OfficeEngineUnavailable.ABI
        return if (Build.VERSION.SDK_INT < bundle.minApi) OfficeEngineUnavailable.ANDROID_VERSION else null
    }

    /** Approximate download for the row shown before an ABI is selected. */
    fun approxDownloadBytes(): Long = bundleForDevice()?.sizeBytes ?: APPROX_DOWNLOAD_BYTES
}
