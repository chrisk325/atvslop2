package dev.orchard.launcher.ui.prism

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.drawTile
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.KnownLogo
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.ui.shelf.Swap
import dev.orchard.launcher.ui.shelf.arriving

/** What has focus, in large letters at the left. Each new one slides in a line at a time from where focus is heading. */
@Composable
internal fun PrismHero(launcher: LauncherState) {
    val prism = launcher.prism
    prism.heroes.slots.forEach { slot ->
        key(slot) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                val stay = slot.stay.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = stay
                translationX = -slot.outX * (1f - stay) * LEAVE.dp.toPx()
                translationY = -slot.outY * (1f - stay) * LEAVE.dp.toPx()
            }) {
                when (val hero = slot.value) {
                    is Hero.App -> if (hero.item != null) AppHub(launcher, slot, hero.app, hero.item, hero.row) else AppHero(launcher, slot, hero.app)
                    is Hero.AllApps -> Words(launcher, slot) {
                        TvText("${hero.count} Apps", BigStyle, Modifier.arriving(slot, 0f, TRAVEL))
                        TvText("Everything on this TV, and your folders.", AboutStyle, Modifier.padding(top = 10.dp).arriving(slot, 1.2f, TRAVEL), color = { Color(0xD9FFFFFF) })
                    }
                    is Hero.Title -> Box(Modifier.fillMaxSize()) {
                        Column(
                            Modifier.align(Alignment.BottomStart).padding(start = PrismMetrics.EDGE.dp, bottom = (Tv.CanvasHeight - PrismMetrics.TITLE_BOTTOM).dp).width(1040.dp)
                        ) { About(launcher, slot, hero.card.item, hero.app, hero.row) }
                    }
                }
            }
        }
    }
}

/** Stands above the feed, and goes with it. */
@Composable
private fun Words(launcher: LauncherState, slot: Swap.Slot<Hero>, content: @Composable () -> Unit) {
    val prism = launcher.prism
    Box(Modifier.fillMaxSize().graphicsLayer {
        translationY = (prism.heroBottom.value - Tv.CanvasHeight) * density
    }) { Column(Modifier.align(Alignment.BottomStart).padding(start = PrismMetrics.EDGE.dp).width(1040.dp)) { content() } }
}

/** What the highlighted app has on, like a game's hub on a PlayStation. */
@Composable
private fun AppHub(launcher: LauncherState, slot: Swap.Slot<Hero>, app: AppInfo, item: ShelfItem, row: String) =
    Words(launcher, slot) { About(launcher, slot, item, app, row) }

/** An app that says nothing about what is in it: its own logo where that can stand alone, otherwise its name. */
@Composable
private fun AppHero(launcher: LauncherState, slot: Swap.Slot<Hero>, app: AppInfo) = Words(launcher, slot) {
    val artwork = launcher.services.artwork
    var logo by remember { mutableStateOf(artwork.cachedLogo(app)) }
    if (logo == null) LaunchedEffect(app) {
        val image = artwork.logo(app)
        logo = artwork.cachedLogo(app) ?: KnownLogo(image)
    }
    val image = logo?.image
    Box(Modifier.height(LOGO_HEIGHT.dp).arriving(slot, 0f, TRAVEL), contentAlignment = Alignment.BottomStart) {
        if (image != null) {
            val scale = minOf(LOGO_WIDTH / image.width, LOGO_HEIGHT / image.height)
            Spacer(Modifier.size((image.width * scale).dp, (image.height * scale).dp).drawBehind {
                drawImage(image, dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Low)
            })
        } else if (logo != null) TvText(app.label, BigStyle)
    }
    TvText("Press Select to open, or hold it for more.", AboutStyle, Modifier.padding(top = 20.dp).arriving(slot, 1.2f, TRAVEL), color = { Color(0xD9FFFFFF) })
}

/** One title: where it is from, its name, the facts, the story and how far along it is. Each line arrives after the one above. */
@Composable
private fun About(launcher: LauncherState, slot: Swap.Slot<Hero>, item: ShelfItem, app: AppInfo?, row: String) {
    Row(Modifier.arriving(slot, 0f, TRAVEL), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (app != null) {
            AppBadge(launcher, app, 40f)
            TvText(app.label, KickerStyle)
        }
        if (app == null || app.label !in row) TvText(row, KickerStyle, color = { TvColors.SecondaryLabel })
    }
    TvText(item.title, if (item.title.length > LONG_TITLE) LongTitleStyle else TitleStyle, Modifier.padding(top = 12.dp).arriving(slot, 0.8f, TRAVEL), maxLines = 2)
    Facts(item, Modifier.padding(top = 12.dp).arriving(slot, 1.6f, TRAVEL))
    item.description?.let {
        TvText(it, DescriptionStyle, Modifier.padding(top = 14.dp).width(860.dp).arriving(slot, 2.4f, TRAVEL), color = { Color(0xE0FFFFFF) }, maxLines = 2)
    }
    item.progress?.let { progress ->
        Row(Modifier.padding(top = 22.dp).arriving(slot, 3.2f, TRAVEL), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(300.dp, 7.dp).drawBehind {
                val round = CornerRadius(size.height / 2)
                drawRoundRect(Color(0x4DFFFFFF), cornerRadius = round)
                drawRoundRect(Color(0xFFFF2D46), Offset.Zero, Size((size.width * progress.coerceIn(0f, 1f)).coerceAtLeast(size.height), size.height), round)
            })
            item.remaining?.let { TvText(it, TvType.Caption1) }
        }
    }
}

/** An app's icon at the size of a word, round like a channel's. */
@Composable
internal fun AppBadge(launcher: LauncherState, app: AppInfo, side: Float) {
    val badge = launcher.prism.badges[app.packageName]
    Spacer(Modifier.size(side.dp).drawBehind { badge?.let { drawTile(it) } })
}

/** "S2 E4 · The Crossing" and "Drama · 2025 · 48 min", leaving out what is said elsewhere. */
@Composable
private fun Facts(item: ShelfItem, modifier: Modifier) {
    val subtitle = item.subtitle?.takeIf { it != item.remaining && item.metadata?.contains(it) != true }
    if (subtitle == null && item.metadata == null) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        if (item.isLive) Box(Modifier.drawBehind { drawRoundRect(TvColors.Red, cornerRadius = CornerRadius(10.dp.toPx())) }.padding(horizontal = 12.dp, vertical = 2.dp)) {
            TvText("LIVE", KickerStyle)
        }
        subtitle?.let { TvText(it, FactStyle) }
        item.metadata?.let { TvText(it, FactStyle, color = { TvColors.SecondaryLabel }) }
    }
}

private val BigStyle = TvType.Title1.copy(fontSize = 88.sp, lineHeight = 100.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.6).sp)
private val TitleStyle = TvType.Title1.copy(fontWeight = FontWeight.Bold, lineBreak = LineBreak.Heading)
private val LongTitleStyle = TvType.Title2.copy(fontWeight = FontWeight.Bold, lineBreak = LineBreak.Heading)
private val AboutStyle = TvType.Callout
private val KickerStyle = TvType.Caption1.copy(fontWeight = FontWeight.SemiBold)
private val FactStyle = TvType.Caption1.copy(fontWeight = FontWeight.SemiBold)
private val DescriptionStyle = TvType.Body.copy(lineBreak = LineBreak.Heading)
private const val LONG_TITLE = 32
private const val TRAVEL = 56f
private const val LEAVE = 36f
private const val LOGO_HEIGHT = 124f
private const val LOGO_WIDTH = 560f
