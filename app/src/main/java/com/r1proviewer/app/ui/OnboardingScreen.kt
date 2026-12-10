package com.r1proviewer.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.r1proviewer.app.R
import kotlinx.coroutines.launch

private data class GuidePage(@DrawableRes val icon: Int?, val title: String, val text: String)

private val PAGES = listOf(
    GuidePage(
        null, "Bienvenido a R1 Pro Viewer",
        "Mira, recorta, descarga y comparte los videos de tu FreedConn R1 Pro, sin depender de RoadCam.",
    ),
    GuidePage(
        R.drawable.ic_wifi, "Conéctate al intercomunicador",
        "1. Enciende el Wi-Fi del R1 Pro.\n2. En el Wi-Fi del teléfono, elige la red del intercomunicador (de fábrica, FreedConn).\n" +
            "3. Si avisa que no tiene internet, elige mantener la conexión.\n\nLa app detecta la conexión sola.",
    ),
    GuidePage(
        R.drawable.ic_two_wheeler, "Tus viajes",
        "Los trozos grabados seguidos se agrupan en viajes. Toca uno para verlo de corrido y usa la tira de " +
            "miniaturas para saltar a cualquier momento. El calendario te muestra los días con grabaciones.",
    ),
    GuidePage(
        R.drawable.ic_touch_app, "Gestos útiles",
        "Doble toque a la izquierda o derecha del video: −10 s / +10 s.\nPellizca para hacer zoom.\n" +
            "Mantén pulsado un video para seleccionar varios y descargarlos o borrarlos.",
    ),
)

/** Guía de bienvenida (la primera vez, o desde Ajustes de la app). */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val pager = rememberPagerState { PAGES.size }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == PAGES.lastIndex

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.End) {
            if (!last) TextButton(onClick = onDone) { Text("Saltar") }
        }
        HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { i ->
            val p = PAGES[i]
            Column(
                Modifier.fillMaxSize().padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (p.icon == null) {
                    AppLogo(112.dp)
                } else {
                    Box(
                        Modifier.size(112.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) { AppIcon(p.icon, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary) }
                }
                Spacer(Modifier.height(28.dp))
                Text(p.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Text(
                    p.text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // Indicador de página + botón
        Row(
            Modifier.fillMaxWidth().padding(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(PAGES.size) { i ->
                    val selected = i == pager.currentPage
                    val w by animateDpAsState(if (selected) 22.dp else 8.dp, label = "dot")
                    val c by animateColorAsState(
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, label = "dotColor",
                    )
                    Box(Modifier.height(8.dp).width(w).clip(CircleShape).background(c))
                }
            }
            Button(onClick = {
                if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
            }) { Text(if (last) "Empezar" else "Siguiente") }
        }
    }
}
