package com.vian.agent.system.vehicle

import android.car.Car
import android.car.VehiclePropertyIds
import android.car.hardware.CarPropertyConfig
import android.car.hardware.CarPropertyValue
import android.car.hardware.property.CarPropertyManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import com.vian.agent.core.tools.DegradeStatus
import com.vian.agent.system.Capabilities
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 只读取全车属性。系统服务及权限在运行时探测，不可用时保留原因。 */
class AndroidVehicleReader(context: Context) : VehicleReader, AutoCloseable {
    // 缺少 android.car 时，构造 VehicleSession 不必加载任何有 Car 类型签名的实现。
    private val source = Capabilities.detect(context).car.let { api ->
        if (api.properties) PlatformVehicleReader(context.applicationContext, api.lifecycle) else null
    }

    internal val hasPropertyServiceApi: Boolean get() = source != null

    private val unavailable = VehicleReading.Missing(DegradeStatus.NoVhal, "本机无车辆属性接口")

    override suspend fun read(spec: VehiclePropertySpec): VehicleReading = source?.read(spec) ?: unavailable
    suspend fun isDemoVehicle(): Boolean = source?.isDemoVehicle() == true
    internal suspend fun readBundled(signal: BundledSignal): VehicleReading = source?.readBundled(signal) ?: unavailable
    internal suspend fun discover(): VehicleCatalog? = source?.discover()
    internal suspend fun rediscover(): VehicleCatalog? = source?.rediscover()
    internal suspend fun sample(candidate: VehicleCandidate): Double? = source?.sample(candidate)

    override fun close() {
        source?.close()
    }
}

