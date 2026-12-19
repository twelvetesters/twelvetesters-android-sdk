package com.twelvetesters.sdk.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

internal enum class DevConnection { CONNECTING, CONNECTED, FAILED }

internal data class DevWidgetState(
    val connection: DevConnection,
    val deviceLabel: String,
    val sdkVersion: String,
    val linked: Boolean,
    val showingLinkCode: Boolean,
)

internal interface DevWidgetActions {
    fun simulateCheckIn()
    fun previewDisconnected()
    fun previewWrongDate()
    fun previewSessionEnded()
    fun toggleLinkCode()
}

/**
 * Debug builds only: a small "SDK connected" badge in place of the tester link code. Tapping it
 * opens a panel that previews what testers will see, without sending anything to TwelveTesters.
 */
internal class DevWidgetView(context: Context, private val actions: DevWidgetActions) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val dot = View(context)
    private val title = TextView(context)
    private val panel = LinearLayout(context)
    private val details = TextView(context)
    private val linkLabel: TextView
    private val linkButton: TextView
    private var expanded = false

    init {
        orientation = VERTICAL
        background = rounded(0xF2111827.toInt(), 18f)
        elevation = 8 * density
        setPadding(dp(12), dp(8), dp(12), dp(8))

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(dot, LayoutParams(dp(8), dp(8)))
        title.apply {
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        header.addView(title, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        val badge = TextView(context).apply {
            text = "DEBUG"
            textSize = 9f
            letterSpacing = 0.1f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF111827.toInt())
            background = rounded(0xFFFF7A2F.toInt(), 6f)
            setPadding(dp(5), dp(1), dp(5), dp(1))
        }
        header.addView(badge, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        addView(header)

        panel.orientation = VERTICAL
        panel.visibility = GONE
        details.apply {
            textSize = 11f
            setTextColor(0xB3FFFFFF.toInt())
            setLineSpacing(0f, 1.2f)
        }
        panel.addView(details, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        panel.addView(sectionLabel("Preview what testers see"))
        panel.addView(action("Simulate 15-second check-in") { actions.simulateCheckIn() })
        panel.addView(action("SDK disconnected") { actions.previewDisconnected() })
        panel.addView(action("Wrong phone date") { actions.previewWrongDate() })
        panel.addView(action("Session ended") { actions.previewSessionEnded() })
        linkLabel = sectionLabel("Test with a real session")
        panel.addView(linkLabel)
        linkButton = action("Show tester link code") { actions.toggleLinkCode() }
        panel.addView(linkButton)
        addView(panel)

        setOnClickListener {
            expanded = !expanded
            panel.visibility = if (expanded) VISIBLE else GONE
        }
        visibility = GONE
    }

    fun render(state: DevWidgetState) {
        val (color, label) = when (state.connection) {
            DevConnection.CONNECTING -> 0xFFFBBF24.toInt() to "Connecting to TwelveTesters…"
            DevConnection.CONNECTED -> 0xFF22C55E.toInt() to if (state.linked) "SDK connected · linked" else "SDK connected"
            DevConnection.FAILED -> 0xFFEF4444.toInt() to "Not connected · check Logcat"
        }
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
        title.text = label
        details.text = buildString {
            append(state.deviceLabel)
            append("\nSDK ").append(state.sdkVersion)
            append(" · only shown in debug builds")
            if (state.linked) append("\nLinked to a TwelveTesters session")
        }
        linkButton.text = if (state.showingLinkCode) "Hide tester link code" else "Show tester link code"
        linkButton.visibility = if (state.linked) GONE else VISIBLE
        linkLabel.visibility = linkButton.visibility
        visibility = VISIBLE
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun sectionLabel(text: String) = TextView(context).apply {
        this.text = text.uppercase()
        textSize = 9f
        letterSpacing = 0.12f
        setTextColor(0x80FFFFFF.toInt())
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
    }

    private fun action(text: String, onClick: () -> Unit) = TextView(context).apply {
        this.text = text
        textSize = 12f
        setTextColor(Color.WHITE)
        background = rounded(0x26FFFFFF, 12f)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
        setOnClickListener { onClick() }
    }

    private fun rounded(color: Int, radiusDp: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * density
    }

    private fun dp(value: Int) = (value * density).toInt()
}
