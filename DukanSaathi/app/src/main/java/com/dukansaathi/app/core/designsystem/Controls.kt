package com.dukansaathi.app.core.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dukansaathi.app.R

// ---------------------------------------------------------------- top bar

enum class NavIcon { None, Back, Close }

@Composable
fun DsTopBar(
    title: String,
    subtitle: String? = null,
    nav: NavIcon = NavIcon.None,
    onNav: () -> Unit = {},
    actions: @Composable () -> Unit = {},
    onDark: Boolean = false,
) {
    val fg = if (onDark) Color.White else DsColors.Ink
    Row(Modifier.fillMaxWidth().statusBarsPadding().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (nav != NavIcon.None) {
            IconBtn(if (nav == NavIcon.Back) DsIcons.Back else DsIcons.Close, stringResource(if (nav == NavIcon.Back) R.string.cd_back else R.string.cd_close), onNav, tint = fg)
        } else Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            if (title.isNotEmpty()) Text(title, style = Ds.type.appBar.copy(color = fg), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = Ds.type.xs.copy(color = if (onDark) DsColors.OnHero2 else DsColors.Ink2, fontSize = Ds.type.sm.fontSize * 0.96f), maxLines = 1)
        }
        actions()
    }
}

// ---------------------------------------------------------------- bottom navigation

enum class Tab(val route: String) { Home("home"), Khata("khata"), Stock("stock"), Dashboard("dashboard") }

@Composable
fun DsBottomNav(current: Tab?, onSelect: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(DsColors.Surface).windowInsetsPadding(WindowInsets.navigationBars)) {
        HorizontalDivider(color = DsColors.Line)
        Row(Modifier.fillMaxWidth().height(76.dp)) {
            Tab.entries.forEach { tab ->
                val on = tab == current
                val (icon, label) = when (tab) {
                    Tab.Home -> DsIcons.Home to stringResource(R.string.nav_home)
                    Tab.Khata -> DsIcons.Book to stringResource(R.string.nav_khata)
                    Tab.Stock -> DsIcons.Box to stringResource(R.string.nav_stock)
                    Tab.Dashboard -> DsIcons.Chart to stringResource(R.string.nav_dashboard)
                }
                Column(
                    Modifier.weight(1f).height(76.dp).clickable { onSelect(tab) }.semantics { role = Role.Tab },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(width = 60.dp, height = 32.dp).clip(RoundedCornerShape(16.dp)).background(if (on) DsColors.PrimarySoft else Color.Transparent), contentAlignment = Alignment.Center) {
                        Icon(icon, null, tint = if (on) DsColors.Primary else DsColors.Ink2, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(label, style = Ds.type.xs.copy(fontWeight = FontWeight.Medium, color = if (on) DsColors.Ink else DsColors.Ink2), maxLines = 1)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- fields

@Composable
fun DsTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    prefix: String? = null,
    trailingIcon: ImageVector? = null,
    onTrailing: (() -> Unit)? = null,
    error: String? = null,
    helper: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onIme: () -> Unit = {},
    singleLine: Boolean = true,
    large: Boolean = false,
    readOnly: Boolean = false,
    onClick: (() -> Unit)? = null,
    minLines: Int = 1,
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor = when {
        error != null -> DsColors.Crit
        focused -> DsColors.Primary
        else -> DsColors.LineStrong
    }
    val bw = if (focused || error != null) 2.dp else 1.dp
    Column(modifier) {
        Box {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 56.dp)
                    .clip(RoundedCornerShape(12.dp)).background(DsColors.Surface)
                    .border(bw, borderColor, RoundedCornerShape(12.dp))
                    .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (prefix != null) Text("$prefix ", style = Ds.type.body1.copy(color = DsColors.Ink2, fontSize = if (large) Ds.type.h1.fontSize else Ds.type.body1.fontSize * 1.07f))
                Box(Modifier.weight(1f)) {
                    val style = Ds.type.body1.copy(fontSize = if (large) Ds.type.h1.fontSize else Ds.type.body1.fontSize * 1.07f, color = DsColors.Ink)
                    if (value.isEmpty() && placeholder != null) Text(placeholder, style = style.copy(color = DsColors.Ink3))
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        readOnly = readOnly || onClick != null,
                        enabled = onClick == null,
                        singleLine = singleLine,
                        minLines = minLines,
                        textStyle = style,
                        cursorBrush = SolidColor(DsColors.Primary),
                        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
                        keyboardActions = KeyboardActions(onAny = { onIme() }),
                        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label },
                    )
                }
                if (trailingIcon != null) {
                    Icon(trailingIcon, null, tint = DsColors.Ink2, modifier = Modifier.padding(start = 8.dp).size(20.dp).then(if (onTrailing != null) Modifier.clickable(onClick = onTrailing) else Modifier))
                }
            }
            Text(
                label,
                style = Ds.type.xs.copy(color = if (error != null) DsColors.CritInk else if (focused) DsColors.Primary else DsColors.Ink2),
                modifier = Modifier.padding(start = 10.dp).background(DsColors.Surface).padding(horizontal = 4.dp),
            )
        }
        if (error != null) Text(error, style = Ds.type.xs.copy(color = DsColors.CritInk), modifier = Modifier.padding(start = 14.dp, top = 4.dp))
        else if (helper != null) Text(helper, style = Ds.type.xs.copy(color = DsColors.Ink2), modifier = Modifier.padding(start = 14.dp, top = 4.dp))
    }
}

