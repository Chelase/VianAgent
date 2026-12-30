package com.vian.agent.system.carplay

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import com.vian.agent.core.carplay.CapabilitySupport
import com.vian.agent.core.carplay.CarPlayCapabilities
import com.vian.agent.core.carplay.CarPlayLaunchFailure
import com.vian.agent.core.carplay.CarPlayLaunchOutcome
import com.vian.agent.core.carplay.CarPlayReceiverInfo
import com.vian.agent.core.carplay.CarPlayReceiverSpec
import com.vian.agent.core.carplay.CarPlaySelector
import com.vian.agent.core.carplay.KnownCarPlayReceivers
import com.vian.agent.core.carplay.ReceiverInstallState

/**
 * Read-only Android hardware capability probe, receiver discovery, and safe standard-Intent
 * launcher for external CarPlay receivers (DiPlay, AutoKit, or user-configured OEM packages).
 *
 * Strictly zero sideloading, zero private/hidden APIs, and honest [CapabilitySupport.UNKNOWN]
 * fallback whenever system services or permissions restrict a probe.
 */
class CarPlayEnvironmentReader(context: Context) {

    private val appContext: Context = context.applicationContext

    fun probeCapabilities(): CarPlayCapabilities {
        val pm = appContext.packageManager
        val usbHost = probeFeature(pm, PackageManager.FEATURE_USB_HOST)
        val bluetooth = probeFeature(pm, PackageManager.FEATURE_BLUETOOTH)
        val wifi = probeFeature(pm, PackageManager.FEATURE_WIFI)
        val wifi5Ghz = probeWifi5Ghz(wifi)
        val embedMapSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

        return CarPlayCapabilities(
            usbHost = usbHost,
            bluetooth = bluetooth,
            wifi = wifi,
            wifi5Ghz = wifi5Ghz,
            embedMapSupported = embedMapSupported,
        )
    }

    fun probeReceiverState(packageName: String): ReceiverInstallState {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return ReceiverInstallState.NOT_INSTALLED

        val pm = appContext.packageManager
        val appInfo = try {
            getApplicationInfoCompat(pm, pkg)
        } catch (_: PackageManager.NameNotFoundException) {
            return ReceiverInstallState.NOT_INSTALLED
        } catch (_: Throwable) {
            return ReceiverInstallState.NOT_INSTALLED
        }

        if (!appInfo.enabled) {
            return ReceiverInstallState.DISABLED
        }

        val launchIntent = runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull()
        return if (launchIntent != null) {
            ReceiverInstallState.READY
        } else {
            ReceiverInstallState.LAUNCH_UNAVAILABLE
        }
    }

    fun probeReceiver(spec: CarPlayReceiverSpec): CarPlayReceiverInfo =
        CarPlayReceiverInfo(
            spec = spec,
            state = probeReceiverState(spec.packageName),
        )

