package com.obito.autodraw

import android.content.Context
import android.provider.Settings
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding

/**
 * Scales decorative UI motion using Android's system animator duration scale.
 * A system scale of zero disables motion without changing drawing execution.
 */
internal fun vyroxMotionDuration(context: Context, baseMillis: Int): Int {
    if (baseMillis <= 0) return 0
    val scale = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f).coerceAtLeast(0f)
    return (baseMillis * scale).roundToInt().coerceAtLeast(0)
}


/** Shared in-app notice state used in place of abrupt platform text toasts. */
internal object VyroxNoticeBus {
    val message = androidx.compose.runtime.mutableStateOf("")
    val sequence = androidx.compose.runtime.mutableStateOf(0)

    fun show(text: String) {
        message.value = text
        sequence.value += 1
    }

    fun dismiss(expectedSequence: Int) {
        if (sequence.value == expectedSequence) message.value = ""
    }
}

@androidx.compose.runtime.Composable
internal fun VyroxAnimatedNoticeHost() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val message = VyroxNoticeBus.message.value
    val sequence = VyroxNoticeBus.sequence.value
    val duration = vyroxMotionDuration(context, 220)

    androidx.compose.runtime.LaunchedEffect(sequence) {
        if (message.isNotBlank()) {
            kotlinx.coroutines.delay(2500L)
            VyroxNoticeBus.dismiss(sequence)
        }
    }

    androidx.compose.foundation.layout.Box(
        modifier = androidx.compose.ui.Modifier.fillMaxSize(),
        contentAlignment = androidx.compose.ui.Alignment.BottomCenter
    ) {
        androidx.compose.animation.AnimatedVisibility(
            visible = message.isNotBlank(),
            enter = androidx.compose.animation.slideInVertically(
                animationSpec = androidx.compose.animation.core.tween(duration),
                initialOffsetY = { it }
            ) + androidx.compose.animation.fadeIn(
                animationSpec = androidx.compose.animation.core.tween(duration)
            ),
            exit = androidx.compose.animation.slideOutVertically(
                animationSpec = androidx.compose.animation.core.tween(duration),
                targetOffsetY = { it / 2 }
            ) + androidx.compose.animation.fadeOut(
                animationSpec = androidx.compose.animation.core.tween(duration)
            )
        ) {
            androidx.compose.material3.Surface(
                modifier = androidx.compose.ui.Modifier
                    .fillMaxWidth(.90f)
                    .padding(bottom = 24.dp)
                    .shadow(12.dp, androidx.compose.foundation.shape.RoundedCornerShape(9.dp),
                        ambientColor = androidx.compose.material3.MaterialTheme.colorScheme.primary.copy(alpha = .22f),
                        spotColor = androidx.compose.material3.MaterialTheme.colorScheme.secondary.copy(alpha = .18f))
                    .border(1.dp, androidx.compose.material3.MaterialTheme.colorScheme.primary.copy(alpha = .38f),
                        androidx.compose.foundation.shape.RoundedCornerShape(9.dp)),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(9.dp),
                color = androidx.compose.material3.MaterialTheme.colorScheme.inverseSurface,
                shadowElevation = 8.dp
            ) {
                androidx.compose.material3.Text(
                    text = message,
                    modifier = androidx.compose.ui.Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.inverseOnSurface,
                    fontSize = 12.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                )
            }
        }
    }
}
