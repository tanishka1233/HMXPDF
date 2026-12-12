package com.hmx.pdf.ui.screen

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.spring
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hmx.pdf.R
import com.hmx.pdf.data.repository.AppSettingsManager
import com.hmx.pdf.data.repository.SaveLocationManager
import com.hmx.pdf.diagnostics.CrashDiagnostics
import com.hmx.pdf.office.OfficeEngine
import com.hmx.pdf.security.AppLockAuthenticator
import com.hmx.pdf.ui.components.AccentIconTile
import com.hmx.pdf.ui.components.GlassChoiceChip
import com.hmx.pdf.ui.components.GlassDialog
import com.hmx.pdf.ui.components.GlassDialogAction
import com.hmx.pdf.ui.components.GlassScreenHeaderRow
import com.hmx.pdf.ui.components.GlassScreenScaffold
import com.hmx.pdf.ui.components.LiquidButton
import com.hmx.pdf.ui.components.LiquidGlassDropdown
import com.hmx.pdf.ui.components.LiquidIconButton
import com.hmx.pdf.ui.components.rememberLanguageOptions
import com.hmx.pdf.ui.components.LiquidSlider
import com.hmx.pdf.ui.components.ToolPrimaryButton
import com.hmx.pdf.ui.components.liquidGlassPanel
import com.hmx.pdf.ui.components.rememberScreenBackdrop
import com.hmx.pdf.ui.theme.LiquidGlassColors
import com.hmx.pdf.ui.theme.ToolAccents
import com.hmx.pdf.ui.utils.rememberUISensor
import com.kyant.backdrop.backdrops.LayerBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings, rebuilt on the same kit the tool screens and Home use: [liquidGlassPanel] sections
 * (sampling the *sensor*, so their own highlight follows device tilt like every other panel
 * instead of the old bespoke [legacySectionBorder]-style flat card), [GlassChoiceChip] for every
 * picker instead of three hand-rolled [LiquidButton]s per picker, and ONE staggered [updateTransition]
 * entrance instead of twelve independent `animateFloatAsState` pairs. Every setting the old screen
 * had is still here and still does the same thing — this only changes how it looks and how many
 * animation clocks it costs to show it.
 */
