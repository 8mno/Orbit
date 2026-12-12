package app.orbit.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import app.orbit.android.R
import app.orbit.android.ui.theme.OrbitColors
import app.orbit.android.ui.theme.OrbitIcons

/** Shared building blocks. Every screen uses these so spacing, radii and colours stay identical (docs/UI_SPEC.md section 1). */

@Composable
fun OrbitCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = OrbitColors.Surface),
        border = BorderStroke(1.dp, OrbitColors.Border),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
fun SectionTitle(text: String, actionLabel: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text, color = OrbitColors.Text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        if (actionLabel != null) TextButton(onClick = onAction) { Text(actionLabel, color = OrbitColors.AccentLight) }
    }
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = OrbitColors.TextMuted, modifier = modifier)
}

enum class PillKind(val color: Color, val label: String) {
    Online(OrbitColors.Online, "Connected"),
    Connecting(OrbitColors.Warning, "Connecting"),
    Offline(OrbitColors.TextMuted, "Offline"),
    Warning(OrbitColors.Warning, "Needs attention"),
    Error(OrbitColors.Error, "Error"),
}

/** Status is always text plus colour, never colour alone. */
@Composable
fun StatusPill(kind: PillKind, text: String = kind.label) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(kind.color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(kind.color))
        Text(text, color = kind.color, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun Avatar(image: ImageBitmap?, name: String, size: Int, modifier: Modifier = Modifier) {
    val base = modifier.size(size.dp).clip(CircleShape)
    if (image != null) {
        Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = base)
    } else {
        Box(base.background(OrbitColors.AccentDeep), contentAlignment = Alignment.Center) {
            Text(
                name.firstOrNull()?.uppercase() ?: "?",
                color = OrbitColors.Text,
                style = if (size >= 56) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, text: String, actionLabel: String? = null, onAction: () -> Unit = {}) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = OrbitColors.TextMuted, modifier = Modifier.size(48.dp))
        Text(text, color = OrbitColors.TextMuted, style = MaterialTheme.typography.bodyMedium)
        if (actionLabel != null) Button(onClick = onAction) { Text(actionLabel) }
    }
}

/** Inline, recoverable problem: shown at the top of the screen, never as a modal. */
@Composable
fun ErrorBanner(message: String, actionLabel: String? = null, onAction: () -> Unit = {}, warning: Boolean = false) {
    val color = if (warning) OrbitColors.Warning else OrbitColors.Error
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(OrbitIcons.Alert, contentDescription = null, tint = color)
        Text(message, color = OrbitColors.Text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (actionLabel != null) TextButton(onClick = onAction) { Text(actionLabel, color = color) }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
    dismissLabel: String = "Cancel",
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OrbitColors.SurfaceRaised,
        shape = RoundedCornerShape(16.dp),
        title = { Text(title, color = OrbitColors.Text) },
        text = { Text(body, color = OrbitColors.TextMuted) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = if (destructive) ButtonDefaults.buttonColors(containerColor = OrbitColors.Error, contentColor = OrbitColors.Background) else ButtonDefaults.buttonColors(),
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
    )
}

/** The whole row is the switch, so the label is part of the target and TalkBack reads it as one control. */
@Composable
fun ToggleRow(title: String, helper: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = OrbitColors.Text)
            if (helper != null) Muted(helper)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** A tappable row that opens another screen. */
@Composable
fun NavRow(title: String, helper: String?, icon: ImageVector, onClick: () -> Unit, trailing: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = OrbitColors.AccentLight)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = OrbitColors.Text)
            if (helper != null) Muted(helper)
        }
        if (trailing != null) Muted(trailing)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = OrbitColors.TextMuted)
    }
}

/** Two or three [ActionTile]s side by side; every tile takes the height of the tallest so large font sizes keep the grid even. */
@Composable
fun TileRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
fun ActionTile(label: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val color = if (enabled) OrbitColors.Text else OrbitColors.TextMuted
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(14.dp))
            .background(OrbitColors.SurfaceRaised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) OrbitColors.AccentLight else OrbitColors.TextMuted)
        Text(label, color = color, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

/** The real Orbit brand art (transparent PNGs in res/drawable-nodpi): the mark alone, or mark with wordmark. */
@Composable
fun OrbitLogo(modifier: Modifier = Modifier, lockup: Boolean = false) {
    Image(
        painter = painterResource(if (lockup) R.drawable.orbit_lockup else R.drawable.orbit_mark),
        contentDescription = "Orbit",
        contentScale = ContentScale.Fit,
        modifier = modifier,
    )
}

/** Header for a pushed screen: back arrow and title. */
@Composable
fun ScreenHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = OrbitColors.Text) }
        Text(title, color = OrbitColors.Text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
    }
}

@Composable
fun LabeledValue(label: String, value: String, mono: Boolean = false) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = OrbitColors.TextMuted)
        Text(
            value,
            style = if (mono) MaterialTheme.typography.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) else MaterialTheme.typography.bodyMedium,
            color = OrbitColors.Text,
        )
    }
}

@Composable
fun SecondaryButton(label: String, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier) { Text(label) }
}

@Composable
fun SegmentedTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(OrbitColors.Surface)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (active) OrbitColors.AccentStrong else Color.Transparent)
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(index) })
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (active) Color.White else OrbitColors.TextMuted, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** A violet banner shown on every page while an update is waiting; the first few release notes are previewed. */
@Composable
fun UpdateBanner(version: String, notes: List<String>, onOpen: () -> Unit, onDismiss: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(OrbitColors.Accent.copy(alpha = 0.16f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Orbit $version is ready", color = OrbitColors.Text, fontWeight = FontWeight.SemiBold)
        notes.take(3).forEach { Text(it, color = OrbitColors.TextMuted, maxLines = 2) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onOpen) { Text("See what's new") }
            TextButton(onClick = onDismiss) { Text("Not now") }
        }
    }
}
