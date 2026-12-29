package app.maya.platform.noui

import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Slot
import app.maya.contracts.TimeSpec
import app.maya.contracts.Value
import java.util.Locale

object ClockArgs {
    fun clockOf(ri: ResolvedIntent): TimeSpec.AtClock? =
        (ri.args[Slot.TIME]?.value as? Value.Time)?.t as? TimeSpec.AtClock

    fun durationMsOf(ri: ResolvedIntent): Long? =
        ((ri.args[Slot.DURATION]?.value as? Value.Time)?.t as? TimeSpec.InDuration)?.ms
            ?: ((ri.args[Slot.TIME]?.value as? Value.Time)?.t as? TimeSpec.InDuration)?.ms

    fun formatClock(hour: Int, minute: Int): String {
        val h = ((hour % 24) + 24) % 24
        val m = ((minute % 60) + 60) % 60
        val displayHour = if (h % 12 == 0) 12 else h % 12
        val meridiem = if (h < 12) "AM" else "PM"
        return String.format(Locale.US, "%d:%02d %s", displayHour, m, meridiem)
    }

    fun formatDuration(ms: Long): String {
        val totalSeconds = (ms / 1000).coerceAtLeast(0)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        val parts = ArrayList<String>()
        if (hours > 0) parts += "$hours " + if (hours == 1L) "hour" else "hours"
        if (minutes > 0) parts += "$minutes " + if (minutes == 1L) "minute" else "minutes"
        if (seconds > 0 || parts.isEmpty()) parts += "$seconds " + if (seconds == 1L) "second" else "seconds"
        return parts.joinToString(" ")
    }

    fun timerSeconds(ms: Long): Int = ((ms + 999) / 1000).coerceAtLeast(1).toInt()
}
