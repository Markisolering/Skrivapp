package se.skrivapp.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import se.skrivapp.ui.theme.Glass
import se.skrivapp.ui.theme.GlassColors

/*
 * Ett litet designsystem i stil med "liquid glass": genomskinliga, suddade
 * paneler med ljusa kanter som svävar över en mjuk färgad bakgrund.
 */

val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

/** Kan stängas av (t.ex. i skärmbildstester där oskärpa inte kan renderas). */
object GlassConfig {
    var blur = true
}

@Composable
private fun Modifier.hazeOrFill(haze: HazeState?, g: GlassColors): Modifier =
    if (haze != null && GlassConfig.blur) hazeEffect(haze, hazeStyle(g))
    else background(g.glassFillStrong.copy(alpha = if (g.dark) 0.85f else 0.80f))

val GlassShapeLarge = RoundedCornerShape(26.dp)
val GlassShapeMedium = RoundedCornerShape(20.dp)
val GlassShapeSmall = RoundedCornerShape(14.dp)

@Composable
private fun hazeStyle(g: GlassColors) = HazeStyle(
    backgroundColor = g.backgroundTop,
    tint = HazeTint(if (g.dark) Color(0xFF15151F).copy(alpha = 0.45f) else Color.White.copy(alpha = 0.50f)),
    blurRadius = 28.dp,
    noiseFactor = 0.04f,
)

/** Genomskinlig glasyta med ljus kant. Utan suddning (används inne i scrollat innehåll). */
fun Modifier.glass(g: GlassColors, shape: Shape = GlassShapeMedium, fill: Color = g.glassFill): Modifier =
    this
        .clip(shape)
        .background(
            Brush.verticalGradient(listOf(fill.copy(alpha = (fill.alpha * 1.25f).coerceAtMost(1f)), fill))
        )
        .border(1.dp, Brush.verticalGradient(listOf(g.rimTop, g.rimBottom)), shape)

/** Glasyta som suddar ut det som ligger bakom (kräver en GlassScaffold). */
@Composable
fun Modifier.frosted(shape: Shape = GlassShapeMedium): Modifier {
    val g = Glass.colors
    val haze = LocalHaze.current
    return this
        .clip(shape)
        .hazeOrFill(haze, g)
        .border(1.dp, Brush.verticalGradient(listOf(g.rimTop, g.rimBottom)), shape)
}

/** Mjuk färgad bakgrund med suddiga färgklickar. */
@Composable
fun GlassBackground(modifier: Modifier = Modifier) {
    val g = Glass.colors
    Canvas(modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(g.backgroundTop, g.backgroundBottom)))
        val spots = listOf(
            Offset(size.width * 0.05f, size.height * 0.12f) to size.width * 0.75f,
            Offset(size.width * 0.95f, size.height * 0.35f) to size.width * 0.70f,
            Offset(size.width * 0.15f, size.height * 0.72f) to size.width * 0.80f,
            Offset(size.width * 0.90f, size.height * 0.95f) to size.width * 0.65f,
        )
        spots.forEachIndexed { i, (center, radius) ->
            val c = g.blobs[i % g.blobs.size]
            drawCircle(
                Brush.radialGradient(listOf(c.copy(alpha = 0.85f), c.copy(alpha = 0f)), center, radius),
                radius, center,
            )
        }
    }
}

/**
 * Skärmlayout: bakgrund + innehåll som suddas under en frostad rubrikrad
 * och en valfri flytande bottenrad.
 */
