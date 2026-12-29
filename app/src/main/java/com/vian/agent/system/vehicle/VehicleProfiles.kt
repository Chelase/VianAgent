package com.vian.agent.system.vehicle

import java.io.File
import javax.crypto.SecretKey
import kotlin.math.abs

/**
 * 仅保存已发现的展示字段。调用方用实时目录核对完整候选，再将按工程单位换算的样本与独立仪表读数传入。
 * 同一车机共用一个实例。首次加载和变更在 IO 线程执行，日常查询只读内存。
 */
internal class VehicleProfiles(
    file: File,
    keyProvider: () -> SecretKey? = { VehicleProfilesStore.androidKey() },
) {
    private val store = VehicleProfilesStore(file, keyProvider)
    private var cached: VehicleProfileState? = null

    fun accepts(field: String, value: Double): Boolean {
        val rule = rules[field] ?: return false
        return value.isFinite() && value in 0.0..rule.limit
    }

    @Synchronized
    fun active(fingerprint: String, field: String): VehicleCandidate? =
        if (field in rules) stateFor(fingerprint)?.active?.get(field) else null

    @Synchronized
    fun pending(fingerprint: String, candidate: VehicleCandidate): Int =
        stateFor(fingerprint)?.progress?.get(candidate)?.size ?: 0

    @Synchronized
    fun observe(fingerprint: String, candidate: VehicleCandidate, sample: Double, reference: Double): String {
        if (!validCandidate(candidate)) return "未支持的候选属性"
        val state = stateFor(fingerprint) ?: return "车机指纹不可用"
        val points = state.progress[candidate].orEmpty()
        val point = VehicleProfilePoint(sample, reference)
        val field = candidate.field
        val rule = rules.getValue(field)
        if (!rule.matches(point) || points.any { rule.conflicts(it, point) }) {
            // 冲突也可能发生在已经启用或曾经启用的字段上。不可通过回退重新启用可疑映射。
            val next = state.copy(
                active = state.active.filterValues { it != candidate },
                previous = state.previous.filterValues { it != candidate },
                progress = state.progress - candidate,
            )
            cached = next
            if (next != state && store.write(next) == ProfileSave.Failed) {
                return "读数冲突，本次已停用该候选，但未能保存，请检查存储并重新核对"
            }
            return "读数超出范围、与仪表不符或总里程倒退，已清除该候选的核验进度和映射"
        }
        if (points.size == 2) return "两个不同读数均已核对，可确认启用"
        if (points.isNotEmpty() && !rule.changed(points.first(), point)) {
            return "变化不足，请在仪表读数实际变化后再次驻车核对"
        }
        if (points.isEmpty() && state.progress.size >= MAX_PROGRESS) return "待核验候选已满，请先完成已有核验"
        val next = state.copy(progress = state.progress + (candidate to points + point))
        cached = next
        val result = if (points.isEmpty()) {
            "已核对 1/2，请在仪表读数实际变化后再次驻车核对"
        } else {
            "已核对 2/2，可确认启用"
        }
        return when (store.write(next)) {
            ProfileSave.Complete -> result
            ProfileSave.MappingsOnly -> "$result。车机密钥不可用，核验进度仅保存在内存"
            ProfileSave.Failed -> "$result。无法写入本机文件，核验进度仅保存在内存"
        }
    }

    @Synchronized
    fun activate(fingerprint: String, candidate: VehicleCandidate): Boolean {
        if (!validCandidate(candidate)) return false
        val state = stateFor(fingerprint) ?: return false
        val points = state.progress[candidate] ?: return false
        if (points.size != 2 || !validPoints(candidate, points)) return false
        val field = candidate.field
        val current = state.active[field]
        val previous = when {
            current != null && current != candidate -> state.previous + (field to current)
            state.previous[field] == candidate -> state.previous - field
            else -> state.previous
        }
        return commit(
            state.copy(
                active = state.active + (field to candidate),
                previous = previous,
                progress = state.progress.filterKeys { it.field != field },
            ),
        )
    }

    @Synchronized
    fun rollback(fingerprint: String, field: String): Boolean {
        if (field !in rules) return false
        val state = stateFor(fingerprint) ?: return false
        val previous = state.previous[field]
        if (previous == null && field !in state.active) return false
        return commit(
            state.copy(
                active = if (previous == null) state.active - field else state.active + (field to previous),
                previous = state.previous - field,
                progress = state.progress.filterKeys { it.field != field },
            ),
        )
    }

    private fun commit(next: VehicleProfileState): Boolean {
        if (store.write(next) == ProfileSave.Failed) return false
        cached = next
        return true
    }

    private fun stateFor(fingerprint: String): VehicleProfileState? {
        if (fingerprint.isBlank() || fingerprint.length > 128) return null
        val old = cached ?: store.read()
        if (old?.fingerprint == fingerprint) {
            cached = old
            return old
        }
        val empty = VehicleProfileState(fingerprint)
        cached = empty
        // 固件或可见属性目录变化后，旧核验点、已启用映射和回退记录一起失效。
        if (old != null) store.write(empty)
        return empty
    }

    private data class Rule(
        val limit: Double,
        val tolerance: Double = 0.5,
        val minChange: Double = 1.0,
        val monotonic: Boolean = false,
    ) {
        fun matches(point: VehicleProfilePoint): Boolean =
            point.sample in 0.0..limit && point.reference in 0.0..limit &&
                abs(point.sample - point.reference) <= tolerance + EPSILON

        fun conflicts(a: VehicleProfilePoint, b: VehicleProfilePoint): Boolean {
            val sampleDelta = b.sample - a.sample
            val referenceDelta = b.reference - a.reference
            return (monotonic && (sampleDelta < -EPSILON || referenceDelta < -EPSILON)) ||
                abs(sampleDelta - referenceDelta) > tolerance + EPSILON
        }

        fun changed(a: VehicleProfilePoint, b: VehicleProfilePoint): Boolean =
            abs(b.sample - a.sample) + EPSILON >= minChange &&
                abs(b.reference - a.reference) + EPSILON >= minChange
    }

    companion object {
        private const val EPSILON = 1e-6
        internal const val MAX_PROGRESS = 32
        private val signalName = Regex("[A-Z][A-Z0-9_]{0,127}")
        private val rules = mapOf(
            "BATTERY_PERCENT" to Rule(100.0),
            "FUEL_PERCENT" to Rule(100.0),
            "FUEL_LITERS" to Rule(300.0, tolerance = 0.1, minChange = 0.2),
            "PERF_ODOMETER" to Rule(5_000_000.0, monotonic = true),
            "EV_RANGE_KM" to Rule(3_000.0),
            "FUEL_RANGE_KM" to Rule(5_000.0),
            "RANGE_KM" to Rule(8_000.0),
        )

        internal fun validCandidate(c: VehicleCandidate): Boolean =
            c.field in rules && c.id > 0 && signalName.matches(c.name) &&
                (c.scale == 1.0 || (c.scale == 0.001 && !c.field.endsWith("_PERCENT")))

        internal fun validPoints(c: VehicleCandidate, points: List<VehicleProfilePoint>): Boolean {
            val rule = rules[c.field] ?: return false
            return points.size in 1..2 && points.all(rule::matches) &&
                (points.size == 1 || (!rule.conflicts(points[0], points[1]) && rule.changed(points[0], points[1])))
        }
    }
}

internal data class VehicleProfilePoint(val sample: Double, val reference: Double)

internal data class VehicleProfileState(
    val fingerprint: String,
    val active: Map<String, VehicleCandidate> = emptyMap(),
    val previous: Map<String, VehicleCandidate> = emptyMap(),
    val progress: Map<VehicleCandidate, List<VehicleProfilePoint>> = emptyMap(),
)
