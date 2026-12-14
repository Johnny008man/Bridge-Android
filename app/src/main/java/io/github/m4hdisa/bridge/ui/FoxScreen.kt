package io.github.m4hdisa.bridge.ui

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.format.Formatter
import android.util.Base64
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.drawBehind
import io.github.m4hdisa.bridge.AppModel
import io.github.m4hdisa.bridge.Fox
import io.github.m4hdisa.bridge.Pings
import io.github.m4hdisa.bridge.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The fox stands for Firefox VPN: never Firefox's own logo. */
const val FOX_EMOJI = "🦊"

@Composable
fun FoxMark(size: Int = 22) = Text(FOX_EMOJI, fontSize = size.sp)

/** What Firefox VPN's tile and the dashboard say under its name. */
@Composable
fun foxLine(model: AppModel): String {
    val accounts = model.foxAccounts
    if (accounts != null && accounts.none { it.ready }) return stringResource(R.string.fox_sign_in_to_use)
    return foxPlaceName(model.foxLocation)
}

@Composable
fun foxPlaceName(code: String): String = if (code.isEmpty()) stringResource(R.string.fox_recommended) else countryName(code)

private fun open(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * Firefox VPN's box, opened in place under the tiles like Free WARP's: the Mozilla accounts
 * with what each has left, then the locations, the one in use picked with its ping.
 */
@Composable
internal fun FoxBox(model: AppModel, onSignIn: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { model.loadFox() }
    val accounts = model.foxAccounts
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)
            .clip(CardShape).background(Bridge.card).border(1.dp, Bridge.brand.copy(alpha = 0.35f), CardShape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            !model.foxAvailable -> Text(stringResource(R.string.fox_missing), style = MaterialTheme.typography.bodySmall)
            accounts == null && model.foxError == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.LoaderCircle, null, Modifier.size(16.dp), tint = Bridge.brand)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.fox_starting), style = MaterialTheme.typography.bodySmall)
            }
        }
        model.foxError?.let { ErrorLine(it) }
        if (accounts != null) {
            SectionRow(stringResource(R.string.fox_accounts)) { Pill(Icons.Plus, stringResource(R.string.fox_add_account), onClick = onSignIn) }
            if (accounts.isEmpty()) {
                Row(
                    Modifier.fillMaxWidth().clip(ItemShape).drawBehind {
                        drawRoundRect(Bridge.input, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))), cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()))
                    }.clickable(onClick = onSignIn).padding(12.dp),
                ) {
                    Icon(Icons.KeyRound, null, Modifier.size(18.dp), tint = Bridge.mutedForeground)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.fox_no_account_hint), style = MaterialTheme.typography.bodySmall)
                }
            } else {
                for (a in accounts) AccountRow(a, { model.activateFoxAccount(a.id) }) { model.removeFoxAccount(a.id) }
            }
            if (accounts.any { it.ready }) {
                val connected = model.throughFox
                SectionRow(stringResource(R.string.fox_location)) {
                    Pill(Icons.Zap, stringResource(if (model.foxPinging) R.string.fox_testing else R.string.fox_test_ping), enabled = !model.foxPinging) { model.pingFox() }
                }
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val delay = model.health.delay.takeIf { connected && it > 0 }
                    fun ping(on: Boolean, measured: Int?) = measured ?: delay?.takeIf { on }
                    val recOn = model.foxSelected && model.foxLocation.isEmpty()
                    FoxLocationRow(recOn, RECOMMENDED_MARK, stringResource(R.string.fox_recommended), stringResource(R.string.fox_recommended_city), ping(recOn, null), recOn && connected) { model.changeFoxLocation("") }
                    for (l in Pings.byPing(model.foxLocations) { it.pingMs }) {
                        val name = countryName(l.code)
                        // Only the server in use shows its location as picked: WARP and Firefox VPN never look picked together.
                        val on = model.foxSelected && model.foxLocation == l.code
                        FoxLocationRow(on, l.code, name, Fox.cityOf(l, name), ping(on, l.pingMs), on && connected) { model.changeFoxLocation(l.code) }
                    }
                }
                Text(stringResource(R.string.fox_test_ping_hint), style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(Modifier.fillMaxWidth().clip(ItemShape).background(Bridge.muted).padding(horizontal = 14.dp, vertical = 12.dp)) {
            Icon(Icons.Info, null, Modifier.padding(top = 1.dp).size(18.dp), tint = Bridge.brand)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(stringResource(R.string.fox_hint), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(6.dp))
                val again = if (model.throughFox) stringResource(R.string.fox_reconnects) + " " else ""
                Text(again + stringResource(R.string.fox_hint_relay), style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.fox_credit), style = MaterialTheme.typography.labelSmall, color = Bridge.mutedForeground, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.fox_source),
                style = MaterialTheme.typography.labelSmall,
                color = Bridge.brand,
                modifier = Modifier.clip(ItemShape).clickable { open(context, Fox.SOURCE) }.padding(vertical = 12.dp, horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun SectionRow(title: String, action: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = Bridge.mutedForeground, modifier = Modifier.weight(1f).padding(start = 2.dp))
        action()
    }
}

