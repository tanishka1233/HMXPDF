package com.hmx.pdf.office

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Compatibility is a pure data decision, so every supported ABI/API/memory/storage combination is
 * exercised here without a device. The same tests explain the two-arm64-device investigation:
 * identical ABI does not imply identical heap ceiling or free storage.
 */
class EngineCompatibilityTest {

    private fun profile(
        apiLevel: Int = 30,
        is64Bit: Boolean = true,
        abis64: List<String> = listOf("arm64-v8a"),
        abis32: List<String> = listOf("armeabi-v7a"),
        maxHeapBytes: Long = 1024L * 1024 * 1024,
        freeStorageBytes: Long = 10L * 1024 * 1024 * 1024,
        alreadyDownloadedBytes: Long = 0L,
        installedEngineBytes: Long = 0L,
    ) = DeviceProfile(
        apiLevel = apiLevel,
        is64Bit = is64Bit,
        abis64 = abis64,
        abis32 = abis32,
        maxHeapBytes = maxHeapBytes,
        freeStorageBytes = freeStorageBytes,
        alreadyDownloadedBytes = alreadyDownloadedBytes,
        installedEngineBytes = installedEngineBytes,
    )

    @Test
    fun selectsArm64ForA64BitArmProcess() {
        val report = EngineCompatibility.selectPackage(30, true, listOf("arm64-v8a"), listOf("armeabi-v7a"))
        assertTrue(report.supported)
        assertEquals("arm64-v8a", report.bundle?.abi)
        assertEquals("arm64-v8a", report.processAbi)
    }

    @Test
    fun selectsArmv7ForA32BitArmProcess() {
        val report = EngineCompatibility.selectPackage(30, false, listOf("arm64-v8a"), listOf("armeabi-v7a"))
        assertTrue(report.supported)
        assertEquals("armeabi-v7a", report.bundle?.abi)
    }

    @Test
    fun x86AndX8664AreNotAdvertisedWithoutBinaries() {
        val x64 = EngineCompatibility.selectPackage(30, true, listOf("x86_64"), listOf("x86"))
        assertEquals(OfficeEngineUnavailable.ABI, x64.unavailable)
        assertNull(x64.bundle)

        val x86 = EngineCompatibility.selectPackage(30, false, listOf("x86_64"), listOf("x86"))
        assertEquals(OfficeEngineUnavailable.ABI, x86.unavailable)
        assertNull(x86.bundle)
    }

    @Test
    fun neverPicksALaterTranslatedAbiFromTheList() {
        // An x86_64 process with an arm64 translation entry must not install ARM libraries.
        val report = EngineCompatibility.selectPackage(
            30,
            true,
            listOf("x86_64", "arm64-v8a"),
            listOf("x86", "armeabi-v7a"),
        )
        assertEquals(OfficeEngineUnavailable.ABI, report.unavailable)
        assertNull(report.bundle)
    }

    @Test
    fun apiBelowPackageMinimumIsUnsupported() {
        val bundle = OfficeEngineManifest.bundleForAbi("arm64-v8a")!!
        val old = EngineCompatibility.evaluate(
            profile(apiLevel = bundle.minApi - 1),
            listOf(bundle),
        )
        assertEquals(OfficeEngineUnavailable.ANDROID_VERSION, old.unavailable)
        assertEquals(bundle, old.bundle)

        val exact = EngineCompatibility.evaluate(
            profile(apiLevel = bundle.minApi),
            listOf(bundle),
        )
        assertTrue(exact.supported)
    }

