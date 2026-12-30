package com.vian.agent.system

import android.car.Car
import android.car.drivingstate.CarUxRestrictionsManager
import android.content.Context
import android.util.Log
import com.vian.agent.system.vehicle.createLegacyCar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 驾驶限制（CarUxRestrictions）读取。
 *
 * 三态而不是布尔：拿不到驾驶态（没有 Car 服务、注册监听被厂商权限拒绝）必须能报"未知"，
 * 否则界面会把"读不到"演成"停着"，用户据此做错了事没人负责。
 *
 * 车机侧硬约束：该类在编译期可选库里位于 `android.car.drivingstate`；注册监听还要厂商授权。
 * （曾怀疑 Android 14+ 把它挪到 `android.car.uxrestriction`——核对 AOSP car-lib `main` 分支后
 * 确认并无此包，`drivingstate` 一直是唯一位置，故不再做跨包名反射。）
 *
 * 与过去"整段 runCatching 吞掉"的区别：现在按阶段（建 Car / 取 Manager / 注册监听）
 * 分别记录失败原因到 [diagnostics]，供工程师页显式告警——把"静默 UNKNOWN"变成可观测。
 */
enum class DriveRestriction { UNKNOWN, UNRESTRICTED, RESTRICTED }

class CarUxRestrictionsReader(context: Context) : AutoCloseable {

    private val appContext = context.applicationContext
    private val _restriction = MutableStateFlow(DriveRestriction.UNKNOWN)
    private val _diagnostics = MutableStateFlow<DriveUxDiagnostics>(
        DriveUxDiagnostics.Unavailable(DriveUxDiagnostics.FailureStage.CREATE_CAR, "尚未启动"),
    )

    /** 当前驾驶限制状态；能力不可用时恒为 [DriveRestriction.UNKNOWN]。 */
    val restriction: StateFlow<DriveRestriction> = _restriction.asStateFlow()

    /** 读取链路诊断：真实绑定成功，或在哪一阶段因何失败。工程师页据此显式告警。 */
    val diagnostics: StateFlow<DriveUxDiagnostics> = _diagnostics.asStateFlow()

    private var subscription: UxSubscription? = null

    fun start() {
        close()
        val api = Capabilities.detect(appContext).car
        if (!api.restrictions) {
            _diagnostics.value = DriveUxDiagnostics.Unavailable(
                if (api.available) DriveUxDiagnostics.FailureStage.GET_MANAGER else DriveUxDiagnostics.FailureStage.CREATE_CAR,
                "车机缺少驾驶限制接口",
            )
            return
        }
        runCatching {
            val active = UxSubscription(appContext, ::applyCurrent, ::report)
            subscription = active
            active.start(api.lifecycle)
        }.onFailure {
            close()
            report(DriveUxDiagnostics.FailureStage.CREATE_CAR, it)
        }
    }

    private fun applyCurrent(service: String, active: Int?) {
        val classified = DriveRestrictionClassifier.classify(active)
        _restriction.value = classified
        _diagnostics.value = DriveUxDiagnostics.Bound(
            carService = service,
            listenerRegistered = true,
            restriction = classified,
        )
    }

    private fun report(stage: DriveUxDiagnostics.FailureStage, error: Throwable?) {
        Log.i("VianUxRestrictions", "CarUxRestrictions 不可用（$stage）：${error?.javaClass?.simpleName ?: "返回 null"}")
        _restriction.value = DriveRestriction.UNKNOWN
        _diagnostics.value = DriveUxDiagnostics.fromFailure(stage, error)
    }

    override fun close() {
        subscription?.close()
        subscription = null
        _restriction.value = DriveRestriction.UNKNOWN
    }
}

/** 只有能加载驾驶限制接口时才建立订阅，旧版 car-lib 通过 ServiceConnection 异步通知。 */
private class UxSubscription(
    private val appContext: Context,
    private val onCurrent: (String, Int?) -> Unit,
    private val report: (DriveUxDiagnostics.FailureStage, Throwable?) -> Unit,
) : AutoCloseable {
    private var car: Car? = null
    private var manager: CarUxRestrictionsManager? = null
    private var closed = false

    @Suppress("DEPRECATION")
    fun start(hasLifecycle: Boolean) {
        val instance = if (hasLifecycle) {
            createWithLifecycle()
        } else {
            createLegacyCar(appContext, ::subscribe, ::disconnected)
        }
        if (instance == null) {
            report(DriveUxDiagnostics.FailureStage.CREATE_CAR, null)
            return
        }
        car = instance
        if (!hasLifecycle) instance.connect()
    }

    // 主线程不等待车机服务。若服务已就绪，框架会在 createCar 返回前同步回调。
    private fun createWithLifecycle(): Car? =
        Car.createCar(appContext, null, Car.CAR_WAIT_TIMEOUT_DO_NOT_WAIT) { instance, ready ->
            if (ready) subscribe(instance) else disconnected(instance)
        }

    private fun disconnected(instance: Car) {
        if (closed || car != null && car !== instance) return
        manager = null
        report(DriveUxDiagnostics.FailureStage.CREATE_CAR, IllegalStateException("车机服务已断开"))
    }

    private fun subscribe(instance: Car) {
        if (closed || car != null && car !== instance) return
        val ux = runCatching {
            instance.getCarManager(Car.CAR_UX_RESTRICTION_SERVICE) as? CarUxRestrictionsManager
        }.getOrElse {
            report(DriveUxDiagnostics.FailureStage.GET_MANAGER, it)
            return
        }
        if (ux == null) {
            report(DriveUxDiagnostics.FailureStage.GET_MANAGER, null)
            return
        }
        manager = ux
        runCatching {
            ux.registerListener { restrictions ->
                if (manager === ux) {
                    runCatching { onCurrent(Car.CAR_UX_RESTRICTION_SERVICE, restrictions?.activeRestrictions) }
                        .onFailure { report(DriveUxDiagnostics.FailureStage.REGISTER, it) }
                }
            }
            onCurrent(Car.CAR_UX_RESTRICTION_SERVICE, ux.currentCarUxRestrictions?.activeRestrictions)
        }.onFailure { report(DriveUxDiagnostics.FailureStage.REGISTER, it) }
    }

    override fun close() {
        closed = true
        val previousManager = manager
        val previousCar = car
        manager = null
        car = null
        runCatching { previousManager?.unregisterListener() }
        runCatching { previousCar?.disconnect() }
    }
}
