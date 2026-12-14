package io.github.m4hdisa.bridge.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.m4hdisa.bridge.AppModel
import io.github.m4hdisa.bridge.R

/** Bridge's Telegram channel, for news and new versions; the same one Windows links to. */
const val TELEGRAM_CHANNEL = "https://t.me/Bridge_solution"

/** Telegram's own blue, for the button that opens it. */
private val TelegramBlue = Color(0xFF229ED9)

/** The megaphone's soft gold glow. */
private val Gold = Color(0xFFF2B53A)

/** Opens the channel in the Telegram app, or the browser without it. */
fun openTelegram(context: Context) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TELEGRAM_CHANNEL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * Asks once, a little after Bridge opens, whether the user wants to follow the Telegram channel;
 * Settings keeps a link to it for later. As on Windows (components/TelegramInvite.tsx).
 */
@Composable
fun TelegramInvite(model: AppModel) {
    if (!model.telegramInvite) return
    val context = LocalContext.current
    Dialog(onDismissRequest = { model.closeTelegramInvite() }) {
        val shape = RoundedCornerShape(20.dp)
        Box(Modifier.fillMaxWidth().clip(shape).background(Bridge.popover)) {
            // A soft glow behind the megaphone, from the top, in its own gold.
            Box(
                Modifier.fillMaxWidth().height(180.dp).drawBehind {
                    drawRect(Brush.radialGradient(listOf(Gold.copy(alpha = 0.28f), Color.Transparent), center = Offset(size.width / 2, 0f), radius = size.width * 0.62f))
                },
            )
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("📣", fontSize = 64.sp)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.telegram_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.telegram_text), style = MaterialTheme.typography.bodyMedium, color = Bridge.mutedForeground, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text("t.me/Bridge_solution", style = MaterialTheme.typography.bodySmall.copy(fontFamily = GeistMono), color = Bridge.mutedForeground)
                }
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { model.closeTelegramInvite() }) {
                        Text(stringResource(R.string.telegram_not_now), color = Bridge.foreground)
                    }
                    Button(
                        onClick = {
                            openTelegram(context)
                            model.closeTelegramInvite()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = TelegramBlue, contentColor = Color.White),
                        shape = ItemShape,
                    ) {
                        Icon(Icons.Send, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.telegram_join))
                    }
                }
            }
        }
    }
}
