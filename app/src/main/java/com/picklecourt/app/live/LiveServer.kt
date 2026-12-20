package com.picklecourt.app.live

import android.content.Context
import com.google.gson.Gson
import com.picklecourt.app.data.repository.PickleRepository
import com.picklecourt.app.engine.CourtStatus
import com.picklecourt.app.engine.Team
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import kotlin.concurrent.thread

// ---------------- What the web page receives ----------------

data class LiveTeam(val names: List<String>, val score: Int, val serving: Boolean)

data class LiveCourt(
    val name: String,
    val status: String,
    val format: String? = null,
    val scoreCall: String? = null,
    val serverName: String? = null,
    val serverNumber: Int? = null,
    val serverSide: String? = null,
    val target: Int? = null,
    val winner: String? = null,
    val gamePoint: String? = null,
    val teamA: LiveTeam? = null,
    val teamB: LiveTeam? = null
)

data class LiveQueued(
    val pos: Int,
    val name: String,
    val nextUp: Boolean,
    val sittingOut: Boolean,
    val partner: String?
)

data class LiveSnapshot(
    val updatedAt: Long,
    val courts: List<LiveCourt>,
    val queue: List<LiveQueued>,
    val waiting: Int,
    val sittingOut: Int
)

data class LanAddress(val iface: String, val ip: String) {
    val label: String
        get() = when {
            iface.startsWith("wlan0") -> "Wi-Fi"
            iface.startsWith("ap") || iface.startsWith("swlan") || iface.startsWith("wlan1") -> "Hotspot"
            iface.startsWith("eth") -> "Ethernet"
            else -> iface
        }
}

/**
 * A tiny read-only web server for the local network (same Wi-Fi or this phone's hotspot).
 * GET /           -> live scoreboard page (assets/live.html)
 * GET /api/state  -> current courts + queue as JSON
 */