    @Test
    fun heapCeilingIsComparedWithThePackagesDecoderNotWithDeviceRam() {
        val arm64 = OfficeEngineManifest.bundleForAbi("arm64-v8a")!!
        val arm = OfficeEngineManifest.bundleForAbi("armeabi-v7a")!!

        val arm64Short = EngineCompatibility.evaluate(
            profile(maxHeapBytes = 256L * 1024 * 1024),
            listOf(arm64),
        )
        assertEquals(OfficeEngineUnavailable.MEMORY, arm64Short.unavailable)
        assertEquals(OfficeEngineMemory.minimumHeapBytes(arm64.decoderBytes), arm64Short.requiredHeapBytes)
        assertNull(arm64Short.requiredStorageBytes)

        val arm64Fine = EngineCompatibility.evaluate(
            profile(maxHeapBytes = 512L * 1024 * 1024),
            listOf(arm64),
        )
        assertTrue(arm64Fine.supported)

        // The 32-bit bundle has a 192 MiB dictionary: a 200 MiB heap is enough for it.
        val armAt199 = EngineCompatibility.evaluate(
            profile(is64Bit = false, maxHeapBytes = 199L * 1024 * 1024),
            listOf(arm),
        )
        assertEquals(OfficeEngineUnavailable.MEMORY, armAt199.unavailable)
        val armAt200 = EngineCompatibility.evaluate(
            profile(is64Bit = false, maxHeapBytes = 200L * 1024 * 1024),
            listOf(arm),
        )
        assertTrue(armAt200.supported)
    }

    @Test
    fun twoArm64DevicesCanDifferByIdenticalAbiButDifferentHeapCeiling() {
        val deviceA = EngineCompatibility.evaluate(profile(maxHeapBytes = 512L * 1024 * 1024))
        val deviceB = EngineCompatibility.evaluate(profile(maxHeapBytes = 256L * 1024 * 1024))
        assertEquals("arm64-v8a", deviceA.processAbi)
        assertEquals("arm64-v8a", deviceB.processAbi)
        assertTrue(deviceA.supported)
        assertEquals(OfficeEngineUnavailable.MEMORY, deviceB.unavailable)
    }

    @Test
    fun storageIsEvaluatedIndependentlyFromMemory() {
        val bundle = OfficeEngineManifest.bundleForAbi("arm64-v8a")!!
        val required = OfficeEngineStateMapper.requiredFreeBytes(
            archiveBytes = bundle.sizeBytes,
            alreadyHaveBytes = 0L,
            existingEngineBytes = 0L,
            extractedBytes = bundle.extractedBytes,
        )

        val short = EngineCompatibility.evaluate(
            profile(freeStorageBytes = required - 1),
            listOf(bundle),
        )
        assertEquals(OfficeEngineUnavailable.STORAGE, short.unavailable)
        assertEquals(required, short.requiredStorageBytes)
        assertNull(short.requiredHeapBytes)

        val exact = EngineCompatibility.evaluate(
            profile(freeStorageBytes = required),
            listOf(bundle),
        )
        assertTrue(exact.supported)
    }

    @Test
    fun resumableDownloadAndExistingEngineAreCountedInTheStorageBudget() {
        val bundle = OfficeEngineManifest.bundleForAbi("arm64-v8a")!!
        val full = OfficeEngineStateMapper.requiredFreeBytes(
            bundle.sizeBytes, 0L, 0L, bundle.extractedBytes
        )
        val resume = EngineCompatibility.evaluate(
            profile(
                freeStorageBytes = full - 1,
                alreadyDownloadedBytes = bundle.sizeBytes,
            ),
            listOf(bundle),
        )
        assertTrue(resume.supported)

        val withOldEngine = EngineCompatibility.evaluate(
            profile(
                freeStorageBytes = full - 1,
                installedEngineBytes = 10L * 1024 * 1024,
            ),
            listOf(bundle),
        )
        assertEquals(OfficeEngineUnavailable.STORAGE, withOldEngine.unavailable)
    }

    @Test
    fun unverifiedPackagesAreNeverSelected() {
        val arm64 = OfficeEngineManifest.bundleForAbi("arm64-v8a")!!
        val unverified = arm64.copy(verified = false)
        val report = EngineCompatibility.evaluate(profile(), listOf(unverified))
        assertEquals(OfficeEngineUnavailable.ABI, report.unavailable)
        assertNull(report.bundle)
    }

