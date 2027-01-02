package com.vian.agent.runtime

import android.content.Context
import com.vian.agent.core.engine.AgentEngine
import com.vian.agent.core.engine.AgentEvent
import com.vian.agent.core.engine.ContextManager
import com.vian.agent.core.engine.PromptAssembler
import com.vian.agent.core.engine.PromptSections
import com.vian.agent.core.llm.LlmConfig
import com.vian.agent.core.llm.LlmMessage
import com.vian.agent.core.llm.LlmProvider
import com.vian.agent.core.llm.OpenAiCompatibleProvider
import com.vian.agent.core.session.SessionLog
import com.vian.agent.core.skills.AssetSkillLoader
import com.vian.agent.core.skills.SkillDefinition
import com.vian.agent.core.skills.SkillRegistry
import com.vian.agent.core.tools.AskUserChannel
import com.vian.agent.core.tools.AskUserTool
import com.vian.agent.core.tools.FileReadTool
import com.vian.agent.core.tools.ProcessCommandRunner
import com.vian.agent.core.tools.ShellTool
import com.vian.agent.core.tools.SystemInfoTool
import com.vian.agent.core.tools.BrowserActTool
import com.vian.agent.core.tools.BrowserHandoffTool
import com.vian.agent.core.tools.BrowserOpenTool
import com.vian.agent.core.tools.BrowserReadTool
import com.vian.agent.core.tools.BrowserSnapshotTool
import com.vian.agent.core.tools.BrowserTabsTool
import com.vian.agent.core.tools.Tool
import com.vian.agent.core.tools.ToolResult
import com.vian.agent.core.tools.ToolSystem
import com.vian.agent.core.tools.VehicleBasicTool
import com.vian.agent.core.tools.vehicleAdaptationTools
import com.vian.agent.system.vehicle.AdaptiveVehicleReader
import com.vian.agent.core.tools.WebSearchTool
import com.vian.agent.core.web.BingChinaSearchProvider
import com.vian.agent.core.web.CompositeSearchProvider
import com.vian.agent.core.web.DuckDuckGoSearchProvider
import com.vian.agent.core.tools.mcp.McpServerConfig
import com.vian.agent.core.tools.mcp.McpSourceStatus
import com.vian.agent.core.tools.mcp.McpToolSource
import com.vian.agent.core.tools.mcp.StreamableHttpTransport
import com.vian.agent.data.store.LlmConfigStore
import com.vian.agent.data.store.LlmProfileStore
import com.vian.agent.data.store.McpServerStore
import com.vian.agent.runtime.live.VianLiveHub
import com.vian.agent.system.llm.LlmStateMirror
import com.vian.agent.system.AndroidSystemInfoReader
import com.vian.agent.system.vehicle.VehicleReader
import com.vian.agent.system.vehicle.VehiclePropertyAllowlist
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient

/** 运行状态快照：只给描述与掩码，绝不含 apiKey / MCP token 明文。 */
data class RuntimeStatus(
    val llmConfigured: Boolean,
    val llmDescribe: String,
    val skills: List<String>,
    val skippedSkills: List<String>,
    val localTools: List<String>,
    val vehicleReadable: List<String>,
    val vehicleSkipped: List<String>,
    val mcpSources: List<McpSourceStatus>,
    val mcpTools: List<String>,
) {
    val canSend: Boolean get() = llmConfigured
    val blockedReason: String? get() = if (llmConfigured) null else "未配置模型服务"

    companion object {
        val EMPTY = RuntimeStatus(
            llmConfigured = false,
            llmDescribe = "-",
            skills = emptyList(),
            skippedSkills = emptyList(),
            localTools = emptyList(),
            vehicleReadable = emptyList(),
            vehicleSkipped = emptyList(),
            mcpSources = emptyList(),
            mcpTools = emptyList(),
        )
    }
}

/**
 * 组装根：配置 → provider → 工具（本地 + MCP）→ skill → 引擎。
 *
 * 引擎不感知这一层的存在：`send()` 返回的事件流与单元测试、二期 AOC 用的是同一条，
 * 换调用方不需要改引擎（愿景原则五：能力外挂，内核不动）。
 */
