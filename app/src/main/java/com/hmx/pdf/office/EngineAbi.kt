package com.hmx.pdf.office

import java.io.File

/**
 * An Android ABI the installer knows how to identify inside a bundle, together with the ELF
 * header it must have. `liblo-native-code.so` and `libc++_shared.so` are ELF shared objects, so
 * their class/machine fields are the authoritative proof that a downloaded package can run in
 * this process — far stronger than the ABI directory name alone.
 */
enum class EngineAbi(
    val abi: String,
    val elfClass: Int,
    val elfMachine: Int,
) {
    // ELF class: 1 = 32-bit, 2 = 64-bit. e_machine values are from the ELF specification.
    ARM64_V8A("arm64-v8a", 2, 183), // EM_AARCH64
    ARMEABI_V7A("armeabi-v7a", 1, 40), // EM_ARM
    X86_64("x86_64", 2, 62), // EM_X86_64
    X86("x86", 1, 3), // EM_386
    ;

    companion object {
        fun fromAbi(abi: String?): EngineAbi? = entries.firstOrNull { it.abi == abi }
    }
}

/**
 * Pure ABI policy, unit-tested without Android:
 *
 * * the *process* ABI is the first ABI of the matching 64/32-bit list reported by Android;
 * * a bundle is usable only when the engine has a package for exactly that ABI.
 *
 * Choosing a later ABI from `Build.SUPPORTED_ABIS` (for example arm64-v8a on an x86_64 device
 * that offers ARM translation) would install libraries this process cannot load. Returning null
 * is the safe answer: the optional engine is simply not offered, and the built-in DOCX/XLSX/PPTX
 * renderers keep working.
 */
object EngineAbiSelection {

    fun availableAbi(
        is64Bit: Boolean,
        abis64: List<String>,
        abis32: List<String>,
        availableAbis: Set<String>,
    ): String? {
        val processOrder = if (is64Bit) abis64 else abis32
        val primary = processOrder.firstOrNull() ?: return null
        return primary.takeIf { it in availableAbis }
    }

    fun isRunnableOnProcess(
        abi: String,
        is64Bit: Boolean,
        abis64: List<String>,
        abis32: List<String>,
        availableAbis: Set<String>,
    ): Boolean = availableAbi(is64Bit, abis64, abis32, availableAbis) == abi
}

/**
 * Reads and checks the ELF identity of a native library. Only the first 20 header bytes are read,
 * so this is cheap even for the 180 MB engine library.
 */
object EngineElf {

    const val HEADER_BYTES = 20

    private const val ELF_MAGIC_0 = 0x7F
    private const val ELF_MAGIC_1 = 0x45 // 'E'
    private const val ELF_MAGIC_2 = 0x4C // 'L'
    private const val ELF_MAGIC_3 = 0x46 // 'F'
    private const val ELF_DATA_LITTLE_ENDIAN = 1

    fun identify(header: ByteArray): EngineAbi? {
        if (header.size < HEADER_BYTES) return null
        val b = header
        if ((b[0].toInt() and 0xFF) != ELF_MAGIC_0 ||
            (b[1].toInt() and 0xFF) != ELF_MAGIC_1 ||
            (b[2].toInt() and 0xFF) != ELF_MAGIC_2 ||
            (b[3].toInt() and 0xFF) != ELF_MAGIC_3
        ) {
            return null
        }
        if ((b[5].toInt() and 0xFF) != ELF_DATA_LITTLE_ENDIAN) return null
        val elfClass = b[4].toInt() and 0xFF
        val machine = (b[18].toInt() and 0xFF) or ((b[19].toInt() and 0xFF) shl 8)
        return EngineAbi.entries.firstOrNull {
            it.elfClass == elfClass && it.elfMachine == machine
        }
    }

    fun identify(file: File): EngineAbi? = try {
        file.inputStream().use { input ->
            val header = ByteArray(HEADER_BYTES)
            var read = 0
            while (read < header.size) {
                val n = input.read(header, read, header.size - read)
                if (n < 0) break
                read += n
            }
            identify(header)
        }
    } catch (e: Exception) {
        null
    }

    fun matches(file: File, expectedAbi: String): Boolean =
        EngineAbi.fromAbi(expectedAbi)?.let { identify(file) == it } ?: false

    /**
     * Throws a classified, UI-safe failure when [file] is not a native library for [expectedAbi].
     * Used before activation, never after a load has been attempted.
     */
    fun verify(file: File, expectedAbi: String) {
        val expected = EngineAbi.fromAbi(expectedAbi)
            ?: throw OfficeEngineInstallException(
                OfficeEngineFailure.UNSUPPORTED_DEVICE,
                "No engine architecture for $expectedAbi",
            )
        val actual = identify(file)
        if (actual != expected) {
            throw OfficeEngineInstallException(
                OfficeEngineFailure.WRONG_ARCHITECTURE,
                "Engine library architecture mismatch (expected ${expected.abi})",
            )
        }
    }
}