@Composable
fun GlassScaffold(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    /** Extra innehåll under rubriken, inne i den frostade raden. */
    headerExtra: (@Composable () -> Unit)? = null,
    /** Om [headerExtra] visas. Med [onToggleHeader] kan den fällas ihop genom att trycka på rubriken. */
    headerExpanded: Boolean = true,
    onToggleHeader: (() -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    floating: (@Composable BoxScope.() -> Unit)? = null,
    snackbar: SnackbarHostState? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val g = Glass.colors
    val haze = rememberHazeState()
    val density = LocalDensity.current
    var topH by remember { mutableIntStateOf(0) }
    var bottomH by remember { mutableIntStateOf(0) }
    val padding = with(density) { PaddingValues(top = topH.toDp() + 8.dp, bottom = bottomH.toDp() + 16.dp) }

    CompositionLocalProvider(LocalHaze provides haze) {
        Box(Modifier.fillMaxSize().background(g.backgroundTop)) {
            Box(Modifier.fillMaxSize().hazeSource(haze)) {
                GlassBackground()
                content(padding)
            }

            // Rubrikrad
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .onSizeChanged { topH = it.height }
                    .hazeOrFill(haze, g)
            ) {
                val showExtra = headerExtra != null && headerExpanded
                Column(Modifier.statusBarsPadding().animateContentSize().padding(bottom = if (showExtra) 8.dp else 0.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onBack != null) {
                        GlassIconButton(Icons.AutoMirrored.Filled.ArrowBackIos, "Tillbaka", onBack, iconSize = 18.dp)
                        Spacer(Modifier.width(10.dp))
                    } else {
                        Spacer(Modifier.width(8.dp))
                    }
                    val toggle = if (headerExtra != null) onToggleHeader else null
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(GlassShapeSmall)
                            .then(if (toggle != null) Modifier.clickable(onClick = toggle) else Modifier)
                            .padding(vertical = 2.dp, horizontal = 4.dp),
                    ) {
                        Text(
                            title,
                            style = if (onBack == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                            color = g.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (subtitle != null || toggle != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    subtitle.orEmpty(), style = MaterialTheme.typography.labelMedium, color = g.accent,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                                )
                                if (toggle != null) {
                                    Icon(
                                        if (headerExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                        if (headerExpanded) "Fäll ihop" else "Fäll ut",
                                        tint = g.accent, modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
                }
                if (showExtra) headerExtra?.invoke()
                }
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp).background(g.hairline))
            }

            // Bottenrad
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    // Mät före insets: höjden ska inkludera tangentbord och navigeringsfält,
                    // annars hamnar sista meddelandet bakom inmatningsfältet.
                    .onSizeChanged { bottomH = it.height }
                    .imePadding()
                    .navigationBarsPadding()
            ) {
                bottomBar?.invoke()
            }

            if (floating != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 20.dp, bottom = 20.dp + with(density) { bottomH.toDp() }),
                    content = floating,
                )
            }

            if (snackbar != null) {
                SnackbarHost(
                    snackbar,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = with(density) { bottomH.toDp() } + 8.dp),
                )
            }
        }
    }
}

@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Glass.colors.text,
    size: androidx.compose.ui.unit.Dp = 40.dp,
    iconSize: androidx.compose.ui.unit.Dp = 20.dp,
    badge: Boolean = false,
    enabled: Boolean = true,
) {
    val g = Glass.colors
    Box(modifier) {
        Box(
            Modifier
                .size(size)
                .glass(g, CircleShape)
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription, tint = if (enabled) tint else tint.copy(alpha = 0.35f), modifier = Modifier.size(iconSize))
        }
        if (badge) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(g.danger)
                    .border(1.5.dp, Color.White, CircleShape)
            )
        }
    }
}