/** A small rounded button for the box's own actions; 48dp tall to the touch. */
@Composable
private fun Pill(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Row(
            Modifier.height(36.dp).clip(CircleShape).border(1.dp, Bridge.input, CircleShape).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tint = if (enabled) Bridge.foreground else Bridge.mutedForeground.copy(alpha = 0.6f)
            Icon(icon, null, Modifier.size(16.dp), tint = tint)
            Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1)
        }
    }
}

@Composable
private fun ErrorLine(text: String) {
    Row(Modifier.fillMaxWidth().clip(ItemShape).background(Bridge.destructive.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Icon(Icons.TriangleAlert, null, Modifier.size(18.dp), tint = Bridge.destructive)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = Color(0xFFFFB3B2))
    }
}

/** One Mozilla account: the one the core uses now is highlighted, with what it has left this month. */
@Composable
private fun AccountRow(a: Fox.Account, onPick: () -> Unit, onRemove: () -> Unit) {
    val context = LocalContext.current
    val usage = listOfNotNull(
        when {
            a.unlimited -> stringResource(R.string.fox_unlimited)
            a.remainingBytes != null && a.limitBytes != null -> stringResource(R.string.fox_left, Formatter.formatShortFileSize(context, a.remainingBytes), Formatter.formatShortFileSize(context, a.limitBytes))
            a.remainingBytes != null -> Formatter.formatShortFileSize(context, a.remainingBytes)
            else -> null
        },
        a.daysLeft()?.let { stringResource(R.string.fox_resets, it) },
    ).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(ItemShape)
            .background(if (a.active) Bridge.primary.copy(alpha = 0.12f) else Color.Transparent)
            .border(1.dp, if (a.active) Bridge.brand.copy(alpha = 0.5f) else Color.Transparent, ItemShape)
            // Tapping another account puts it in use.
            .selectable(selected = a.active, enabled = !a.active && !a.needsSignIn, role = Role.RadioButton, onClick = onPick)
            .padding(start = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(20.dp).clip(CircleShape)
                .background(if (a.active) Bridge.primary else Color.Transparent)
                .border(2.dp, if (a.active) Bridge.brand else Bridge.mutedForeground.copy(alpha = 0.45f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (a.active) Icon(Icons.Check, null, Modifier.size(12.dp), tint = Bridge.primaryForeground) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                a.email,
                style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Ltr),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (usage.isNotEmpty()) Text(usage, style = MaterialTheme.typography.bodySmall)
        }
        if (a.needsSignIn) Badge(stringResource(R.string.fox_sign_in_again), Bridge.warning)
        a.share?.let { share ->
            Spacer(Modifier.width(6.dp))
            Badge(String.format(androidx.compose.ui.platform.LocalConfiguration.current.locales[0], "%d%%", share), if (share < 15) Bridge.destructive else if (share < 50) Bridge.warning else Bridge.success)
        }
        IconAction(Icons.X, stringResource(R.string.fox_sign_out), onRemove)
    }
}

