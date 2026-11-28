package com.dukansaathi.app.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dukansaathi.app.R

// ---------------------------------------------------------------- surfaces

private val CardShape = RoundedCornerShape(16.dp)

@Composable
fun DsCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    selected: Boolean = false,
    borderColor: Color = DsColors.Line,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .shadow(2.dp, CardShape, ambientColor = Color(0x14231A1C), spotColor = Color(0x14231A1C))
            .clip(CardShape)
            .background(DsColors.Surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) DsColors.Primary else borderColor, CardShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

/** Flat tinted card used for summaries and hints ("card soft" in the mockups). */
@Composable
fun SoftCard(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp), content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(DsColors.Surface3).padding(padding), content = content)
}

/** The one maroon hero card per main screen. */
@Composable
fun HeroCard(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 16.dp), content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.shadow(10.dp, shape, ambientColor = DsColors.Primary, spotColor = DsColors.Primary)
            .clip(shape).background(DsColors.Primary).padding(padding),
        content = content,
    )
}

/** 2–3 figures split by hairlines inside a hero card. */
@Composable
fun HeroFigures(figures: List<Pair<String, @Composable () -> Unit>>) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        figures.forEachIndexed { i, (label, value) ->
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(DsColors.HeroDivider))
            Column(Modifier.weight(1f)) {
                Text(label, style = Ds.type.label.copy(color = DsColors.OnHero2))
                Spacer(Modifier.height(4.dp))
                value()
            }
        }
    }
}

@Composable
fun HeroPill(text: String, critical: Boolean = false) {
    Text(
        text,
        style = Ds.type.xs.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, color = if (critical) Color(0xFF7A1A14) else DsColors.GoldOnMaroon),
        modifier = Modifier.clip(RoundedCornerShape(13.dp))
            .background(if (critical) DsColors.CritOnMaroon else Color(0x33C9A24A))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

// ---------------------------------------------------------------- buttons

enum class BtnKind { Primary, Tonal, Outline, Text, Danger, OnHeroPrimary, OnHeroOutline }
enum class BtnSize(val height: Dp, val hPad: Dp) { Small(40.dp, 14.dp), Medium(48.dp, 18.dp), Large(56.dp, 18.dp) }

@Composable
fun DsButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: BtnKind = BtnKind.Primary,
    size: BtnSize = BtnSize.Medium,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(if (size == BtnSize.Small) 10.dp else 12.dp)
    val (bg, fg, border) = when {
        !enabled -> Triple(DsColors.Surface3, DsColors.Ink3, null)
        kind == BtnKind.Primary -> Triple(DsColors.Primary, Color.White, null)
        kind == BtnKind.Tonal -> Triple(DsColors.PrimarySoft, DsColors.Primary, null)
        kind == BtnKind.Outline -> Triple(DsColors.Surface, DsColors.Ink, DsColors.LineStrong)
        kind == BtnKind.Text -> Triple(Color.Transparent, DsColors.Primary, null)
        kind == BtnKind.Danger -> Triple(DsColors.Crit, Color.White, null)
        kind == BtnKind.OnHeroPrimary -> Triple(Color.White, DsColors.Primary, null)
        else -> Triple(Color.Transparent, Color.White, Color(0x66FFFFFF))
    }
    Row(
        modifier
            .heightIn(min = size.height)
            .clip(shape)
            .background(bg)
            .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (kind == BtnKind.Text) 10.dp else size.hPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(if (size == BtnSize.Small) 18.dp else 20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = Ds.type.button.copy(color = fg, fontSize = if (size == BtnSize.Small) Ds.type.sm.fontSize * 1.08f else Ds.type.button.fontSize), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun IconBtn(icon: ImageVector, contentDescription: String?, onClick: () -> Unit, tint: Color = DsColors.Ink, dot: Boolean = false, bordered: Boolean = false) {
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .then(if (bordered) Modifier.border(1.dp, tint.copy(alpha = 0.4f), CircleShape) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(24.dp))
        if (dot) Box(Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 13.dp).size(8.dp).clip(CircleShape).background(DsColors.Crit))
    }
}

// ---------------------------------------------------------------- chips / badges

@Composable
fun DsChip(text: String, selected: Boolean, onClick: () -> Unit, count: Int? = null, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier.height(36.dp).clip(shape)
            .background(if (selected) DsColors.PrimarySoft else DsColors.Surface)
            .then(if (!selected) Modifier.border(1.dp, DsColors.LineStrong, shape) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val fg = if (selected) DsColors.Primary else DsColors.Ink
        if (selected && icon == null) Icon(DsIcons.Check, null, tint = fg, modifier = Modifier.size(18.dp))
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(18.dp))
        Text(text, style = Ds.type.sm.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, color = fg), maxLines = 1)
        if (count != null) Text("$count", style = Ds.type.xs.copy(color = DsColors.Ink2))
    }
}

enum class Tone { Critical, Warning, Brand, Neutral, Gold }

@Composable
fun DsBadge(text: String, tone: Tone, icon: ImageVector? = null) {
    val (bg, fg) = when (tone) {
        Tone.Critical -> DsColors.CritSoft to DsColors.CritInk
        Tone.Warning -> DsColors.WarnSoft to DsColors.WarnInk
        Tone.Brand -> DsColors.PrimarySoft to DsColors.Primary
        Tone.Neutral -> DsColors.Surface3 to DsColors.Ink2
        Tone.Gold -> Color(0xFFF6EBD0) to Color(0xFF6E5310)
    }
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp))
        Text(text, style = Ds.type.xs.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, color = fg), maxLines = 1)
    }
}

@Composable
fun StatusDot(color: Color) = Box(Modifier.size(8.dp).clip(CircleShape).background(color))

