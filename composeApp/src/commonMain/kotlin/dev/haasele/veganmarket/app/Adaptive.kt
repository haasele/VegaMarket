@file:OptIn(ExperimentalMaterial3Api::class)

package dev.haasele.veganmarket.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X

/** Ab dieser Fensterbreite wird aus dem Bottom-Sheet ein zentrierter Dialog (Desktop/Tablet quer). */
private val WIDE_BREAKPOINT = 720.dp

/**
 * Überlagerung, die sich der Fensterbreite anpasst: auf dem Handy ein Bottom-Sheet, auf großen Bildschirmen ein zentrierter,
 * begrenzter Dialog. [content] bekommt `wide`, damit es sein Layout (z. B. zwei Spalten) anpassen kann.
 * [fillHeight]: Dialog nutzt fast die ganze Höhe (für Inhalte mit eigenen scrollenden Spalten).
 */
@Composable
fun AdaptiveSheet(
    onDismiss: () -> Unit,
    maxWidth: Dp = 960.dp,
    fillHeight: Boolean = false,
    content: @Composable (wide: Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val size = LocalWindowInfo.current.containerSize
    val winW = with(density) { size.width.toDp() }
    val winH = with(density) { size.height.toDp() }
    if (winW >= WIDE_BREAKPOINT) {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 3.dp, shadowElevation = 12.dp,
                modifier = Modifier.widthIn(max = maxWidth).fillMaxWidth(0.94f).let { if (fillHeight) it.height(winH * 0.9f) else it.heightIn(max = winH * 0.9f) },
            ) {
                Box {
                    if (fillHeight) content(true) else Column(Modifier.verticalScroll(rememberScrollState())) { content(true) }
                    IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) { androidx.compose.material3.Icon(Lucide.X, null) }
                }
            }
        }
    } else {
        ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { content(false) }
        }
    }
}