class LiveServer(
    private val context: Context,
    private val repo: PickleRepository,
    private val scope: CoroutineScope
) {
    private val gson = Gson()

    @Volatile
    private var snapshotJson: String = "{\"courts\":[],\"queue\":[]}"

    private var page: ByteArray = ByteArray(0)
    private var serverSocket: ServerSocket? = null
    private var collectJob: Job? = null
    private val pool = Executors.newFixedThreadPool(4) { r -> Thread(r, "live-http").apply { isDaemon = true } }

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _port = MutableStateFlow(0)
    val port: StateFlow<Int> = _port.asStateFlow()

    @Synchronized
    fun start(): Boolean {
        if (_running.value) return true
        if (page.isEmpty()) {
            page = context.assets.open("live.html").use { it.readBytes() }
        }
        var socket: ServerSocket? = null
        for (p in 8080..8090) {
            try {
                socket = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(p))
                }
                break
            } catch (_: Exception) {
                socket = null
            }
        }
        val ss = socket ?: return false
        serverSocket = ss
        _port.value = ss.localPort

        collectJob = scope.launch {
            combine(repo.courts, repo.activeMatches, repo.queue) { courts, matches, queue ->
                buildSnapshot(courts, matches, queue)
            }.collect { snapshotJson = gson.toJson(it) }
        }

        thread(name = "live-accept", isDaemon = true) {
            while (!ss.isClosed) {
                try {
                    val client = ss.accept()
                    pool.execute { handle(client) }
                } catch (_: Exception) {
                    // socket closed or transient error
                }
            }
        }
        _running.value = true
        return true
    }

    @Synchronized
    fun stop() {
        collectJob?.cancel()
        collectJob = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        _running.value = false
        _port.value = 0
    }

    private fun handle(socket: Socket) {
        try {
            socket.use { s ->
                s.soTimeout = 5000
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                val requestLine = reader.readLine() ?: return
                while (true) {
                    val header = reader.readLine()
                    if (header.isNullOrEmpty()) break
                }
                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0) ?: "GET"
                val path = (parts.getOrNull(1) ?: "/").substringBefore('?')

                val (status, type, body) = when {
                    method != "GET" && method != "HEAD" ->
                        Triple("405 Method Not Allowed", "text/plain", "Read-only".toByteArray())
                    path == "/api/state" ->
                        Triple("200 OK", "application/json; charset=utf-8", snapshotJson.toByteArray(Charsets.UTF_8))
                    path == "/" || path == "/index.html" ->
                        Triple("200 OK", "text/html; charset=utf-8", page)
                    else ->
                        Triple("404 Not Found", "text/plain", "Not found".toByteArray())
                }
                val out = s.getOutputStream()
                val head = "HTTP/1.1 $status\r\n" +
                    "Content-Type: $type\r\n" +
                    "Content-Length: ${body.size}\r\n" +
                    "Cache-Control: no-store\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(head.toByteArray())
                if (method != "HEAD") out.write(body)
                out.flush()
            }
        } catch (_: Exception) {
        }
    }

    private fun buildSnapshot(
        courts: List<com.picklecourt.app.data.db.CourtEntity>,
        matches: List<com.picklecourt.app.data.db.ActiveMatchEntity>,
        queue: List<com.picklecourt.app.data.db.QueuedPlayer>
    ): LiveSnapshot {
        val byCourt = matches.associateBy { it.courtId }
        val liveCourts = courts.map { court ->
            val st = byCourt[court.id]?.session?.state
            if (st == null) {
                LiveCourt(name = court.name, status = CourtStatus.EMPTY.name)
            } else {
                fun team(t: Team) = LiveTeam(
                    names = st.team(t).players.map { it.name },
                    score = st.team(t).score,
                    serving = !st.isFinished && st.servingTeam == t
                )
                LiveCourt(
                    name = court.name,
                    status = st.courtStatus.name,
                    format = if (st.isDoubles) "Doubles" else "Singles",
                    scoreCall = st.scoreCall,
                    serverName = st.server?.name,
                    serverNumber = if (st.isDoubles) st.serverNumber else null,
                    serverSide = st.serverSide?.name?.lowercase(),
                    target = st.targetScore,
                    winner = st.winner?.name,
                    gamePoint = st.gamePointTeam?.name,
                    teamA = team(Team.A),
                    teamB = team(Team.B)
                )
            }
        }

        val partners = mutableMapOf<Long, String>()
        queue.filter { it.entry.groupTag != null }.groupBy { it.entry.groupTag }.values.forEach { g ->
            if (g.size >= 2) {
                partners[g[0].player.id] = g[1].player.name
                partners[g[1].player.id] = g[0].player.name
            }
        }
        var pos = 0
        val liveQueue = queue.map { q ->
            val sitting = q.entry.isPaused
            LiveQueued(
                pos = if (sitting) 0 else ++pos,
                name = q.player.name,
                nextUp = q.entry.isNextUp,
                sittingOut = sitting,
                partner = partners[q.player.id]
            )
        }
        return LiveSnapshot(
            updatedAt = System.currentTimeMillis(),
            courts = liveCourts,
            queue = liveQueue,
            waiting = liveQueue.count { !it.sittingOut },
            sittingOut = liveQueue.count { it.sittingOut }
        )
    }

    companion object {
        /** IPv4 addresses other phones on the same Wi-Fi / hotspot can reach. Wi-Fi first. */
        fun lanAddresses(): List<LanAddress> = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { ni ->
                    ni.inetAddresses.toList()
                        .filterIsInstance<Inet4Address>()
                        .filter { it.isSiteLocalAddress }
                        .map { LanAddress(ni.name, it.hostAddress ?: "") }
                }
                .filter { it.ip.isNotEmpty() && !it.iface.startsWith("rmnet") && !it.iface.startsWith("ccmni") }
                .sortedBy { if (it.label == "Wi-Fi") 0 else if (it.label == "Hotspot") 1 else 2 }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
