package com.twelvetesters.sdk.overlay

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import com.twelvetesters.sdk.internal.SdkPreferences
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * Draws the timer inside each Activity's own window by adding a small view to its content
 * frame. Needs no overlay permission and only receives touches within its own bounds.
 */
internal class VerificationOverlay(
    private val preferences: SdkPreferences,
) {
    private val views = WeakHashMap<Activity, TimerPillView>()
    private val pills = WeakHashMap<Activity, LinkCodePillView>()
    private var lastState: OverlayState? = null
    private var lastLinkCode: String? = null

    fun attach(activity: Activity) {
        if (views.containsKey(activity)) return
        val container = activity.findViewById<View>(android.R.id.content) as? FrameLayout
            ?: activity.window?.decorView as? FrameLayout
            ?: return

        val view = TimerPillView(activity)
        val viewParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START,
        )
        container.addView(view, viewParams)
        container.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place(view, container) }
        enableDragging(view, container)
        view.post { place(view, container) }
        views[activity] = view
        lastState?.let(view::render)

        val pill = LinkCodePillView(activity)
        val pillParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START,
        )
        container.addView(pill, pillParams)
        container.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place(pill, container) }
        enableDragging(pill, container)
        pill.post { place(pill, container) }
        pills[activity] = pill
        pill.renderCode(lastLinkCode)
    }

    fun detach(activity: Activity) {
        val view = views.remove(activity)
        (view?.parent as? ViewGroup)?.removeView(view)
        val pill = pills.remove(activity)
        (pill?.parent as? ViewGroup)?.removeView(pill)
    }

    fun render(state: OverlayState) {
        lastState = state
        views.values.forEach { view ->
            view.render(state)
            (view.parent as? ViewGroup)?.let { parent ->
                view.post { place(view, parent) }
            }
        }
    }

    fun renderLinkCode(code: String?) {
        lastLinkCode = code
        pills.values.forEach { pill ->
            pill.renderCode(code)
            (pill.parent as? ViewGroup)?.let { parent ->
                pill.post { place(pill, parent) }
            }
        }
    }

    private fun place(view: View, container: ViewGroup) {
        val area = movableArea(view, container)
        view.translationX = area.left + preferences.overlayXFraction * area.width()
        view.translationY = area.top + preferences.overlayYFraction * area.height()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun enableDragging(view: View, container: ViewGroup) {
        val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var downTranslationX = 0f
        var downTranslationY = 0f
        var dragging = false

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    downTranslationX = view.translationX
                    downTranslationY = view.translationY
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) dragging = true
                    if (dragging) {
                        val area = movableArea(view, container)
                        view.translationX = (downTranslationX + dx)
                            .coerceIn(area.left.toFloat(), area.right.toFloat())
                        view.translationY = (downTranslationY + dy)
                            .coerceIn(area.top.toFloat(), area.bottom.toFloat())
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        val area = movableArea(view, container)
                        preferences.overlayXFraction = fraction(view.translationX, area.left, area.width())
                        preferences.overlayYFraction = fraction(view.translationY, area.top, area.height())
                    } else {
                        view.performClick()
                    }
                }
            }
            true
        }
    }

    /** Range of valid top-left positions, clear of system bars and display cutouts. */
    private fun movableArea(view: View, container: ViewGroup): Rect {
        val margin = (MARGIN_DP * view.resources.displayMetrics.density).toInt()
        val insets = containerInsets(container)
        val width = view.width.takeIf { it > 0 } ?: view.layoutParams.width.coerceAtLeast(0)
        val height = view.height.takeIf { it > 0 } ?: view.layoutParams.height.coerceAtLeast(0)
        val left = insets.left + margin
        val top = insets.top + margin
        val right = (container.width - insets.right - margin - width).coerceAtLeast(left)
        val bottom = (container.height - insets.bottom - margin - height).coerceAtLeast(top)
        return Rect(left, top, right, bottom)
    }

    /** Window insets that actually overlap the container, which may not fill the whole window. */
    private fun containerInsets(container: ViewGroup): Rect {
        val windowInsets = container.rootWindowInsets ?: return Rect()
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val value = windowInsets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            Rect(value.left, value.top, value.right, value.bottom)
        } else {
            @Suppress("DEPRECATION")
            Rect(
                windowInsets.systemWindowInsetLeft,
                windowInsets.systemWindowInsetTop,
                windowInsets.systemWindowInsetRight,
                windowInsets.systemWindowInsetBottom,
            )
        }
        val location = IntArray(2)
        container.getLocationInWindow(location)
        val root = container.rootView
        return Rect(
            (raw.left - location[0]).coerceAtLeast(0),
            (raw.top - location[1]).coerceAtLeast(0),
            (raw.right - (root.width - location[0] - container.width)).coerceAtLeast(0),
            (raw.bottom - (root.height - location[1] - container.height)).coerceAtLeast(0),
        )
    }

    private fun fraction(position: Float, start: Int, length: Int): Float =
        if (length <= 0) 0f else ((position - start) / length).coerceIn(0f, 1f)

    private companion object {
        const val SIZE_DP = 44
        const val MARGIN_DP = 12
        const val ELEVATION_DP = 8
    }
}
