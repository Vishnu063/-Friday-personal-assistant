package com.friday.assistant

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*

internal fun fridayColors(mint: Boolean) = darkColorScheme(
    background = Color(0xFF080C16), onBackground = Color(0xFFF1F5FF),
    surface = Color(0xFF121A2A), onSurface = Color(0xFFF1F5FF),
    surfaceVariant = Color(0xFF1A263C), onSurfaceVariant = Color(0xFFB7C4DA),
    primary = if (mint) Color(0xFF68F1CD) else Color(0xFFB8A7FF),
    onPrimary = Color(0xFF0D1120),
    primaryContainer = if (mint) Color(0xFF10443D) else Color(0xFF342967),
    onPrimaryContainer = Color(0xFFF1F5FF),
    secondary = Color(0xFF72E3F7), secondaryContainer = Color(0xFF193650),
    onSecondaryContainer = Color(0xFFAEEDFF), tertiary = Color(0xFF72EDBA),
    outline = Color(0xFF76859D), outlineVariant = Color(0xFF29344A)
)

@Composable internal fun Signal(active: Boolean, modifier: Modifier) {
    val main = MaterialTheme.colorScheme.primary
    val end = MaterialTheme.colorScheme.secondary
    val pulse = if (active) rememberInfiniteTransition(label = "Signal").animateFloat(
        0f, 6.283f, infiniteRepeatable(tween(1150, easing = LinearEasing)), label = "Phase"
    ) else null
    Canvas(modifier) {
        val phase = pulse?.value ?: 0f
        for (i in 0..4) {
            val x = size.width * (.1f + i * .2f)
            val y = size.height * (.12f + .28f * abs(sin(phase + i * .91f)))
            drawLine(if (i < 3) main else end, Offset(x, center.y - y), Offset(x, center.y + y),
                size.width * .105f, StrokeCap.Round)
        }
    }
}

@Composable internal fun VoiceHero(
    character: String, state: String, active: Boolean, language: String,
    onTalk: () -> Unit, onType: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val tint = colors.primary
    val aqua = colors.secondary
    Surface(shape = RoundedCornerShape(30.dp), border = BorderStroke(1.dp, tint.copy(alpha = .23f))) {
        Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(
            tint.copy(alpha = .15f), Color(0xFF10182C), aqua.copy(alpha = .08f)
        ))).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Signal(active, Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(state, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                Text(language, color = aqua, style = MaterialTheme.typography.labelMedium)
            }
            Box(Modifier.fillMaxWidth().height(174.dp), contentAlignment = Alignment.Center) {
                val sweep = rememberInfiniteTransition(label = "Orbit").animateFloat(
                    0f, 360f, infiniteRepeatable(tween(if (active) 4500 else 26000, easing = LinearEasing)), label = "Orbit angle")
                Canvas(Modifier.fillMaxSize()) {
                    val r = size.minDimension * .43f
                    drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = .35f), Color.Transparent), center, r * 1.45f), r * 1.45f)
                    drawCircle(aqua.copy(alpha = .21f), r, style = Stroke(1.dp.toPx()))
                    drawCircle(tint.copy(alpha = .5f), r * .87f, style = Stroke(1.dp.toPx()))
                    for (i in 0 until 60) {
                        val angle = i * PI / 30
                        val vector = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                        val inner = center + vector * (r * 1.05f)
                        drawLine(aqua.copy(alpha = if (i % 5 == 0) .70f else .22f), inner,
                            inner + vector * (if (i % 5 == 0) 5.dp.toPx() else 2.dp.toPx()), 1.dp.toPx())
                    }
                    val a = sweep.value * PI / 180
                    val position = center + Offset(cos(a).toFloat(), sin(a).toFloat()) * r
                    drawCircle(aqua.copy(alpha = .18f), 8.dp.toPx(), position)
                    drawCircle(aqua, 3.dp.toPx(), position)
                }
                FridayCharacterAvatar(character, Modifier.size(116.dp), animate = true)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onTalk, modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = colors.onPrimary),
                    contentPadding = PaddingValues(0.dp)) {
                    Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(tint, aqua)))
                        .padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        Icon(Icons.Outlined.Mic, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Talk to Friday", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }
                OutlinedIconButton(onClick = onType, modifier = Modifier.size(56.dp)) { Icon(Icons.Outlined.Keyboard, "Type a message") }
            }
        }
    }
}

@Composable internal fun RowScope.QuickAction(title: String, label: String, icon: ImageVector, tint: Color, click: () -> Unit) {
    Surface(Modifier.weight(1f).clickable(role = Role.Button, onClick = click),
        shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(38.dp).background(tint.copy(alpha = .12f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(21.dp))
            }
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
