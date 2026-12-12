package com.hmx.pdf.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the Settings → Personalization → Background → Gallery picker contract.
 *
 * The gallery button must launch the native photo picker (`PickVisualMedia`, images only), not the
 * Files/document UI (`OpenDocument`). The callback contract — persistable read grant, preference
 * write and background-state notification — must stay wired so the background survives a restart and
 * Reset keeps working. Cancellation passes `null`, which the existing callback already ignores.
 */
class BackgroundPhotoPickerSourceTest {

    private fun settingsSource(): String {
        val candidates = listOf(
            "src/main/java/com/hmx/pdf/ui/screen/SettingsScreen.kt",
            "app/src/main/java/com/hmx/pdf/ui/screen/SettingsScreen.kt"
        )
        return candidates.firstOrNull { File(it).exists() }?.let { File(it).readText() }
            ?: error("SettingsScreen.kt not found from ${System.getProperty("user.dir")}")
    }

    @Test
    fun galleryLaunchesNativePhotoPickerForImagesOnly() {
        val source = settingsSource()
        assertTrue(source.contains("ActivityResultContracts.PickVisualMedia()"))
        assertTrue(
            source.contains(
                "PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)"
            )
        )
        assertTrue(
            "Background gallery must not fall back to the Files/document picker",
            !source.contains("wallpaperPicker.launch(arrayOf(\"image/*\"))")
        )
    }

    @Test
    fun wallpaperCallbackRetainsPersistenceAndStateUpdate() {
        val source = settingsSource()
        assertTrue(source.contains("takePersistableUriPermission"))
        assertTrue(source.contains("AppSettingsManager.setCustomWallpaper(context, uri.toString())"))
        assertTrue(source.contains("onCustomWallpaperChanged(uri.toString())"))
        assertTrue(source.contains("AppSettingsManager.clearCustomWallpaper(context)"))
    }
}
