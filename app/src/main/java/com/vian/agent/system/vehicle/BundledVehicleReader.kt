package com.vian.agent.system.vehicle

import android.car.VehiclePropertyIds
import android.content.Context
import com.vian.agent.core.tools.DegradeStatus
import kotlinx.serialization.json.*

internal data class BundledSignal(val name: String, val id: Int)

/** 只有 APK 内随签名发布的配置可以定义挡位、驻车和车速转换。 */
internal class BundledProfile(raw: String) {
    private val root = Json.parseToJsonElement(raw).jsonObject
    val name = root.getValue("profile").jsonPrimitive.content
    private val identity = root.getValue("identity").jsonPrimitive.content
    private val signals = root.getValue("signals").jsonObject.mapValues { (key, value) ->
        BundledSignal(key, value.jsonPrimitive.int)
    }
    private val match = root.getValue("match").jsonArray.map { signals.getValue(it.jsonPrimitive.content) }
    private val rules = root.getValue("fields").jsonObject.mapValues { (_, rawRule) ->
        val obj = rawRule.jsonObject
        fun signal(key: String) = obj[key]?.jsonPrimitive?.content?.let(signals::getValue)
        Rule(
            source = requireNotNull(signal("source")),
            fallback = signal("fallbackIfUnsupported"),
            positiveOverride = signal("positiveOverride"),
            validity = signal("validity"),
            valid = obj["valid"]?.jsonPrimitive?.double,
            divisor = obj["divisor"]?.jsonPrimitive?.double ?: 1.0,
            values = obj["map"]?.jsonObject?.entries?.associate { it.key.toDouble() to it.value.jsonPrimitive.double },
        )
    }

    init {
        require(match.isNotEmpty() && identity in setOf("demo", "standard"))
        require(signals.values.all { it.id > 0 } && signals.values.distinctBy { it.id }.size == signals.size)
        require(rules.values.all { it.divisor.isFinite() && it.divisor > 0 && (it.validity == null) == (it.valid == null) })
    }

    fun matches(demo: Boolean, resolve: (String) -> Int?) =
        demo == (identity == "demo") && match.all { resolve(it.name) == it.id }

    fun owns(candidate: VehicleCandidate): Boolean = signals[candidate.name]?.id == candidate.id

    private data class Rule(
        val source: BundledSignal,
        val fallback: BundledSignal?,
        val positiveOverride: BundledSignal?,
        val validity: BundledSignal?,
        val valid: Double?,
        val divisor: Double,
        val values: Map<Double, Double>?,
    )

    suspend fun read(field: String, fetch: suspend (BundledSignal) -> VehicleReading): VehicleReading? {
        val rule = rules[field] ?: return null
        fun invalid() = VehicleReading.Missing(DegradeStatus.NoVhal, "$field 信号无效或处于切换中")
        fun convert(reading: VehicleReading): VehicleReading {
            if (reading is VehicleReading.Missing) return reading
            val n = (reading as? VehicleReading.Number)?.value ?: return invalid()
            if (!n.isFinite() || (field == "PERF_VEHICLE_SPEED" && n < 0)) return invalid()
            val mapped = if (rule.values == null) n else rule.values[n] ?: return invalid()
            return VehicleReading.Number(mapped / rule.divisor)
        }
        // 仪表取整为零时仍检查经过有效位校验的高精度速度，避免漏掉蠕行。
        rule.positiveOverride?.let {
            val display = fetch(it)
            if (display is VehicleReading.Number && display.value > 0) return convert(display)
            if (display is VehicleReading.Missing && display.status == DegradeStatus.PermissionDenied) return display
        }
        rule.validity?.let {
            val state = fetch(it)
            if (state is VehicleReading.Missing) return state
            if (state !is VehicleReading.Number || state.value != rule.valid) return invalid()
        }
        val reading = fetch(rule.source)
        if (reading is VehicleReading.Missing && reading.status == DegradeStatus.Unsupported && rule.fallback != null) {
            return convert(fetch(rule.fallback))
        }
        return convert(reading)
    }
}

internal class BundledVehicleReader(
    private val standard: VehicleReader,
    private val profile: suspend () -> BundledProfile?,
    private val fetch: suspend (BundledSignal) -> VehicleReading,
) : VehicleReader, VehicleSupplement {
    suspend fun profileName(): String? = profile()?.name
    suspend fun excludeBundled(catalog: VehicleCatalog): VehicleCatalog {
        if (catalog.candidates.isEmpty()) return catalog
        val selected = profile() ?: return catalog
        return catalog.copy(candidates = catalog.candidates.filterNot(selected::owns))
    }
    override suspend fun supplemental(name: String): VehicleReading? = profile()?.read(name, fetch)
    override suspend fun read(spec: VehiclePropertySpec): VehicleReading =
        supplemental(spec.name) ?: standard.read(spec)

    companion object {
        fun create(context: Context, reader: AndroidVehicleReader): BundledVehicleReader {
            val assets = context.applicationContext.assets
            val profiles by lazy {
                assets.list("vehicle/profiles").orEmpty().filter { it.endsWith(".json") }.map { file ->
                    assets.open("vehicle/profiles/$file").bufferedReader().use { BundledProfile(it.readText()) }
                }
            }
            fun matching(demo: Boolean) = profiles.singleOrNull { p ->
                p.matches(demo) { name ->
                    runCatching { VehiclePropertyIds::class.java.getField(name).getInt(null) }.getOrNull()
                }
            }
            val demoProfile by lazy { matching(true) }
            val regularProfile by lazy { matching(false) }
            return BundledVehicleReader(reader, {
                if (reader.isDemoVehicle()) demoProfile else regularProfile
            }, reader::readBundled)
        }
    }
}
