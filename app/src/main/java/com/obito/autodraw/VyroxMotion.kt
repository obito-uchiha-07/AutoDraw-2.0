package com.obito.autodraw

import android.content.Context
import android.provider.Settings
import kotlin.math.roundToInt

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
