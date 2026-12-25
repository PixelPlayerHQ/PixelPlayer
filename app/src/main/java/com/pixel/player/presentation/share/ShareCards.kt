package com.pixel.player.presentation.share

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.pixel.player.R
import com.pixel.player.presentation.components.WholeWordAutoSize
import com.pixel.player.utils.casingLocaleFor
import com.pixel.player.utils.formatDuration
import java.text.DateFormat
import java.util.Date
import kotlin.math.max
import kotlin.math.roundToInt

// Cards draw with BasicText and their own fonts so neither the app theme nor the system font
// setting changes an exported image.

@OptIn(ExperimentalTextApi::class)
private fun flexFont(weight: Int, width: Float, rond: Float): FontFamily = FontFamily(
    Font(
        resId = R.font.gflex_variable,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight),
            FontVariation.width(width),
            FontVariation.Setting("ROND", rond),
        ),
    )
)

private val RoundedBold = flexFont(weight = 700, width = 100f, rond = 100f)
private val RoundedMedium = flexFont(weight = 500, width = 100f, rond = 100f)
private val CondensedBlack = flexFont(weight = 900, width = 25f, rond = 0f)
private val WideBlack = flexFont(weight = 900, width = 140f, rond = 40f)
private val Mono = FontFamily.Monospace

private val ReceiptTextSize = 14.sp

/** Every receipt line is this tall whatever script it is in, so the same rows always fit. */
private val ReceiptLineHeight = 18.dp

/** Width of the rank or item count in front of a receipt entry: three characters. */
private val ReceiptIndent = 25.dp

private val ReceiptLeaderGap = 6.dp
private val ReceiptDotSize = 1.6.dp

/** Distance between leader dots: one character of the receipt's font. */
private val ReceiptDotPitch = 8.4.dp

/** How far, as a share of the largest size, card text shrinks before a very long word is split. */
private const val WHOLE_WORD_MIN_SCALE = 0.35f

/** Renders [content] in the look [options] asks for, filling a [CARD_DESIGN_WIDTH_DP]-wide canvas. */
@Composable
internal fun ShareCard(
    content: ShareCardContent,
    options: ShareCardOptions,
    artwork: ImageBitmap?,
    colors: ShareCardColors,
    modifier: Modifier = Modifier,
) {
    val cover = artwork.takeIf { options.showCover }
    val showSubject = options.showTitleArtist || !content.hasOptionalTitle
    val cardModifier = modifier.fillMaxSize().clipToBounds()
    when (options.theme) {
        ShareCardTheme.ARTWORK -> ArtworkCard(content, options.aspect, cover, options.showCover, showSubject, colors, cardModifier)
        ShareCardTheme.MINIMAL -> QuoteCard(content, cover, showSubject, colors, cardModifier)
        ShareCardTheme.POSTER -> PosterCard(content, options.aspect, cover, showSubject, colors, cardModifier)
        ShareCardTheme.POLAROID -> PolaroidCard(content, options.aspect, cover, options.showCover, showSubject, colors, cardModifier)
        ShareCardTheme.BLOCK -> BlockCard(content, cover, showSubject, colors, cardModifier)
        ShareCardTheme.RECEIPT -> ReceiptCard(content, options.aspect, cover, showSubject, colors, cardModifier)
    }
}

// region Themes

