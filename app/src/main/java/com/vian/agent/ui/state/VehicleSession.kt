package com.vian.agent.ui.state

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.vian.agent.system.vehicle.AndroidVehicleReader
import com.vian.agent.system.vehicle.AdaptiveVehicleReader
import com.vian.agent.system.vehicle.BundledVehicleReader
import com.vian.agent.system.vehicle.VehicleProfiles
import com.vian.agent.system.vehicle.VehiclePropertyAllowlist
import com.vian.agent.system.vehicle.VehicleStatus
import com.vian.agent.system.vehicle.VehicleStatusReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 同一 Activity 共用车机连接。工具按需重新采样，UI 只在前台采样。 */
internal class VehicleSession(context: Context) : AutoCloseable {
    private val app = context.applicationContext
    private val source = AndroidVehicleReader(app)
    private val bundled = BundledVehicleReader.create(app, source)
    val allowlist = VehiclePropertyAllowlist.parseAsset(app)
    val reader = AdaptiveVehicleReader(
        bundled,
        allowlist,
        VehicleProfiles(app.noBackupFilesDir.resolve("vehicle-profile.json")),
        discover = { refresh ->
            val catalog = if (refresh) source.rediscover() else source.discover()
            catalog?.let { bundled.excludeBundled(it) }
        },
        sample = source::sample,
    )
    val statusReader = VehicleStatusReader(reader, allowlist)
    var status by mutableStateOf(VehicleStatus())
    var requestPermissions by mutableStateOf<(() -> Unit)?>(null)

    suspend fun missingPermissions(): List<String> {
        // 缺少车辆属性接口或标准服务只提供示例值时，授权也无法取得真实车况。
        if (!source.hasPropertyServiceApi || source.isDemoVehicle()) return emptyList()
        return allowlist.readable.map { it.permission }.distinct().filter { permission ->
            permission.isNotBlank() && app.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED &&
                runCatching { app.packageManager.getPermissionInfo(permission, 0).protection }
                    .getOrNull() == PermissionInfo.PROTECTION_DANGEROUS
        }
    }

    override fun close() = source.close()
}

@Composable
internal fun rememberVehicleSession(): VehicleSession {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val session = remember(context) { VehicleSession(context) }
    var permissionRevision by remember { mutableStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionRevision++
    }
    DisposableEffect(session) { onDispose { session.close() } }
    LaunchedEffect(session, owner, permissionRevision) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch(Dispatchers.IO) {
                session.reader.report(refresh = true)
                while (true) {
                    session.reader.compareNext()
                    delay(15_000)
                }
            }
            try {
                var previous: List<String>? = null
                while (true) {
                    val (sample, permissions) = withContext(Dispatchers.IO) {
                        session.statusReader.read() to session.missingPermissions()
                    }
                    session.status = sample
                    if (permissions != previous) {
                        session.requestPermissions = if (permissions.isEmpty()) null else {
                            { launcher.launch(permissions.toTypedArray()) }
                        }
                        previous = permissions
                    }
                    delay(1_000)
                }
            } finally {
                session.status = VehicleStatus()
                session.requestPermissions = null
            }
        }
    }
    return session
}
