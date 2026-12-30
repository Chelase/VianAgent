package com.vian.agent.system

import android.graphics.Point
import android.os.Build
import android.view.WindowManager

/** 与无障碍节点使用同一套屏幕像素坐标。旧系统的应用可用区域可能已扣除车机系统栏。 */
@Suppress("DEPRECATION")
internal fun WindowManager.displaySizePx(): Pair<Int, Int> {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val bounds = currentWindowMetrics.bounds
        return bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
    }
    val size = Point()
    defaultDisplay.getRealSize(size)
    return size.x.coerceAtLeast(1) to size.y.coerceAtLeast(1)
}
