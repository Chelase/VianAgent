package com.vian.agent.system.vehicle

import com.vian.agent.core.tools.DegradeStatus
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

internal data class AdaptationRow(
    val candidate: VehicleCandidate,
    val checks: Int,
    val active: Boolean,
    val comparison: Comparison,
) {
    enum class Comparison { NOT_CHECKED, NO_REFERENCE, UNAVAILABLE, MATCH, CHANGED_MATCH, CONFLICT }
}

internal data class AdaptationReport(
    val catalog: VehicleCatalog,
    val bundled: String?,
    val rows: List<AdaptationRow>,
)

/**
 * 标准/签名内置路径始终单独保留。自动比对只能提供线索，不能拿自己的派生值当独立证据。
 * 仅本机界面可以提交独立参考读数和确认配置。所有面向 Agent 的方法只读。
 */
internal class AdaptiveVehicleReader(
    private val base: VehicleReader,
    allowlist: VehiclePropertyAllowlist,
    private val profiles: VehicleProfiles,
    private val discover: suspend (refresh: Boolean) -> VehicleCatalog?,
    private val sample: suspend (VehicleCandidate) -> Double?,
) : VehicleReader, VehicleSupplement {
    private val baseline = VehicleStatusReader(base, allowlist)
    private val gate = Mutex()
    private val comparisons = mutableMapOf<VehicleCandidate, ComparisonState>()
    private var observedVersion: String? = null
    private var next = 0
    private data class ComparisonState(val result: AdaptationRow.Comparison, val first: Double?)

    override suspend fun read(spec: VehiclePropertySpec): VehicleReading {
        if (spec.name == "PERF_ODOMETER") mapped(spec.name)?.let { return it }
        return base.read(spec)
    }

    override suspend fun supplemental(name: String): VehicleReading? =
        mapped(name) ?: (base as? VehicleSupplement)?.supplemental(name)

    // 在运行期再次约束目标字段。即使本机文件被改动，也不能提供速度、挡位或驻车制动。
    private suspend fun mapped(field: String): VehicleReading? = withContext(Dispatchers.IO) {
        if (field !in displayFields) return@withContext null
        val catalog = discover(false) ?: return@withContext null
        val candidate = profiles.active(catalog.fingerprint, field) ?: return@withContext null
        val value = if (candidate.field == field && candidate in catalog.candidates) checked(candidate) else null
        if (value == null || discover(false)?.fingerprint != catalog.fingerprint) {
            VehicleReading.Missing(DegradeStatus.NoVhal, "本车已核验的 $field 当前不可用")
        } else VehicleReading.Number(value)
    }

    private suspend fun checked(candidate: VehicleCandidate): Double? =
        sample(candidate)?.takeIf { profiles.accepts(candidate.field, it) }

    private suspend fun catalog(refresh: Boolean): VehicleCatalog? {
        val current = discover(refresh)
        if (current?.fingerprint != observedVersion || refresh) {
            comparisons.clear()
            next = 0
            observedVersion = current?.fingerprint
        }
        return current
    }

    /** 前台轮流比对一个候选，避免一次性轮询所有厂商属性。结果只留在当前会话。 */
    suspend fun compareNext() = withContext(Dispatchers.IO) {
        gate.withLock {
            val current = catalog(false) ?: return@withLock
            val list = current.candidates
            if (list.isEmpty()) return@withLock
            val candidate = list[next % list.size]
            next = (next + 1) % list.size
            compare(candidate)
        }
    }

    private suspend fun compare(candidate: VehicleCandidate): Double? {
        val value = checked(candidate)
        val field = candidate.field
        val reference = if (value == null) null else
            (baseline.readFields(listOf(field))[field] as? VehicleReading.Number)?.value
        val tolerance = if (field == "FUEL_LITERS") 0.1 else 0.5
        val old = comparisons[candidate]
        val result = when {
            value == null -> AdaptationRow.Comparison.UNAVAILABLE
            reference == null -> AdaptationRow.Comparison.NO_REFERENCE
            abs(value - reference) > tolerance -> AdaptationRow.Comparison.CONFLICT
            old?.result == AdaptationRow.Comparison.CHANGED_MATCH ||
                (old?.first != null && abs(value - old.first) >= 2 * tolerance) -> AdaptationRow.Comparison.CHANGED_MATCH
            else -> AdaptationRow.Comparison.MATCH
        }
        val first = when (result) {
            AdaptationRow.Comparison.MATCH, AdaptationRow.Comparison.CHANGED_MATCH -> old?.first ?: value
            else -> null
        }
        comparisons[candidate] = ComparisonState(result, first)
        return value
    }

    private fun row(catalog: VehicleCatalog, c: VehicleCandidate) = AdaptationRow(
        c, profiles.pending(catalog.fingerprint, c), profiles.active(catalog.fingerprint, c.field) == c,
        comparisons[c]?.result ?: AdaptationRow.Comparison.NOT_CHECKED,
    )

    suspend fun report(refresh: Boolean = false): AdaptationReport? = withContext(Dispatchers.IO) {
        gate.withLock {
            val current = catalog(refresh) ?: return@withLock null
            AdaptationReport(
                current, (base as? BundledVehicleReader)?.profileName(),
                current.candidates.map { row(current, it) },
            )
        }
    }

    enum class Edit { OBSERVE, ACTIVATE, ROLLBACK }

    suspend fun edit(
        expectedVersion: String, candidate: VehicleCandidate, edit: Edit, reference: Double?,
        stillAllowed: () -> Boolean,
    ): String = withContext(Dispatchers.IO) {
        gate.withLock {
            fun valid(c: VehicleCatalog?) = c != null && expectedVersion == c.fingerprint &&
                candidate in c.candidates && candidate.field in displayFields
            val changed = "可用属性已变化，请重新发现"
            val stopped = "未确认安全驻车，已取消"
            if (!stillAllowed()) return@withLock stopped
            if (!valid(discover(true))) return@withLock changed
            val value = if (edit != Edit.ROLLBACK) checked(candidate) else null
            if (baseline.readMotion() != VehicleMotion.Parked || !stillAllowed()) return@withLock stopped
            if (!valid(discover(false)) || !stillAllowed()) return@withLock changed
            when (edit) {
                Edit.OBSERVE -> when {
                    value == null -> "当前候选无有效读数"
                    reference == null || !profiles.accepts(candidate.field, reference) -> "请填写有效的仪表读数"
                    else -> profiles.observe(expectedVersion, candidate, value, reference)
                }
                Edit.ACTIVATE -> when {
                    value == null -> "当前候选无有效读数"
                    profiles.activate(expectedVersion, candidate) -> "已在本车启用"
                    else -> "请先完成两次核对并确认本机存储可用"
                }
                Edit.ROLLBACK -> if (
                    profiles.active(expectedVersion, candidate.field) == candidate &&
                    profiles.rollback(expectedVersion, candidate.field)
                ) "已回退本车配置" else "无法回退，请刷新"
            }
        }
    }

    suspend fun query(operation: String, field: String?, candidateId: Int?): JsonObject = withContext(Dispatchers.IO) {
        gate.withLock {
            fun error(code: String) = buildJsonObject { put("status", code) }
            val current = catalog(false) ?: return@withLock error("car_service_unavailable")
            val filtered = current.candidates.filter { field == null || it.field == field }
            fun describe(c: VehicleCandidate, value: Double? = null) = buildJsonObject {
                val item = row(current, c)
                put("candidate_id", c.id)
                put("property", c.name)
                put("field", c.field)
                put("unit", unit(c.field))
                put("scale", c.scale)
                put("active", item.active)
                put("instrument_checks", item.checks)
                put("baseline_comparison", item.comparison.name.lowercase())
                put("status", if (item.active) "active" else "unverified_candidate")
                if (operation == "sample") {
                    put("available", value != null)
                    if (value != null) put("sample", value)
                }
            }
            when (operation) {
                "inspect" -> buildJsonObject {
                    put("candidates", JsonArray(filtered.map { describe(it) }))
                }
                "sample", "validate" -> {
                    val candidate = filtered.singleOrNull { it.id == candidateId && it.field == field }
                        ?: return@withLock error("unknown_candidate")
                    val value = if (operation == "sample") compare(candidate) else null
                    if (discover(false)?.fingerprint != current.fingerprint) return@withLock error("catalog_changed")
                    describe(candidate, value)
                }
                "discover", "diagnose" -> buildJsonObject {
                    put("visible_property_count", current.visibleCount)
                    put("demo_standard_blocked", current.isDemo)
                    put("standard_properties", JsonArray(current.standardNames.map { JsonPrimitive(it) }))
                    (base as? BundledVehicleReader)?.profileName()?.let { put("bundled_profile", it) }
                    put("candidate_count", current.candidates.size)
                    put("active_fields", JsonArray(current.candidates.filter { row(current, it).active }.map { JsonPrimitive(it.field) }))
                    if (operation == "diagnose") {
                        val readings = baseline.readFields(displayFields)
                        put("baseline", buildJsonObject {
                            readings.forEach { (name, reading) ->
                                put(name, (reading as? VehicleReading.Missing)?.status?.wire ?: "available")
                            }
                        })
                        put("candidates", JsonArray(filtered.map { describe(it) }))
                    }
                }
                else -> error("unknown_operation")
            }
        }
    }

    companion object {
        private val displayFields = setOf(
            "BATTERY_PERCENT", "FUEL_PERCENT", "FUEL_LITERS", "PERF_ODOMETER",
            "EV_RANGE_KM", "FUEL_RANGE_KM", "RANGE_KM",
        )
        fun unit(field: String): String = when (field) {
            "BATTERY_PERCENT", "FUEL_PERCENT" -> "%"
            "FUEL_LITERS" -> "L"
            else -> "km"
        }
    }
}
