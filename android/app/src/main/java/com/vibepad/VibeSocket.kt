package com.vibepad

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Proxy
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

enum class ConnectionState { DISCONNECTED, CONNECTING, CONNECTED, FAILED }

enum class QuickAction(val id: String, val label: String) {
    COPY("copy", "复制"),
    PASTE("paste", "粘贴"),
    SELECT_ALL("select_all", "全选"),
    EXTRACT("extract", "提取"),
    UPLOAD("upload", "上传"),
    ENTER("enter", "回车"),
    BACKSPACE("backspace", "回删");

    companion object {
        val defaultOrder: List<QuickAction> = values().toList()
    }
}

class VibeSocket(context: Context) {
    private val preferences = context.getSharedPreferences("vibepad", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(4, TimeUnit.SECONDS)
        .pingInterval(5, TimeUnit.SECONDS)
        .build()
    private val udpSocket = DatagramSocket()
    private val movementLock = Any()
    private val movementScheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "VibePad mouse motion").apply { isDaemon = true }
    }
    private var movementTask: ScheduledFuture<*>? = null
    // Socket lifecycle and retry decisions run exclusively on the main thread.
    // The motion worker sees one immutable destination for the whole batch.
    private data class MotionTarget(val socket: WebSocket, val udp: InetAddress? = null, val udpScroll: Boolean = false)
    @Volatile private var motionTarget: MotionTarget? = null
    private var socket: WebSocket? = null
    private var reconnectTask: Runnable? = null
    private var appInForeground = false
    private var reconnectTarget = preferences.getString("last_successful_host", null)?.let(::parseComputerAddress)
    private var reconnectAttempt = 0
    private var pingTimestamp: Long? = null
    private val pingTimeout = Runnable { connectionLost("电脑响应超时") }
    private data class PendingPaste(val id: String, val submit: Boolean, val onSuccess: () -> Unit)
    private var pendingPaste: PendingPaste? = null
    private val pasteTimeout = Runnable {
        clearPaste()
        statusMessage = "未收到粘贴确认，请检查电脑"
    }
    private var pendingDx = 0f
    private var pendingDy = 0f
    private var pendingScroll = 0f

    var state by mutableStateOf(ConnectionState.DISCONNECTED)
        private set
    var statusMessage by mutableStateOf("未连接")
        private set
    var savedHost: String = reconnectTarget ?: preferences.getString("host", "").orEmpty()
        private set
    var mouseSensitivity by mutableFloatStateOf(preferences.getFloat("mouse_sensitivity", 1.35f))
        private set
    var scrollSensitivity by mutableFloatStateOf(preferences.getFloat("scroll_sensitivity", 1f))
        private set
    var edgeMotionSpeed by mutableFloatStateOf(preferences.getFloat("edge_motion_speed", 1f))
        private set
    var autoReconnectEnabled by mutableStateOf(preferences.getBoolean("auto_reconnect", true))
        private set
    var uploadSideSwipeEnabled by mutableStateOf(preferences.getBoolean("upload_side_swipe", true))
        private set
    var extractedClipboard by mutableStateOf<String?>(null)
        private set
    var quickActionOrder by mutableStateOf(loadQuickActionOrder())
        private set

    private fun updateMotionTimer() {
        // Keep the 8 ms cadence only while the touchpad is usable. A timer left
        // running in a cached app may otherwise replay missed ticks on resume.
        if (appInForeground && motionTarget != null) {
            if (movementTask == null) {
                movementTask = movementScheduler.scheduleAtFixedRate(::flushRemoteInput, 8, 8, TimeUnit.MILLISECONDS)
            }
        } else {
            movementTask?.cancel(false)
            movementTask = null
            clearPendingInput()
        }
    }

    fun connect(host: String) {
        val normalized = parseComputerAddress(host)
        if (normalized == null) {
            statusMessage = "请填写电脑显示的局域网 IP"
            if (state == ConnectionState.DISCONNECTED) state = ConnectionState.FAILED
            return
        }
        if (normalized == reconnectTarget && state == ConnectionState.CONNECTING && socket != null) return
        savedHost = normalized
        preferences.edit().putString("host", normalized).apply()
        reconnectTarget = normalized
        reconnectAttempt = 0
        startConnection(normalized, automatic = false)
    }

    fun onAppForeground() {
        appInForeground = true
        updateMotionTimer()
        if (!autoReconnectEnabled) return
        val target = reconnectTarget ?: return
        if (state == ConnectionState.CONNECTED) {
            // A socket can still appear open after sleep or a Wi-Fi change.
            val now = SystemClock.elapsedRealtime()
            pingTimestamp = now
            main.removeCallbacks(pingTimeout)
            if (send(JSONObject().put("type", "ping").put("timestamp", now))) {
                main.postDelayed(pingTimeout, 2500)
            }
        } else if (socket == null) {
            reconnectAttempt = 0
            startConnection(target, automatic = true)
        }
    }

    fun onAppBackground() {
        appInForeground = false
        updateMotionTimer()
        cancelReconnect()
        cancelPing()
    }

    fun updateAutoReconnect(enabled: Boolean) {
        autoReconnectEnabled = enabled
        preferences.edit().putBoolean("auto_reconnect", enabled).apply()
        if (!enabled) {
            cancelReconnect()
            cancelPing()
        } else if (appInForeground) onAppForeground()
    }

    fun updateQuickActionOrder(order: List<QuickAction>) {
        if (order.size != QuickAction.defaultOrder.size || order.toSet() != QuickAction.defaultOrder.toSet()) return
        quickActionOrder = order.toList()
        preferences.edit().putString("quick_action_order", order.joinToString(",") { it.id }).apply()
    }

    fun updateUploadSideSwipe(enabled: Boolean) {
        uploadSideSwipeEnabled = enabled
        preferences.edit().putBoolean("upload_side_swipe", enabled).apply()
    }

    private fun startConnection(host: String, automatic: Boolean) {
        cancelReconnect()
        clearSession()?.cancel()
        update(ConnectionState.CONNECTING, if (automatic) "正在重连 $host" else "正在连接 $host")
        val request = Request.Builder().url("ws://$host:8765/vibepad/").build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            // Recheck identity *after* posting. An older callback can arrive while
            // the user is already scanning or connecting to a different computer.
            private fun ifCurrent(webSocket: WebSocket, action: () -> Unit) {
                main.post { if (socket === webSocket) action() }
            }

            override fun onOpen(webSocket: WebSocket, response: Response) = ifCurrent(webSocket) {
                motionTarget = MotionTarget(webSocket)
                updateMotionTimer()
                reconnectAttempt = 0
                preferences.edit().putString("last_successful_host", host).apply()
                update(ConnectionState.CONNECTED, "已连接：$host")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val json = runCatching { JSONObject(text) }.getOrNull() ?: return
                ifCurrent(webSocket) { handleMessage(json, webSocket, host) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = ifCurrent(webSocket) {
                val reason = when (t) {
                    is ConnectException -> "请检查电脑端是否已启动"
                    is SocketTimeoutException -> "连接超时，请检查 IP 和网络"
                    else -> "连接中断，请检查同一局域网"
                }
                connectionLost(reason)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                ifCurrent(webSocket) {
                    if (code == 4001) {
                        // Another phone has control. Never start a reconnect battle.
                        clearSession()
                        reconnectTarget = null
                        preferences.edit().remove("last_successful_host").apply()
                        update(ConnectionState.DISCONNECTED, "连接已被接管，请手动连接")
                    } else {
                        connectionLost("电脑端已断开", cancel = false)
                    }
                }
            }
        })
    }

    private fun clearSession(): WebSocket? {
        val previous = socket
        socket = null
        motionTarget = null
        updateMotionTimer()
        clearPaste()
        cancelPing()
        return previous
    }

    private fun cancelPing() {
        main.removeCallbacks(pingTimeout)
        pingTimestamp = null
    }

    private fun clearPaste() {
        main.removeCallbacks(pasteTimeout)
        pendingPaste = null
    }

    fun paste(text: String, submitAfterPaste: Boolean = false, onSuccess: () -> Unit): Boolean {
        if (text.isBlank() || pendingPaste != null) return false
        val requestId = UUID.randomUUID().toString()
        if (!send(JSONObject().put("type", "paste_text").put("requestId", requestId).put("text", text))) return false
        pendingPaste = PendingPaste(requestId, submitAfterPaste, onSuccess)
        statusMessage = "等待电脑确认粘贴"
        main.postDelayed(pasteTimeout, 5000)
        return true
    }

    fun key(key: String, action: String) = send(JSONObject().put("type", "key").put("key", key).put("action", action))

    fun moveMouse(dx: Float, dy: Float) {
        if (movementTask == null) return
        synchronized(movementLock) {
            pendingDx += dx * mouseSensitivity
            pendingDy += dy * mouseSensitivity
        }
    }

    fun updateMouseSensitivity(value: Float) {
        mouseSensitivity = value.coerceIn(0.5f, 3f)
        preferences.edit().putFloat("mouse_sensitivity", mouseSensitivity).apply()
    }

    fun updateScrollSensitivity(value: Float) {
        scrollSensitivity = value.coerceIn(0.5f, 3f)
        preferences.edit().putFloat("scroll_sensitivity", scrollSensitivity).apply()
    }

    fun updateEdgeMotionSpeed(value: Float) {
        edgeMotionSpeed = value.coerceIn(0.5f, 3f)
        preferences.edit().putFloat("edge_motion_speed", edgeMotionSpeed).apply()
    }

    private fun connectionLost(reason: String, cancel: Boolean = true) {
        val previous = clearSession()
        if (cancel) previous?.cancel()
        val host = reconnectTarget
        val delays = longArrayOf(1_000, 2_000, 5_000, 10_000)
        if (!autoReconnectEnabled || !appInForeground || host == null || reconnectAttempt >= delays.size) {
            update(ConnectionState.FAILED, reason)
            return
        }
        val attempt = reconnectAttempt++
        update(ConnectionState.CONNECTING, "正在重连（${attempt + 1}/${delays.size}）")
        val retry = Runnable {
            reconnectTask = null
            startConnection(host, automatic = true)
        }
        reconnectTask = retry
        main.postDelayed(retry, delays[attempt])
    }

    private fun cancelReconnect() {
        val retry = reconnectTask ?: return
        main.removeCallbacks(retry)
        reconnectTask = null
        update(ConnectionState.DISCONNECTED, "未连接")
    }

    fun mouseButton(button: String, action: String) =
        send(JSONObject().put("type", "mouse_button").put("button", button).put("action", action))

    fun scroll(delta: Int) {
        if (movementTask == null || delta == 0) return
        synchronized(movementLock) {
            pendingScroll = (pendingScroll + delta * scrollSensitivity).coerceIn(-1200f, 1200f)
        }
    }

    fun clipboard(action: String) = send(JSONObject().put("type", "clipboard").put("action", action))

    fun consumeExtractedClipboard() {
        extractedClipboard = null
    }

    fun dispose() {
        cancelReconnect()
        clearSession()?.close(1000, "user disconnected")
        update(ConnectionState.DISCONNECTED, "未连接")
        movementScheduler.shutdownNow()
        udpSocket.close()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    private fun loadQuickActionOrder(): List<QuickAction> {
        val saved = preferences.getString("quick_action_order", null) ?: return QuickAction.defaultOrder
        val byId = QuickAction.values().associateBy { it.id }
        val parsed = saved.split(',').mapNotNull(byId::get)
        return if (parsed.size == QuickAction.defaultOrder.size && parsed.toSet() == QuickAction.defaultOrder.toSet()) parsed else QuickAction.defaultOrder
    }

    private fun send(payload: JSONObject): Boolean {
        if (state != ConnectionState.CONNECTED) return false
        if (socket?.send(payload.toString()) == true) return true
        connectionLost("发送失败，请重新连接")
        return false
    }

    private fun flushRemoteInput() {
        val target = motionTarget ?: return
        val input = synchronized(movementLock) {
            if (motionTarget !== target) return
            val scroll = pendingScroll.toInt()
            if (pendingDx == 0f && pendingDy == 0f && scroll == 0) return
            val result = Triple(pendingDx, pendingDy, scroll)
            pendingDx = 0f
            pendingDy = 0f
            pendingScroll -= scroll
            result
        }
        if (input.first != 0f || input.second != 0f) {
            target.udp?.let { destination ->
                val packetBytes = ByteBuffer.allocate(8)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putFloat(input.first)
                    .putFloat(input.second)
                    .array()
                runCatching { udpSocket.send(DatagramPacket(packetBytes, packetBytes.size, destination, 8767)) }
            }
            // The Agent ignores the fallback while it is receiving UDP motion.
            val payload = JSONObject()
                .put("type", "mouse_move")
                .put("dx", input.first)
                .put("dy", input.second)
            target.socket.send(payload.toString())
        }
        if (input.third != 0) {
            if (target.udpScroll) {
                target.udp?.let { destination ->
                    val packetBytes = ByteBuffer.allocate(5)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .put(1)
                        .putInt(input.third)
                        .array()
                    runCatching { udpSocket.send(DatagramPacket(packetBytes, packetBytes.size, destination, 8767)) }
                }
            }
            // UDP scrolling may become unavailable independently of movement.
            target.socket.send(JSONObject().put("type", "mouse_scroll").put("delta", input.third).toString())
        }
    }

    private fun clearPendingInput() = synchronized(movementLock) {
        pendingDx = 0f
        pendingDy = 0f
        pendingScroll = 0f
    }

    private fun handleMessage(json: JSONObject, webSocket: WebSocket, host: String) {
        when (json.optString("type")) {
            "pong" -> if (pingTimestamp == json.optLong("timestamp")) cancelPing()
            "paste_result" -> {
                val request = pendingPaste ?: return
                if (request.id != json.optString("requestId")) return
                clearPaste()
                if (!json.optBoolean("success")) {
                    statusMessage = "粘贴失败"
                    return
                }
                request.onSuccess()
                if (request.submit && !key("ENTER", "press")) return
                statusMessage = if (request.submit) "已上传并回车" else "已粘贴到电脑"
            }
            "udp_ready" -> {
                val address = InetAddress.getByName(host) // validated numeric IPv4, no DNS
                motionTarget = MotionTarget(webSocket, address, json.optBoolean("scroll", false))
            }
            "clipboard_result" -> {
                if (json.optBoolean("hasText", false)) extractedClipboard = json.optString("text")
                else statusMessage = "电脑剪贴板没有文字"
            }
            "error" -> {
                clearPaste()
                statusMessage = "错误：${json.optString("message")}"
            }
        }
    }

    private fun update(nextState: ConnectionState, text: String) {
        state = nextState
        statusMessage = text
    }
}