    @Test
    fun everySupportedAbiWorksAcrossTheVerifiedAndroidApiRange() {
        // API 21 is the verified build target; exercise it through current Android releases so
        // adding a new API cannot silently break selection.
        for (bundle in OfficeEngineManifest.bundles) {
            for (api in 21..36) {
                val report = EngineCompatibility.selectPackage(
                    apiLevel = api,
                    is64Bit = bundle.abi == "arm64-v8a",
                    abis64 = if (bundle.abi == "arm64-v8a") listOf(bundle.abi) else listOf("x86_64"),
                    abis32 = if (bundle.abi == "armeabi-v7a") listOf(bundle.abi) else listOf("x86"),
                )
                assertTrue("${bundle.abi} on API $api", report.supported)
                assertEquals(bundle.abi, report.bundle?.abi)
            }
            val tooOld = EngineCompatibility.selectPackage(
                apiLevel = bundle.minApi - 1,
                is64Bit = bundle.abi == "arm64-v8a",
                abis64 = if (bundle.abi == "arm64-v8a") listOf(bundle.abi) else listOf("x86_64"),
                abis32 = if (bundle.abi == "armeabi-v7a") listOf(bundle.abi) else listOf("x86"),
            )
            assertEquals(OfficeEngineUnavailable.ANDROID_VERSION, tooOld.unavailable)
        }
    }

    @Test
    fun manifestAdvertisesOnlyVerifiedBinariesAndDocumentsTheirRequirements() {
        assertEquals(setOf("arm64-v8a", "armeabi-v7a"), OfficeEngineManifest.availableAbis())
        assertEquals(OfficeEngineManifest.availableAbis(), OfficeEngineManifest.bundles.map { it.abi }.toSet())
        for (bundle in OfficeEngineManifest.bundles) {
            assertTrue(bundle.verified)
            assertNotNull(EngineAbi.fromAbi(bundle.abi))
            assertEquals(OfficeEngineManifest.MIN_API, bundle.minApi)
            assertEquals(OfficeEngineManifest.VERSION, bundle.engineVersion)
            assertEquals(OfficeEngineManifest.DISPLAY_VERSION, bundle.displayVersion)
            assertEquals(64, bundle.sha256.length)
            assertTrue(bundle.sizeBytes > 0)
            assertTrue(bundle.decoderBytes > 0)
            assertTrue(bundle.extractedBytes > 0)
            assertTrue(bundle.bundleLibraries.contains("liblo-native-code.so"))
            assertTrue(bundle.bundleLibraries.contains("libc++_shared.so"))
            assertTrue(bundle.systemLibraries.contains("libandroid.so"))
            assertTrue(bundle.systemLibraries.contains("liblog.so"))
            assertEquals(0, bundle.url.indexOf("https://"))
        }
        assertNull(OfficeEngineManifest.bundleForAbi("x86"))
        assertNull(OfficeEngineManifest.bundleForAbi("x86_64"))
    }

    @Test
    fun elfClassAndMachineIdentifyEachAndroidAbi() {
        val headers = mapOf(
            EngineAbi.ARM64_V8A to elfHeader(2, 183),
            EngineAbi.ARMEABI_V7A to elfHeader(1, 40),
            EngineAbi.X86_64 to elfHeader(2, 62),
            EngineAbi.X86 to elfHeader(1, 3),
        )
        for ((expected, header) in headers) {
            assertEquals(expected, EngineElf.identify(header))
        }
        assertNull(EngineElf.identify(ByteArray(19)))
        assertNull(EngineElf.identify(ByteArray(20)))
    }

    private fun elfHeader(elfClass: Int, machine: Int): ByteArray {
        val b = ByteArray(EngineElf.HEADER_BYTES)
        b[0] = 0x7F
        b[1] = 'E'.code.toByte()
        b[2] = 'L'.code.toByte()
        b[3] = 'F'.code.toByte()
        b[4] = elfClass.toByte()
        b[5] = 1
        b[18] = (machine and 0xFF).toByte()
        b[19] = ((machine shr 8) and 0xFF).toByte()
        return b
    }
}
