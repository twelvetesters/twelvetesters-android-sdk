package com.twelvetesters.sdk.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

internal enum class DevConnection { CONNECTING, CONNECTED, FAILED }

internal data class DevWidgetState(
    val connection: DevConnection,
    val deviceName: String,
    val androidVersion: String,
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
 * Debug builds only: a small "SDK connected" pill in place of the tester link code. Tapping it
 * opens a panel that previews what testers will see, without sending anything to TwelveTesters.
 */
internal class DevWidgetView(context: Context, private val actions: DevWidgetActions) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val dot = View(context)
    private val title = TextView(context)
    private val chevron = TextView(context)
    private val headerSpacer = View(context).apply { visibility = GONE }
    private val panel = LinearLayout(context)
    private val statusLine = TextView(context)
    private val deviceValue: TextView
    private val androidValue: TextView
    private val sdkValue: TextView
    private val sessionValue: TextView
    private val linkSection = LinearLayout(context)
    private val linkButton = TextView(context)
    private var expanded = false

    init {
        orientation = VERTICAL
        background = rounded(SURFACE, 22f).apply { setStroke(dp(1), BORDER) }
        elevation = 12 * density
        setPadding(dp(14), dp(10), dp(14), dp(10))

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(dot, LayoutParams(dp(8), dp(8)))
        title.apply {
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            maxLines = 1
        }
        header.addView(title, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        header.addView(headerSpacer, LayoutParams(0, 0, 1f))
        header.addView(pill("DEBUG"), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(10)
        })
        chevron.apply {
            text = "›"
            textSize = 18f
            setTextColor(TEXT_FAINT)
            gravity = Gravity.CENTER
            rotation = 90f
        }
        header.addView(chevron, LayoutParams(dp(20), dp(20)).apply { marginStart = dp(6) })
        addView(header)

        panel.orientation = VERTICAL
        panel.visibility = GONE
        panel.isClickable = true

        statusLine.apply {
            textSize = 12.5f
            setTextColor(TEXT_MUTED)
            setLineSpacing(0f, 1.25f)
        }
        panel.addView(statusLine, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })

        panel.addView(eyebrow("This app"))
        val info = group()
        deviceValue = infoRow(info, "Device", first = true)
        androidValue = infoRow(info, "Android")
        sdkValue = infoRow(info, "SDK")
        sessionValue = infoRow(info, "Session")
        panel.addView(info)

        panel.addView(eyebrow("Preview what testers see"))
        val previews = group()
        previewRow(previews, GREEN, "Daily check-in", "Runs a quick 15-second test day", first = true) {
            actions.simulateCheckIn()
        }
        previewRow(previews, RED, "Connection lost", "When the SDK can't reach TwelveTesters") {
            actions.previewDisconnected()
        }
        previewRow(previews, AMBER, "Wrong phone date", "When the phone's clock is set wrong") {
            actions.previewWrongDate()
        }
        previewRow(previews, GREY, "Session ended", "After a tester's session finishes") {
            actions.previewSessionEnded()
        }
        panel.addView(previews)

        linkSection.orientation = VERTICAL
        linkSection.addView(eyebrow("Test with a real session"))
        linkButton.apply {
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = rounded(ACCENT, 999f)
            setOnClickListener {
                setExpanded(false)
                actions.toggleLinkCode()
            }
        }
        linkSection.addView(linkButton, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)).apply { topMargin = dp(8) })
        panel.addView(linkSection)

        panel.addView(TextView(context).apply {
            text = "Only shown in debug builds. Previews stay on this device."
            textSize = 11f
            setTextColor(TEXT_FAINT)
            gravity = Gravity.CENTER
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
            bottomMargin = dp(2)
        })

        addView(panel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        setOnClickListener { setExpanded(!expanded) }
        visibility = GONE
    }

    fun render(state: DevWidgetState) {
        val (color, label, status) = when (state.connection) {
            DevConnection.CONNECTING -> Triple(AMBER, "Connecting…", "Reaching TwelveTesters with your app key.")
            DevConnection.CONNECTED -> Triple(
                GREEN,
                "SDK connected",
                "Your app key works. Your TwelveTesters dashboard shows this device.",
            )
            DevConnection.FAILED -> Triple(
                RED,
                "Not connected",
                "Couldn't reach TwelveTesters. Check your app key, then look in Logcat for \"TwelveTesters\".",
            )
        }
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
        title.text = label
        statusLine.text = status
        deviceValue.text = state.deviceName
        androidValue.text = state.androidVersion
        sdkValue.text = state.sdkVersion
        sessionValue.text = if (state.linked) "Linked to a tester" else "Not linked"
        linkButton.text = if (state.showingLinkCode) "Hide tester link code" else "Show tester link code"
        linkSection.visibility = if (state.linked) GONE else VISIBLE
        visibility = VISIBLE
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun setExpanded(value: Boolean) {
        expanded = value
        panel.visibility = if (value) VISIBLE else GONE
        headerSpacer.visibility = panel.visibility
        chevron.rotation = if (value) -90f else 90f
        layoutParams = layoutParams?.apply {
            width = if (value) dp(PANEL_WIDTH_DP) else ViewGroup.LayoutParams.WRAP_CONTENT
        }
    }

    private fun eyebrow(text: String) = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ACCENT)
            }
        }, LayoutParams(dp(5), dp(5)))
        addView(TextView(context).apply {
            this.text = text.uppercase()
            textSize = 10f
            letterSpacing = 0.14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(TEXT_FAINT)
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(7) })
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(16)
            bottomMargin = dp(8)
        }
    }

    private fun group() = LinearLayout(context).apply {
        orientation = VERTICAL
        background = rounded(GROUP, 16f).apply { setStroke(dp(1), BORDER) }
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
    }

    private fun divider(into: LinearLayout) {
        into.addView(View(context).apply { setBackgroundColor(BORDER) }, LayoutParams(LayoutParams.MATCH_PARENT, 1).apply {
            marginStart = dp(14)
        })
    }

    private fun infoRow(into: LinearLayout, label: String, first: Boolean = false): TextView {
        if (!first) divider(into)
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        row.addView(TextView(context).apply {
            text = label
            textSize = 12.5f
            setTextColor(TEXT_MUTED)
        }, LayoutParams(dp(72), LayoutParams.WRAP_CONTENT))
        val value = TextView(context).apply {
            textSize = 12.5f
            setTextColor(Color.WHITE)
            gravity = Gravity.END
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        row.addView(value, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        into.addView(row)
        return value
    }

    private fun previewRow(
        into: LinearLayout,
        tint: Int,
        label: String,
        hint: String,
        first: Boolean = false,
        onClick: () -> Unit,
    ) {
        if (!first) divider(into)
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(10), dp(10))
            isClickable = true
            setOnClickListener {
                setExpanded(false)
                onClick()
            }
        }
        val icon = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor((tint and 0x00FFFFFF) or 0x2E000000)
            }
            addView(View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(tint)
                }
            }, FrameLayout.LayoutParams(dp(8), dp(8), Gravity.CENTER))
        }
        row.addView(icon, LayoutParams(dp(28), dp(28)))
        val text = LinearLayout(context).apply { orientation = VERTICAL }
        text.addView(TextView(context).apply {
            this.text = label
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
        })
        text.addView(TextView(context).apply {
            this.text = hint
            textSize = 11.5f
            setTextColor(TEXT_MUTED)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(1) })
        row.addView(text, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
        row.addView(TextView(context).apply {
            this.text = "›"
            textSize = 18f
            setTextColor(TEXT_FAINT)
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        into.addView(row)
    }

    private fun pill(text: String) = TextView(context).apply {
        this.text = text
        textSize = 9f
        letterSpacing = 0.12f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(ACCENT)
        background = rounded(0x29FF7A2F, 999f)
        setPadding(dp(7), dp(2), dp(7), dp(2))
    }

    private fun rounded(color: Int, radiusDp: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * density
    }

    private fun dp(value: Int) = (value * density).toInt()

    private companion object {
        const val PANEL_WIDTH_DP = 312
        const val SURFACE = 0xFF141518.toInt()
        const val GROUP = 0x0DFFFFFF
        const val BORDER = 0x1AFFFFFF
        const val TEXT_MUTED = 0x99FFFFFF.toInt()
        const val TEXT_FAINT = 0x66FFFFFF
        const val ACCENT = 0xFFFF7A2F.toInt()
        const val GREEN = 0xFF22C55E.toInt()
        const val RED = 0xFFEF4444.toInt()
        const val AMBER = 0xFFFBBF24.toInt()
        const val GREY = 0xFF9CA3AF.toInt()
    }
}