@Composable
fun SettingsScreen(
    backdrop: LayerBackdrop,
    isDarkMode: Boolean = false,
    onDarkModeChanged: (Boolean) -> Unit = {},
    themeMode: Int = 0,
    onThemeModeChanged: (Int) -> Unit = {},
    showWallpaper: Boolean = true,
    onShowWallpaperChanged: (Boolean) -> Unit = {},
    reduceGlassMotion: Boolean = false,
    onReduceGlassMotionChanged: (Boolean) -> Unit = {},
    hasCustomWallpaper: Boolean = false,
    onCustomWallpaperChanged: (String?) -> Unit = {},
    selectedLocale: String = "en",
    onLocaleChanged: (String) -> Unit = {},
    onReplayOnboarding: () -> Unit = {}
) {
    val isLight = !isDarkMode
    val ink = LiquidGlassColors.text(isDarkMode)
    val sub = LiquidGlassColors.secondary(isDarkMode)
    val context = LocalContext.current
    val uiSensor = rememberUISensor()
    val settingsScope = rememberCoroutineScope()
    val openRepo = remember(context) { { openExternalLink(context, "https://github.com/HMXPANEL/HMXPDF.git") } }

    var autoCompress by remember { mutableStateOf(AppSettingsManager.getAutoCompress(context)) }
    var keepOriginal by remember { mutableStateOf(AppSettingsManager.getKeepOriginal(context)) }
    var rememberRecentFiles by remember { mutableStateOf(AppSettingsManager.getRememberRecentFiles(context)) }
    var keepLocalCopies by remember { mutableStateOf(AppSettingsManager.getKeepLocalCopies(context)) }
    var quickPreview by remember { mutableStateOf(AppSettingsManager.getQuickPreviewEnabled(context)) }
    var appLock by remember { mutableStateOf(AppSettingsManager.getAppLockEnabled(context)) }
    var savedReports by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        savedReports = withContext(Dispatchers.IO) { CrashDiagnostics.count(context) }
    }
    var defaultQuality by remember { mutableFloatStateOf(AppSettingsManager.getDefaultQuality(context)) }
    LaunchedEffect(defaultQuality) {
        delay(300L)
        AppSettingsManager.setDefaultQuality(context, defaultQuality)
    }

    var saveUri by remember { mutableStateOf(SaveLocationManager.getSaveUri(context)) }
    // Non-null while the "Delete Office engine?" dialog is up; holds the size it will free.
    var officeEngineDeleteSize by remember { mutableStateOf<Long?>(null) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            val displayPath = uri.lastPathSegment?.replace("primary:", "") ?: uri.toString()
            SaveLocationManager.setSaveLocation(context, uri, displayPath)
            saveUri = uri
        }
    }
    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            AppSettingsManager.setCustomWallpaper(context, uri.toString())
            onCustomWallpaperChanged(uri.toString())
        }
    }

    var isVisible by remember { mutableStateOf(com.hmx.pdf.ui.utils.TabEntranceState.settingsShown) }
    LaunchedEffect(Unit) {
        com.hmx.pdf.ui.utils.TabEntranceState.settingsShown = true
        isVisible = true
    }
    // One transition for every section's entrance, staggered by index — the same device ToolsScreen
    // uses, in place of the old screen's twelve separate `animateFloatAsState` pairs (six panels,
    // each with its own alpha *and* offsetY Animatable, all running concurrently from first frame).
    val entrance = updateTransition(isVisible, label = "settingsEntrance")

    val screenBackdrop = rememberScreenBackdrop(backdrop)
    // iOS-style: the root is a short index of rows; each topic opens on its own page. The root only
    // ever composes three small glass panels, which is what keeps this tab switch light.
    var page by rememberSaveable { mutableIntStateOf(PageIndex) }
    // First-use tutorial (new in 2.1): point at the Liquid Glass page once.
    var showGlassTour by remember { mutableStateOf(!com.hmx.pdf.data.repository.OnboardingManager.hasSeenGlassSettingsTour(context)) }
    fun finishGlassTour() {
        showGlassTour = false
        com.hmx.pdf.data.repository.OnboardingManager.markGlassSettingsTourSeen(context)
    }
    // The real installed version (the old hard-coded string still said 1.1.0).
    val versionName = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    val versionLabel = stringResource(R.string.settings_version_label) + " " + versionName
    // A sub-page is a focused task: the app's tab bar steps away while it is open.
    androidx.compose.runtime.SideEffect { SettingsSubPage.open = page != PageIndex }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { SettingsSubPage.open = false } }
    LaunchedEffect(Unit) {
        if (OfficeEngine.focusSettingsSection.value) {
            OfficeEngine.focusSettingsSection.value = false
            page = PageOffice
        }
    }
    BackHandler(enabled = page != PageIndex) { page = PageIndex }
    val pageTitle = when (page) {
        PageAppearance -> stringResource(R.string.settings_appearance)
        PageLanguage -> stringResource(R.string.settings_language)
        PageFiles -> stringResource(R.string.settings_file_handling)
        PagePersonal -> stringResource(R.string.settings_personalization)
        PageAbout -> stringResource(R.string.settings_about)
        PageLicenses -> stringResource(R.string.settings_licenses)
        PageOffice -> stringResource(R.string.office_engine_title)
        PageGlass -> stringResource(R.string.settings_glass)
        else -> stringResource(R.string.settings_title)
    }
    Box(Modifier.fillMaxSize()) {
        GlassScreenScaffold(
            backdrop = backdrop,
            screenBackdrop = screenBackdrop,
            contentBottomPadding = 84.dp,
            header = { headerBackdrop ->
                GlassScreenHeaderRow(
                    title = pageTitle,
                    backdrop = headerBackdrop,
                    onBack = if (page != PageIndex) ({ page = PageIndex }) else null,
                    // Holding Back on a Settings page returns to Settings itself. The app-wide
                    // default (back to the library) popped all the way Home from in here.
                    onBackLongPress = if (page != PageIndex) ({ page = PageIndex }) else null,
                    backLongPressLabel = stringResource(R.string.settings_title),
                    modifier = entrance.sectionFade(0)
                )
            }
        ) { contentPadding ->
          AnimatedContent(
            targetState = page,
            transitionSpec = {
                // Push / pop: the new page slides in from the side it lives on, on a soft spring.
                val forward = targetState != PageIndex
                val dir = if (forward) 1 else -1
                (fadeIn(tween(200)) + slideInHorizontally(spring(dampingRatio = 0.74f, stiffness = 380f)) { dir * it / 4 }) togetherWith
                    (fadeOut(tween(140)) + slideOutHorizontally(spring(dampingRatio = 1f, stiffness = 520f)) { -dir * it / 6 })
            },
            label = "settingsPage"
          ) { p ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (p == PageIndex) {
                    val themeLabel = when (themeMode) {
                        1 -> stringResource(R.string.settings_theme_light)
                        2 -> stringResource(R.string.settings_theme_dark)
                        else -> stringResource(R.string.settings_theme_auto)
                    }
                    val langLabel = rememberLanguageOptions().firstOrNull { it.value == selectedLocale }?.label.orEmpty()
                    SettingsSection(backdrop, uiSensor, entrance.sectionFade(1), padding = 8.dp, gap = 0.dp) {
                        SettingsNavRow(Icons.Rounded.Tune, LiquidGlassColors.Orange, stringResource(R.string.settings_appearance), themeLabel, ink, sub) { page = PageAppearance }
                        SettingsDivider(isLight)
                        SettingsNavRow(Icons.Rounded.AutoAwesome, LiquidGlassColors.Teal, stringResource(R.string.settings_glass), null, ink, sub) { if (showGlassTour) finishGlassTour(); page = PageGlass }
                        SettingsDivider(isLight)
                        SettingsNavRow(Icons.Rounded.Language, LiquidGlassColors.Blue, stringResource(R.string.settings_language), langLabel, ink, sub) { page = PageLanguage }
                        SettingsDivider(isLight)
                        SettingsNavRow(Icons.Rounded.Wallpaper, LiquidGlassColors.Indigo, stringResource(R.string.settings_personalization), null, ink, sub) { page = PagePersonal }
                    }
                    com.hmx.pdf.ui.components.GlassGuideCallout(
                        visible = showGlassTour,
                        title = stringResource(R.string.tour_glass_title),
                        message = stringResource(R.string.tour_glass_message),
                        backdrop = backdrop,
                        isLastStep = true,
                        pointsUp = true,
                        onNext = ::finishGlassTour,
                        onSkip = ::finishGlassTour,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SettingsSection(backdrop, uiSensor, entrance.sectionFade(2), padding = 8.dp, gap = 0.dp) {
                        SettingsNavRow(Icons.Rounded.FolderOpen, LiquidGlassColors.Teal, stringResource(R.string.settings_file_handling), null, ink, sub) { page = PageFiles }
                        SettingsDivider(isLight)
                        SettingsNavRow(Icons.Rounded.Description, LiquidGlassColors.Green, stringResource(R.string.office_engine_title), null, ink, sub) { page = PageOffice }
                    }
                    SettingsSection(backdrop, uiSensor, entrance.sectionFade(3), padding = 8.dp, gap = 0.dp) {
                        SettingsNavRow(Icons.Rounded.Info, LiquidGlassColors.Blue, stringResource(R.string.settings_about), versionLabel, ink, sub) { page = PageAbout }
                        SettingsDivider(isLight)
                        SettingsNavRow(Icons.Rounded.Code, LiquidGlassColors.Purple, stringResource(R.string.settings_licenses), null, ink, sub) { page = PageLicenses }
                    }
                }
                // ── Appearance ──
                if (p == PageAppearance) SettingsSection(backdrop, uiSensor, Modifier) {
                    SettingsSectionHeader(Icons.Rounded.Tune, stringResource(R.string.settings_appearance), ink)
                    data class ThemeOption(val idx: Int, val label: String, val icon: ImageVector, val accent: Color)
                    val options = listOf(
                        ThemeOption(0, stringResource(R.string.settings_theme_auto), Icons.Rounded.PhoneAndroid, LiquidGlassColors.Blue),
                        ThemeOption(1, stringResource(R.string.settings_theme_light), Icons.Rounded.LightMode, LiquidGlassColors.Orange),
                        ThemeOption(2, stringResource(R.string.settings_theme_dark), Icons.Rounded.DarkMode, LiquidGlassColors.Purple)
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        options.forEach { option ->
                            GlassChoiceChip(
                                label = option.label,
                                selected = themeMode == option.idx,
                                onClick = { onThemeModeChanged(option.idx) },
                                backdrop = backdrop,
                                accent = option.accent,
                                icon = option.icon,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    BasicText(
                        when (themeMode) {
                            1 -> stringResource(R.string.settings_theme_light_desc)
                            2 -> stringResource(R.string.settings_theme_dark_desc)
                            else -> stringResource(R.string.settings_theme_auto_desc)
                        },
                        style = TextStyle(sub, 12.sp)
                    )
                    SettingsDivider(isLight)
                    // #74: dark pages follow the app's dark mode, so night reading needs no tap.
                    var autoDarkPages by remember { mutableStateOf(com.hmx.pdf.data.repository.AppSettingsManager.getAutoDarkPages(context)) }
                    SettingsToggleRow(
                        icon = Icons.Rounded.DarkMode,
                        title = stringResource(R.string.settings_auto_dark_pages),
                        desc = stringResource(R.string.settings_auto_dark_pages_desc),
                        checked = autoDarkPages,
                        onCheckedChange = {
                            autoDarkPages = it
                            com.hmx.pdf.data.repository.AppSettingsManager.setAutoDarkPages(context, it)
                        },
                        backdrop = backdrop
                    )
                    SettingsDivider(isLight)
                    // #85: page margins trimmed in the viewer, so the text fills the screen.
                    var trimMargins by remember { mutableStateOf(com.hmx.pdf.data.repository.AppSettingsManager.getTrimMargins(context)) }
                    SettingsToggleRow(
                        icon = Icons.Rounded.Crop,
                        title = stringResource(R.string.settings_trim_margins),
                        desc = stringResource(R.string.settings_trim_margins_desc),
                        checked = trimMargins,
                        onCheckedChange = {
                            trimMargins = it
                            com.hmx.pdf.data.repository.AppSettingsManager.setTrimMargins(context, it)
                        },
                        backdrop = backdrop
                    )
                    SettingsDivider(isLight)
                    // #84: one page per screen, turned with a sideways swipe.
                    var bookMode by remember { mutableStateOf(com.hmx.pdf.data.repository.AppSettingsManager.getBookMode(context)) }
                    SettingsToggleRow(
                        icon = Icons.Rounded.AutoStories,
                        title = stringResource(R.string.settings_book_mode),
                        desc = stringResource(R.string.settings_book_mode_desc),
                        checked = bookMode,
                        onCheckedChange = {
                            bookMode = it
                            com.hmx.pdf.data.repository.AppSettingsManager.setBookMode(context, it)
                        },
                        backdrop = backdrop
                    )
                    SettingsDivider(isLight)
                    SettingsToggleRow(
                        icon = Icons.Rounded.Vibration,
                        title = stringResource(R.string.settings_reduce_glass_motion),
                        desc = stringResource(R.string.settings_reduce_glass_motion_desc),
                        checked = reduceGlassMotion,
                        onCheckedChange = onReduceGlassMotionChanged,
                        backdrop = backdrop
                    )
                }

                if (p == PageGlass) GlassTuningPage(backdrop, uiSensor, ink, sub)
                // ── Language ──
                if (p == PageLanguage) SettingsSection(backdrop, uiSensor, Modifier) {
                    SettingsSectionHeader(Icons.Rounded.Language, stringResource(R.string.settings_language), ink)
                    LiquidGlassDropdown(
                        options = rememberLanguageOptions(),
                        selected = selectedLocale,
                        onSelect = onLocaleChanged,
                        backdrop = backdrop,
                        leadingIcon = Icons.Rounded.Language,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // ── Save Location + File Handling + Default Quality ── one panel: three related
                // "how documents are handled" topics, each keeping its own sub-header, so scrolling
                // past this part of the screen pays for one glass surface instead of three.
                if (p == PageFiles) SettingsSection(backdrop, uiSensor, Modifier, gap = 4.dp) {
                    SettingsSectionHeader(Icons.Rounded.FolderOpen, stringResource(R.string.settings_save_location), LiquidGlassColors.Blue, bottomPad = 8.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(LiquidGlassColors.neutralSurface(isDarkMode))
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AccentIconTile(Icons.Rounded.FolderOpen, LiquidGlassColors.Blue, size = 40, iconSize = 20)
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                if (saveUri != null) stringResource(R.string.settings_custom_directory) else stringResource(R.string.settings_default_directory),
                                style = TextStyle(ink, 14.sp, FontWeight.SemiBold)
                            )
                            val path = saveUri?.let { it.lastPathSegment?.replace("primary:", "") ?: it.toString() }
                                ?: stringResource(R.string.settings_default_path)
                            BasicText(path, style = TextStyle(sub, 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ToolPrimaryButton(
                            text = stringResource(R.string.settings_change_folder),
                            onClick = { folderPicker.launch(null) },
                            backdrop = backdrop,
                            accent = LiquidGlassColors.Teal,
                            modifier = Modifier.weight(1f)
                        )
                        if (saveUri != null) {
                            ToolPrimaryButton(
                                text = stringResource(R.string.settings_reset),
                                onClick = { SaveLocationManager.clearSaveLocation(context); saveUri = null },
                                backdrop = backdrop,
                                accent = LiquidGlassColors.Orange
                            )
                        }
                    }

                    SettingsDivider(isLight)
                    SettingsSectionHeader(Icons.Rounded.Description, stringResource(R.string.settings_file_handling), ink, bottomPad = 8.dp)
                    SettingsToggleRow(
                        icon = Icons.Rounded.Visibility,
                        title = stringResource(R.string.settings_quick_preview),
                        desc = stringResource(R.string.settings_quick_preview_desc),
                        checked = quickPreview,
                        onCheckedChange = {
                            quickPreview = it
                            AppSettingsManager.setQuickPreviewEnabled(context, it)
                        },
                        backdrop = backdrop
                    )
                    SettingsDivider(isLight)
                    SettingsToggleRow(
                        icon = Icons.Rounded.Compress,
                        title = stringResource(R.string.settings_auto_compress),
                        desc = stringResource(R.string.settings_auto_compress_desc),
                        checked = autoCompress,
                        onCheckedChange = { autoCompress = it; AppSettingsManager.setAutoCompress(context, it) },
                        backdrop = backdrop
                    )
                    SettingsDivider(isLight)
                    SettingsToggleRow(
                        icon = Icons.Rounded.FileCopy,
                        title = stringResource(R.string.settings_keep_original),
                        desc = stringResource(R.string.settings_keep_original_desc),
                        checked = keepOriginal,
                        onCheckedChange = { keepOriginal = it; AppSettingsManager.setKeepOriginal(context, it) },
                        backdrop = backdrop
                    )
                    SettingsDivider(isLight)
                    SettingsToggleRow(
                        icon = Icons.Rounded.Description,
                        title = stringResource(R.string.settings_remember_recent_files),
                        desc = stringResource(R.string.settings_remember_recent_files_desc),
                        checked = rememberRecentFiles,
                        onCheckedChange = { rememberRecentFiles = it; AppSettingsManager.setRememberRecentFiles(context, it) },
                        backdrop = backdrop
                    )
                    SettingsDivider(isLight)
                    SettingsToggleRow(
                        icon = Icons.Rounded.FolderOpen,
                        title = stringResource(R.string.settings_keep_local_copies),
                        desc = stringResource(R.string.settings_keep_local_copies_desc),
                        checked = keepLocalCopies,
                        onCheckedChange = {
                            keepLocalCopies = it
                            settingsScope.launch(Dispatchers.IO) { AppSettingsManager.setKeepLocalCopies(context, it) }
                        },
                        backdrop = backdrop
                    )

                    SettingsDivider(isLight)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        SettingsSectionHeader(Icons.Rounded.HighQuality, stringResource(R.string.settings_compression_quality), LiquidGlassColors.Blue, bottomPad = 0.dp)
                        Box(
                            Modifier.clip(RoundedCornerShape(8.dp)).background(LiquidGlassColors.Blue.copy(0.14f)).padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            BasicText("${(defaultQuality * 100).toInt()}%", style = TextStyle(LiquidGlassColors.Blue, 13.sp, FontWeight.Bold))
                        }
                    }
                    LiquidSlider(
                        value = { defaultQuality },
                        onValueChange = { defaultQuality = ((it * 100f).toInt() / 100f).coerceIn(0f, 1f) },
                        valueRange = 0f..1f,
                        visibilityThreshold = 0.005f,
                        backdrop = backdrop,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        BasicText(stringResource(R.string.settings_smaller_size), style = TextStyle(sub.copy(0.7f), 11.sp))
                        BasicText(stringResource(R.string.settings_higher_quality), style = TextStyle(sub.copy(0.7f), 11.sp))
                    }
                }

                // ── Personalization ──
                if (p == PagePersonal) SettingsSection(backdrop, uiSensor, Modifier, gap = 4.dp) {
                    SettingsSectionHeader(Icons.Rounded.Wallpaper, stringResource(R.string.settings_personalization), ink, bottomPad = 8.dp)
                    SettingsToggleRow(
                        icon = Icons.Rounded.Vibration,
                        title = stringResource(R.string.settings_haptics),
                        desc = stringResource(R.string.settings_haptics_desc),
                        checked = com.hmx.pdf.ui.components.GlassSettings.hapticsEnabled,
                        onCheckedChange = { com.hmx.pdf.ui.components.GlassSettings.setHaptics(context, it) },
                        backdrop = backdrop
                    )
                    SettingsDivider(isLight)
                    // The viewer's open/share morph: swap what the tap and the hold-and-swipe do.
                    var invertShareMorph by remember { mutableStateOf(AppSettingsManager.getInvertShareMorph(context)) }
                    SettingsToggleRow(
                        icon = Icons.Rounded.SwapVert,
                        title = stringResource(R.string.settings_invert_share_morph),
                        desc = stringResource(R.string.settings_invert_share_morph_desc),
                        checked = invertShareMorph,
                        onCheckedChange = { invertShareMorph = it; AppSettingsManager.setInvertShareMorph(context, it) },
                        backdrop = backdrop
                    )
                    SettingsDivider(isLight)
                    SettingsToggleRow(
                        icon = Icons.Rounded.Wallpaper,
                        title = stringResource(R.string.settings_background),
                        desc = stringResource(R.string.settings_background_desc),
                        checked = showWallpaper,
                        onCheckedChange = onShowWallpaperChanged,
                        backdrop = backdrop
                    )
                    if (showWallpaper) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp, start = 46.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ToolPrimaryButton(
                                text = stringResource(R.string.settings_bg_gallery),
                                onClick = { wallpaperPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                backdrop = backdrop,
                                accent = LiquidGlassColors.Indigo,
                                icon = Icons.Rounded.PhotoLibrary,
                                modifier = Modifier.weight(1f)
                            )
                            LiquidIconButton(
                                onClick = { AppSettingsManager.clearCustomWallpaper(context); onCustomWallpaperChanged(null) },
                                backdrop = backdrop,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, stringResource(R.string.settings_reset), Modifier.size(18.dp), if (hasCustomWallpaper) ink else ink.copy(0.4f))
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    SettingsDivider(isLight)
                    SettingsSectionHeader(Icons.Rounded.Lock, stringResource(R.string.settings_security), ink, bottomPad = 8.dp)
                    val lockAvailable = remember { AppLockAuthenticator.canAuthenticate(context) }
                    SettingsToggleRow(
                        icon = Icons.Rounded.Lock,
                        title = stringResource(R.string.settings_app_lock),
                        desc = if (lockAvailable) {
                            stringResource(R.string.settings_app_lock_desc)
                        } else {
                            stringResource(R.string.settings_app_lock_unavailable)
                        },
                        checked = appLock,
                        enabled = lockAvailable || appLock,
                        onCheckedChange = { value ->
                            if (!value || lockAvailable) {
                                appLock = value
                                AppSettingsManager.setAppLockEnabled(context, value)
                            }
                        },
                        backdrop = backdrop
                    )
                    Spacer(Modifier.height(12.dp))
                    ToolPrimaryButton(
                        text = stringResource(R.string.settings_replay_onboarding),
                        onClick = onReplayOnboarding,
                        backdrop = backdrop,
                        accent = LiquidGlassColors.Purple,
                        icon = Icons.Rounded.AutoAwesome,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // ── About & Open Source + Licenses ── one panel: the credits list is part of "about
                // the app", not a topic of its own, and folding it in here removes the single
                // heaviest remaining glass surface (the longest scroll content on the screen).
                if (p == PageAbout) SettingsSection(backdrop, uiSensor, Modifier, padding = 24.dp, horizontalAlignment = Alignment.CenterHorizontally) {
                    AccentIconTile(Icons.Rounded.Info, LiquidGlassColors.Blue, size = 56, iconSize = 28)
                    BasicText("HMX PDF", style = TextStyle(ink, 20.sp, FontWeight.Bold))
                    BasicText(versionLabel, style = TextStyle(sub, 13.sp))
                    BasicText(stringResource(R.string.settings_made_by), style = TextStyle(sub, 13.sp, textAlign = TextAlign.Center))
                    Spacer(Modifier.height(4.dp))
                    ToolPrimaryButton(
                        text = stringResource(R.string.settings_star_github),
                        onClick = openRepo,
                        backdrop = backdrop,
                        accent = ToolAccents.Star,
                        icon = Icons.Rounded.Star,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    SettingsDivider(isLight)
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AccentIconTile(Icons.Rounded.BugReport, LiquidGlassColors.Teal, size = 40, iconSize = 20)
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                stringResource(R.string.settings_crash_reports),
                                style = TextStyle(ink, 15.sp, FontWeight.Medium)
                            )
                            BasicText(
                                stringResource(R.string.settings_crash_reports_desc, savedReports),
                                style = TextStyle(sub, 12.sp)
                            )
                        }
                        if (savedReports > 0) {
                            ToolPrimaryButton(
                                text = stringResource(R.string.settings_delete_reports),
                                onClick = {
                                    settingsScope.launch {
                                        withContext(Dispatchers.IO) { CrashDiagnostics.clear(context) }
                                        savedReports = 0
                                    }
                                },
                                backdrop = backdrop,
                                accent = LiquidGlassColors.Red
                            )
                        }
                    }
                    BasicText(stringResource(R.string.settings_open_source), style = TextStyle(sub.copy(0.7f), 11.sp, textAlign = TextAlign.Center))
                }

                if (p == PageLicenses) SettingsSection(backdrop, uiSensor, Modifier) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        OpenSourceCredits.forEachIndexed { index, credit ->
                            if (index > 0) SettingsDivider(isLight)
                            LicenseItem(credit.name, credit.author, credit.license, credit.url, ink, sub)
                        }
                        SettingsDivider(isLight)
                        BasicText(stringResource(R.string.settings_license_notice), style = TextStyle(sub.copy(0.7f), 11.sp, lineHeight = 16.sp))
                    }
                }

                // ── Office engine (optional, powered by LibreOffice) ──
                if (p == PageOffice) OfficeEngineSettingsSection(
                    backdrop = backdrop,
                    isLight = isLight,
                    textColor = ink,
                    labelColor = ink,
                    subColor = sub,
                    onRequestDelete = { officeEngineDeleteSize = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlassPanel(backdrop, uiSensor, withShadow = false)
                        .padding(20.dp)
                )
            }
          }
        }
    }
    // Outside the scaffold's captured layer so it refracts the live screen (wallpaper + content).
    GlassDialog(
        visible = officeEngineDeleteSize != null,
        onDismiss = { officeEngineDeleteSize = null },
        backdrop = screenBackdrop.glass,
        title = stringResource(R.string.office_engine_delete_title),
        actions = {
            GlassDialogAction(text = stringResource(R.string.office_engine_cancel), onClick = { officeEngineDeleteSize = null })
            GlassDialogAction(
                text = stringResource(R.string.office_engine_delete),
                onClick = { officeEngineDeleteSize = null; OfficeEngine.installer(context).uninstall() },
                primary = true,
                destructive = true
            )
        }
    ) {
        BasicText(
            stringResource(R.string.office_engine_delete_message, android.text.format.Formatter.formatShortFileSize(context, officeEngineDeleteSize ?: 0L)),
            style = TextStyle(ink, 14.sp, lineHeight = 20.sp)
        )
    }
}

// With panels now merged down to 7 sections (was 9), the cascade is shorter on its own, but the
// per-step/duration values were still the original, slower ones -- the last section didn't finish
// appearing until ~725ms after landing on the screen, which on top of the nav transition itself
// read as "the screen is still loading" rather than a snappy tab switch.
internal const val SettingsStaggerStepMs = 20

private const val PageIndex = 0

/** Whether a Settings sub-page (Appearance, Language…) is open — the app hides its tab bar then. */
object SettingsSubPage {
    var open by androidx.compose.runtime.mutableStateOf(false)
}
private const val PageAppearance = 1
private const val PageLanguage = 2
private const val PageFiles = 3
private const val PagePersonal = 4
private const val PageAbout = 5
private const val PageLicenses = 6
private const val PageOffice = 7
private const val PageGlass = 8
