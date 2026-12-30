package com.vian.agent.system

import android.content.Context
import android.os.Build

/**
 * 运行环境能力探测。
 *
 * 目标是"任意车机可运行"，所以任何依赖 API 版本或系统特性的功能都必须先问这里，
 * 缺失时结构化降级，而不是假定存在（见 mechanisms/core/architecture-overview.md 关键约束 6）。
 * 工具层、UI 与后续 MCP 来源共用这一份判断，不许各写各的 `SDK_INT` 比较。
 */
class Capabilities private constructor(
    internal val car: CarApiAvailability,
    val hasPerAppLocale: Boolean,
    val hasAppFunctions: Boolean,
) {
    val hasCarApi: Boolean get() = car.available

    companion object {
        private const val AUTOMOTIVE_FEATURE = "android.hardware.type.automotive"

        fun detect(context: Context): Capabilities = Capabilities(
            car = detectCarApis(context.packageManager.hasSystemFeature(AUTOMOTIVE_FEATURE)) {
                Class.forName(it, false, context.classLoader)
            },
            hasPerAppLocale = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
            hasAppFunctions = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA,
        )
    }
}

/** 旧车机可能仅提供部分 car-lib。属性和驾驶限制互不依赖，实际权限由各自的服务检查。 */
internal data class CarApiAvailability(
    val available: Boolean = false,
    val properties: Boolean = false,
    val restrictions: Boolean = false,
    val lifecycle: Boolean = false,
)

internal fun detectCarApis(automotive: Boolean, load: (String) -> Unit): CarApiAvailability {
    fun has(name: String): Boolean = try {
        load(name)
        true
    } catch (_: ClassNotFoundException) {
        false
    } catch (_: LinkageError) {
        false
    } catch (_: SecurityException) {
        false
    }
    if (!automotive || !has("android.car.Car")) return CarApiAvailability()
    return CarApiAvailability(
        available = true,
        properties = has("android.car.hardware.property.CarPropertyManager") &&
            has("android.car.hardware.CarPropertyConfig") && has("android.car.hardware.CarPropertyValue"),
        restrictions = has("android.car.drivingstate.CarUxRestrictionsManager") &&
            has("android.car.drivingstate.CarUxRestrictions"),
        lifecycle = has("android.car.Car\$CarServiceLifecycleListener"),
    )
}