@Composable
private fun ArtworkCard(
    content: ShareCardContent,
    aspect: ShareCardAspect,
    cover: ImageBitmap?,
    showCover: Boolean,
    showSubject: Boolean,
    colors: ShareCardColors,
    modifier: Modifier,
) {
    val ink = colors.onAccentContainer
    Box(modifier.background(Brush.verticalGradient(listOf(colors.accentContainer, colors.background)))) {
        Box(
            Modifier
                .size(340.dp)
                .offset(x = 140.dp, y = (-120).dp)
                .background(Brush.radialGradient(listOf(colors.accent.copy(alpha = 0.38f), Color.Transparent)), CircleShape)
        )
        Column(Modifier.fillMaxSize().padding(28.dp)) {
            when (content) {
                is ShareCardContent.Lyrics -> {
                    if (showSubject || cover != null) {
                        SubjectRow(content.subject, cover, showSubject, ink, ink.copy(alpha = 0.7f), RoundedCornerShape(16.dp), 64.dp)
                        Spacer(Modifier.height(24.dp))
                    }
                    FittedText(
                        text = lyricsText(content),
                        color = ink,
                        fontFamily = RoundedBold,
                        maxSize = 34.sp,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.CenterStart,
                    )
                }
                is ShareCardContent.NowPlaying -> {
                    if (showCover) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CardCover(
                                image = cover,
                                colors = colors,
                                modifier = Modifier
                                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                                    .shadow(16.dp, RoundedCornerShape(28.dp))
                                    .clip(RoundedCornerShape(28.dp)),
                            )
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                    CardText(upperLabel(content.headlineRes), colors.accent, RoundedBold, 12.sp, letterSpacing = 0.18.em)
                    Spacer(Modifier.height(6.dp))
                    FittedText(
                        text = songText(content.subject, colors.contentMuted),
                        color = ink,
                        fontFamily = RoundedBold,
                        maxSize = 40.sp,
                        modifier = if (showCover) {
                            Modifier.fillMaxWidth().heightIn(max = if (aspect == ShareCardAspect.SQUARE) 72.dp else 150.dp)
                        } else {
                            Modifier.weight(1f).fillMaxWidth()
                        },
                        contentAlignment = Alignment.BottomStart,
                    )
                }
                is ShareCardContent.Listening -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { ListeningHeadline(content, ink, colors.accent, RoundedBold) }
                        if (cover != null) {
                            Spacer(Modifier.width(16.dp))
                            CardCover(cover, colors, Modifier.size(84.dp).shadow(10.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)))
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    FittedText(
                        text = listeningText(content, aspect, colors.accent, ink.copy(alpha = 0.7f)),
                        color = ink,
                        fontFamily = RoundedMedium,
                        maxSize = 24.sp,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.TopStart,
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Wordmark(ink.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun QuoteCard(
    content: ShareCardContent,
    cover: ImageBitmap?,
    showSubject: Boolean,
    colors: ShareCardColors,
    modifier: Modifier,
) {
    Column(modifier.background(colors.background).padding(horizontal = 36.dp, vertical = 32.dp)) {
        val headline = when (content) {
            is ShareCardContent.Lyrics -> "\u201C"
            is ShareCardContent.NowPlaying -> upperLabel(content.headlineRes)
            is ShareCardContent.Listening -> content.rangeLabel.uppercase(LocalConfiguration.current.locales[0])
        }
        if (content is ShareCardContent.Lyrics) {
            CardText(headline, colors.accent, FontFamily.Serif, 120.sp, modifier = Modifier.height(84.dp), lineHeight = 1.em)
        } else {
            CardText(headline, colors.accent, FontFamily.Serif, 14.sp, letterSpacing = 0.2.em)
            Spacer(Modifier.height(16.dp))
        }
        val body = when (content) {
            is ShareCardContent.Lyrics -> lyricsText(content)
            is ShareCardContent.NowPlaying -> AnnotatedString(content.subject.title)
            is ShareCardContent.Listening -> listeningText(content, ShareCardAspect.SQUARE, colors.accent, colors.contentMuted)
        }
        FittedText(
            text = body,
            color = colors.content,
            fontFamily = FontFamily.Serif,
            fontStyle = if (content is ShareCardContent.Lyrics) FontStyle.Italic else FontStyle.Normal,
            maxSize = if (content is ShareCardContent.NowPlaying) 52.sp else 30.sp,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.CenterStart,
            lineHeight = 1.28f,
        )
        Spacer(Modifier.height(20.dp))
        Box(Modifier.width(44.dp).height(3.dp).background(colors.accent, CircleShape))
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (cover != null) {
                CardCover(cover, colors, Modifier.size(44.dp).clip(CircleShape))
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                when (content) {
                    is ShareCardContent.Lyrics -> if (showSubject) {
                        CardText("\u2014 ${content.subject.artist}", colors.content, FontFamily.Serif, 17.sp, weight = FontWeight.Bold)
                        CardText(content.subject.title, colors.contentMuted, FontFamily.Serif, 14.sp)
                    }
                    is ShareCardContent.NowPlaying -> {
                        CardText("\u2014 ${content.subject.artist}", colors.content, FontFamily.Serif, 17.sp, weight = FontWeight.Bold)
                        CardText(content.subject.album, colors.contentMuted, FontFamily.Serif, 14.sp)
                    }
                    is ShareCardContent.Listening -> {
                        CardText(stringResource(R.string.share_card_my_listening), colors.content, FontFamily.Serif, 17.sp, weight = FontWeight.Bold)
                        CardText(content.totalTime, colors.contentMuted, FontFamily.Serif, 14.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Wordmark(colors.contentMuted)
    }
}

@Composable
private fun PosterCard(
    content: ShareCardContent,
    aspect: ShareCardAspect,
    cover: ImageBitmap?,
    showSubject: Boolean,
    colors: ShareCardColors,
    modifier: Modifier,
) {
    val artWeight = when {
        cover == null -> 0.3f
        aspect == ShareCardAspect.STORY -> 0.55f
        aspect == ShareCardAspect.PORTRAIT -> 0.5f
        else -> 0.42f
    }
    val background = colors.surface
    Column(modifier.background(background)) {
        Box(Modifier.fillMaxWidth().weight(artWeight)) {
            if (cover != null) {
                Image(cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                PlaceholderArt(colors, Modifier.fillMaxSize())
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.45f)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, background)))
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .weight(1f - artWeight)
                .padding(start = 18.dp, end = 26.dp, bottom = 26.dp)
        ) {
            // The body already shows a song card's title and artist, so its side carries the album.
            val sideLabel = when (content) {
                is ShareCardContent.Listening ->
                    "${content.rangeLabel} \u00B7 ${content.totalTime}".uppercase(LocalConfiguration.current.locales[0])
                is ShareCardContent.NowPlaying -> content.subject.album.uppercaseName().ifBlank { upperLabel(content.headlineRes) }
                is ShareCardContent.Lyrics ->
                    if (showSubject) "${content.subject.title.uppercaseName()} \u00B7 ${content.subject.artist.uppercaseName()}" else ""
            }
            // Runs along the text column's height; shrinks before it ellipsizes.
            CardText(
                text = sideLabel,
                color = colors.accent,
                fontFamily = RoundedBold,
                size = 11.sp,
                letterSpacing = 0.22.em,
                minSize = 7.sp,
                modifier = Modifier.align(Alignment.Bottom).verticalText(),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                val body = when (content) {
                    is ShareCardContent.Lyrics -> AnnotatedString(content.lines.joinToString("\n").uppercaseName())
                    is ShareCardContent.NowPlaying -> songText(content.subject, colors.accent, uppercase = true)
                    is ShareCardContent.Listening -> listeningText(content, aspect, colors.accent, colors.contentMuted, uppercase = true)
                }
                FittedText(
                    text = body,
                    color = colors.content,
                    fontFamily = CondensedBlack,
                    maxSize = 60.sp,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.BottomStart,
                    lineHeight = 1.02f,
                )
                Spacer(Modifier.height(16.dp))
                Wordmark(colors.contentMuted)
            }
        }
    }
}

@Composable
private fun PolaroidCard(
    content: ShareCardContent,
    aspect: ShareCardAspect,
    cover: ImageBitmap?,
    showCover: Boolean,
    showSubject: Boolean,
    colors: ShareCardColors,
    modifier: Modifier,
) {
    val photoWeight = when {
        content is ShareCardContent.NowPlaying -> 0.78f
        aspect == ShareCardAspect.SQUARE -> 0.5f
        else -> 0.56f
    }
    Box(
        modifier.background(Brush.linearGradient(listOf(colors.accentContainer, colors.accent.copy(alpha = 0.55f).compositeOn(colors.accentContainer)))),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(horizontal = 34.dp, vertical = if (aspect == ShareCardAspect.SQUARE) 24.dp else 44.dp)
                .fillMaxSize()
                .graphicsLayer { rotationZ = -2.5f }
                .shadow(14.dp, RoundedCornerShape(3.dp))
                .background(colors.paper, RoundedCornerShape(3.dp))
                .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 16.dp)
        ) {
            Box(Modifier.fillMaxWidth().weight(photoWeight).clipToBounds()) {
                if (showCover) {
                    CardCover(cover, colors, Modifier.fillMaxSize())
                } else {
                    PlaceholderArt(colors, Modifier.fillMaxSize())
                }
            }
            Spacer(Modifier.height(12.dp))
            val caption = when (content) {
                is ShareCardContent.Lyrics -> lyricsText(content)
                is ShareCardContent.NowPlaying -> songText(content.subject, colors.onPaper.copy(alpha = 0.65f))
                is ShareCardContent.Listening -> listeningText(content, ShareCardAspect.SQUARE, colors.accent, colors.onPaper.copy(alpha = 0.65f))
            }
            FittedText(
                text = caption,
                color = colors.onPaper,
                fontFamily = FontFamily.Cursive,
                maxSize = 30.sp,
                modifier = Modifier.weight(1f - photoWeight).fillMaxWidth(),
                contentAlignment = Alignment.Center,
                textAlign = TextAlign.Center,
            )
            if (content is ShareCardContent.Lyrics && showSubject) {
                Spacer(Modifier.height(6.dp))
                CardText(
                    text = "${content.subject.title} \u2014 ${content.subject.artist}",
                    color = colors.onPaper.copy(alpha = 0.6f),
                    fontFamily = FontFamily.Cursive,
                    size = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BlockCard(
    content: ShareCardContent,
    cover: ImageBitmap?,
    showSubject: Boolean,
    colors: ShareCardColors,
    modifier: Modifier,
) {
    val cookie = MaterialShapes.Cookie9Sided.toShape()
    Column(modifier.background(colors.accent)) {
        Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 28.dp), verticalAlignment = Alignment.CenterVertically) {
            if (cover != null) {
                CardCover(cover, colors, Modifier.size(76.dp).clip(cookie))
                Spacer(Modifier.width(16.dp))
            }
            val (top, bottom) = when (content) {
                is ShareCardContent.Listening -> upperLabel(R.string.share_card_my_listening) to content.rangeLabel
                is ShareCardContent.NowPlaying -> upperLabel(content.headlineRes) to content.subject.album
                is ShareCardContent.Lyrics ->
                    if (showSubject) content.subject.title.uppercaseName() to content.subject.artist else null to null
            }
            Column(Modifier.weight(1f)) {
                top?.let { CardText(it, colors.onAccent, WideBlack, 15.sp, letterSpacing = 0.04.em, minSize = 10.sp) }
                bottom?.let { CardText(it, colors.onAccent.copy(alpha = 0.75f), RoundedMedium, 14.sp) }
            }
        }
        val body = when (content) {
            is ShareCardContent.Lyrics -> AnnotatedString(content.lines.joinToString("\n").let { it.lowercase(casingLocaleFor(it)) })
            is ShareCardContent.NowPlaying -> songText(content.subject, colors.onAccent.copy(alpha = 0.7f))
            is ShareCardContent.Listening -> listeningText(content, ShareCardAspect.PORTRAIT, colors.onAccent, colors.onAccent.copy(alpha = 0.7f))
        }
        FittedText(
            text = body,
            color = colors.onAccent,
            fontFamily = WideBlack,
            maxSize = 48.sp,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 28.dp, vertical = 24.dp),
            contentAlignment = Alignment.CenterStart,
            lineHeight = 1.05f,
        )
        Row(
            Modifier.fillMaxWidth().background(colors.onAccent).padding(horizontal = 28.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Wordmark(colors.accent, Modifier.weight(1f))
            val trailing = when (content) {
                is ShareCardContent.Listening -> content.totalTime
                is ShareCardContent.NowPlaying -> content.subject.artist
                is ShareCardContent.Lyrics -> ""
            }
            CardText(trailing, colors.accent, RoundedBold, 14.sp)
        }
    }
}

@Composable
private fun ReceiptCard(
    content: ShareCardContent,
    aspect: ShareCardAspect,
    cover: ImageBitmap?,
    showSubject: Boolean,
    colors: ShareCardColors,
    modifier: Modifier,
) {
    val ink = colors.onPaper
    val faded = ink.copy(alpha = 0.6f)
    val locale = LocalConfiguration.current.locales[0]
    val stamp = when (content) {
        is ShareCardContent.Listening -> content.periodEndMillis
        else -> remember { System.currentTimeMillis() }
    }
    val date = remember(stamp, locale) { DateFormat.getDateInstance(DateFormat.SHORT, locale).format(Date(stamp)) }
    val grayscale = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
    // Only the story is tall enough for wide margins and every line; the square also goes without
    // the barcode. What is left takes all of the aspect's ranked entries.
    val isStory = aspect == ShareCardAspect.STORY
    val isSquare = aspect == ShareCardAspect.SQUARE
    val receiptShape = remember { ReceiptShape(toothWidth = 12.dp, toothHeight = 7.dp) }
    Box(modifier.background(colors.accentContainer), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .padding(horizontal = 30.dp, vertical = if (isStory) 28.dp else 14.dp)
                .fillMaxSize()
                .shadow(10.dp, receiptShape)
                .background(colors.paper, receiptShape)
                .padding(horizontal = 18.dp, vertical = if (isStory) 26.dp else 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CardText(stringResource(R.string.share_card_brand).uppercase(), ink, Mono, 20.sp, weight = FontWeight.Bold, letterSpacing = 0.2.em)
            val kind = when (content) {
                is ShareCardContent.Lyrics -> upperLabel(R.string.share_card_receipt_lyrics)
                is ShareCardContent.NowPlaying -> upperLabel(content.headlineRes)
                is ShareCardContent.Listening -> content.rangeLabel.uppercase(locale)
            }
            ReceiptCenteredLine("*** $kind ***", faded)
            ReceiptRow(upperLabel(R.string.share_card_receipt_date), date, ink)
            ReceiptRule(ink)
            when (content) {
                is ShareCardContent.Lyrics -> {
                    if (cover != null && !isSquare) {
                        Image(cover, null, contentScale = ContentScale.Crop, colorFilter = grayscale, modifier = Modifier.padding(vertical = 8.dp).size(84.dp))
                    }
                    FittedText(
                        text = lyricsText(content),
                        color = ink,
                        fontFamily = Mono,
                        maxSize = 16.sp,
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp),
                        contentAlignment = Alignment.CenterStart,
                        lineHeight = 1.3f,
                    )
                    if (showSubject) {
                        ReceiptRule(ink)
                        ReceiptSongRows(content.subject, ink, faded, showAlbum = false)
                    }
                }
                is ShareCardContent.NowPlaying -> {
                    Box(
                        Modifier.weight(1f).fillMaxWidth().padding(vertical = if (isSquare) 6.dp else 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (cover != null) {
                            Image(
                                cover,
                                null,
                                contentScale = ContentScale.Crop,
                                colorFilter = grayscale,
                                modifier = Modifier.aspectRatio(1f, matchHeightConstraintsFirst = true),
                            )
                        } else {
                            Barcode(content.subject.title, ink, Modifier.fillMaxWidth().height(56.dp))
                        }
                    }
                    ReceiptRule(ink)
                    ReceiptSongRows(content.subject, ink, faded, showAlbum = !isSquare)
                    ReceiptRule(ink)
                    ReceiptRow(upperLabel(R.string.share_card_total_time), formatDuration(content.subject.durationMs), ink, bold = true)
                }
                is ShareCardContent.Listening -> {
                    WholeRowsColumn(Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp)) {
                        val entries = aspect.listeningEntries
                        ReceiptLine(upperLabel(R.string.share_card_top_songs), ink, Modifier.layoutId(LeadsNextRow), bold = true)
                        content.topSongs.take(entries).forEachIndexed { index, entry ->
                            ReceiptItemRow(rank(index), entry.title, entry.value, ink)
                            if (isStory && entry.subtitle != null) {
                                ReceiptLine(entry.subtitle, faded, indent = ReceiptIndent)
                            }
                        }
                        Spacer(Modifier.layoutId(LeadsNextRow).height(6.dp))
                        ReceiptLine(upperLabel(R.string.share_card_top_artists), ink, Modifier.layoutId(LeadsNextRow), bold = true)
                        content.topArtists.take(entries).forEachIndexed { index, entry ->
                            ReceiptItemRow(rank(index), entry.title, entry.value, ink)
                        }
                    }
                    ReceiptRule(ink)
                    ReceiptRow(upperLabel(R.string.share_card_total_time), content.totalTime, ink, bold = true)
                    if (isStory) {
                        ReceiptRow(upperLabel(R.string.share_card_plays), content.playCount.toString(), ink)
                        ReceiptRow(upperLabel(R.string.share_card_unique_songs), content.uniqueSongs.toString(), ink)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            if (!isSquare) {
                Barcode(content.subject.title + date, ink, Modifier.fillMaxWidth().height(30.dp))
                Spacer(Modifier.height(8.dp))
            }
            ReceiptCenteredLine(upperLabel(R.string.share_card_receipt_thanks), faded)
        }
    }
}

// endregion

// region Building blocks

/** Lays the card out at [aspect]'s export size and records it into [layer], shown scaled to fit. */
@Composable
internal fun ShareCardFrame(
    aspect: ShareCardAspect,
    layer: GraphicsLayer,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val cardDensity = remember(aspect) { Density(density = aspect.widthPx / CARD_DESIGN_WIDTH_DP, fontScale = 1f) }
    Box(
        modifier
            .aspectRatio(aspect.ratio)
            .layout { measurable, constraints ->
                // Measure at the export size; show it scaled down to the preview.
                val placeable = measurable.measure(Constraints.fixed(aspect.widthPx, aspect.heightPx))
                val scale = constraints.maxWidth.toFloat() / aspect.widthPx
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.placeWithLayer(0, 0) {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0f, 0f)
                    }
                }
            }
            .drawWithLayer(layer)
    ) {
        CompositionLocalProvider(LocalDensity provides cardDensity) {
            content()
        }
    }
}

private fun Modifier.drawWithLayer(layer: GraphicsLayer): Modifier =
    this.then(
        Modifier.drawWithContent {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
        }
    )

@Composable
private fun FittedText(
    text: AnnotatedString,
    color: Color,
    fontFamily: FontFamily,
    maxSize: TextUnit,
    modifier: Modifier,
    contentAlignment: Alignment,
    textAlign: TextAlign = TextAlign.Start,
    fontStyle: FontStyle = FontStyle.Normal,
    lineHeight: Float = 1.18f,
) {
    Box(modifier, contentAlignment = contentAlignment) {
        BasicText(
            text = text,
            modifier = Modifier.fillMaxWidth(),
            style = cardTextStyle(color, fontFamily, maxSize, lineHeight.em, TextUnit.Unspecified, FontWeight.Normal, textAlign)
                .copy(fontStyle = fontStyle),
            overflow = TextOverflow.Ellipsis,
            autoSize = WholeWordAutoSize(
                maxFontSizeSp = maxSize.value,
                minFontSizeSp = 8f,
                wholeWordMinFontSizeSp = maxSize.value * WHOLE_WORD_MIN_SCALE,
            ),
        )
    }
}

@Composable
private fun CardText(
    text: String,
    color: Color,
    fontFamily: FontFamily,
    size: TextUnit,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    lineHeight: TextUnit = 1.2.em,
    textAlign: TextAlign = TextAlign.Start,
    /** When set, the text shrinks toward this size to fit before it ellipsizes. */
    minSize: TextUnit = TextUnit.Unspecified,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = cardTextStyle(color, fontFamily, size, lineHeight, letterSpacing, weight, textAlign),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = if (minSize.isSpecified) {
            TextAutoSize.StepBased(minFontSize = minSize, maxFontSize = size, stepSize = 0.5.sp)
        } else {
            null
        },
    )
}

private fun cardTextStyle(
    color: Color,
    fontFamily: FontFamily,
    size: TextUnit,
    lineHeight: TextUnit,
    letterSpacing: TextUnit,
    weight: FontWeight,
    textAlign: TextAlign,
) = TextStyle(
    color = color,
    fontFamily = fontFamily,
    fontSize = size,
    fontWeight = weight,
    lineHeight = lineHeight,
    letterSpacing = letterSpacing,
    textAlign = textAlign,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/** A receipt line at the reading-start side, [indent]ed to line up under a [ReceiptItemRow]'s label. */
@Composable
private fun ReceiptLine(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    bold: Boolean = false,
    indent: Dp = 0.dp,
) {
    Box(
        modifier.fillMaxWidth().height(ReceiptLineHeight).padding(start = indent),
        contentAlignment = Alignment.CenterStart,
    ) {
        ReceiptText(text, color, bold, Modifier.wrapContentHeight(unbounded = true))
    }
}

/** A line in the middle of the receipt, which shrinks a little before it is cut. */
@Composable
private fun ReceiptCenteredLine(text: String, color: Color) {
    Box(Modifier.fillMaxWidth().height(ReceiptLineHeight), contentAlignment = Alignment.Center) {
        CardText(
            text = text,
            color = color,
            fontFamily = Mono,
            size = ReceiptTextSize,
            modifier = Modifier.wrapContentHeight(unbounded = true),
            lineHeight = 1.3.em,
            minSize = 9.sp,
        )
    }
}

@Composable
private fun ReceiptText(text: String, color: Color, bold: Boolean, modifier: Modifier = Modifier) {
    CardText(
        text = text,
        color = color,
        fontFamily = Mono,
        size = ReceiptTextSize,
        modifier = modifier,
        weight = if (bold) FontWeight.Bold else FontWeight.Normal,
        lineHeight = 1.3.em,
    )
}

/**
 * [label] at the reading-start side and [value] flush with the other edge, dot leaders between
 * them. Sized by what the text really measures, since the monospace font has no glyphs for many
 * scripts and their fallback fonts are wider or narrower.
 */
@Composable
private fun ReceiptRow(label: String, value: String, color: Color, modifier: Modifier = Modifier, bold: Boolean = false) {
    Layout(
        content = {
            ReceiptText(label, color, bold)
            ReceiptText(value, color, bold)
            Spacer(Modifier.dotLeader(color))
        },
        modifier = modifier.fillMaxWidth().height(ReceiptLineHeight),
    ) { (labelText, valueText, leader), constraints ->
        val gap = ReceiptLeaderGap.roundToPx()
        val widths = ShareCardText.receiptRowWidths(
            width = constraints.maxWidth,
            label = labelText.maxIntrinsicWidth(Constraints.Infinity),
            value = valueText.maxIntrinsicWidth(Constraints.Infinity),
            gap = gap,
            minLeader = ReceiptDotPitch.roundToPx(),
        )
        val shownLabel = labelText.measure(Constraints(maxWidth = widths.label))
        val shownValue = valueText.measure(Constraints(maxWidth = widths.value))
        val dotSize = ReceiptDotSize.roundToPx()
        val dots = leader.measure(Constraints.fixed(widths.leader, dotSize))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val valueTop = (constraints.maxHeight - shownValue.height) / 2
            val baseline = valueTop + shownValue[FirstBaseline]
            shownLabel.placeRelative(0, baseline - shownLabel[FirstBaseline])
            dots.placeRelative(widths.label + gap, baseline - dotSize)
            shownValue.placeRelative(constraints.maxWidth - shownValue.width, valueTop)
        }
    }
}

/** A [ReceiptRow] with a rank or an item count in front of its label. */
@Composable
private fun ReceiptItemRow(marker: String, label: String, value: String, color: Color, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth()) {
        ReceiptLine(marker, color, Modifier.width(ReceiptIndent), bold = bold)
        ReceiptRow(label, value, color, Modifier.weight(1f), bold = bold)
    }
}

/** Dots placed from the value's side, so that they line up in columns from row to row. */
private fun Modifier.dotLeader(color: Color): Modifier = drawBehind {
    val dot = size.height
    var distance = 0f
    while (distance + dot <= size.width) {
        val left = if (layoutDirection == LayoutDirection.Rtl) distance else size.width - dot - distance
        drawRect(color, topLeft = Offset(left, 0f), size = Size(dot, dot))
        distance += ReceiptDotPitch.toPx()
    }
}

/** A dashed line from edge to edge. */
@Composable
private fun ReceiptRule(color: Color) {
    Spacer(
        Modifier.fillMaxWidth().height(14.dp).drawBehind {
            val dash = Size(5.dp.toPx(), 1.2.dp.toPx())
            val steps = ((size.width - dash.width) / ReceiptDotPitch.toPx()).roundToInt()
            val step = (size.width - dash.width) / steps
            repeat(steps + 1) { index ->
                drawRect(color, topLeft = Offset(index * step, (size.height - dash.height) / 2f), size = dash, alpha = 0.55f)
            }
        }
    )
}

@Composable
private fun ReceiptSongRows(subject: ShareCardSubject, ink: Color, faded: Color, showAlbum: Boolean) {
    val duration = if (subject.durationMs > 0) formatDuration(subject.durationMs) else ""
    ReceiptItemRow(stringResource(R.string.share_card_receipt_item_count), subject.title.uppercaseName(), duration, ink, bold = true)
    ReceiptLine(subject.artist, faded, indent = ReceiptIndent)
    if (showAlbum && subject.album.isNotBlank()) {
        ReceiptLine(subject.album, faded, indent = ReceiptIndent)
    }
}

/** Layout id of a [WholeRowsColumn] row that means nothing without the row below it. */
private object LeadsNextRow

/**
 * Stacks rows top to bottom and leaves out every row from the first one that would be cut, along
 * with the headings and spacing that end up with no row below them.
 */
@Composable
private fun WholeRowsColumn(modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val loose = constraints.copy(minHeight = 0)
        val rows = measurables.map { it.measure(loose) }
        val shown = ShareCardText.wholeRowCount(
            heights = rows.map { it.height },
            leadsNext = measurables.map { it.layoutId == LeadsNextRow },
            maxHeight = constraints.maxHeight,
        )
        layout(constraints.maxWidth, constraints.maxHeight) {
            var top = 0
            rows.take(shown).forEach { row ->
                row.placeRelative(0, top)
                top += row.height
            }
        }
    }
}

private fun rank(index: Int): String = (index + 1).toString().padStart(2, '0')

@Composable
private fun Barcode(seed: String, color: Color, modifier: Modifier) {
    val widths = remember(seed) { ShareCardText.barcodeWidths(seed, bars = 46) }
    Canvas(modifier) {
        val modules = widths.sum()
        val module = size.width / modules
        var x = 0f
        widths.forEachIndexed { index, width ->
            val w = width * module
            if (index % 2 == 0) drawRect(color, topLeft = Offset(x, 0f), size = Size(w, size.height))
            x += w
        }
    }
}

@Composable
private fun SubjectRow(
    subject: ShareCardSubject,
    cover: ImageBitmap?,
    showText: Boolean,
    titleColor: Color,
    artistColor: Color,
    coverShape: Shape,
    coverSize: Dp,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (cover != null) {
            Image(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.size(coverSize).clip(coverShape))
            Spacer(Modifier.width(14.dp))
        }
        if (showText) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CardText(subject.title, titleColor, RoundedBold, 17.sp)
                CardText(subject.artist, artistColor, RoundedMedium, 14.sp)
            }
        }
    }
}

@Composable
private fun ListeningHeadline(content: ShareCardContent.Listening, ink: Color, accent: Color, fontFamily: FontFamily) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CardText(
            "${stringResource(R.string.share_card_my_listening)} \u00B7 ${content.rangeLabel}"
                .uppercase(LocalConfiguration.current.locales[0]),
            accent,
            fontFamily,
            12.sp,
            letterSpacing = 0.16.em,
            minSize = 8.sp,
        )
        CardText(content.totalTime, ink, fontFamily, 44.sp, lineHeight = 1.1.em, minSize = 24.sp)
        CardText(
            pluralStringResource(R.plurals.share_card_play_count, content.playCount, content.playCount),
            ink.copy(alpha = 0.7f),
            fontFamily,
            14.sp,
        )
    }
}

@Composable
private fun CardCover(image: ImageBitmap?, colors: ShareCardColors, modifier: Modifier) {
    if (image != null) {
        Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    } else {
        PlaceholderArt(colors, modifier)
    }
}

@Composable
private fun PlaceholderArt(colors: ShareCardColors, modifier: Modifier) {
    val note = rememberVectorPainter(Icons.Rounded.MusicNote)
    Box(
        modifier.background(Brush.linearGradient(listOf(colors.accent, colors.accentContainer))),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = note,
            contentDescription = null,
            colorFilter = ColorFilter.tint(colors.onAccent.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxSize(0.36f).aspectRatio(1f),
        )
    }
}

@Composable
private fun Wordmark(color: Color, modifier: Modifier = Modifier) {
    CardText(stringResource(R.string.share_card_brand), color, RoundedBold, 12.sp, modifier = modifier, letterSpacing = 0.08.em)
}

/** A translated label in capitals, by the rules of the app's language. */
@Composable
private fun upperLabel(@StringRes id: Int): String = stringResource(id).uppercase(LocalConfiguration.current.locales[0])

/** A title, name or lyric, whose language is unknown, in capitals. */
private fun String.uppercaseName(): String = uppercase(casingLocaleFor(this))

private fun lyricsText(content: ShareCardContent.Lyrics): AnnotatedString = AnnotatedString(content.lines.joinToString("\n"))

private fun songText(subject: ShareCardSubject, secondary: Color, uppercase: Boolean = false): AnnotatedString = buildAnnotatedString {
    append(if (uppercase) subject.title.uppercaseName() else subject.title)
    append('\n')
    withStyle(SpanStyle(fontSize = 0.5.em, color = secondary)) {
        append(if (uppercase) subject.artist.uppercaseName() else subject.artist)
    }
}

@Composable
private fun listeningText(
    content: ShareCardContent.Listening,
    aspect: ShareCardAspect,
    accent: Color,
    secondary: Color,
    uppercase: Boolean = false,
): AnnotatedString {
    val songsLabel = upperLabel(R.string.share_card_top_songs)
    val artistsLabel = upperLabel(R.string.share_card_top_artists)
    return remember(content, aspect, accent, secondary, uppercase, songsLabel, artistsLabel) {
        fun String.cased() = if (uppercase) uppercaseName() else this
        val label = SpanStyle(fontSize = 0.6.em, color = accent, letterSpacing = 0.14.em, fontWeight = FontWeight.Bold)
        buildAnnotatedString {
            withStyle(label) { append(songsLabel) }
            content.topSongs.take(aspect.listeningEntries).forEachIndexed { index, entry ->
                append("\n${index + 1}  ")
                append(ShareCardText.truncateAtWord(entry.title, 42).cased())
                entry.subtitle?.let { artist ->
                    withStyle(SpanStyle(fontSize = 0.72.em, color = secondary)) { append("  " + ShareCardText.truncateAtWord(artist, 30).cased()) }
                }
            }
            append("\n\n")
            withStyle(label) { append(artistsLabel) }
            content.topArtists.take(aspect.listeningEntries).forEachIndexed { index, entry ->
                append("\n${index + 1}  ")
                append(ShareCardText.truncateAtWord(entry.title, 42).cased())
            }
        }
    }
}

private fun Color.compositeOn(background: Color): Color {
    val a = alpha
    return Color(
        red = red * a + background.red * (1 - a),
        green = green * a + background.green * (1 - a),
        blue = blue * a + background.blue * (1 - a),
        alpha = 1f,
    )
}

/** Turns text sideways so it reads bottom to top along the edge it sits on. */
private fun Modifier.verticalText(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(
        Constraints(maxWidth = constraints.maxHeight, maxHeight = constraints.maxWidth)
    )
    layout(placeable.height, placeable.width) {
        placeable.placeWithLayer(
            x = -(placeable.width - placeable.height) / 2,
            y = (placeable.width - placeable.height) / 2,
        ) { rotationZ = -90f }
    }
}

/** Paper with torn, zigzag top and bottom edges. */
private class ReceiptShape(private val toothWidth: Dp, private val toothHeight: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val toothW = with(density) { toothWidth.toPx() }
        val toothH = with(density) { toothHeight.toPx() }
        val teeth = max(1, (size.width / toothW).roundToInt())
        val step = size.width / teeth
        val path = Path().apply {
            moveTo(0f, toothH)
            for (i in 0 until teeth) {
                lineTo(i * step + step / 2, 0f)
                lineTo((i + 1) * step, toothH)
            }
            lineTo(size.width, size.height - toothH)
            for (i in teeth downTo 1) {
                lineTo(i * step - step / 2, size.height)
                lineTo((i - 1) * step, size.height - toothH)
            }
            close()
        }
        return Outline.Generic(path)
    }

    override fun equals(other: Any?): Boolean =
        other is ReceiptShape && other.toothWidth == toothWidth && other.toothHeight == toothHeight

    override fun hashCode(): Int = 31 * toothWidth.hashCode() + toothHeight.hashCode()
}

// endregion
