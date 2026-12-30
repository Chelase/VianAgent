package com.vian.agent.system.carplay

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.os.IBinder
import android.os.Messenger
import com.vian.agent.core.carplay.KnownCarPlayReceivers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight, read-only Android `Messenger` IPC probe & lifecycle observer for DiPlay's
 * public `com.shihab.diplay.action.EMBED_MAP` service (Android 11 / API 30+).
 *
 * Strictly Apache-2.0 clean-room Android `ServiceConnection` + `Messenger`:
 * - Checks [PackageManager.resolveService] before ever attempting [Context.bindService].
 * - Never sends guessed/unverified `Message.what` frames and never claims [streamActive] is true
 *   merely because the service bound (honesty invariant: only a verified active-stream signal
 *   may report `STREAM_ACTIVE`).
 * - Fails silently and safely unbinds on missing service, security restrictions, or disconnect.
 */
class DiPlayEmbedMapClient(context: Context) {

    private val appContext: Context = context.applicationContext
    private val lock = Any()

    private val _streamActive = MutableStateFlow(false)
    val streamActive: StateFlow<Boolean> = _streamActive.asStateFlow()

    private val _bound = MutableStateFlow(false)
    val bound: StateFlow<Boolean> = _bound.asStateFlow()

    private var bindRequested: Boolean = false
    private var observingPackage: String? = null
    private var remoteMessenger: Messenger? = null

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val messenger = service?.let { runCatching { Messenger(it) }.getOrNull() }
            synchronized(lock) {
                if (!bindRequested) {
                    return
                }
                remoteMessenger = messenger
                _bound.value = messenger != null
                // Binding only confirms service availability; never fabricate STREAM_ACTIVE.
                _streamActive.value = false
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            synchronized(lock) {
                remoteMessenger = null
                _bound.value = false
                _streamActive.value = false
            }
        }

        override fun onBindingDied(name: ComponentName?) {
            stopObserving()
        }

        override fun onNullBinding(name: ComponentName?) {
            stopObserving()
        }
    }

    fun isSupportedOnDevice(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun isEmbedMapServiceAvailable(packageName: String): Boolean {
        if (!isSupportedOnDevice()) return false
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return false

        val intent = buildEmbedMapIntent(pkg)
        val resolved = runCatching { resolveServiceCompat(appContext.packageManager, intent) }.getOrNull()
        val info = resolved?.serviceInfo ?: return false
        return info.exported && info.enabled
    }

    fun startObserving(packageName: String): Boolean {
        if (!isSupportedOnDevice()) {
            stopObserving()
            return false
        }
        val pkg = packageName.trim()
        if (pkg.isEmpty()) {
            stopObserving()
            return false
        }

        synchronized(lock) {
            if (bindRequested && observingPackage == pkg) {
                return true
            }
        }

        stopObserving()

        if (!isEmbedMapServiceAvailable(pkg)) {
            return false
        }

        val intent = buildEmbedMapIntent(pkg)
        return synchronized(lock) {
            val requested = runCatching {
                appContext.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
            }.getOrDefault(false)

            if (requested) {
                bindRequested = true
                observingPackage = pkg
                true
            } else {
                bindRequested = false
                observingPackage = null
                remoteMessenger = null
                _bound.value = false
                _streamActive.value = false
                false
            }
        }
    }

    fun stopObserving() {
        val shouldUnbind: Boolean
        synchronized(lock) {
            shouldUnbind = bindRequested
            bindRequested = false
            observingPackage = null
            remoteMessenger = null
            _bound.value = false
            _streamActive.value = false
        }
        if (shouldUnbind) {
            runCatching { appContext.unbindService(serviceConnection) }
        }
    }

    private fun buildEmbedMapIntent(packageName: String): Intent =
        Intent(ACTION_EMBED_MAP).setPackage(packageName)

    private fun resolveServiceCompat(pm: PackageManager, intent: Intent): ResolveInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveService(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.resolveService(intent, 0)
        }

    companion object {
        const val ACTION_EMBED_MAP = KnownCarPlayReceivers.DIPLAY_EMBED_MAP_ACTION
    }
}
