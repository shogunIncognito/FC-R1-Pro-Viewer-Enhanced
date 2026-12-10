package com.r1proviewer.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ES = Locale.forLanguageTag("es")
private val WEEKDAY_FMT = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", ES)
private val WEEKDAY_YEAR_FMT = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM 'de' yyyy", ES)

@Composable
fun AppIcon(@DrawableRes id: Int, description: String?, modifier: Modifier = Modifier, tint: Color = Color.Unspecified) {
    Icon(
        painterResource(id), description, modifier,
        tint = if (tint == Color.Unspecified) androidx.compose.material3.LocalContentColor.current else tint,
    )
}

/** "Hoy", "Ayer" o "Jueves 4 de diciembre" (con año si no es el actual). */
fun dayLabel(day: LocalDate?): String {
    if (day == null) return "Sin fecha"
    val today = LocalDate.now()
    return when (day) {
        today -> "Hoy"
        today.minusDays(1) -> "Ayer"
        else -> day.format(if (day.year == today.year) WEEKDAY_FMT else WEEKDAY_YEAR_FMT).replaceFirstChar { it.titlecase(ES) }
    }
}

/** Píldora de estado (p. ej. "● Conectado"). */
@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(CircleShape).background(color.copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** Etiqueta pequeña sobre una miniatura (duración, "4 trozos"…). */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null) {
    Row(
        modifier.clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.65f))
            .padding(horizontal = 5.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { AppIcon(it, null, Modifier.size(12.dp), tint = Color.White); Spacer(Modifier.width(3.dp)) }
        Text(text, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

/** Botón de acción con ícono arriba y texto abajo (barra de acciones del reproductor). */
@Composable
fun ActionTile(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Color.White,
) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIcon(icon, label, Modifier.size(24.dp), tint = if (enabled) tint else tint.copy(alpha = 0.35f))
        Spacer(Modifier.height(2.dp))
        Text(
            label, color = if (enabled) tint else tint.copy(alpha = 0.35f), fontSize = 11.sp,
            maxLines = 1, textAlign = TextAlign.Center,
        )
    }
}

/** Pantalla vacía / de espera con ícono grande. */
@Composable
fun EmptyState(@DrawableRes icon: Int, title: String, message: String, action: (@Composable () -> Unit)? = null) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(88.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) { AppIcon(icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            message, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        action?.let { Spacer(Modifier.height(16.dp)); it() }
    }
}

/** Tarjeta de sección con título e ícono (ajustes, información). */
@Composable
fun SectionCard(title: String, @DrawableRes icon: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

/** Aviso con ícono (conexión, errores, descargas). */
@Composable
fun NoticeCard(
    @DrawableRes icon: Int,
    title: String,
    text: String?,
    isError: Boolean = false,
    buttons: (@Composable RowScope.() -> Unit)? = null,
) {
    val container = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val accent = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Surface(color = container, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(Modifier.padding(14.dp)) {
            AppIcon(icon, null, Modifier.size(24.dp), tint = accent)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                text?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                buttons?.let { b ->
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { b() }
                }
            }
        }
    }
}


/** Pausa el reproductor cuando la app pasa a segundo plano (minimizar, bloquear pantalla). */
@Composable
fun PauseOnBackground(player: androidx.media3.common.Player) {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner, player) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) player.pause()
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
}

/** Brillo animado para esqueletos de carga ("skeleton loading"). */
fun Modifier.shimmer(): Modifier = composed {
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(
        initialValue = -1f, targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerX",
    )
    val base = MaterialTheme.colorScheme.surfaceContainerHighest
    val shine = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f).compositeOver(base)
    background(
        Brush.linearGradient(
            colors = listOf(base, shine, base),
            start = Offset(x * 800f, 0f),
            end = Offset(x * 800f + 500f, 250f),
        ),
    )
}

/** Bloque gris redondeado con brillo (línea de texto o miniatura en carga). */
@Composable
fun SkeletonBlock(width: Dp, height: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(width, height).clip(RoundedCornerShape(6.dp)).shimmer())
}

/** Lista "fantasma" mientras llega la lista real de videos. */
@Composable
fun SkeletonList(rows: Int = 6) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        SkeletonBlock(110.dp, 18.dp, Modifier.padding(start = 16.dp, top = 8.dp, bottom = 10.dp))
        repeat(rows) {
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(136.dp, 76.dp).clip(MaterialTheme.shapes.small).shimmer())
                    Spacer(Modifier.width(12.dp))
                    Column {
                        SkeletonBlock(120.dp, 16.dp)
                        Spacer(Modifier.height(8.dp))
                        SkeletonBlock(80.dp, 12.dp)
                    }
                }
            }
        }
    }
}

/** Logo de la app: moto sobre fondo ámbar redondeado (igual que el ícono del lanzador). */
@Composable
fun AppLogo(size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(Amber),
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(com.r1proviewer.app.R.drawable.ic_two_wheeler, "R1 Pro Viewer", Modifier.size(size * 0.62f), tint = Color(0xFF0E1116))
    }
}
