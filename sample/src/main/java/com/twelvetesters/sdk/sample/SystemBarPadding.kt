package com.twelvetesters.sdk.sample

import android.os.Build
import android.view.View
import android.view.WindowInsets

/** Keeps content clear of the status and navigation bars when the window is edge-to-edge. */
fun applySystemBarPadding(view: View) {
    val start = view.paddingLeft
    val top = view.paddingTop
    val end = view.paddingRight
    val bottom = view.paddingBottom
    view.setOnApplyWindowInsetsListener { target, insets ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            target.setPadding(start + bars.left, top + bars.top, end + bars.right, bottom + bars.bottom)
        } else {
            @Suppress("DEPRECATION")
            target.setPadding(
                start + insets.systemWindowInsetLeft,
                top + insets.systemWindowInsetTop,
                end + insets.systemWindowInsetRight,
                bottom + insets.systemWindowInsetBottom,
            )
        }
        insets
    }
}
