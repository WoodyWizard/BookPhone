package com.bookphone.app.ui.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bookphone.app.data.parser.PdfPageTextLayer
import com.bookphone.app.data.parser.PdfParser
import com.bookphone.app.ui.theme.ReaderPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

@Composable
fun PdfReaderView(
    pdfFile: File,
    pageIndex: Int,
    totalPages: Int,
    palette: ReaderPalette,
    isChromeVisible: Boolean = false,
    oneTapTranslateActive: Boolean,
    activeSelection: PdfWordSelection?,
    onPageChanged: (Int) -> Unit,
    onWordTapped: (PdfPageTextLayer, Int, Float) -> Unit,
    onDismissTranslation: () -> Unit,
    onToggleChrome: () -> Unit,
    onHideChrome: () -> Unit = onToggleChrome,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    var renderedBitmap by remember(pdfFile) { mutableStateOf<Bitmap?>(null) }
    var textLayer by remember(pdfFile) { mutableStateOf<PdfPageTextLayer?>(null) }
    var isRendering by remember { mutableStateOf(true) }
    var lastPdfPage by remember(pdfFile) { mutableStateOf(pageIndex) }
    val pdfDirection = if (pageIndex >= lastPdfPage) 1 else -1
    LaunchedEffect(pageIndex) { lastPdfPage = pageIndex }

    val textLayerCache = remember(pdfFile) { LinkedHashMap<Int, PdfPageTextLayer>() }

    DisposableEffect(pdfFile) {
        onDispose {
            renderedBitmap?.recycle()
            renderedBitmap = null
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        val targetWidthPx = (constraints.maxWidth * 1.4f).toInt().coerceIn(720, 1800)

        LaunchedEffect(pdfFile, pageIndex, targetWidthPx) {
            isRendering = true
            val bmp = withContext(Dispatchers.IO) {
                renderPdfPageBitmap(pdfFile, pageIndex, targetWidthPx)
            }
            val old = renderedBitmap
            renderedBitmap = bmp
            old?.recycle()
            isRendering = false

            // Extract PDF text bounding boxes in background for 1-tap instant translation
            val cachedLayer = textLayerCache[pageIndex]
            if (cachedLayer != null) {
                textLayer = cachedLayer
            } else {
                val extracted = withContext(Dispatchers.IO) {
                    PdfParser.extractPageTextLayer(pdfFile, pageIndex)
                }
                if (textLayerCache.size > 10) {
                    textLayerCache.remove(textLayerCache.keys.first())
                }
                textLayerCache[pageIndex] = extracted
                textLayer = extracted
            }
        }

        var dragAcc by remember { mutableFloatStateOf(0f) }
        val swipePx = with(density) { 52.dp.toPx() }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(pageIndex, totalPages) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragAcc = 0f },
                        onHorizontalDrag = { _, amt -> dragAcc += amt },
                        onDragEnd = {
                            if (dragAcc < -swipePx && pageIndex + 1 < totalPages) {
                                onPageChanged(pageIndex + 1)
                            } else if (dragAcc > swipePx && pageIndex > 0) {
                                onPageChanged(pageIndex - 1)
                            }
                            dragAcc = 0f
                        },
                        onDragCancel = { dragAcc = 0f }
                    )
                }
        ) {
            // Subtle top status strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clickable { onToggleChrome() }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "PDF · p. ${pageIndex + 1} of ${totalPages.coerceAtLeast(1)}",
                    fontSize = 11.5.sp,
                    color = palette.secondaryText
                )
                val layerInfo = textLayer
                Text(
                    text = when {
                        !oneTapTranslateActive -> "1-tap off"
                        layerInfo == null -> "Loading text..."
                        layerInfo.words.isEmpty() -> "Scanned (no text)"
                        else -> "1-tap EN->RU (${layerInfo.words.size} words)"
                    },
                    fontSize = 10.5.sp,
                    color = palette.accent
                )
            }

            // Centered PDF page with interactive 1-tap word boxes overlay
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                val bmp = renderedBitmap
                if (bmp != null) {
                    val aspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                    // Subtle night inversion for dark reader themes so PDF doesn't blind in bed
                    val darkColorFilter = remember(palette.isDark) {
                        if (palette.isDark) {
                            ColorFilter.colorMatrix(
                                ColorMatrix(
                                    floatArrayOf(
                                        -0.86f, 0f, 0f, 0f, 232f,
                                        0f, -0.86f, 0f, 0f, 228f,
                                        0f, 0f, -0.86f, 0f, 222f,
                                        0f, 0f, 0f, 1f, 0f
                                    )
                                )
                            )
                        } else {
                            null
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(aspect)
                            .pointerInput(pageIndex, textLayer, isChromeVisible, oneTapTranslateActive, activeSelection) {
                                detectTapGestures { tap ->
                                    if (isChromeVisible) {
                                        onHideChrome()
                                        return@detectTapGestures
                                    }
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    val nx = (tap.x / w).coerceIn(0f, 1f)
                                    val ny = (tap.y / h).coerceIn(0f, 1f)

                                    val layer = textLayer
                                    if (oneTapTranslateActive && layer != null && layer.words.isNotEmpty()) {
                                        val hit = findNearestPdfWord(layer, nx, ny)
                                        if (hit != null) {
                                            onWordTapped(layer, hit.wordIndex, ny)
                                            return@detectTapGestures
                                        }
                                    }

                                    if (activeSelection != null) {
                                        onDismissTranslation()
                                        return@detectTapGestures
                                    }

                                    when {
                                        nx < 0.16f && pageIndex > 0 -> onPageChanged(pageIndex - 1)
                                        nx > 0.84f && pageIndex + 1 < totalPages -> onPageChanged(pageIndex + 1)
                                        else -> onToggleChrome()
                                    }
                                }
                            }
                    ) {
                        AnimatedContent(
                            targetState = pageIndex to bmp,
                            transitionSpec = {
                                (slideInHorizontally(
                                    animationSpec = tween(145, easing = FastOutSlowInEasing),
                                    initialOffsetX = { it / 6 * pdfDirection }
                                ) + fadeIn(tween(110)))
                                    .togetherWith(
                                        slideOutHorizontally(
                                            animationSpec = tween(130, easing = FastOutSlowInEasing),
                                            targetOffsetX = { -it / 6 * pdfDirection }
                                        ) + fadeOut(tween(95))
                                    )
                            },
                            label = "pdf_page_turn"
                        ) { (_, curBmp) ->
                            Image(
                                bitmap = curBmp.asImageBitmap(),
                                contentDescription = "PDF Page ${pageIndex + 1}",
                                contentScale = ContentScale.FillBounds,
                                colorFilter = darkColorFilter,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // Highlight selected PDF word(s) directly over page coordinates
                        if (activeSelection != null && activeSelection.pageIndex == pageIndex) {
                            ComposeCanvas(modifier = Modifier.fillMaxSize()) {
                                val start = activeSelection.startWordIndex.coerceIn(0, activeSelection.layer.words.lastIndex)
                                val end = activeSelection.endWordIndex.coerceIn(start, activeSelection.layer.words.lastIndex)
                                for (i in start..end) {
                                    val box = activeSelection.layer.words[i]
                                    val padX = 2.dp.toPx()
                                    val padY = 1.dp.toPx()
                                    val left = (box.leftNorm * size.width - padX).coerceAtLeast(0f)
                                    val top = (box.topNorm * size.height - padY).coerceAtLeast(0f)
                                    val right = (box.rightNorm * size.width + padX).coerceAtMost(size.width)
                                    val bottom = (box.bottomNorm * size.height + padY).coerceAtMost(size.height)
                                    drawRoundRect(
                                        color = palette.highlightWord,
                                        topLeft = Offset(left, top),
                                        size = Size((right - left).coerceAtLeast(4f), (bottom - top).coerceAtLeast(4f)),
                                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                    )
                                }
                            }
                        }
                    }
                } else if (isRendering) {
                    CircularProgressIndicator(color = palette.accent)
                }
            }

            // Bottom page bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clickable { onToggleChrome() }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (activeSelection == null) {
                    val pct = if (totalPages <= 1) 100 else ((pageIndex.toFloat() / (totalPages - 1)) * 100).toInt()
                    Text(
                        text = "${pageIndex + 1} / ${totalPages.coerceAtLeast(1)}  ·  $pct%",
                        fontSize = 11.5.sp,
                        color = palette.secondaryText
                    )
                }
            }
        }
    }
}

