package com.dugcanlift.liftwear
import android.content.res.Resources
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material.*
import androidx.wear.compose.material.dialog.Alert
import androidx.wear.compose.material.dialog.Dialog
import com.dugcanlift.liftkit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/* The clear dialog's title and message (R.string.export_clear_title / export_clear_message) match
 * ExportFoodsView.swift's confirmationDialog verbatim. */

/** Since 2026-09-13 an empty export really does mean an empty log: age neither deletes nor hides,
 *  so there is no longer an "entries exist but all aged out" state to distinguish. */
internal fun exportEmptyMessage(res: Resources): String = res.getString(R.string.export_empty)

/** watchOS suppresses the "n / total" caption entirely for a single-code export (ExportFoodsView.swift
 *  `if codes.count > 1`), both because "1 / 1" tells the user nothing and because the caption's band
 *  eats module area on the one screen where module size decides whether a phone can focus. */
internal fun exportPageCaption(page: Int, total: Int): String? = if (total > 1) "${page + 1} / $total" else null

/** watchOS: "Scan all N codes, then:" / "Scanned it?" (ExportFoodsView.swift:73-75). */
internal fun exportConfirmPrompt(res: Resources, total: Int): String =
    if (total > 1) res.getString(R.string.export_confirm_all, total) else res.getString(R.string.export_confirm_one)

/** No caption is drawn for a single code, so reserve no room for it -- the code gets the whole square. */
internal fun captionReserveFor(total: Int, captionReservePx: Int): Int = if (total > 1) captionReservePx else 0

/** Codes are encoded ONCE when the screen opens. Done clears only what was shown; Back leaves the log intact. */
@Composable fun ExportScreen(log: StandaloneFoodLog, onDone: () -> Unit) {
    val shown = remember { log.entries }
    val codes = remember(shown) { StandaloneExport.codes(shown) }
    val res = LocalContext.current.resources
    if (shown.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text(exportEmptyMessage(res), color = DclColors.Muted)
        }
        return
    }
    val density = LocalDensity.current
    val isRound = LocalConfiguration.current.isScreenRound
    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    // The band the "n / total" caption occupies: its line height (body1, 20 sp — sp.toPx() folds in
    // the user's font scale) plus its 6 dp offset from the edge and a little clearance. Measured
    // rather than assumed because on a square display the code would otherwise be drawn under it.
    val captionReservePx = with(density) { 20.sp.roundToPx() + 10.dp.roundToPx() }
    val sizePx = remember(screenWidthPx, isRound, captionReservePx, codes.size) {
        QrBitmap.qrSizePx(screenWidthPx, isRound, captionReserveFor(codes.size, captionReservePx))
    }
    val sizeDp = with(density) { sizePx.toDp() }
    // Rendered pages, kept across a swipe away and back: produceState restarting from null blanked
    // the code to white while a phone camera was aimed at it. Bounded to the current page and its
    // neighbours, which is all the pager can show.
    val rendered = remember(codes, sizePx) { mutableStateMapOf<Int, Bitmap>() }
    val pager = rememberPagerState { codes.size + 1 }
    // The Wear pager, not the generic one: inside a SwipeDismissableNavHost the generic pager eats
    // the swipe-right-from-the-left-edge back gesture, leaving paging forward through every code as
    // the only way home. PagerDefaults.gestureInclusion (the default here) reserves that left edge
    // zone for swipe-to-dismiss and keeps the rest of the horizontal drag for the pager.
    // How many pages there are, and that a final "Scanned it?" page follows the codes. Shown only
    // on the last code and the confirm page: on earlier codes it would sit in the code's quiet zone,
    // and module area is what decides whether a phone can focus.
    val showIndicator = pager.currentPage >= codes.size - 1
    val indicatorState = remember(pager) {
        object : PageIndicatorState {
            override val pageOffset: Float get() = pager.currentPageOffsetFraction
            override val selectedPage: Int get() = pager.currentPage
            override val pageCount: Int get() = pager.pageCount
        }
    }
    Box(Modifier.fillMaxSize()) {
    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
        if (page < codes.size) {
            // Full-bleed white background is deliberate: it maximises quiet-zone contrast on AMOLED.
            // The code itself is inscribed in the display's circle so its finder-pattern corners survive.
            Box(Modifier.fillMaxSize().background(Color.White), contentAlignment = Alignment.Center) {
                LaunchedEffect(page, codes, sizePx) {
                    if (rendered[page] == null) {
                        val bitmap = withContext(Dispatchers.Default) { QrBitmap.render(codes[page], sizePx) }
                        rendered.keys.filter { abs(it - page) > 1 }.forEach { rendered.remove(it) }
                        rendered[page] = bitmap
                    }
                }
                val current = rendered[page]
                if (current != null) {
                    // FilterQuality.None: a barcode must never be interpolated. The bitmap is drawn
                    // 1:1 here, but density rounding can still leave a sub-pixel scale.
                    Image(current.asImageBitmap(), contentDescription = stringResource(R.string.export_code_description, page + 1, codes.size),
                          modifier = Modifier.size(sizeDp), filterQuality = FilterQuality.None)
                } else {
                    Spacer(Modifier.size(sizeDp))
                }
                exportPageCaption(page, codes.size)?.let {
                    Text(it, color = Color.Black, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
                }
            }
        } else {
            // Matches watchOS: the destructive tap only arms a confirmation, it never clears directly.
            // Overshooting the pager onto this page and hitting the primary chip used to wipe the only
            // copy of the log with no undo (ExportFoodsView.swift:78 gates the same way).
            var confirmingClear by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(exportConfirmPrompt(res, codes.size), color = DclColors.Text)
                Spacer(Modifier.height(8.dp))
                Chip(onClick = { confirmingClear = true }, label = { Text(stringResource(R.string.export_done_clear)) }, colors = ChipDefaults.primaryChipColors())
                Spacer(Modifier.height(4.dp))
                Chip(onClick = onDone, label = { Text(stringResource(R.string.export_keep_them)) }, colors = ChipDefaults.secondaryChipColors())
            }
            // Wear's Alert, not a hand-built Column: it scrolls, so Clear and Keep stay reachable on
            // a small round display and at large font scales.
            Dialog(showDialog = confirmingClear, onDismissRequest = { confirmingClear = false }) {
                Alert(
                    title = { Text(stringResource(R.string.export_clear_title), textAlign = TextAlign.Center, color = DclColors.Text) },
                    message = { Text(stringResource(R.string.export_clear_message), textAlign = TextAlign.Center, color = DclColors.Muted) },
                ) {
                    item { Chip(onClick = { confirmingClear = false; log.remove(shown); onDone() }, label = { Text(stringResource(R.string.export_clear)) },
                                colors = ChipDefaults.primaryChipColors(), modifier = Modifier.fillMaxWidth()) }
                    item { Chip(onClick = { confirmingClear = false }, label = { Text(stringResource(R.string.export_keep)) },
                                colors = ChipDefaults.secondaryChipColors(), modifier = Modifier.fillMaxWidth()) }
                }
            }
        }
    }
    if (showIndicator) {
        HorizontalPageIndicator(pageIndicatorState = indicatorState, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp))
    }
    }
}
