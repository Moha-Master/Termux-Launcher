package cafe.jiahui.terminallauncher.ui.home

import android.graphics.Typeface
import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.jiahui.terminallauncher.terminal.LauncherTermClient
import cafe.jiahui.terminallauncher.terminal.ModMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val REPEAT_START_MS = 400L
private const val REPEAT_INTERVAL_MS = 70L
private const val PRESS_FADE_MS = 1000

/** Suspends until every pointer of the current gesture is released or cancelled. */
private suspend fun AwaitPointerEventScope.awaitUp() {
    var event = awaitPointerEvent()
    while (event.changes.any { it.pressed }) {
        event = awaitPointerEvent()
    }
}

private data class KeySpec(
    val label: String,
    val keyCode: Int? = null,
    val bytes: String? = null,
    /** Modifier keys use tap/lock semantics instead of repeat. */
    val modifierKey: Boolean = false,
)

/** Fixed two-row grid in the classic Termux style (no scrolling): punctuation &
 *  navigation on top, modifiers and the arrow cluster below. */
private val keyRows = listOf(
    listOf(
        KeySpec("ESC", keyCode = KeyEvent.KEYCODE_ESCAPE),
        KeySpec("~", bytes = "~"),
        KeySpec("-", bytes = "-"),
        KeySpec("HOME", keyCode = KeyEvent.KEYCODE_MOVE_HOME),
        KeySpec("▲", keyCode = KeyEvent.KEYCODE_DPAD_UP),
        KeySpec("END", keyCode = KeyEvent.KEYCODE_MOVE_END),
        KeySpec("|", bytes = "|"),
        KeySpec("PGUP", keyCode = KeyEvent.KEYCODE_PAGE_UP),
    ),
    listOf(
        KeySpec("CTRL", modifierKey = true),
        KeySpec("ALT", modifierKey = true),
        KeySpec("TAB", bytes = "\t"),
        KeySpec("◀", keyCode = KeyEvent.KEYCODE_DPAD_LEFT),
        KeySpec("▼", keyCode = KeyEvent.KEYCODE_DPAD_DOWN),
        KeySpec("►", keyCode = KeyEvent.KEYCODE_DPAD_RIGHT),
        KeySpec("/", bytes = "/"),
        KeySpec("PGDN", keyCode = KeyEvent.KEYCODE_PAGE_DOWN),
    ),
)

/** Full-bleed rectangular block (no card shape) holding the whole area; keys are
 *  borderless and only show press (1s fade-out) / one-shot / locked highlights. */
@Composable
fun ExtraKeysRow(
    client: LauncherTermClient,
    typeface: Typeface,
    modifier: Modifier = Modifier,
) {
    val ctrlMode by client.ctrlMode.collectAsState()
    val altMode by client.altMode.collectAsState()
    val keyFont = FontFamily(typeface)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        keyRows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                row.forEach { key ->
                    val mode = when (key.label) {
                        "CTRL" -> ctrlMode
                        "ALT" -> altMode
                        else -> null
                    }
                    KeyButton(
                        spec = key,
                        client = client,
                        mode = mode,
                        keyFont = keyFont,
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun KeyButton(
    spec: KeySpec,
    client: LauncherTermClient,
    mode: ModMode?,
    keyFont: FontFamily,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    // Press feedback: snaps to full intensity on down, fades out over 1s on release.
    val glow = remember { Animatable(0f) }
    val container = when {
        mode == ModMode.LOCK -> scheme.primary
        mode == ModMode.ONCE -> scheme.primaryContainer
        glow.value > 0f -> scheme.surfaceVariant.copy(alpha = glow.value)
        else -> Color.Transparent
    }
    val content = when {
        mode == ModMode.LOCK -> scheme.onPrimary
        mode == ModMode.ONCE -> scheme.onPrimaryContainer
        else -> scheme.onSurfaceVariant
    }
    val viewConfig = LocalViewConfiguration.current
    val scope = rememberCoroutineScope()

    fun fire() {
        if (spec.modifierKey) {
            when (spec.label) {
                "CTRL" -> client.tapCtrl()
                "ALT" -> client.tapAlt()
            }
        } else if (spec.keyCode != null) {
            client.sendKeyCode(spec.keyCode)
        } else if (spec.bytes != null) {
            client.sendToSession(spec.bytes)
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(container)
            .pointerInput(spec.label) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    scope.launch { glow.snapTo(1f) }
                    if (spec.modifierKey) {
                        // Tap toggles a one-shot modifier; holding past the
                        // long-press threshold toggles the locked modifier.
                        val up = withTimeoutOrNull(viewConfig.longPressTimeoutMillis) {
                            waitForUpOrCancellation()
                        }
                        if (up != null) {
                            // Released early: already a complete tap, fire it.
                            when (spec.label) {
                                "CTRL" -> client.tapCtrl()
                                "ALT" -> client.tapAlt()
                            }
                        } else {
                            when (spec.label) {
                                "CTRL" -> client.lockCtrl()
                                "ALT" -> client.lockAlt()
                            }
                            // Still down (or cancelled): wait out the gesture.
                            try {
                                awaitUp()
                            } catch (_: Throwable) {
                            }
                        }
                    } else {
                        // Send once on press, then auto-repeat while held.
                        fire()
                        var repeat: Job? = null
                        try {
                            repeat = scope.launch {
                                delay(REPEAT_START_MS)
                                while (true) {
                                    fire()
                                    delay(REPEAT_INTERVAL_MS)
                                }
                            }
                            awaitUp()
                        } catch (_: Throwable) {
                        } finally {
                            repeat?.cancel()
                        }
                    }
                    scope.launch { glow.animateTo(0f, tween(PRESS_FADE_MS)) }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = spec.label,
            fontFamily = keyFont,
            fontSize = 13.sp,
            color = content,
            maxLines = 1,
        )
    }
}