private fun renderPdfPageBitmap(file: File, pageIndex: Int, targetWidth: Int): Bitmap? {
    return try {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (pageIndex !in 0 until renderer.pageCount) return null
                renderer.openPage(pageIndex).use { page ->
                    val aspect = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                    val h = (targetWidth * aspect).toInt().coerceIn(400, 2600)
                    val bmp = Bitmap.createBitmap(targetWidth, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    canvas.drawColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }
    } catch (_: Throwable) {
        null
    }
}

private fun findNearestPdfWord(layer: PdfPageTextLayer, nx: Float, ny: Float): com.bookphone.app.data.parser.PdfWordBox? {
    // Direct hit with small touch padding
    val padX = 0.014f
    val padY = 0.012f
    layer.words.firstOrNull { w ->
        nx in (w.leftNorm - padX)..(w.rightNorm + padX) &&
            ny in (w.topNorm - padY)..(w.bottomNorm + padY)
    }?.let { return it }

    // Nearest word within modest tap distance
    return layer.words
        .minByOrNull { w ->
            val cx = (w.leftNorm + w.rightNorm) * 0.5f
            val cy = (w.topNorm + w.bottomNorm) * 0.5f
            abs(cx - nx) + abs(cy - ny) * 1.6f
        }
        ?.takeIf { w ->
            val cx = (w.leftNorm + w.rightNorm) * 0.5f
            val cy = (w.topNorm + w.bottomNorm) * 0.5f
            abs(cx - nx) < 0.055f && abs(cy - ny) < 0.032f
        }
}
