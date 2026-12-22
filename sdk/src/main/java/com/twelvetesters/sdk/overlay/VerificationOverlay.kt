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
    /** Set only for debug builds, which show the developer widget instead of a bare link code. */
    private val devActions: DevWidgetActions? = null,
) {
    private val views = WeakHashMap<Activity, TimerPillView>()
    private val pills = WeakHashMap<Activity, LinkCodePillView>()
    private val devWidgets = WeakHashMap<Activity, DevWidgetView>()
    private var lastState: OverlayState? = null
    private var previewState: OverlayState? = null
    private var lastLinkCode: String? = null
    private var lastDevState: DevWidgetState? = null
    private val devPosition = Position(DEV_DEFAULT_X, DEV_DEFAULT_Y)
    private val sharedPosition = object : Position(0f, 0f) {
        override var x: Float
            get() = preferences.overlayXFraction
            set(value) { preferences.overlayXFraction = value }
        override var y: Float
            get() = preferences.overlayYFraction
            set(value) { preferences.overlayYFraction = value }
    }

    fun attach(activity: Activity) {
        if (views.containsKey(activity)) return
        val container = activity.findViewById<View>(android.R.id.content) as? FrameLayout
            ?: activity.window?.decorView as? FrameLayout
            ?: return

        devActions?.let { actions ->
            val widget = DevWidgetView(activity, actions)
            container.addView(
                widget,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.START,
                ),
            )
            container.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place(widget, container, devPosition) }
            widget.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place(widget, container, devPosition) }
            enableDragging(widget, container, devPosition)
            widget.post { place(widget, container, devPosition) }
            devWidgets[activity] = widget
            lastDevState?.let(widget::render)
        }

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
        (previewState ?: lastState)?.let(view::render)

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
        val widget = devWidgets.remove(activity)
        (widget?.parent as? ViewGroup)?.removeView(widget)
    }

    fun render(state: OverlayState) {
        lastState = state
        if (previewState == null) show(state)
    }

    /** Debug previews replace the real timer until cleared with null. */
    fun renderPreview(state: OverlayState?) {
        previewState = state
        (state ?: lastState)?.let(::show)
    }

    fun renderDev(state: DevWidgetState) {
        lastDevState = state
        devWidgets.values.forEach { widget ->
            widget.render(state)
            (widget.parent as? ViewGroup)?.let { parent ->
                widget.post { place(widget, parent, devPosition) }
            }
        }
    }

    private fun show(state: OverlayState) {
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

    private fun place(view: View, container: ViewGroup, position: Position = sharedPosition) {
        val area = movableArea(view, container)
        view.translationX = area.left + position.x * area.width()
        view.translationY = area.top + position.y * area.height()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun enableDragging(view: View, container: ViewGroup, position: Position = sharedPosition) {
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
                        position.x = fraction(view.translationX, area.left, area.width())
                        position.y = fraction(view.translationY, area.top, area.height())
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

    private open class Position(open var x: Float, open var y: Float)

    private companion object {
        const val DEV_DEFAULT_X = 0f
        const val DEV_DEFAULT_Y = 0.92f
        const val SIZE_DP = 44
        const val MARGIN_DP = 12
        const val ELEVATION_DP = 8
    }
}
