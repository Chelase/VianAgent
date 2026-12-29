package com.vian.agent.core.update

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** 检查更新的动作抽象；单测灌假实现，不打网络。 */
interface UpdateChecker {
    suspend fun check(): UpdateOutcome
}

/**
 * 拉官方 Release 里的 `vian-update.json` 并判定。
 *
 * 用 `releases/latest/download/…` 这个固定别名，而不是 Releases API：
 * API 匿名限 60 次/小时还要处理认证与分页，一个静态文件最不容易坏。
 * 当前版本号由构造参数注入（Android 侧读 PackageInfo），这样纯逻辑能离线单测。
 */
class HttpUpdateChecker(
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build(),
    private val manifestUrl: String = MANIFEST_URL,
    private val localVersionCode: () -> Int,
) : UpdateChecker {

    override suspend fun check(): UpdateOutcome = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(manifestUrl).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resume(UpdateOutcome.Failed(UpdateFailure.NETWORK))
            }

            override fun onResponse(call: Call, response: Response) {
                val outcome = try {
                    response.use(::decide)
                } catch (_: IOException) {
                    UpdateOutcome.Failed(UpdateFailure.NETWORK)
                }
                continuation.resume(outcome)
            }
        })
    }

    private fun decide(response: Response): UpdateOutcome {
        val badManifest = UpdateOutcome.Failed(UpdateFailure.BAD_MANIFEST)
        if (response.code == 404) return badManifest
        if (!response.isSuccessful) return UpdateOutcome.Failed(UpdateFailure.NETWORK)
        val body = response.body ?: return badManifest
        // 认证门户可能返回大页面。限制解压后的实际字节数，兼容没有 Content-Length 的响应。
        if (body.source().request(MAX_MANIFEST_BYTES + 1)) return badManifest
        val manifest = UpdateDecision.parse(body.string()) ?: return badManifest
        return UpdateDecision.decide(localVersionCode(), manifest)
    }

    companion object {
        private const val MAX_MANIFEST_BYTES = 64 * 1024L
        const val MANIFEST_URL = "https://github.com/Chelase/VianAgent/releases/latest/download/vian-update.json"
    }
}