class AgentRuntime(
    context: Context,
    private val vehicleReader: VehicleReader,
    private val vehicleAllowlist: VehiclePropertyAllowlist,
) {

    private val appContext = context.applicationContext
    private val llmConfigStore = LlmConfigStore(appContext)
    private val mcpServerStore = McpServerStore(appContext)
    private val liveHub = VianLiveHub.get(appContext)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedLlmConfig: LlmConfig? = null

    private var skillRegistry: SkillRegistry = SkillRegistry.parseAll(AssetSkillLoader(appContext).load())
    private var toolSystem: ToolSystem = ToolSystem()
    private var toolConfirmer: com.vian.agent.core.tools.ToolConfirmer? = null
    private var askUserChannel: AskUserChannel? = null
    private var browserNavigator: com.vian.agent.core.web.BrowserNavigator? = null
    private var driveRestricted: () -> Boolean = { false }

    val sessionDir: File get() = File(appContext.filesDir, "sessions")
    private var mcpStatuses: List<McpSourceStatus> = emptyList()
    private var mcpToolNames: List<String> = emptyList()
    private val promptAssembler = PromptAssembler(PromptSections.defaults())
    private var sessionContext: ContextManager? = null

    init {
        attachLiveHubHooks(
            systemInfoTool = SystemInfoTool(AndroidSystemInfoReader(appContext)),
            vehicleBasicTool = VehicleBasicTool(vehicleAllowlist, vehicleReader),
            webSearchTool = WebSearchTool(
                provider = CompositeSearchProvider(
                    listOf(BingChinaSearchProvider(), DuckDuckGoSearchProvider()),
                ),
            ),
        )
    }

    fun setToolApproval(
        confirmer: com.vian.agent.core.tools.ToolConfirmer?,
        isDriveRestricted: () -> Boolean,
    ) {
        toolConfirmer = confirmer
        driveRestricted = isDriveRestricted
    }

    /** 结构化提问通道：弹窗（非驾驶）或语音（驾驶），由界面层注入。 */
    fun setAskUserChannel(channel: AskUserChannel?) {
        askUserChannel = channel
    }

    /**
     * 浏览器导航通道：由界面层注入。
     *
     * 工具层不碰界面状态——它只发出"打开这个网址"的请求，
     * 切页、排队、加载全由界面层处置。
     */
    fun setBrowserNavigator(navigator: com.vian.agent.core.web.BrowserNavigator?) {
        browserNavigator = navigator
    }

    /** 本地工具 + 已加载的远端工具；进页面与每次发送前都可以再调一次。 */
    suspend fun refresh() {
        cachedLlmConfig = llmConfigStore.current()
        val toolOutputDir = File(appContext.filesDir, "tool-output")
        val systemInfoTool = SystemInfoTool(AndroidSystemInfoReader(appContext))
        val vehicleBasicTool = VehicleBasicTool(vehicleAllowlist, vehicleReader)
        val webSearchTool = WebSearchTool(
            provider = CompositeSearchProvider(
                listOf(BingChinaSearchProvider(), DuckDuckGoSearchProvider()),
            ),
        )
        attachLiveHubHooks(systemInfoTool, vehicleBasicTool, webSearchTool)
        val localTools: List<Tool> = listOf(
            systemInfoTool,
            vehicleBasicTool,
            // shell 只放免确认的只读诊断命令；名单外一律走确认，未注入确认器即拒。
            // pm/cmd/am 等调度器不黑名单：查隐藏模块、启用隐藏功能要靠它们，
            // 车辆硬件动作另有 VehicleHardware 硬禁令兜底。
            ShellTool(
                runner = ProcessCommandRunner(),
                autoCommands = setOf("getprop", "uptime", "date", "dumpsys"),
                askCommands = setOf("settings", "wm"),
                blockedCommands = setOf("rm", "mv", "dd", "reboot"),
                outputDir = toolOutputDir,
            ),
            // 只读分页：读 shell 落盘全文，不重新执行命令，给 shell 减负。
            FileReadTool(listOf(toolOutputDir)),
            // 结构化提问：模型拿不准时问用户，不是危险操作，不经过 Ask 闸。
            AskUserTool(askUserChannel),
            // 联网搜索：必应中国优先、DuckDuckGo 兜底，只读公开信息，免确认。
            webSearchTool,
            // 浏览器协作工具：开页/读正文/交互元素快照/多标签管理/人工接管/按动作分级操作。
            BrowserOpenTool(
                navigator = { browserNavigator },
                isDriveRestricted = { driveRestricted() },
            ),
            BrowserReadTool(),
            BrowserSnapshotTool(),
            BrowserActTool(),
            BrowserTabsTool(),
            BrowserHandoffTool(),
        ) + liveHub.createSkydiveTools() + if (vehicleReader is AdaptiveVehicleReader) {
            vehicleAdaptationTools(vehicleReader::query)
        } else emptyList()
        val registry = SkillRegistry.parseAll(AssetSkillLoader(appContext).load())
        val system = ToolSystem(confirmer = toolConfirmer) { driveRestricted() }
        localTools.forEach(system::register)

        val statuses = mutableListOf<McpSourceStatus>()
        val remoteNames = mutableListOf<String>()
        mcpServerStore.servers().forEach { config ->
            val loaded = McpToolSource(CLIENT_NAME, CLIENT_VERSION) { cfg ->
                StreamableHttpTransport(httpClient, cfg.url, cfg.token)
            }.load(config)
            statuses += loaded.status
            loaded.tools.forEach(system::register)
            remoteNames += loaded.tools.map { it.name }
        }

        skillRegistry = registry
        toolSystem = system
        mcpStatuses = statuses
        mcpToolNames = remoteNames
    }

    suspend fun status(): RuntimeStatus {
        val config = llmConfigStore.current()
        return RuntimeStatus(
            llmConfigured = config?.isUsable == true,
            llmDescribe = config?.describe() ?: "未配置",
            skills = skillRegistry.skills.map { "${it.name}（${it.tools.size} 工具）" },
            skippedSkills = skillRegistry.skipped.map { "${it.source}: ${it.reason}" },
            localTools = toolSystem.all.filterNot { it.category.startsWith("mcp:") }.map { it.name }.distinct(),
            vehicleReadable = vehicleAllowlist.readable.map { it.name },
            vehicleSkipped = vehicleAllowlist.skipped.map { "${it.name}: ${it.reason}" },
            mcpSources = mcpStatuses,
            mcpTools = toolSystem.all.filter { it.category.startsWith("mcp:") }.map { it.name }.distinct(),
        )
    }

    /** 命中的 skill，供界面显示"这一轮走了哪个 skill"。 */
    fun matchedSkill(query: String): SkillDefinition? = skillRegistry.match(query)

    /** 已加载的技能名，语音指令「使用技能 X」按此校验用户点名的技能是否存在。 */
    fun skillNames(): List<String> = skillRegistry.skills.map { it.name }

    fun availableToolNames(): Set<String> = toolSystem.all.map { it.name }.toSet()

    /** 新会话：清掉跨轮历史与工具轨迹，旧日志保留作排查证据。 */
    fun resetSession() {
        sessionContext?.reset()
        sessionContext = null
        SessionLog.rotate(sessionDir)
    }

    suspend fun send(query: String): Flow<AgentEvent> {
        val config = llmConfigStore.current().also { cachedLlmConfig = it }
        if (config?.isUsable != true) {
            return flow { emit(AgentEvent.Failed("未配置模型服务：请先在右侧填入 baseURL 与模型名")) }
        }
        val context = sessionContext ?: ContextManager(
            systemPromptProvider = {
                promptAssembler.assemble(
                    RuntimeEnvironment.snapshot(
                        context = appContext,
                        tools = toolSystem.all,
                        skillSummary = skillRegistry.capabilitySummary(),
                    ),
                )
            },
        ).also {
            // 进程被杀后只恢复最近一轮：知道上一轮发生过什么，不把所有历史搬回来。
            it.restore(SessionLog.readRecent(sessionDir, lastTurns = 1))
            sessionContext = it
        }
        val engine = AgentEngine(
            provider = OpenAiCompatibleProvider(httpClient, config),
            context = context,
            tools = toolSystem,
        )
        val skill = skillRegistry.match(query)
        val subset = skill?.effectiveToolNames(availableToolNames())
        val upstream = engine.run(
            query = query,
            instruction = skill?.prompt?.takeIf { it.isNotBlank() },
            toolNames = subset,
        )
        // 只存正常完成的轮次：Completed 自带本轮工具交换序列，直接落盘。
        return flow {
            upstream.collect { event ->
                if (event is AgentEvent.Completed) {
                    persistTurn(query, event.toolExchange, event.text)
                }
                emit(event)
            }
        }
    }

    private fun persistTurn(query: String, exchange: List<LlmMessage>, answer: String) {
        // IO 上后台线程做，不堵模型事件流；失败只记日志，不让落盘拖垮对话。
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                SessionLog.append(
                    sessionDir,
                    SessionLog.TurnRecord(
                        timestamp = System.currentTimeMillis(),
                        user = query,
                        toolExchange = exchange,
                        assistant = answer,
                    ),
                )
            }
        }
    }

    // ---- 配置写入（界面用） ----

    /** 给设置页回填当前配置；apiKey 是用户自己的凭据，只回到他自己的输入框。 */
    suspend fun llmConfig(): LlmConfig? = llmConfigStore.current().also { cachedLlmConfig = it }

    suspend fun saveLlmConfig(baseUrl: String, model: String, apiKey: String) {
        val existingHeaders = llmConfigStore.current()?.extraHeaders.orEmpty()
        val saved = LlmConfig(
            baseUrl = baseUrl.trim(),
            model = model.trim(),
            apiKey = apiKey.trim(),
            extraHeaders = existingHeaders,
        )
        llmConfigStore.save(saved)
        cachedLlmConfig = saved
        // 界面手改后「当前配置来自哪个档案」的提示失效；档案列表保留
        LlmProfileStore(appContext).saveActiveProfile(null)
        LlmStateMirror(appContext).refresh()
    }

    private fun attachLiveHubHooks(
        systemInfoTool: SystemInfoTool,
        vehicleBasicTool: VehicleBasicTool,
        webSearchTool: WebSearchTool,
    ) {
        liveHub.attachRuntimeHooks(
            llmProviderSource = { currentLlmProvider() },
            vehicleStatusProvider = { executeToolSummary(vehicleBasicTool, buildJsonObject {}) },
            systemInfoProvider = { executeToolSummary(systemInfoTool, buildJsonObject {}) },
            webSearchProvider = { query ->
                executeToolSummary(webSearchTool, buildJsonObject { put("query", query) })
            },
            agentRunner = { task -> runAgentForVoiceBridge(task) },
        )
    }

    private fun currentLlmProvider(): LlmProvider? {
        val config = cachedLlmConfig ?: runCatching {
            runBlocking(Dispatchers.IO) { llmConfigStore.current() }
        }.getOrNull()?.also { cachedLlmConfig = it }
        return config?.takeIf { it.isUsable }?.let { OpenAiCompatibleProvider(httpClient, it) }
    }

    private suspend fun executeToolSummary(tool: Tool, args: JsonObject): String =
        when (val result = tool.execute(args)) {
            is ToolResult.Ok -> result.fields.toString()
            is ToolResult.Rejected -> result.message
            is ToolResult.TimedOut -> "工具 ${tool.name} 执行超时（${result.timeoutMillis}ms）"
            is ToolResult.Error -> "工具 ${tool.name} 执行失败：${result.cause}"
        }

    private suspend fun runAgentForVoiceBridge(task: String): String {
        if (toolSystem.all.isEmpty()) {
            refresh()
        }
        val streamed = StringBuilder()
        var finalReply: String? = null
        var failureMessage: String? = null
        send(task).collect { event ->
            when (event) {
                is AgentEvent.Token -> streamed.append(event.text)
                is AgentEvent.Completed -> finalReply = event.text
                is AgentEvent.Failed -> failureMessage = event.message
                else -> Unit
            }
        }
        return when {
            !finalReply.isNullOrBlank() -> finalReply!!
            !failureMessage.isNullOrBlank() -> "执行失败：$failureMessage"
            streamed.isNotEmpty() -> streamed.toString()
            else -> "已完成处理"
        }
    }

    suspend fun saveMcpServer(id: String, url: String) {
        val trimmedId = id.trim()
        val trimmedUrl = url.trim()
        val current = mcpServerStore.servers()
        val existing = current.firstOrNull { it.id == trimmedId }
        val updated = existing?.copy(url = trimmedUrl)
            ?: McpServerConfig(id = trimmedId, url = trimmedUrl)
        val replaced = current.filterNot { it.id == trimmedId } + updated
        mcpServerStore.save(replaced)
    }

    suspend fun deleteMcpServer(id: String) {
        mcpServerStore.save(mcpServerStore.servers().filterNot { it.id == id })
    }

    suspend fun mcpServers(): List<McpServerConfig> = mcpServerStore.servers()

    private companion object {
        const val CLIENT_NAME = "VianAgent"
        const val CLIENT_VERSION = "0.1.0"
    }
}
