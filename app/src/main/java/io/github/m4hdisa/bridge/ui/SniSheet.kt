package io.github.m4hdisa.bridge.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.m4hdisa.bridge.AppModel
import io.github.m4hdisa.bridge.R
import io.github.m4hdisa.bridge.Warp
import io.github.m4hdisa.bridge.WarpRunner

/** A host name inside a Persian sentence keeps its own direction (Unicode isolates). */
private fun host(name: String) = "\u2066$name\u2069"

/** The name in use: the one the tunnel shows now, or the one the next connection will. */
private fun nowName(model: AppModel) = model.liveName ?: model.names.current

/** Free WARP's server name, in its box under the locations; opens the page where it is picked, scanned for and tested. */
@Composable
fun SniRow(model: AppModel, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).clip(ItemShape).background(Bridge.muted)
            .clickable(role = Role.Button) { open = true }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.sni_title), style = MaterialTheme.typography.titleSmall)
            val scan = model.scan
            Text(
                when {
                    scan != null && scan.total > 0 -> stringResource(R.string.sni_scan_progress, scan.done, scan.total)
                    scan != null -> stringResource(R.string.sni_scan_ready)
                    model.names.chosen -> host(model.names.current)
                    else -> stringResource(R.string.sni_row_auto, host(nowName(model)))
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.width(12.dp))
        DirectionalIcon(Icons.ChevronRight, null, Modifier.size(20.dp))
    }
    if (open) SniSheet(model) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SniSheet(model: AppModel, onClose: () -> Unit) {
    // Opened all the way, so the Scan button at the bottom is in reach at once.
    ModalBottomSheet(
        onDismissRequest = {
            model.clearTried()
            onClose()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Bridge.popover,
    ) {
        Column {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                Text(stringResource(R.string.sni_title), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.sni_hint), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(14.dp))
                Names(model)
                OwnName(model)
            }
            HorizontalDivider(color = Bridge.border)
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 18.dp)) { ScanPart(model) }
        }
    }
}

@Composable
private fun Names(model: AppModel) {
    val names = model.names
    val listed = remember(names) { names.listed() }
    val clean = listed.count { it.works && it.cutAt == null }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        NameRow(!names.chosen, stringResource(R.string.sni_auto), stringResource(R.string.sni_auto_note, host(nowName(model))), null, Color.Unspecified) { if (names.chosen) model.pickName(null) }
        Text(
            if (clean > 0) stringResource(R.string.sni_count, clean) else stringResource(R.string.sni_count_none),
            style = MaterialTheme.typography.labelMedium,
            color = Bridge.mutedForeground,
            modifier = Modifier.padding(start = 2.dp, top = 12.dp, bottom = 2.dp),
        )
        for (n in listed) {
            val took = n.tookMs
            val cutAt = n.cutAt
            val note = when {
                cutAt != null -> stringResource(R.string.sni_cut_when, DateUtils.getRelativeTimeSpanString(cutAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString())
                n.works && took != null -> stringResource(R.string.sni_took, took / 1000.0)
                n.works -> stringResource(R.string.sni_worked)
                else -> stringResource(R.string.sni_untested)
            }
            val tag = when {
                cutAt != null -> stringResource(R.string.sni_tag_cut)
                n.works -> stringResource(R.string.sni_tag_ok)
                else -> null
            }
            val on = names.chosen && n.name == names.current
            NameRow(on, host(n.name), note, tag, if (cutAt != null) Bridge.destructive else Bridge.success, dim = cutAt != null) { if (!on) model.pickName(n.name) }
        }
    }
}

@Composable
private fun NameRow(on: Boolean, title: String, note: String, tag: String?, tagColor: Color, dim: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(ItemShape)
            .background(if (on) TileOn else Color.Transparent)
            .border(1.dp, if (on) Bridge.brand.copy(alpha = 0.55f) else Bridge.border, ItemShape)
            .selectable(on, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioMark(on)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (dim) Bridge.mutedForeground else Bridge.foreground)
            Text(note, style = MaterialTheme.typography.bodySmall)
        }
        if (tag != null) {
            Spacer(Modifier.width(12.dp))
            Text(tag, style = MaterialTheme.typography.labelMedium, color = tagColor, maxLines = 1)
        }
    }
}