@Composable
fun SearchField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, autoFocus: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp)).background(DsColors.Surface)
            .border(if (focused) 2.dp else 1.dp, if (focused) DsColors.Primary else DsColors.Line, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(DsIcons.Search, null, tint = DsColors.Ink2, modifier = Modifier.size(20.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = Ds.type.body1.copy(color = DsColors.Ink2))
            BasicTextField(
                value, onValueChange, singleLine = true, textStyle = Ds.type.body1, cursorBrush = SolidColor(DsColors.Primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.semantics { contentDescription = placeholder },
            )
        }
        if (value.isNotEmpty()) Icon(DsIcons.Close, stringResource(R.string.cd_clear), tint = DsColors.Ink2, modifier = Modifier.size(20.dp).clickable { onValueChange("") })
    }
}

@Composable
fun Stepper(value: String, onMinus: () -> Unit, onPlus: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(12.dp)).background(DsColors.Surface)
            .border(1.dp, DsColors.LineStrong, RoundedCornerShape(12.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).clickable(onClick = onMinus).semantics { contentDescription = "−" }, contentAlignment = Alignment.Center) { Icon(DsIcons.Minus, null, tint = DsColors.Primary) }
        Box(Modifier.weight(1f).height(56.dp).drawBehind {
            drawLine(DsColors.Line, Offset(0f, 0f), Offset(0f, size.height), 2f)
            drawLine(DsColors.Line, Offset(size.width, 0f), Offset(size.width, size.height), 2f)
        }, contentAlignment = Alignment.Center) {
            Text(value, style = Ds.type.num.copy(fontSize = Ds.type.h1.fontSize))
        }
        Box(Modifier.size(56.dp).clickable(onClick = onPlus).semantics { contentDescription = "+" }, contentAlignment = Alignment.Center) { Icon(DsIcons.Plus, null, tint = DsColors.Primary) }
    }
}

@Composable
fun QtyStepper(value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.height(36.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, DsColors.LineStrong, RoundedCornerShape(10.dp)), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp, 36.dp).clickable(onClick = onMinus), contentAlignment = Alignment.Center) { Icon(DsIcons.Minus, "−", tint = DsColors.Primary, modifier = Modifier.size(16.dp)) }
        Text(value, style = Ds.type.num, modifier = Modifier.width(30.dp), textAlign = TextAlign.Center)
        Box(Modifier.size(34.dp, 36.dp).clickable(onClick = onPlus), contentAlignment = Alignment.Center) { Icon(DsIcons.Plus, "+", tint = DsColors.Primary, modifier = Modifier.size(16.dp)) }
    }
}

@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, urduLabels: Set<T> = emptySet()) {
    Row(modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, DsColors.LineStrong, RoundedCornerShape(12.dp))) {
        options.forEachIndexed { i, (value, label) ->
            val on = value == selected
            Row(
                Modifier.weight(1f).height(44.dp).background(if (on) DsColors.PrimarySoft else DsColors.Surface).clickable { onSelect(value) },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                if (on) { Icon(DsIcons.Check, null, tint = DsColors.Primary, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
                if (value in urduLabels) UrduText(label, style = Ds.type.urduText.copy(fontSize = Ds.type.body1.fontSize), color = if (on) DsColors.Primary else DsColors.Ink)
                else Text(label, style = Ds.type.sm.copy(fontWeight = FontWeight.Medium, color = if (on) DsColors.Primary else DsColors.Ink), maxLines = 1)
            }
            if (i < options.lastIndex) Box(Modifier.width(1.dp).height(44.dp).background(DsColors.LineStrong))
        }
    }
}

@Composable
fun DsTabs(tabs: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            tabs.forEachIndexed { i, t ->
                val on = i == selected
                Box(Modifier.weight(1f).height(46.dp).clickable { onSelect(i) }, contentAlignment = Alignment.Center) {
                    Text(t, style = Ds.type.sm.copy(fontWeight = FontWeight.Medium, fontSize = Ds.type.sm.fontSize * 1.08f, color = if (on) DsColors.Primary else DsColors.Ink2))
                    if (on) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.44f).height(3.dp).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)).background(DsColors.Primary))
                }
            }
        }
        HorizontalDivider(color = DsColors.Line)
    }
}

