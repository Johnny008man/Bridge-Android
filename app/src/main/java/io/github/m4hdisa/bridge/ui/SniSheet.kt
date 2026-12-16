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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.m4hdisa.bridge.AppModel
import io.github.m4hdisa.bridge.R
import io.github.m4hdisa.bridge.SniBatch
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
            val batch = model.batch?.takeIf { it.running }
            Text(
                when {
                    batch != null -> stringResource(R.string.sni_batch_progress, batch.done, batch.total)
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
            model.clearBatch()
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
                OwnNames(model)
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
    val enabled = model.batch?.running != true
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        NameRow(!names.chosen, stringResource(R.string.sni_auto), stringResource(R.string.sni_auto_note, host(nowName(model))), null, Color.Unspecified, enabled = enabled) { if (names.chosen) model.pickName(null) }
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
            NameRow(on, host(n.name), note, tag, if (cutAt != null) Bridge.destructive else Bridge.success, dim = cutAt != null, enabled = enabled) { if (!on) model.pickName(n.name) }
        }
    }
}

@Composable
private fun NameRow(on: Boolean, title: String, note: String, tag: String?, tagColor: Color, dim: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(ItemShape)
            .background(if (on) TileOn else Color.Transparent)
            .border(1.dp, if (on) Bridge.brand.copy(alpha = 0.55f) else Bridge.border, ItemShape)
            .selectable(on, enabled = enabled, role = Role.RadioButton, onClick = onClick)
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

/** The user's own names, entered together and tested in real tunnels. */
@Composable
private fun OwnNames(model: AppModel) {
    var text by rememberSaveable { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    val parsed = remember(text) { SniBatch.parse(text) }
    val focus = LocalFocusManager.current
    val batch = model.batch
    val running = batch?.running == true
    val ready = !running && model.scan == null
    fun testAll() {
        if (!ready) return
        val current = SniBatch.parse(text)
        bad = current.names.isEmpty()
        if (bad || current.tooMany) return
        focus.clearFocus()
        model.tryNames(current.names)
    }
    Text(stringResource(R.string.sni_own), style = MaterialTheme.typography.labelMedium, color = Bridge.mutedForeground, modifier = Modifier.padding(start = 2.dp, top = 18.dp, bottom = 8.dp))
    OutlinedTextField(
        text,
        {
            text = it
            bad = false
        },
        Modifier.fillMaxWidth(),
        placeholder = {
            Text(
                stringResource(R.string.sni_own_placeholder),
                color = Bridge.mutedForeground,
                style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
                textAlign = TextAlign.Left,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        minLines = 3,
        maxLines = 6,
        shape = ItemShape,
        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Bridge.brand, unfocusedBorderColor = Bridge.input, cursorColor = Bridge.brand),
    )
    val skipped = parsed.invalid.take(3).joinToString(", ") + if (parsed.invalid.size > 3) "…" else ""
    val (helper, helperColor) = when {
        bad && parsed.names.isEmpty() -> stringResource(R.string.sni_own_bad) to Bridge.warning
        parsed.tooMany -> stringResource(R.string.sni_batch_too_many, parsed.names.size, SniBatch.MAX) to Bridge.warning
        parsed.invalid.isNotEmpty() -> stringResource(R.string.sni_batch_skipped, parsed.invalid.size, skipped) to Bridge.warning
        parsed.names.isNotEmpty() -> stringResource(R.string.sni_batch_ready, parsed.names.size) to Bridge.mutedForeground
        else -> stringResource(R.string.sni_own_hint, SniBatch.MAX) to Bridge.mutedForeground
    }
    Text(helper, style = MaterialTheme.typography.bodySmall, color = helperColor, modifier = Modifier.padding(start = 2.dp, top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
    Spacer(Modifier.height(8.dp))
    FillButton(
        stringResource(if (running) R.string.sni_batch_testing else R.string.sni_test_all),
        null,
        { testAll() },
        Modifier.fillMaxWidth(),
        enabled = ready && text.isNotBlank() && !parsed.tooMany,
    )
    if (batch != null) BatchResults(batch)
}

/** Each name in the current or last custom batch, in the order it was entered. */
@Composable
private fun BatchResults(run: SniBatch.Run) {
    Spacer(Modifier.height(14.dp))
    Text(stringResource(R.string.sni_batch_results), style = MaterialTheme.typography.labelMedium, color = Bridge.mutedForeground, modifier = Modifier.padding(start = 2.dp, bottom = 8.dp))
    val summary = when {
        run.failed -> stringResource(R.string.sni_batch_failed) to Bridge.warning
        run.running -> null
        run.stopped -> stringResource(R.string.sni_batch_stopped, run.done, run.total, run.works) to if (run.works > 0) Bridge.success else Bridge.warning
        run.works == 0 -> stringResource(R.string.sni_batch_done_none, run.total) to Bridge.warning
        else -> stringResource(R.string.sni_batch_done, run.works, run.total) to Bridge.success
    }
    if (summary != null) {
        Text(
            summary.first,
            style = MaterialTheme.typography.bodyMedium,
            color = summary.second,
            modifier = Modifier.padding(start = 2.dp, bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (name in run.names) {
            val result = run.results[name]
            val (label, tone, note) = when (result) {
                WarpRunner.Tried.Works -> Triple(R.string.sni_result_works, Tone.Success, R.string.sni_result_works_note)
                WarpRunner.Tried.NotServed -> Triple(R.string.sni_result_not_served, Tone.Warning, R.string.sni_own_not_served)
                WarpRunner.Tried.Cut -> Triple(R.string.sni_result_cut, Tone.Danger, R.string.sni_own_cut)
                WarpRunner.Tried.Stopped -> Triple(R.string.sni_result_stopped, Tone.Neutral, R.string.sni_result_stopped_note)
                null -> when {
                    run.running && name in run.testing -> Triple(R.string.sni_result_testing, Tone.Brand, R.string.sni_result_testing_note)
                    run.running -> Triple(R.string.sni_result_waiting, Tone.Neutral, R.string.sni_result_waiting_note)
                    else -> Triple(R.string.sni_result_untested, Tone.Neutral, R.string.sni_result_untested_note)
                }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(ItemShape).border(1.dp, Bridge.border, ItemShape).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(note), style = MaterialTheme.typography.bodySmall, color = Bridge.mutedForeground)
                }
                Badge(stringResource(label), tone)
            }
        }
    }
}

/** The Scan button, or how far the scan or custom batch is and a button to stop it. */
@Composable
private fun ScanPart(model: AppModel) {
    val batch = model.batch?.takeIf { it.running }
    if (batch != null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.sni_batch_progress, batch.done, batch.total), style = MaterialTheme.typography.bodyMedium)
            if (batch.works > 0) Text(stringResource(R.string.sni_batch_works, batch.works), style = MaterialTheme.typography.bodyMedium, color = Bridge.success)
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Bridge.muted)) {
            Box(Modifier.fillMaxWidth((batch.done.toFloat() / batch.total).coerceIn(0f, 1f)).height(6.dp).clip(CircleShape).background(Bridge.brand))
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.sni_batch_note, Warp.BATCH_PARALLEL), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        FillButton(stringResource(if (batch.stopping) R.string.sni_stopping else R.string.sni_stop), null, { model.stopBatch() }, Modifier.fillMaxWidth(), enabled = !batch.stopping)
        return
    }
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
    FillButton(stringResource(R.string.sni_scan), Icons.ScanLine, { model.scanNames() }, Modifier.fillMaxWidth(), primary = true, enabled = model.batch?.running != true)
}