/** Kapselknapp. [prominent] ger fylld accentfärg. */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val g = Glass.colors
    val shape = CircleShape
    val base = if (prominent) {
        Modifier
            .clip(shape)
            .background(
                if (enabled) Brush.verticalGradient(listOf(g.accent.copy(alpha = 0.92f), g.accent))
                else SolidColor(g.accent.copy(alpha = 0.30f))
            )
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.05f))), shape)
    } else {
        Modifier.glass(g, shape)
    }
    Row(
        modifier
            .heightIn(min = 46.dp)
            .then(base)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .then(if (enabled) Modifier else Modifier.background(Color.Transparent)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        val color = when {
            prominent -> Color.White.copy(alpha = if (enabled) 1f else 0.85f)
            !enabled -> g.secondaryText.copy(alpha = 0.6f)
            else -> g.accent
        }
        if (icon != null) {
            Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

/** Textknapp utan bakgrund (för dialoger). Samma form som Materials TextButton. */
@Composable
fun GlassTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val g = Glass.colors
    Row(
        modifier
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides if (enabled) g.accent else g.secondaryText.copy(alpha = 0.5f),
            androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        ) { content() }
    }
}

/** Kapsel som kan vara vald (t.ex. deltagare eller flikar). */
@Composable
fun GlassPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
) {
    val g = Glass.colors
    val fill by animateColorAsState(if (selected) g.accent else g.glassFill, label = "pill")
    Row(
        modifier
            .clip(CircleShape)
            .background(fill)
            .border(1.dp, Brush.verticalGradient(listOf(g.rimTop, g.rimBottom)), CircleShape)
            .clickable(onClick = onClick)
            .padding(start = if (leading != null) 6.dp else 14.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text, style = MaterialTheme.typography.labelLarge,
            color = if (selected) Color.White else g.text,
        )
    }
}

/** Segmenterad kontroll i kapselform. */
@Composable
fun GlassSegmented(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val g = Glass.colors
    Row(
        modifier
            .fillMaxWidth()
            .glass(g, CircleShape)
            .padding(4.dp),
    ) {
        options.forEach { (key, label) ->
            val active = key == selected
            val fill by animateColorAsState(
                if (active) (if (g.dark) Color.White.copy(alpha = 0.22f) else Color.White) else Color.Transparent,
                label = "seg",
            )
            Box(
                Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(fill)
                    .clickable { onSelect(key) }
                    .padding(vertical = 9.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) g.text else g.secondaryText,
                )
            }
        }
    }
}

/** Rad med flikar som kan scrollas i sidled. */
@Composable
fun GlassTabs(tabs: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tabs.forEachIndexed { i, t -> GlassPill(t, i == selected, { onSelect(i) }) }
    }
}

/** Grupperad sektion i iOS-stil: liten rubrik, glaspanel, valfri fotnot. */
@Composable
fun GlassSection(
    title: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val g = Glass.colors
    Column(modifier.fillMaxWidth()) {
        if (title != null) {
            Text(
                title.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = g.secondaryText,
                modifier = Modifier.padding(start = 18.dp, bottom = 6.dp),
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .glass(g, GlassShapeLarge)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            content = content,
        )
        if (footer != null) {
            Text(
                footer,
                style = MaterialTheme.typography.bodySmall,
                color = g.secondaryText,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 6.dp),
            )
        }
    }
}

@Composable
fun Hairline() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Glass.colors.hairline))
}

/** Rad med reglage. */
@Composable
fun GlassToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, help: String? = null) {
    val g = Glass.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = g.text)
            if (help != null) Text(help, style = MaterialTheme.typography.bodySmall, color = g.secondaryText)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = g.success,
                checkedThumbColor = Color.White,
                checkedBorderColor = Color.Transparent,
                uncheckedTrackColor = g.hairline,
                uncheckedThumbColor = Color.White,
                uncheckedBorderColor = Color.Transparent,
            ),
            thumbContent = null,
        )
    }
}