// ---------------------------------------------------------------- list

@Composable
fun Avatar(name: String, size: Dp = 40.dp, onHero: Boolean = false) {
    val initials = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
    Box(
        Modifier.size(size).clip(CircleShape).background(if (onHero) Color(0x24FFFFFF) else DsColors.Surface3),
        contentAlignment = Alignment.Center,
    ) { Text(initials, style = Ds.type.h3.copy(fontFamily = SourceSans, color = if (onHero) Color.White else DsColors.Ink, fontSize = Ds.type.sm.fontSize * 1.08f)) }
}

@Composable
fun LeadIcon(icon: ImageVector, tone: Tone = Tone.Neutral, size: Dp = 40.dp) {
    val (bg, fg) = when (tone) {
        Tone.Brand -> DsColors.PrimarySoft to DsColors.Primary
        Tone.Warning -> DsColors.WarnSoft to DsColors.WarnInk
        Tone.Critical -> DsColors.CritSoft to DsColors.CritInk
        Tone.Gold -> Color(0xFFF6EBD0) to Color(0xFF6E5310)
        Tone.Neutral -> DsColors.Bg to DsColors.Ink
    }
    Box(Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun ListRow(
    title: String,
    subtitle: String? = null,
    lead: (@Composable () -> Unit)? = null,
    trailingTitle: String? = null,
    trailingTitleColor: Color = DsColors.Ink,
    trailing: (@Composable () -> Unit)? = null,
    showDivider: Boolean = true,
    onClick: (() -> Unit)? = null,
    subtitleContent: (@Composable () -> Unit)? = null,
) {
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            lead?.invoke()
            Column(Modifier.weight(1f)) {
                Text(title, style = Ds.type.h3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitleContent != null) subtitleContent()
                else if (subtitle != null) Text(subtitle, style = Ds.type.sm.copy(color = DsColors.Ink2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (trailingTitle != null || trailing != null) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (trailingTitle != null) Text(trailingTitle, style = Ds.type.num.copy(color = trailingTitleColor))
                    trailing?.invoke()
                }
            }
        }
        if (showDivider) HorizontalDivider(color = DsColors.Line, thickness = 1.dp)
    }
}

@Composable
fun KeyValue(key: String, value: String, valueColor: Color = DsColors.Ink, divider: Boolean = true, bold: Boolean = false) {
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(key, style = Ds.type.body1.copy(color = DsColors.Ink2, fontSize = Ds.type.sm.fontSize * 1.1f))
            Spacer(Modifier.width(12.dp))
            Text(value, style = Ds.type.num.copy(color = valueColor, fontSize = if (bold) Ds.type.h2.fontSize else Ds.type.num.fontSize), textAlign = TextAlign.End)
        }
        if (divider) HorizontalDivider(color = DsColors.Line)
    }
}

@Composable
fun SectionHeader(title: String, link: String? = null, onLink: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, style = Ds.type.h3)
        if (link != null) Text(link, style = Ds.type.sm.copy(color = DsColors.Primary, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), modifier = Modifier.clickable { onLink?.invoke() }.padding(4.dp))
        trailing?.invoke()
    }
}

@Composable
fun SourceTag(text: String, icon: ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(icon, null, tint = DsColors.Ink2, modifier = Modifier.size(16.dp))
        Text(text, style = Ds.type.xs.copy(color = DsColors.Ink2, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
    }
}

// ---------------------------------------------------------------- banners

enum class BannerKind { Offline, Pending, Success, Error }

@Composable
fun Banner(kind: BannerKind, text: String, icon: ImageVector, action: String? = null, onAction: (() -> Unit)? = null, rounded: Boolean = false) {
    val (bg, fg) = when (kind) {
        BannerKind.Offline -> DsColors.Offline to Color.White
        BannerKind.Pending -> DsColors.WarnSoft to DsColors.WarnInk
        BannerKind.Success -> DsColors.PrimarySoft to DsColors.Primary
        BannerKind.Error -> DsColors.CritSoft to DsColors.CritInk
    }
    Row(
        Modifier.fillMaxWidth().then(if (rounded) Modifier.clip(RoundedCornerShape(12.dp)) else Modifier)
            .background(bg).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
        Text(text, style = Ds.type.sm.copy(color = fg), modifier = Modifier.weight(1f))
        if (action != null) Text(action, style = Ds.type.sm.copy(color = fg, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), modifier = Modifier.clickable { onAction?.invoke() }.padding(4.dp))
    }
}

// ---------------------------------------------------------------- brand

/** "Ds" monogram disc. Maroon-on-white for the splash, white-on-maroon elsewhere. */
@Composable
fun Monogram(size: Dp, background: Color = DsColors.Primary, letters: Color = Color.White) {
    Box(Modifier.size(size).clip(CircleShape).background(background), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.ds_monogram_letters), contentDescription = "DukanSaathi", colorFilter = ColorFilter.tint(letters), modifier = Modifier.size(size))
    }
}

/** Urdu Nastaliq text, always right-to-left. */
@Composable
fun UrduText(text: String, modifier: Modifier = Modifier, style: TextStyle = Ds.type.urduText, color: Color = DsColors.Ink, align: TextAlign = TextAlign.Start) {
    Text(text, modifier = modifier, style = style.copy(color = color, textDirection = TextDirection.Rtl), textAlign = align)
}

@Composable
fun Divider(modifier: Modifier = Modifier) = HorizontalDivider(modifier, color = DsColors.Line, thickness = 1.dp)

@Composable
fun RowScope.Weighted(content: @Composable () -> Unit) = Box(Modifier.weight(1f)) { content() }

@Suppress("unused")
private val unusedBorder = BorderStroke(1.dp, DsColors.Line)