@Composable
fun DsSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    androidx.compose.material3.Switch(
        checked = checked, onCheckedChange = onChange,
        colors = androidx.compose.material3.SwitchDefaults.colors(
            checkedTrackColor = DsColors.Primary, checkedThumbColor = Color.White,
            uncheckedTrackColor = DsColors.Surface3, uncheckedThumbColor = DsColors.Ink3, uncheckedBorderColor = DsColors.LineStrong,
        ),
    )
}

@Composable
fun DsRadio(selected: Boolean) {
    Box(Modifier.size(20.dp).clip(CircleShape).border(2.dp, if (selected) DsColors.Primary else DsColors.Ink2, CircleShape), contentAlignment = Alignment.Center) {
        if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(DsColors.Primary))
    }
}

@Composable
fun DsCheckbox(checked: Boolean, onChange: (Boolean) -> Unit) {
    Box(
        Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)).background(if (checked) DsColors.Primary else Color.Transparent)
            .border(2.dp, if (checked) DsColors.Primary else DsColors.Ink2, RoundedCornerShape(5.dp)).clickable { onChange(!checked) },
        contentAlignment = Alignment.Center,
    ) { if (checked) Icon(DsIcons.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
}

// ---------------------------------------------------------------- voice

/**
 * Push-to-talk: press and hold to record, release to stop. Recording state turns it red with a halo.
 */
@Composable
fun MicButton(
    size: Dp = 76.dp,
    recording: Boolean = false,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    onTap: (() -> Unit)? = null,
    contentDescription: String,
) {
    val haloScale by animateFloatAsState(if (recording) 1.0f else 0.8f, label = "halo")
    val press by rememberUpdatedState(onPress)
    val release by rememberUpdatedState(onRelease)
    val tap by rememberUpdatedState(onTap)
    Box(contentAlignment = Alignment.Center) {
        if (recording) {
            Box(Modifier.size(size + 44.dp).scale(haloScale).clip(CircleShape).background(DsColors.Crit.copy(alpha = 0.07f)))
            Box(Modifier.size(size + 20.dp).clip(CircleShape).background(DsColors.Crit.copy(alpha = 0.14f)))
        }
        Box(
            Modifier.size(size)
                .shadow(if (recording) 0.dp else 4.dp, CircleShape)
                .clip(CircleShape)
                .background(if (recording) DsColors.Crit else DsColors.Primary)
                .semantics { this.contentDescription = contentDescription; role = Role.Button }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            press()
                            tryAwaitRelease()
                            release()
                        },
                        onTap = { tap?.invoke() },
                    )
                },
            contentAlignment = Alignment.Center,
        ) { Icon(DsIcons.Mic, null, tint = Color.White, modifier = Modifier.size(if (size >= 70.dp) 32.dp else 28.dp)) }
    }
}

/** Live waveform from microphone level (0..1 values, newest last). */
@Composable
fun Waveform(levels: List<Float>, modifier: Modifier = Modifier, active: Boolean = true) {
    Box(modifier.fillMaxWidth().height(64.dp).drawBehind {
        val bars = 26
        val w = 4.dp.toPx(); val gap = 3.dp.toPx()
        val total = bars * w + (bars - 1) * gap
        var x = (size.width - total) / 2
        val data = levels.takeLast(bars)
        for (i in 0 until bars) {
            val v = data.getOrNull(i - (bars - data.size)) ?: 0f
            val h = (6.dp.toPx() + v.coerceIn(0f, 1f) * (size.height - 6.dp.toPx()))
            val color = if (active && i - (bars - data.size) >= 0) DsColors.Primary else DsColors.LineStrong
            drawRoundRect(color, Offset(x, (size.height - h) / 2), Size(w, h), CornerRadius(w / 2))
            x += w + gap
        }
    })
}

// ---------------------------------------------------------------- misc

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(DsColors.PrimarySoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = DsColors.Primary, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = Ds.type.h2, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(body, style = Ds.type.sm.copy(color = DsColors.Ink2), textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        actions()
    }
}

@Composable
fun SkeletonLine(widthFraction: Float, height: Dp = 12.dp) {
    Box(Modifier.fillMaxWidth(widthFraction).height(height).clip(RoundedCornerShape(6.dp)).background(DsColors.Surface3))
}

@Composable
fun ProgressSteps(total: Int, done: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(total) { i -> Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (i < done) DsColors.Primary else DsColors.Surface3)) }
    }
}

@Composable
fun Bar(segments: List<Pair<Float, Color>>, modifier: Modifier = Modifier, track: Color = DsColors.Surface3) {
    Row(modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(track)) {
        segments.filter { it.first > 0f }.forEach { (f, c) -> Box(Modifier.weight(f).height(8.dp).background(c)) }
        val rest = 1f - segments.sumOf { it.first.toDouble() }.toFloat()
        if (rest > 0.001f) Spacer(Modifier.weight(rest))
    }
}

@Suppress("unused")
private fun keyboardNumber() = KeyboardType.Number
