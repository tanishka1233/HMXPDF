package com.hmx.pdf.ui.screen

import com.hmx.pdf.ui.components.GlassDialog
import com.hmx.pdf.ui.components.GlassDialogAction
import com.hmx.pdf.ui.components.GlassScreenHeaderRow
import com.hmx.pdf.ui.components.rememberScreenBackdrop
import com.hmx.pdf.ui.theme.ToolAccents
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hmx.pdf.R
import com.hmx.pdf.data.repository.RecentFilesManager
import com.hmx.pdf.data.repository.AppSettingsManager
import com.hmx.pdf.ui.components.CloseCrossIcon
import com.hmx.pdf.ui.components.GlassScreenScaffold
import com.hmx.pdf.ui.components.GlassSearchHeader
import com.hmx.pdf.ui.components.LiquidIconButton
import com.hmx.pdf.ui.components.liquidGlassPanel
import com.hmx.pdf.ui.theme.BrandFontFamily
import com.hmx.pdf.ui.theme.LiquidGlassColors
import com.hmx.pdf.ui.theme.LocalIsDarkMode
import com.hmx.pdf.ui.utils.rememberUISensor
import com.hmx.pdf.utils.DocKind
import com.hmx.pdf.utils.docKindOf
import com.kyant.backdrop.backdrops.LayerBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    backdrop: LayerBackdrop,
    onNavigateToOpenPdf: () -> Unit,
    onNavigateToScan: () -> Unit,
    // The stored display name travels with the uri. Re-querying DISPLAY_NAME at tap time is a
    // guess that fails exactly when it matters: a lapsed permission or a provider that answers with
    // its own internal name sends a .docx down the plain-PDF route. Recents already knows what the
    // file is called, so routing should ask recents.
    onRecentFileSelected: (Uri, String) -> Unit
) {
    val homeRecentLimit = 5
    val isDarkMode = LocalIsDarkMode.current
    val isLight = !isDarkMode
    val text = LiquidGlassColors.text(isDarkMode)
    val sub = LiquidGlassColors.secondary(isDarkMode)
    val accent = ToolAccents.Open
    val redAccent = LiquidGlassColors.Red
    val uiSensor = rememberUISensor()
    val context = LocalContext.current
    val homeScope = rememberCoroutineScope()
    // Hoisted so the file-info dialog (outside the scaffold) can refract the live screen.
    val screenBackdrop = rememberScreenBackdrop(backdrop)

    var recents by remember { mutableStateOf(RecentFilesManager.getRecents(context)) }
    // AppSettingsManager.KEY_REMEMBER_RECENT_FILES ("Remember recent files" in Settings).
    var recentFilesEnabled by remember { mutableStateOf(AppSettingsManager.getRememberRecentFiles(context)) }
    var showAllRecents by remember { mutableStateOf(false) }
    var recentQuery by remember { mutableStateOf("") }
    var searchActive by remember { mutableStateOf(false) }
    var selectedRecent by remember { mutableStateOf<com.hmx.pdf.data.repository.RecentFile?>(null) }
    // The row currently playing its exit animation because "Remove" was tapped in the long-press
    // menu. Swipe-to-delete drives its own exit from inside the row; this lets the menu path run the
    // exact same fade + container spring instead of snapping the row out of existence.
    var pendingDeleteUri by remember { mutableStateOf<String?>(null) }
    // Root-space bounds of the long-pressed row: the context menu grows out of it and the scrim
    // leaves a hole over it.
    var selectedRecentBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    // The last menu target, kept after dismissal so the menu can play its exit with its content.
    var menuRecent by remember { mutableStateOf<com.hmx.pdf.data.repository.RecentFile?>(null) }
    LaunchedEffect(selectedRecent) { selectedRecent?.let { menuRecent = it } }
    // Whether the pressed file itself (not only its recents entry) can be deleted. Asked of the
    // provider off the main thread each time a menu opens.
    var menuCanDelete by remember { mutableStateOf(false) }
    LaunchedEffect(selectedRecent?.uriString) {
        val r = selectedRecent ?: return@LaunchedEffect
        menuCanDelete = false
        menuCanDelete = kotlinx.coroutines.withContext(Dispatchers.IO) { canDeleteDocument(context, r.uri) }
    }
    var infoRecent by remember { mutableStateOf<com.hmx.pdf.data.repository.RecentFile?>(null) }
    // The dialog keeps its content through its exit spring, after `infoRecent` has gone null.
    var shownInfo by remember { mutableStateOf<com.hmx.pdf.data.repository.RecentFile?>(null) }
    LaunchedEffect(infoRecent) { infoRecent?.let { shownInfo = it } }
    val lifecycleOwner = LocalLifecycleOwner.current

    // Category filter for the recents list. Null = show everything.
    var recentFilter by remember { mutableStateOf<DocKind?>(null) }
    var filterMenuOpen by remember { mutableStateOf(false) }
    var filterAnchorY by remember { mutableStateOf(0f) }   // root-space BOTTOM of the filter glyph

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                recentFilesEnabled = AppSettingsManager.getRememberRecentFiles(context)
                recents = RecentFilesManager.getRecents(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Recents switched off in Settings: there is nothing left to search or filter.
    LaunchedEffect(recentFilesEnabled) {
        if (!recentFilesEnabled) {
            searchActive = false
            recentQuery = ""
            filterMenuOpen = false
        }
    }

    // Only the first visit pays for the staggered glass entrance. Returning to Home is a tab
    // switch, already carried by the NavHost fade; replaying this was the visible blank delay.
    var isVisible by remember { mutableStateOf(com.hmx.pdf.ui.utils.TabEntranceState.homeShown) }
    LaunchedEffect(Unit) {
        com.hmx.pdf.ui.utils.TabEntranceState.homeShown = true
        isVisible = true
    }

    // One transition for the whole entrance — one frame clock with a per-section delay, so the
    // sections can't drift apart on a busy frame.
    val entrance = updateTransition(isVisible, label = "homeEntrance")

    val query = recentQuery.trim()
    val byKind = recentFilter?.let { kind -> recents.filter { docKindOf(it.name) == kind } } ?: recents
    val filtered = if (query.isBlank()) byKind
                   else byKind.filter { it.name.contains(query, ignoreCase = true) }
    val searching = query.isNotBlank()
    val visibleRecents = if (showAllRecents || searching) filtered else filtered.take(homeRecentLimit)

    Box(Modifier.fillMaxSize()) {
        GlassScreenScaffold(
            backdrop = backdrop,
            screenBackdrop = screenBackdrop,
            contentHorizontalPadding = 16.dp,
            headerHorizontalPadding = 16.dp,
            header = { headerBackdrop ->
                if (recentFilesEnabled) {
                    // Pinned above the list: the header samples the content layer, so cards scroll
                    // *under* it and its glass refracts them instead of only the wallpaper.
                    GlassSearchHeader(
                        title = "HMX PDF",
                        backdrop = headerBackdrop,
                        uiSensor = uiSensor,
                        query = recentQuery,
                        onQueryChange = { recentQuery = it },
                        active = searchActive,
                        onActiveChange = { searchActive = it },
                        searchHint = stringResource(R.string.recents_search_hint),
                        modifier = entrance.glassFade(0),
                        titleFontFamily = BrandFontFamily
                    )
                } else {
                    // Search only ever searched recents. With recents off there is nothing behind
                    // the circle, so the header is just the centred title pill.
                    GlassScreenHeaderRow(
                        title = "HMX PDF",
                        backdrop = headerBackdrop,
                        onBack = null,
                        titleFontFamily = BrandFontFamily,
                        modifier = entrance.glassFade(0)
                    )
                }
            }
        ) { contentPadding ->
            if (!recentFilesEnabled) {
                HomeLaunchpad(
                    contentPadding = contentPadding,
                    backdrop = backdrop,
                    uiSensor = uiSensor,
                    entrance = entrance,
                    onOpen = onNavigateToOpenPdf,
                    onScan = onNavigateToScan
                )
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = contentPadding,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Welcome card. It collapses while searching so results own the fold.
                    item(key = "hero", contentType = "hero") {
                        AnimatedVisibility(
                            visible = !searchActive,
                            // Desync the fade from the height so the glass is invisible whenever its
                            // size is moving — an alpha-0 liquidGlassPanel draws nothing, so the
                            // collapse can't show its per-frame re-blur. Open the height first, then
                            // fade in; fade out fast, then finish shrinking unseen.
                            enter = expandVertically(tween(240)) + fadeIn(tween(200, delayMillis = 110)),
                            exit = fadeOut(tween(120)) + shrinkVertically(tween(240)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            HomeHeroCard(
                                backdrop = backdrop,
                                uiSensor = uiSensor,
                                onOpen = onNavigateToOpenPdf,
                                onScan = onNavigateToScan,
                                modifier = entrance.glassFade(1)
                            )
                        }
                    }

                    // Recent files. The rows stay inside a single glass panel — one refraction
                    // pass for the whole list rather than one per row — and the list is capped at
                    // MAX_RECENTS (20), so composing them together is cheap.
                    item(key = "recents", contentType = "recents") {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .then(entrance.glassFade(2))
                                .liquidGlassPanel(backdrop, uiSensor, withShadow = false)
                                // The container's own minimise animation. `animateContentSize` sits
                                // INSIDE the glass, so the glass tracks the animated height frame by
                                // frame — the whole panel springs shut when a row leaves, rather than
                                // the row collapsing on its own while the panel snaps.
                                .animateContentSize(
                                    animationSpec = spring(dampingRatio = 0.65f, stiffness = 400f)
                                )
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    BasicText(
                                        stringResource(R.string.home_recents),
                                        style = TextStyle(text, 18.sp, FontWeight.Bold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    // Category selector. One glyph, no chip row — the filter is a
                                    // secondary control and shouldn't compete with the list.
                                    if (recents.isNotEmpty()) {
                                        val filterActive = recentFilter != null
                                        // A glass chip like the clear-all button beside it: vivid
                                        // accent while a filter is on, clear glass otherwise.
                                        LiquidIconButton(
                                            onClick = { filterMenuOpen = !filterMenuOpen },
                                            backdrop = backdrop,
                                            tint = if (filterActive) accent else Color.Unspecified,
                                            surfaceColor = if (filterActive) Color.Unspecified
                                                else if (isLight) Color.Black.copy(0.06f) else Color.White.copy(0.10f),
                                            modifier = Modifier
                                                .size(32.dp)
                                                .onGloballyPositioned {
                                                    val o = it.localToRoot(androidx.compose.ui.geometry.Offset.Zero)
                                                    filterAnchorY = o.y + it.size.height
                                                }
                                        ) {
                                            Icon(
                                                Icons.Rounded.FilterList,
                                                stringResource(R.string.recents_filter),
                                                Modifier.size(16.dp),
                                                if (filterActive) Color.White else sub
                                            )
                                        }
                                    }
                                }
                                if (filtered.size > homeRecentLimit) {
                                    BasicText(
                                        if (showAllRecents) stringResource(R.string.home_see_less) else "${stringResource(R.string.home_see_all)} (${filtered.size})",
                                        style = TextStyle(accent, 13.sp, FontWeight.SemiBold),
                                        maxLines = 1,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .clickable { showAllRecents = !showAllRecents }
                                            .padding(horizontal = 6.dp, vertical = 6.dp)
                                    )
                                }
                                if (recents.isNotEmpty()) {
                                    LiquidIconButton(
                                        onClick = {
                                            RecentFilesManager.clearRecents(context)
                                            recents = emptyList()
                                            showAllRecents = false
                                        },
                                        backdrop = backdrop,
                                        tint = redAccent,
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        CloseCrossIcon(Modifier.size(14.dp), Color.White)
                                    }
                                }
                            }

                            if (recents.isEmpty()) {
                                Column(
                                    Modifier.fillMaxWidth().padding(vertical = 16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(36.dp), sub.copy(0.6f))
                                    BasicText(
                                        stringResource(R.string.home_no_recents),
                                        style = TextStyle(text, 14.sp, FontWeight.Medium, textAlign = TextAlign.Center)
                                    )
                                    BasicText(
                                        stringResource(R.string.home_no_recents_subtitle),
                                        style = TextStyle(sub, 12.sp, textAlign = TextAlign.Center)
                                    )
                                }
                            } else {
                                if (filtered.isEmpty()) {
                                    BasicText(
                                        stringResource(R.string.recents_no_matches),
                                        style = TextStyle(sub, 13.sp),
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                                    )
                                }
                                visibleRecents.forEach { recent ->
                                    // `key` on the URI, not the index: a swipe-removed row must take its
                                    // offset animation state with it instead of handing it to its successor.
                                    key(recent.uriString) {
                                        RecentRow(
                                            recent = recent,
                                            backdrop = backdrop,
                                            isLight = isLight,
                                            textColor = text,
                                            secondaryColor = sub,
                                            // Set by the long-press menu's "Remove". When it matches this
                                            // row, the row plays the same exit as a swipe before it is dropped.
                                            pendingDelete = pendingDeleteUri == recent.uriString,
                                            lifted = selectedRecent?.uriString == recent.uriString,
                                            onClick = { onRecentFileSelected(recent.uri, recent.name) },
                                            onLongClick = { bounds ->
                                                selectedRecentBounds = bounds
                                                menuRecent = recent
                                                selectedRecent = recent
                                            },
                                            onDelete = {
                                                // Called once the row has finished fading. Drop it from the
                                                // list (cheap, keyed rows) — the container's animateContentSize
                                                // springs the gap shut — and persist off the main thread.
                                                pendingDeleteUri = null
                                                recents = recents.filterNot { it.uriString == recent.uriString }
                                                homeScope.launch(Dispatchers.IO) { RecentFilesManager.removeRecent(context, recent.uri) }
                                            }
                                        )
                                    }
                                }
                                if (!searching && filtered.size > homeRecentLimit && !showAllRecents) {
                                    BasicText(
                                        stringResource(R.string.recents_long_press_hint),
                                        style = TextStyle(sub, 11.sp, textAlign = TextAlign.Center),
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Tab bar + breathing room. The nav-bar inset is already in `contentPadding`.
                    item(key = "bottomSpacer", contentType = "spacer") {
                        Spacer(Modifier.height(TabBarClearance))
                    }
                }
            }
        }

        // ── Recents context menu (long-press) ──
        menuRecent?.let { recent ->
            // A file:// URI can't be handed to other apps (FileUriExposedException -> crash).
            // Convert to a FileProvider content:// URI first, and use the file's real MIME type so
            // non-PDF recents (xlsx/images) share and open correctly.
            fun exportUri(): Uri {
                val raw = recent.uri
                return if (raw.scheme == "file") {
                    runCatching {
                        androidx.core.content.FileProvider.getUriForFile(
                            context, "${context.packageName}.provider", java.io.File(raw.path!!)
                        )
                    }.getOrNull() ?: raw
                } else raw
            }
            val shareFile: () -> Unit = {
                val shareUri = exportUri()
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = context.contentResolver.getType(shareUri) ?: "application/octet-stream"
                    putExtra(Intent.EXTRA_STREAM, shareUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching {
                    context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.recents_share_pdf)))
                }
            }
            val openWith: () -> Unit = {
                val viewUri = exportUri()
                val view = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(viewUri, context.contentResolver.getType(viewUri) ?: "application/octet-stream")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching {
                    context.startActivity(Intent.createChooser(view, context.getString(R.string.recents_open_with)))
                }
            }
            RecentContextMenu(
                visible = selectedRecent != null,
                anchor = selectedRecentBounds,
                title = recent.name,
                // Outside the scaffold: refract the live screen, not the flat wallpaper.
                backdrop = screenBackdrop.glass,
                primary = listOf(
                    RecentMenuAction("open", Icons.Rounded.FileOpen, stringResource(R.string.recents_open), LiquidGlassColors.Blue) {
                        selectedRecent = null; onRecentFileSelected(recent.uri, recent.name)
                    },
                    RecentMenuAction("share", Icons.Rounded.IosShare, stringResource(R.string.recents_share), LiquidGlassColors.Green) {
                        selectedRecent = null; shareFile()
                    }
                ),
                actions = buildList {
                    add(RecentMenuAction(
                        "pin",
                        if (recent.pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                        stringResource(if (recent.pinned) R.string.recents_unpin else R.string.recents_pin),
                        LiquidGlassColors.Orange
                    ) {
                        RecentFilesManager.togglePin(context, recent.uri)
                        recents = RecentFilesManager.getRecents(context)
                        selectedRecent = null
                    })
                    add(RecentMenuAction(
                        "openWith", Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.recents_open_with), LiquidGlassColors.Indigo
                    ) { selectedRecent = null; openWith() })
                    add(RecentMenuAction(
                        "info", Icons.Rounded.Info, stringResource(R.string.recents_details), LiquidGlassColors.Teal
                    ) { selectedRecent = null; infoRecent = recent })
                    add(RecentMenuAction(
                        "remove", Icons.Rounded.RemoveCircleOutline, stringResource(R.string.recents_remove_from_list),
                        LiquidGlassColors.Red, destructive = true
                    ) {
                        // Hand the removal to the row so it fades out and the container springs
                        // shut, exactly like a swipe. The row calls back to `onDelete` when done.
                        selectedRecent = null
                        pendingDeleteUri = recent.uriString
                    })
                    if (menuCanDelete) add(RecentMenuAction(
                        "delete", Icons.Rounded.DeleteForever, stringResource(R.string.recents_delete_file),
                        LiquidGlassColors.Red, destructive = true,
                        confirmLabel = stringResource(R.string.recents_delete_confirm)
                    ) {
                        selectedRecent = null
                        homeScope.launch {
                            val ok = kotlinx.coroutines.withContext(Dispatchers.IO) { deleteDocument(context, recent.uri) }
                            if (ok) pendingDeleteUri = recent.uriString
                            else android.widget.Toast.makeText(context, R.string.recents_delete_failed, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    })
                },
                onDismiss = { selectedRecent = null }
            )
        }

        // ── First-use tutorial (new in 2.1): long-press a recent for quick actions ──
        var showRecentsTour by remember { mutableStateOf(!com.hmx.pdf.data.repository.OnboardingManager.hasSeenRecentsMenuTour(context)) }
        fun finishRecentsTour() {
            showRecentsTour = false
            com.hmx.pdf.data.repository.OnboardingManager.markRecentsMenuTourSeen(context)
        }
        // Using the gesture counts as having learned it.
        LaunchedEffect(selectedRecent) { if (selectedRecent != null && showRecentsTour) finishRecentsTour() }
        com.hmx.pdf.ui.components.GlassGuideCallout(
            visible = showRecentsTour && recentFilesEnabled && recents.isNotEmpty() && !searchActive &&
                selectedRecent == null,
            title = stringResource(R.string.tour_recents_menu_title),
            message = stringResource(R.string.tour_recents_menu_message),
            backdrop = backdrop,
            isLastStep = true,
            pointsUp = true,
            onNext = ::finishRecentsTour,
            onSkip = ::finishRecentsTour,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 104.dp)
        )

        // ── Category filter menu ──
        RecentsFilterMenu(
            open = filterMenuOpen,
            anchorY = filterAnchorY,
            selected = recentFilter,
            accent = accent,
            isLight = isLight,
            backdrop = screenBackdrop.glass,
            uiSensor = uiSensor,
            onSelect = { kind ->
                recentFilter = kind
                filterMenuOpen = false
                showAllRecents = false
            },
            onDismiss = { filterMenuOpen = false }
        )

        // ── File information ── the app's standard GlassDialog, refracting the live screen.
        GlassDialog(
            visible = infoRecent != null,
            onDismiss = { infoRecent = null },
            backdrop = screenBackdrop.glass,
            title = null,
            actions = {
                GlassDialogAction(
                    stringResource(R.string.done),
                    onClick = { infoRecent = null },
                    primary = true,
                    tint = accent
                )
            }
        ) {
            shownInfo?.let { recent ->
                val kind = docKindOf(recent.name)
                val (kIcon, kColor, _) = kindVisual(kind)
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(kColor.copy(alpha = if (isLight) 0.14f else 0.25f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(kIcon, null, Modifier.size(24.dp), kColor)
                        }
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                stringResource(R.string.recents_file_info),
                                style = TextStyle(text, 18.sp, FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            BasicText(
                                recent.name,
                                style = TextStyle(sub, 12.sp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(if (isLight) Color.Black.copy(0.06f) else Color.White.copy(0.08f))
                    )

                    InfoRow(
                        stringResource(if (kind == DocKind.Excel) R.string.recents_sheets else R.string.recents_pages),
                        if (recent.pageCount > 0) recent.pageCount.toString() else stringResource(R.string.recents_unknown),
                        text, sub
                    )
                    InfoRow(stringResource(R.string.recents_size_label), if (recent.sizeBytes > 0) formatFileSize(recent.sizeBytes) else stringResource(R.string.recents_unknown), text, sub)
                    InfoRow(stringResource(R.string.recents_added), formatTimestamp(recent.timestamp), text, sub)
                    InfoRow(stringResource(R.string.recents_location), recent.uri.toString(), text, sub, maxLines = 3)
                }
            }
        }
    }
}