private class PlatformVehicleReader(
    private val appContext: Context,
    private val hasLifecycle: Boolean,
) : VehicleReader, AutoCloseable {
    private val car = AtomicReference<Car?>()
    private val connectLock = Mutex()
    private val catalogLock = Mutex()
    @Volatile private var cachedCatalog: Pair<Source, VehicleCatalog>? = null
    private val standardNames by lazy { VehiclePropertyAllowlist.parseAsset(appContext).names }
    private val constants by lazy {
        VehiclePropertyIds::class.java.fields.mapNotNull { field ->
            if (field.type != Int::class.javaPrimitiveType || !Modifier.isStatic(field.modifiers) ||
                !Modifier.isFinal(field.modifiers)
            ) return@mapNotNull null
            field.name to field.getInt(null)
        }.toMap()
    }
    private var retryAfterMs = 0L
    private var demo: Boolean? = null
    @Volatile private var closed = false

    /** 供上层选择厂商只读接口。连接尚未就绪时不缓存结论。 */
    suspend fun isDemoVehicle(): Boolean = withContext(Dispatchers.IO) {
        try {
            connect()?.isDemo == true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        } catch (_: LinkageError) {
            false
        }
    }

    override suspend fun read(spec: VehiclePropertySpec): VehicleReading = withSource(spec.name) { source ->
        readStandardProperty(source.isDemo, spec.name) {
            deniedByPermission(spec)?.let { return@readStandardProperty it }
            val id = spec.id ?: resolvePropertyId(spec.name)
                ?: return@readStandardProperty VehicleReading.Missing(DegradeStatus.Unsupported, "本机未定义 ${spec.name}")
            source.manager.readGlobal(spec.name, id)
        }
    }

    /** 内置适配信号必须与本机框架的属性名和 ID 同时吻合。 */
    internal suspend fun readBundled(signal: BundledSignal): VehicleReading = withSource(signal.name) { source ->
        if (source.isDemo && resolvePropertyId(signal.name) == signal.id) {
            source.manager.readGlobal(signal.name, signal.id)
        } else {
            VehicleReading.Missing(DegradeStatus.Unsupported, "本机未确认厂商属性 ${signal.name}")
        }
    }

    internal suspend fun discover(): VehicleCatalog? = withCatalog { _, catalog -> catalog }

    internal suspend fun rediscover(): VehicleCatalog? = withCatalog(refresh = true) { _, catalog -> catalog }

    internal suspend fun sample(candidate: VehicleCandidate): Double? = withCatalog { manager, catalog ->
        // 在任何按 ID 查询前检查整条映射，禁止模型或本地配置任意替换编号、用途、单位。
        if (candidate !in catalog.candidates || resolvePropertyId(candidate.name) != candidate.id) return@withCatalog null
        val config = manager.propertyConfig(candidate.id)?.metadata() ?: return@withCatalog null
        if (config.id != candidate.id || !config.isCandidateSource()) return@withCatalog null
        val value = manager.getProperty(config.type, candidate.id, AREA_GLOBAL) ?: return@withCatalog null
        if (value.propertyId != candidate.id || value.areaId != AREA_GLOBAL) return@withCatalog null
        VehicleDiscovery.decode(config, candidate, value.timestamp, SystemClock.elapsedRealtimeNanos(), value.status) {
            value.value
        }
    }

    private fun CarPropertyConfig<*>.metadata() = DiscoveryProperty(
        id = propertyId,
        access = access,
        global = isGlobalProperty && areaIds.singleOrNull() == AREA_GLOBAL,
        type = propertyType,
        changeMode = changeMode,
        config = configArray.toList(),
    )

    /** 目录只随当前连接复用。刷新失败、服务断开、身份改变时不得继续使用旧目录。 */
    private suspend fun <T> withCatalog(
        refresh: Boolean = false,
        block: (CarPropertyManager, VehicleCatalog) -> T?,
    ): T? = withContext(Dispatchers.IO) {
        catalogLock.withLock {
            if (refresh) cachedCatalog = null
            try {
                val source = connect() ?: return@withLock null
                val catalog = cachedCatalog?.takeIf { it.first == source }?.second ?: VehicleDiscovery.catalog(
                    software = "${Build.MANUFACTURER}|${Build.MODEL}|${Build.FINGERPRINT}",
                    properties = source.manager.propertyList.map { it.metadata() },
                    constants = constants,
                    allowlist = standardNames,
                    isDemo = source.isDemo,
                ).also { cachedCatalog = source to it }
                if (closed || car.get()?.isConnected != true) return@withLock null
                block(source.manager, catalog)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: LinkageError) {
                null
            } catch (_: Exception) {
                null
            }
        }
    }

    private suspend fun withSource(name: String, operation: (Source) -> VehicleReading): VehicleReading =
        withContext(Dispatchers.IO) {
            try {
                val source = connect()
                    ?: return@withContext VehicleReading.Missing(DegradeStatus.NoVhal, "Car 服务不可用")
                operation(source)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: LinkageError) {
                VehicleReading.Missing(DegradeStatus.Unsupported, "$name: ${error.javaClass.simpleName}")
            } catch (error: Exception) {
                VehicleReading.Missing(statusFor(error), "$name: ${error.javaClass.simpleName}")
            }
        }

    private fun CarPropertyManager.propertyConfig(id: Int): CarPropertyConfig<*>? = try {
        getCarPropertyConfig(id)
    } catch (_: NoSuchMethodError) {
        propertyList.singleOrNull { it.propertyId == id }
    }

    private fun CarPropertyManager.readGlobal(name: String, id: Int): VehicleReading {
        val sample = try {
            getProperty<Any>(id, AREA_GLOBAL)
        } catch (_: NoSuchMethodError) {
            // 部分旧版 car-lib 只公开带类型参数的重载。按本机属性配置取类型，不猜测厂商编码。
            val type = propertyConfig(id)?.propertyType
                ?: return VehicleReading.Missing(DegradeStatus.Unsupported, "$name 缺少属性配置")
            getProperty(type, id, AREA_GLOBAL)
        } ?: return VehicleReading.Missing(DegradeStatus.NoVhal, "$name 当前无值")
        if (sample.propertyId != id || sample.areaId != AREA_GLOBAL) {
            return VehicleReading.Missing(DegradeStatus.NoVhal, "$name 属性编号或区域不符")
        }
        return decodeVehicleProperty(
            name, sample.status, sample.timestamp, SystemClock.elapsedRealtimeNanos(),
        ) { sample.value }
    }

    private fun deniedByPermission(spec: VehiclePropertySpec): VehicleReading? {
        val permission = spec.permission
        if (permission.isBlank() || appContext.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            return null
        }
        // 例如老车机只提供签名级里程权限，不能提示用户授予本机不存在的权限。
        try {
            appContext.packageManager.getPermissionInfo(permission, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return VehicleReading.Missing(
                DegradeStatus.Unsupported,
                "本机不提供 ${spec.name} 所需的 $permission",
            )
        }
        return VehicleReading.Missing(DegradeStatus.PermissionDenied, "未授予 $permission")
    }

    private fun resolvePropertyId(name: String): Int? = runCatching {
        VehiclePropertyIds::class.java.getField(name).getInt(null)
    }.getOrNull()

    private data class Source(val manager: CarPropertyManager, val isDemo: Boolean)

    private fun onDisconnected(instance: Car) {
        if (car.compareAndSet(instance, null)) {
            cachedCatalog = null
            runCatching { instance.disconnect() }
        }
    }

    // 隔离旧框架未提供的 CarServiceLifecycleListener，避免加载旧连接路径时解析该类型。
    private fun createWithLifecycle(): Car? =
        Car.createCar(appContext, null, CONNECT_WAIT_MS) { instance, ready ->
            if (!ready) onDisconnected(instance)
        }

    /** 仅在读时重连，一次查询的多个字段共用连接。不能跨 Car 服务重启缓存 manager。 */
    @Suppress("DEPRECATION")
    private suspend fun connect(): Source? = connectLock.withLock {
        if (closed) return null
        var current = car.get()
        if (current?.isConnected != true) {
            val now = SystemClock.elapsedRealtime()
            if (now < retryAfterMs) return null
            retryAfterMs = now + RETRY_MS
            disconnect()
            demo = null
            current = if (hasLifecycle) {
                createWithLifecycle()
            } else {
                createLegacyCar(appContext, onDisconnected = ::onDisconnected)
            }
            car.set(current)
            if (!hasLifecycle && current != null && !closed) {
                val pending = current
                try {
                    pending.connect()
                } catch (error: Throwable) {
                    onDisconnected(pending)
                    throw error
                } finally {
                    // close() 可能与异步绑定的发起交错，在绑定后补一次释放。
                    if (closed) runCatching { pending.disconnect() }
                }
            }
            // 页面退出可能发生在 createCar 等待服务期间；close 不在主线程等这把锁。
            if (closed) {
                disconnect()
                return null
            }
            if (current?.isConnected != true) return null
        }
        val manager = current.getCarManager(Car.PROPERTY_SERVICE) as? CarPropertyManager ?: return null
        if (demo == null) {
            val make = manager.identity(VehiclePropertyIds.INFO_MAKE)
            val model = manager.identity(VehiclePropertyIds.INFO_MODEL)
            // 厂牌与车型是静态属性。没读到时留待下次重新检查。
            demo = when {
                isDemoIdentity(make, model) -> true
                make != null && model != null -> false
                else -> null
            }
        }
        Source(manager, demo == true)
    }

    private fun CarPropertyManager.identity(id: Int): String? = try {
        val value = getProperty(String::class.java, id, AREA_GLOBAL)
        if (value?.status == CarPropertyValue.STATUS_AVAILABLE) {
            value.value?.takeIf { it.isNotBlank() }
        } else null
    } catch (_: RuntimeException) {
        // 某些厂商只开放部分标准属性，不能因此屏蔽其他可用信号。
        null
    }

    private fun statusFor(error: Throwable): DegradeStatus = when (error) {
        is SecurityException -> DegradeStatus.PermissionDenied
        is UnsupportedOperationException, is NoSuchFieldException, is IllegalArgumentException -> DegradeStatus.Unsupported
        else -> DegradeStatus.NoVhal
    }

    override fun close() {
        closed = true
        disconnect()
    }

    private fun disconnect() {
        cachedCatalog = null
        runCatching { car.getAndSet(null)?.disconnect() }
    }

    private companion object {
        const val AREA_GLOBAL = 0
        const val CONNECT_WAIT_MS = 500L
        const val RETRY_MS = 2_000L
    }
}

/** AOSP DefaultConfig 中的演示身份。不能仅凭满电、满油、零速或零里程推断。 */
internal fun isDemoIdentity(make: String?, model: String?): Boolean =
    make?.trim().equals("Toy Vehicle", ignoreCase = true) ||
        model?.trim().equals("Speedy Model", ignoreCase = true)

/** 原始属性和派生值共用这个入口，不允许上层绕过演示车辆检查。 */
internal inline fun readStandardProperty(isDemo: Boolean, name: String, read: () -> VehicleReading): VehicleReading =
    if (isDemo) {
        VehicleReading.Missing(DegradeStatus.NoVhal, "检测到 AOSP 演示车辆，已忽略标准 VHAL 的 $name")
    } else read()

/** 非 AVAILABLE 时 value 可能是旧值、零值或访问即抛错，必须先看状态。 */
internal inline fun decodeVehicleProperty(
    name: String,
    status: Int,
    timestampNanos: Long,
    nowNanos: Long,
    readValue: () -> Any?,
): VehicleReading {
    if (status != CarPropertyValue.STATUS_AVAILABLE) {
        return VehicleReading.Missing(DegradeStatus.NoVhal, "$name 当前不可用 (status=$status)")
    }
    // 只对连续上报的速度限时，挡位和驻车制动仅在变化时更新，时间戳可能很早。
    if (name == "PERF_VEHICLE_SPEED" &&
        (timestampNanos <= 0 || nowNanos - timestampNanos !in 0L..MAX_SPEED_AGE_NANOS)
    ) {
        return VehicleReading.Missing(DegradeStatus.NoVhal, "车速采样时间异常或已过期")
    }
    return when (val value = readValue()) {
        null -> VehicleReading.Missing(DegradeStatus.NoVhal, "$name 当前无值")
        is Number -> value.toDouble().takeIf { it.isFinite() }?.let { VehicleReading.Number(it) }
            ?: VehicleReading.Missing(DegradeStatus.Unsupported, "$name 数值异常")
        is String -> VehicleReading.Text(value)
        is Boolean -> if (name == "PARKING_BRAKE_ON") {
            VehicleReading.Number(if (value) 1.0 else 0.0)
        } else {
            VehicleReading.Missing(DegradeStatus.Unsupported, "$name 返回了意外的布尔值")
        }
        else -> VehicleReading.Missing(DegradeStatus.Unsupported, "$name 返回类型 ${value.javaClass.simpleName} 不支持")
    }
}

private const val MAX_SPEED_AGE_NANOS = 5_000_000_000L
