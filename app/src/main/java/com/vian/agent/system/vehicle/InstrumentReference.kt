package com.vian.agent.system.vehicle

import android.content.pm.ApplicationInfo
import android.view.accessibility.AccessibilityNodeInfo
import com.vian.agent.system.control.VianAccessibilityService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 只由车主点按触发。复用已授权的无障碍连接，在可见的系统车辆窗口提取单个建议值。
 * 不切换应用、不截图、不调用模型，也不自动提交核验点。
 */
internal object InstrumentReference {
    private val carPackage = Regex(
        """(?:^|\.)(?:car|vehicle|vehiclesettings|vehicleinfo|carsettings|carinfo|energy|energymanagement|cluster|evinfo|systemui)(?:\.|$)""",
        RegexOption.IGNORE_CASE,
    )

    suspend fun visible(field: String): Double? = withContext(Dispatchers.IO) {
        val service = VianAccessibilityService.current() ?: return@withContext null
        val values = mutableSetOf<Double>()
        var budget = 320
        fun visit(node: AccessibilityNodeInfo, pkg: String, depth: Int) {
            if (depth > 10 || --budget < 0 || node.packageName?.toString() != pkg ||
                node.isPassword || node.isEditable || !node.isVisibleToUser
            ) return
            for (text in listOf(node.text, node.contentDescription)) {
                if (text != null && text.length <= 60) parse(field, text.toString())?.let(values::add)
            }
            for (index in 0 until node.childCount) {
                if (budget <= 0) break
                node.getChild(index)?.let { visit(it, pkg, depth + 1) }
            }
        }
        try {
            for (window in service.windows) {
                val root = window.root ?: continue
                val pkg = root.packageName?.toString() ?: continue
                if (pkg == service.packageName || !carPackage.containsMatchIn(pkg)) continue
                val info = service.packageManager.getApplicationInfo(pkg, 0)
                if (info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0) continue
                visit(root, pkg, 0)
                if (budget <= 0 || values.size > 1) return@withContext null
            }
            values.singleOrNull()
        } catch (_: Exception) {
            null
        }
    }

    private val reading = Regex(
        """([^\d:：]+?)\s*[:：]?\s*([0-9]{1,7}(?:\.[0-9]{1,2})?)\s*(%|％|km|公里|千米|l|升)""",
        RegexOption.IGNORE_CASE,
    )

    internal fun parse(field: String, label: String): Double? {
        val (key, raw, suffix) = reading.matchEntire(label.trim())?.destructured ?: return null
        val unit = when (suffix.lowercase()) {
            "%", "％" -> "%"
            "km", "公里", "千米" -> "km"
            else -> "L"
        }
        val name = key.trim().lowercase()
        val expected = when (name) {
            "动力电池电量", "动力电池剩余电量", "高压电池电量", "ev battery", "traction battery" -> "BATTERY_PERCENT"
            "剩余油量", "燃油余量", "fuel remaining" -> if (unit == "%") "FUEL_PERCENT" else "FUEL_LITERS"
            "总里程", "累计行驶里程", "odometer" -> "PERF_ODOMETER"
            "纯电续航", "纯电剩余续航", "ev range" -> "EV_RANGE_KM"
            "燃油续航", "燃油剩余续航", "fuel range" -> "FUEL_RANGE_KM"
            "综合续航", "综合剩余续航", "total range" -> "RANGE_KM"
            else -> return null
        }
        if (field != expected || unit != AdaptiveVehicleReader.unit(field)) return null
        return raw.toDoubleOrNull()?.takeIf { unit != "%" || it <= 100 }
    }
}
