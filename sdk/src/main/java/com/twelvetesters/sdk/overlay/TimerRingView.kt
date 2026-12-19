package com.twelvetesters.sdk.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import android.view.ViewOutlineProvider
import com.twelvetesters.sdk.ReportStatus
import com.twelvetesters.sdk.network.ReportIssue

internal data class OverlayState(
    val visible: Boolean,
    val qualifyingMillis: Long,
    val requiredSeconds: Int,
    val counting: Boolean,
    val completed: Boolean,
    val reportStatus: ReportStatus = ReportStatus.NOT_SUBMITTED,
    val issue: ReportIssue = ReportIssue.NONE,
) {
    private val notAccepted: Boolean
        get() = completed && (reportStatus == ReportStatus.FAILED || reportStatus == ReportStatus.REJECTED)

    /** Only a broken key or device link asks the tester for a screenshot. */
    val isDisconnected: Boolean
        get() = notAccepted && issue == ReportIssue.DISCONNECTED

    val isSessionEnded: Boolean
        get() = notAccepted && issue == ReportIssue.SESSION_ENDED

    val isWrongDate: Boolean
        get() = notAccepted && issue == ReportIssue.WRONG_DATE

    /** Waiting to send, sending, or a temporary failure that is retried automatically. */
    val isSubmitting: Boolean
        get() = completed && !isDisconnected && !isSessionEnded && !isWrongDate &&
            reportStatus != ReportStatus.ACCEPTED && reportStatus != ReportStatus.RECORDED_LOCALLY
}

/**
 * Circular progress timer. Between state updates it extrapolates from the monotonic clock
 * while counting, so the ring moves smoothly without the SDK pushing frames.
 */
internal class TimerRingView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density

    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xE6111827.toInt()
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * density
        color = 0x40FFFFFF
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * density
        strokeCap = Paint.Cap.ROUND
        color = 0xFF2DD4BF.toInt()
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = 13 * density
    }
    private val completedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF16A34A.toInt()
    }
    private val warningPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEA580C.toInt()
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xFFFFFFFF.toInt()
    }
    private val arcBounds = RectF()
    private val tickPath = Path()

    private var state = OverlayState(
        visible = false,
        qualifyingMillis = 0,
        requiredSeconds = 15,
        counting = false,
        completed = false,
    )
    private var stateElapsedRealtime = 0L
    private var announcedSeconds = -1L

    init {
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setOval(0, 0, view.width, view.height)
            }
        }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun render(newState: OverlayState) {
        state = newState
        stateElapsedRealtime = SystemClock.elapsedRealtime()
        visibility = if (newState.visible) VISIBLE else GONE
        updateContentDescription()
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val radius = minOf(width, height) / 2f
        val centerX = width / 2f
        val centerY = height / 2f

        if (state.isDisconnected || state.isWrongDate) {
            canvas.drawCircle(centerX, centerY, radius, warningPaint)
            val baseline = centerY - (textPaint.descent() + textPaint.ascent()) / 2
            canvas.drawText("!", centerX, baseline, textPaint)
            return
        }

        if (state.completed) {
            canvas.drawCircle(centerX, centerY, radius, completedPaint)
            tickPath.reset()
            tickPath.moveTo(width * 0.30f, height * 0.52f)
            tickPath.lineTo(width * 0.44f, height * 0.66f)
            tickPath.lineTo(width * 0.70f, height * 0.38f)
            canvas.drawPath(tickPath, tickPaint)
            return
        }

        canvas.drawCircle(centerX, centerY, radius, backgroundPaint)
        val inset = trackPaint.strokeWidth / 2 + 4 * density
        arcBounds.set(inset, inset, width - inset, height - inset)
        canvas.drawOval(arcBounds, trackPaint)

        val requiredMillis = state.requiredSeconds * 1000L
        val millis = displayedMillis(requiredMillis)
        canvas.drawArc(arcBounds, -90f, 360f * millis / requiredMillis, false, progressPaint)

        val remainingSeconds = remainingSeconds(requiredMillis, millis)
        val baseline = centerY - (textPaint.descent() + textPaint.ascent()) / 2
        canvas.drawText(remainingSeconds.toString(), centerX, baseline, textPaint)

        if (state.counting && millis < requiredMillis) {
            if (remainingSeconds != announcedSeconds) updateContentDescription()
            postInvalidateOnAnimation()
        }
    }

    private fun remainingSeconds(requiredMillis: Long, millis: Long): Long =
        ((requiredMillis - millis + 999L) / 1000L).coerceIn(0L, state.requiredSeconds.toLong())

    private fun displayedMillis(requiredMillis: Long): Long {
        val extrapolated = if (state.counting) {
            (SystemClock.elapsedRealtime() - stateElapsedRealtime).coerceIn(0, 1_000)
        } else {
            0
        }
        return (state.qualifyingMillis + extrapolated).coerceIn(0, requiredMillis)
    }

    private fun updateContentDescription() {
        val requiredMillis = state.requiredSeconds * 1000L
        val remaining = remainingSeconds(requiredMillis, displayedMillis(requiredMillis))
        announcedSeconds = remaining
        contentDescription = when {
            state.isDisconnected -> "TwelveTesters SDK disconnected, upload a screenshot"
            state.isWrongDate -> "TwelveTesters check-in not saved, check the phone's date and time"
            state.isSessionEnded -> "TwelveTesters testing session ended"
            state.isSubmitting -> "TwelveTesters saving check-in"
            state.completed -> "TwelveTesters check-in done"
            else -> "TwelveTesters check-in timer, $remaining seconds remaining"
        }
    }
}