/** The user's own name, tested in a real tunnel; one that works is picked. */
@Composable
private fun OwnName(model: AppModel) {
    var text by rememberSaveable { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val ready = !model.testingName && model.scan == null
    fun test() {
        if (!ready) return
        val name = Warp.typedName(text)
        bad = name == null
        model.clearTried()
        if (name != null) {
            focus.clearFocus()
            model.tryName(name)
        }
    }
    Text(stringResource(R.string.sni_own), style = MaterialTheme.typography.labelMedium, color = Bridge.mutedForeground, modifier = Modifier.padding(start = 2.dp, top = 18.dp, bottom = 8.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            text,
            {
                text = it
                bad = false
            },
            Modifier.weight(1f),
            placeholder = { Text("example.com", color = Bridge.mutedForeground) },
            singleLine = true,
            shape = ItemShape,
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { test() }),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Bridge.brand, unfocusedBorderColor = Bridge.input, cursorColor = Bridge.brand),
        )
        FillButton(stringResource(R.string.sni_test), null, { test() }, enabled = ready && text.isNotBlank())
    }
    val (line, color) = when {
        bad -> R.string.sni_own_bad to Bridge.warning
        model.testingName -> R.string.sni_own_testing to Bridge.mutedForeground
        else -> when (model.tried) {
            WarpRunner.Tried.Works -> R.string.sni_own_works to Bridge.success
            WarpRunner.Tried.NotServed -> R.string.sni_own_not_served to Bridge.warning
            WarpRunner.Tried.Cut -> R.string.sni_own_cut to Bridge.warning
            WarpRunner.Tried.Stopped -> R.string.sni_own_stopped to Bridge.warning
            null -> null to Bridge.mutedForeground
        }
    }
    if (line != null) Text(stringResource(line), style = MaterialTheme.typography.bodySmall, color = color, modifier = Modifier.padding(start = 2.dp, top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
}

/** The Scan button, or how far the scan is and a button to stop it. */
@Composable
private fun ScanPart(model: AppModel) {
    val scan = model.scan
    if (scan != null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (scan.total > 0) stringResource(R.string.sni_scan_progress, scan.done, scan.total) else stringResource(R.string.sni_scan_ready), style = MaterialTheme.typography.bodyMedium)
            if (scan.works > 0) Text(stringResource(R.string.sni_scan_new, scan.works), style = MaterialTheme.typography.bodyMedium, color = Bridge.success)
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Bridge.muted)) {
            if (scan.total > 0) Box(Modifier.fillMaxWidth((scan.done.toFloat() / scan.total).coerceIn(0f, 1f)).height(6.dp).clip(CircleShape).background(Bridge.brand))
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.sni_scan_note), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        FillButton(stringResource(if (scan.stopping) R.string.sni_stopping else R.string.sni_stop), null, { model.stopScan() }, Modifier.fillMaxWidth(), enabled = !scan.stopping)
        return
    }
    model.scanEnd?.let { (end, works) ->
        val line = when {
            end == AppModel.ScanEnd.Failed -> stringResource(R.string.sni_failed)
            end == AppModel.ScanEnd.Stopped -> stringResource(R.string.sni_stopped, works)
            works == 0 -> stringResource(R.string.sni_done_none)
            else -> stringResource(R.string.sni_done, works)
        }
        Text(line, style = MaterialTheme.typography.bodySmall, color = if (works > 0) Bridge.success else Bridge.mutedForeground)
        Spacer(Modifier.height(10.dp))
    }
    FillButton(stringResource(R.string.sni_scan), Icons.ScanLine, { model.scanNames() }, Modifier.fillMaxWidth(), primary = true, enabled = !model.testingName)
}