/** Inmatningsfält i glasstil med etikett ovanför. */
@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    help: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 8,
    secret: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    shape: Shape = GlassShapeSmall,
    trailing: (@Composable () -> Unit)? = null,
) {
    val g = Glass.colors
    var visible by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        if (label != null) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = g.secondaryText,
                modifier = Modifier.padding(start = 4.dp, bottom = 5.dp))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .glass(g, shape)
                .padding(start = 14.dp, end = if (trailing != null || secret) 4.dp else 14.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                if (value.isEmpty() && placeholder != null) {
                    Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = g.secondaryText.copy(alpha = 0.8f))
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = singleLine,
                    minLines = minLines,
                    maxLines = maxLines,
                    textStyle = MaterialTheme.typography.bodyLarge.merge(TextStyle(color = g.text)),
                    cursorBrush = SolidColor(g.accent),
                    visualTransformation = if (secret && !visible) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = if (secret) keyboardOptions.copy(keyboardType = KeyboardType.Password) else keyboardOptions,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (secret) {
                GlassIconButtonPlain(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Visa") { visible = !visible }
            }
            trailing?.invoke()
        }
        if (help != null) {
            Text(help, style = MaterialTheme.typography.bodySmall, color = g.secondaryText,
                modifier = Modifier.padding(start = 4.dp, top = 5.dp))
        }
    }
}

/** Ikonknapp utan glasbakgrund. */
@Composable
fun GlassIconButtonPlain(icon: ImageVector, contentDescription: String?, tint: Color = Glass.colors.secondaryText, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(20.dp)) }
}

/** Dialog med glaspanel. Samma parametrar som Materials AlertDialog. */
@Composable
fun GlassAlertDialog(
    onDismissRequest: () -> Unit,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
) {
    val g = Glass.colors
    Dialog(onDismissRequest = onDismissRequest) {
        Column(
            Modifier
                .fillMaxWidth()
                .glass(g, RoundedCornerShape(30.dp), fill = g.glassFillStrong)
                .padding(start = 22.dp, end = 12.dp, top = 22.dp, bottom = 10.dp),
        ) {
            if (title != null) {
                CompositionLocalProvider(
                    androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.titleLarge,
                    androidx.compose.material3.LocalContentColor provides g.text,
                ) {
                    Box(Modifier.padding(end = 10.dp, bottom = 12.dp)) { title() }
                }
            }
            if (text != null) {
                CompositionLocalProvider(
                    androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.bodyMedium,
                    androidx.compose.material3.LocalContentColor provides g.text,
                ) {
                    Box(Modifier.padding(end = 10.dp).weight(1f, fill = false)) { text() }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                dismissButton?.invoke()
                confirmButton()
            }
        }
    }
}

/** Rullgardinsmeny med glasutseende. */
@Composable
fun GlassMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    offset: DpOffset = DpOffset(0.dp, 4.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val g = Glass.colors
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        offset = offset,
        shape = GlassShapeMedium,
        containerColor = g.glassFillStrong,
        border = androidx.compose.foundation.BorderStroke(1.dp, Brush.verticalGradient(listOf(g.rimTop, g.rimBottom))),
        shadowElevation = 12.dp,
        tonalElevation = 0.dp,
        content = content,
    )
}

/** Klickbar glaspanel (kort). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    shape: Shape = GlassShapeLarge,
    content: @Composable ColumnScope.() -> Unit,
) {
    val g = Glass.colors
    Column(
        modifier
            .fillMaxWidth()
            .glass(g, shape)
            .then(
                if (onClick != null || onLongClick != null)
                    Modifier.combinedClickable(onClick = { onClick?.invoke() }, onLongClick = onLongClick)
                else Modifier
            ),
        content = content,
    )
}

/** Val av kön: Kvinna / Man / Inte angivet. */
@Composable
fun GenderPicker(value: String, onChange: (String) -> Unit) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text("Kön", style = MaterialTheme.typography.labelMedium, color = Glass.colors.secondaryText,
            modifier = Modifier.padding(start = 4.dp, bottom = 5.dp))
        GlassSegmented(
            listOf(
                se.skrivapp.data.Gender.FEMALE to "Kvinna",
                se.skrivapp.data.Gender.MALE to "Man",
                se.skrivapp.data.Gender.UNSPECIFIED to "Inte angivet",
            ),
            value, onChange,
        )
    }
}