    fun probeAppLabel(packageName: String): String? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        val pm = appContext.packageManager
        return runCatching {
            val info = getApplicationInfoCompat(pm, pkg)
            pm.getApplicationLabel(info).toString().trim().takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    fun probeAllReceivers(customPackage: String = ""): List<CarPlayReceiverInfo> {
        val knownStatuses = KnownCarPlayReceivers.ALL.map { spec -> probeReceiver(spec) }
        val trimmedCustom = customPackage.trim()
        if (trimmedCustom.isEmpty() || KnownCarPlayReceivers.findByPackage(trimmedCustom) != null) {
            return CarPlaySelector.buildCandidateList(
                knownStatuses = knownStatuses,
                customPackage = trimmedCustom,
                customStatus = null,
            )
        }
        val customState = probeReceiverState(trimmedCustom)
        val customLabel = if (customState != ReceiverInstallState.NOT_INSTALLED) {
            probeAppLabel(trimmedCustom)
        } else {
            null
        }
        return CarPlaySelector.buildCandidateList(
            knownStatuses = knownStatuses,
            customPackage = trimmedCustom,
            customStatus = customState,
            customDisplayName = customLabel,
        )
    }

    /**
     * Safely launches an already-installed external CarPlay receiver via standard
     * [PackageManager.getLaunchIntentForPackage] + [Intent.FLAG_ACTIVITY_NEW_TASK].
     */
    fun launchReceiver(
        receiver: CarPlayReceiverInfo,
        driveRestricted: Boolean = false,
    ): CarPlayLaunchOutcome {
        val pkg = receiver.spec.packageName.trim()
        val displayName = receiver.spec.displayName.ifBlank { pkg }
        if (pkg.isEmpty()) {
            return CarPlayLaunchOutcome.Failed(
                reason = CarPlayLaunchFailure.NO_RECEIVER_SELECTED,
                detail = "未选择有效的 CarPlay 接收端包名",
            )
        }

        when (probeReceiverState(pkg)) {
            ReceiverInstallState.NOT_INSTALLED -> return CarPlayLaunchOutcome.Failed(
                reason = CarPlayLaunchFailure.NOT_INSTALLED,
                detail = "未安装 $displayName（$pkg）",
            )

            ReceiverInstallState.DISABLED -> return CarPlayLaunchOutcome.Failed(
                reason = CarPlayLaunchFailure.DISABLED,
                detail = "$displayName 已被系统禁用，请先在系统应用管理中启用",
            )

            ReceiverInstallState.LAUNCH_UNAVAILABLE -> return CarPlayLaunchOutcome.Failed(
                reason = CarPlayLaunchFailure.NO_LAUNCH_INTENT,
                detail = "$displayName 未提供可启动的主界面入口",
            )

            ReceiverInstallState.READY -> Unit
        }

        if (driveRestricted) {
            return CarPlayLaunchOutcome.Failed(
                reason = CarPlayLaunchFailure.DRIVE_RESTRICTED,
                detail = "当前处于行驶受限状态，请停车后再打开 $displayName",
            )
        }

        val launchIntent = runCatching {
            appContext.packageManager.getLaunchIntentForPackage(pkg)
        }.getOrNull()?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return CarPlayLaunchOutcome.Failed(
            reason = CarPlayLaunchFailure.NO_LAUNCH_INTENT,
            detail = "系统未返回 $displayName 的启动 Intent",
        )

        return try {
            appContext.startActivity(launchIntent)
            CarPlayLaunchOutcome.Launched(
                packageName = pkg,
                displayName = displayName,
            )
        } catch (e: ActivityNotFoundException) {
            CarPlayLaunchOutcome.Failed(
                reason = CarPlayLaunchFailure.NO_LAUNCH_INTENT,
                detail = e.message ?: "未找到 $displayName 的可启动页面",
            )
        } catch (t: Throwable) {
            CarPlayLaunchOutcome.Failed(
                reason = CarPlayLaunchFailure.SYSTEM_ERROR,
                detail = t.message ?: "系统拒绝拉起 $displayName（${t.javaClass.simpleName}）",
            )
        }
    }

    private fun probeFeature(pm: PackageManager, feature: String): CapabilitySupport =
        runCatching {
            if (pm.hasSystemFeature(feature)) {
                CapabilitySupport.SUPPORTED
            } else {
                CapabilitySupport.UNSUPPORTED
            }
        }.getOrDefault(CapabilitySupport.UNKNOWN)

    private fun probeWifi5Ghz(wifiSupport: CapabilitySupport): CapabilitySupport {
        if (wifiSupport == CapabilitySupport.UNSUPPORTED) {
            return CapabilitySupport.UNSUPPORTED
        }
        return runCatching {
            val wifiManager = appContext.getSystemService(WifiManager::class.java)
                ?: return CapabilitySupport.UNKNOWN
            if (wifiManager.is5GHzBandSupported) {
                CapabilitySupport.SUPPORTED
            } else {
                CapabilitySupport.UNSUPPORTED
            }
        }.getOrDefault(CapabilitySupport.UNKNOWN)
    }

    private fun getApplicationInfoCompat(pm: PackageManager, pkg: String): ApplicationInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(pkg, 0)
        }
}
