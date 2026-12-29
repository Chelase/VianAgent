package com.vian.agent.system.vehicle

import android.content.pm.PackageManager
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vian.agent.system.Capabilities
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 属性级可读性实测：把 allowlist 里每个只读字段在真机上跑一遍，
 * 仅记录字段可用状态，不输出车辆的原始读数。
 *
 * 这一份测试是 step3 子计划 §1 要求的实测证据来源——权限分级可以查文档，
 * "这台设备到底给不给读某个属性"只能实测。
 *
 * 真车只使用项目允许的签名 release。通过系统授权前后可分别检查权限变化。
 */
@RunWith(AndroidJUnit4::class)
class VehiclePropertyProbeTest {

    @Test
    fun probeEveryReadableFieldWithoutThrowing() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue("测试环境应为车机", Capabilities.detect(context).hasCarApi)

        val raw = context.assets.open(ALLOWLIST_ASSET).bufferedReader().use { it.readText() }
        val allowlist = VehiclePropertyAllowlist.parse(raw)
        assertTrue("allowlist 不该是空", allowlist.readable.isNotEmpty())

        val results = AndroidVehicleReader(context).use { reader ->
            val status = VehicleStatusReader(BundledVehicleReader.create(context, reader), allowlist)
            runBlocking { status.readFields(status.units.keys) }
        }

        results.forEach { (name, reading) ->
            Log.i(TAG, "$name -> ${(reading as? VehicleReading.Missing)?.status?.wire ?: "ok"}")
            assertNotNull(reading)
        }
        // 授权状态由应用自己报，避免靠 dumpsys 猜：撤销是否真生效决定了这条结论能不能写。
        allowlist.readable.map { it.permission }.distinct().sorted().forEach { permission ->
            val granted = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
            Log.i(TAG, "PERMISSION $permission -> granted=$granted")
        }
    }

    private companion object {
        const val TAG = "VehicleProbe"
        const val ALLOWLIST_ASSET = "vehicle/vehicle_properties.json"
    }
}
