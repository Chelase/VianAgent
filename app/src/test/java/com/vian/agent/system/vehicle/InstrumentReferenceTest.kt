package com.vian.agent.system.vehicle

import org.junit.Assert.*
import org.junit.Test

class InstrumentReferenceTest {
    @Test fun namedUnitsOnly() {
        assertEquals(60.0, InstrumentReference.parse("BATTERY_PERCENT", "动力电池电量：60％"))
        assertEquals(12.5, InstrumentReference.parse("FUEL_LITERS", "剩余油量 12.5 升"))
        assertEquals(360.0, InstrumentReference.parse("FUEL_RANGE_KM", "Fuel range: 360 km"))
        assertEquals(10005.2, InstrumentReference.parse("PERF_ODOMETER", "总里程 10005.2 公里"))
        assertEquals(64.0, InstrumentReference.parse("EV_RANGE_KM", "纯电续航64km"))
    }

    @Test fun ambiguousOrUnrelatedTextIsIgnored() {
        listOf("电量 88%", "手机电量 75%", "动力电池电量 101%", "动力电池电量: 500 Wh",
            "动力电池电量 60% 剩余油量 20%", "动力电池电量 -1%", "动力电池电量").forEach {
            assertNull(InstrumentReference.parse("BATTERY_PERCENT", it))
        }
        assertNull(InstrumentReference.parse("FUEL_PERCENT", "剩余油量 15 L"))
        assertNull(InstrumentReference.parse("FUEL_LITERS", "燃油续航 120 km"))
        assertNull(InstrumentReference.parse("RANGE_KM", "纯电续航 120 km"))
        assertNull(InstrumentReference.parse("PERF_ODOMETER", "小计里程 200 km"))
    }
}
