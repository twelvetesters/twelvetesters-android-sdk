package com.twelvetesters.sdk.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** Draggable pill showing the countdown ring + "Explore the app", then checkmark + "Check-in done". */
internal class TimerPillView(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val ring = TimerRingView(context)
    private val label: TextView

    private val pillBackground = GradientDrawable().apply {
        setColor(0xE6111827.toInt())
        cornerRadius = 22f * density
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = pillBackground
        elevation = 8 * density
        setPadding(dp(4), dp(4), dp(14), dp(4))

        addView(ring, LayoutParams(dp(36), dp(36)))

        label = TextView(context).apply {
            text = "Explore the app"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        addView(
            label,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) },
        )
        visibility = GONE
    }

    fun render(state: OverlayState) {
        visibility = if (state.visible) VISIBLE else GONE
        ring.render(state)
        pillBackground.setColor(
            if (state.isDisconnected || state.isWrongDate) 0xF29A3412.toInt() else 0xE6111827.toInt(),
        )
        label.text = when {
            state.isDisconnected -> "SDK disconnected · upload a screenshot"
            state.isWrongDate -> "Not saved · check your date & time"
            state.isSessionEnded -> "Testing session ended"
            state.isSubmitting -> "Saving check-in…"
            state.completed -> "Check-in done"
            else -> "Explore the app"
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun dp(value: Int) = (value * density).toInt()
}
