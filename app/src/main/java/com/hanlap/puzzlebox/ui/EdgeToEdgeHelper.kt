package com.hanlap.puzzlebox.ui

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

/**
 * Applies system bar (status bar, navigation bar, display cutout) insets
 * as padding so layouts never get clipped on Android 15+ edge-to-edge devices.
 */
object EdgeToEdgeHelper {
    fun applySystemBarInsets(rootView: View) {
        val baseLeft = rootView.paddingLeft
        val baseTop = rootView.paddingTop
        val baseRight = rootView.paddingRight
        val baseBottom = rootView.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { view, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(
                left = baseLeft + insets.left,
                top = baseTop + insets.top,
                right = baseRight + insets.right,
                bottom = baseBottom + insets.bottom
            )
            windowInsets
        }
        ViewCompat.requestApplyInsets(rootView)
    }
}