@Composable
private fun Badge(text: String, color: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = color,
        maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(color.copy(alpha = 0.15f)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** One location: the one in use shows its check and ping; a tested one shows the ping it got. */
@Composable
private fun FoxLocationRow(on: Boolean, code: String, title: String, city: String?, ping: Int?, check: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(ItemShape)
            .background(if (on) Bridge.primary.copy(alpha = 0.16f) else Color.Transparent)
            .border(1.dp, if (on) Bridge.brand.copy(alpha = 0.55f) else Bridge.border, ItemShape)
            .selectable(on, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundFlag(code, 24.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (on) Bridge.brand else Bridge.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (city != null) Text(city, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (check) {
            Icon(Icons.Check, null, Modifier.size(16.dp), tint = Bridge.brand)
            Spacer(Modifier.width(8.dp))
        }
        ping?.let { PingText(it) }
    }
}

@Composable
internal fun PingText(ms: Int) {
    if (ms <= 0) {
        Text(stringResource(R.string.delay_failed), style = MaterialTheme.typography.labelMedium, color = Bridge.destructive, maxLines = 1)
    } else {
        Text(stringResource(R.string.delay_ms, ms), style = MaterialTheme.typography.labelMedium, color = delayColor(ms), maxLines = 1)
    }
}

/** Mozilla's sign-in problems (the core's error_code), in Bridge's words. */
private val PROBLEMS = mapOf(
    "no_account" to R.string.fox_err_no_account,
    "wrong_password" to R.string.fox_err_wrong_password,
    "no_password" to R.string.fox_err_no_password,
    "too_many_attempts" to R.string.fox_err_too_many_attempts,
    "wrong_code" to R.string.fox_err_wrong_code,
    "wrong_totp" to R.string.fox_err_wrong_totp,
    "timed_out" to R.string.fox_err_timed_out,
    "network" to R.string.fox_err_network,
    "blocked" to R.string.fox_err_blocked,
)

private val QUESTIONS = mapOf(
    "need_email_code" to R.string.fox_q_code,
    "need_unblock_code" to R.string.fox_q_unblock,
    "need_totp" to R.string.fox_q_totp,
    "need_captcha" to R.string.fox_q_captcha,
)

/**
 * Signs a Mozilla account in through the core, one step at a time: email codes, 2FA, a CAPTCHA,
 * or a link to open. The step is asked for every 0.7 s, also while a question shows, since a
 * CAPTCHA has to be answered within about a minute of reaching it.
 */
@Composable
fun FoxSignInSheet(model: AppModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var flow by remember { mutableStateOf<Fox.SignIn?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var retries by remember { mutableIntStateOf(0) }
    val core = remember { model.foxCore() }

    fun problem(f: Fox.SignIn): String? = f.errorCode?.let { PROBLEMS[it] }?.let { context.getString(it) } ?: f.error

    fun advance(f: Fox.SignIn) {
        when {
            f.step == "done" -> {
                model.loadFox()
                // Signed in: Firefox VPN is what the user came for.
                model.selectFox()
                android.widget.Toast.makeText(context, context.getString(R.string.fox_signed_in), android.widget.Toast.LENGTH_SHORT).show()
                onClose()
            }
            f.step == "failed" || f.step == "cancelled" -> {
                flow = null
                notice = null
                error = problem(f) ?: f.message ?: context.getString(R.string.fox_sign_in_failed)
            }
            else -> {
                val old = flow
                // A new question, or a new picture: what was typed belongs to the old one.
                if (old?.step != f.step || old.captcha != f.captcha) answer = ""
                flow = f
                error = problem(f)
            }
        }
    }

    fun failed(e: Throwable) {
        error = e.message ?: e.toString()
    }

    suspend fun <T> io(block: () -> T): Result<T> = withContext(Dispatchers.IO) { runCatching(block) }

    LaunchedEffect(flow?.id) {
        val c = core
        while (true) {
            val f = flow ?: break
            if (f.finished) break
            delay(Fox.SIGN_IN_POLL_MS)
            val id = flow?.id ?: break
            if (id != f.id) break
            io { c.signInStep(id) }.onSuccess(::advance).onFailure(::failed)
        }
    }

    fun start() {
        val c = core
        busy = true
        error = null
        scope.launch {
            io { c.signIn(email.trim(), password) }.onSuccess(::advance).onFailure(::failed)
            busy = false
        }
    }

    fun reply() {
        val c = core
        val f = flow ?: return
        busy = true
        error = null
        scope.launch {
            io { c.signInAnswer(f.id, answer.trim()) }.onSuccess(::advance).onFailure { e ->
                val stopped = Regex("not waiting for input", RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())
                if (stopped && f.step == "need_captcha" && retries < Fox.CAPTCHA_RETRIES) {
                    // The CAPTCHA's minute ran out: start again for a new picture.
                    io { c.signInCancel(f.id) }
                    retries++
                    notice = context.getString(R.string.fox_captcha_expired)
                    answer = ""
                    io { c.signIn(email.trim(), password) }.onSuccess(::advance).onFailure(::failed)
                } else if (stopped) {
                    io { c.signInCancel(f.id) }
                    flow = null
                    notice = null
                    error = context.getString(R.string.fox_answer_stopped)
                } else {
                    failed(e)
                }
            }
            busy = false
        }
    }

    fun close() {
        val f = flow
        if (f != null && !f.finished) scope.launch { io { core.signInCancel(f.id) } }
        onClose()
    }

    val current = flow
    val question = current?.step?.let { QUESTIONS[it] }
    val noAccount = current == null && error == context.getString(R.string.fox_err_no_account)
    val fieldColors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Bridge.brand, unfocusedBorderColor = Bridge.input, cursorColor = Bridge.brand)
    val ltr = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr)

    // A little more room between the parts than a list has, as on Windows.
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FoxMark(28)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.fox_sign_in_title), style = MaterialTheme.typography.titleLarge)
        }
        Text(stringResource(R.string.fox_sign_in_sub), style = MaterialTheme.typography.bodySmall)
        if (current == null) {
            OutlinedTextField(
                email, { email = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.fox_email)) }, singleLine = true, textStyle = ltr,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next), colors = fieldColors,
            )
            OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.fox_password)) }, singleLine = true, textStyle = ltr,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (!busy && email.contains('@') && password.isNotEmpty()) start() }), colors = fieldColors,
            )
        }
        if (current?.step == "working" || current?.step == "need_email_link") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.LoaderCircle, null, Modifier.size(18.dp), tint = Bridge.brand)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(if (current.step == "working") R.string.fox_signing_in else R.string.fox_link_wait), style = MaterialTheme.typography.bodyMedium, color = Bridge.mutedForeground)
            }
        }
        notice?.takeIf { current != null }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Bridge.warning) }
        if (question != null) {
            Text(stringResource(question), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal, lineHeight = 22.sp))
            current.captcha?.let { data ->
                val picture = remember(data) {
                    runCatching {
                        val bytes = Base64.decode(data.substringAfter(','), Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    }.getOrNull()
                }
                if (picture != null) {
                    // Mozilla's picture is small; it spans the sheet so its letters can be read.
                    Image(
                        picture,
                        null,
                        Modifier.fillMaxWidth().height(128.dp).clip(RoundedCornerShape(12.dp)).background(Bridge.muted).padding(8.dp),
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.None,
                    )
                }
            }
            OutlinedTextField(
                answer, { answer = it }, Modifier.fillMaxWidth(), singleLine = true,
                // Large, centered and evenly spaced, so each character of the answer is clear.
                textStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = GeistMono, letterSpacing = 4.sp, textAlign = TextAlign.Center, textDirection = TextDirection.Ltr),
                keyboardOptions = KeyboardOptions(keyboardType = if (current.step == "need_captcha") KeyboardType.Ascii else KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (!busy && answer.isNotBlank()) reply() }), colors = fieldColors,
            )
        }
        error?.let { ErrorLine(it) }
        if (current == null || noAccount) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.fox_make_question), style = MaterialTheme.typography.bodySmall, color = if (noAccount) Bridge.foreground else Bridge.mutedForeground)
                Text(
                    stringResource(R.string.fox_make_link),
                    style = MaterialTheme.typography.labelLarge,
                    color = Bridge.brand,
                    modifier = Modifier.clip(ItemShape).clickable { open(context, Fox.SIGNUP) }.padding(horizontal = 6.dp, vertical = 12.dp),
                )
            }
            Text(stringResource(R.string.fox_make_note), style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FillButton(stringResource(R.string.cancel), null, { close() }, Modifier.weight(1f))
            if (current == null || question != null) {
                val ready = if (current == null) email.contains('@') && password.isNotEmpty() else answer.isNotBlank()
                FillButton(
                    stringResource(if (current == null) R.string.fox_sign_in else R.string.fox_continue),
                    null,
                    { if (current == null) start() else reply() },
                    Modifier.weight(1f),
                    primary = true,
                    enabled = !busy && ready,
                )
            }
        }
    }
}
