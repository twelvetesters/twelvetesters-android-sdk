package com.twelvetesters.sdk.overlay

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** Draggable pill shown until the app is linked: the one-time code, short hint, and Copy button. */
internal class LinkCodePillView(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val codeText: TextView
    private val copyButton: TextView
    private var currentCode: String = ""

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(0xE6111827.toInt(), 20f)
        elevation = 8 * density
        setPadding(dp(14), dp(8), dp(8), dp(8))

        val textColumn = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        codeText = TextView(context).apply {
            textSize = 15f
            letterSpacing = 0.08f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        textColumn.addView(codeText)

        val hintText = TextView(context).apply {
            text = "Enter in Twelve Testers"
            textSize = 11f
            setTextColor(0xB3FFFFFF.toInt())
        }
        textColumn.addView(hintText)

        addView(textColumn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        copyButton = TextView(context).apply {
            text = "Copy"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF111827.toInt())
            background = rounded(0xFF2DD4BF.toInt(), 16f)
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener {
                if (currentCode.isNotBlank()) {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("TwelveTesters code", currentCode))
                    text = "Copied"
                    postDelayed({ text = "Copy" }, 2000)
                }
            }
        }
        addView(
            copyButton,
            LayoutParams(LayoutParams.WRAP_CONTENT, dp(32)).apply { marginStart = dp(12) },
        )
        visibility = GONE
    }

    fun renderCode(code: String?) {
        currentCode = code.orEmpty()
        if (currentCode.isBlank()) {
            visibility = GONE
        } else {
            codeText.text = currentCode
            copyButton.text = "Copy"
            visibility = VISIBLE
        }
    }

    private fun rounded(color: Int, radiusDp: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * density
    }

    private fun dp(value: Int) = (value * density).toInt()
}
