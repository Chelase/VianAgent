package com.vian.agent.system.vehicle

import android.car.Car
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder

/**
 * Android 9 使用异步 ServiceConnection。先交给持有方保存实例，再由持有方调用 connect()。
 * 等待期间车况和驾驶限制都保持未知，回调携带实例以便忽略已关闭连接的迟到事件。
 */
@Suppress("DEPRECATION")
internal fun createLegacyCar(
    context: Context,
    onConnected: (Car) -> Unit = {},
    onDisconnected: (Car) -> Unit,
): Car? {
    lateinit var car: Car
    val listener = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) = onConnected(car)
        override fun onServiceDisconnected(name: ComponentName) = onDisconnected(car)
    }
    car = Car.createCar(context, listener) ?: return null
    return car
}
