package com.picklecourt.app.live

import android.content.Context
import com.google.gson.Gson
import com.picklecourt.app.data.repository.PickleRepository
import com.picklecourt.app.engine.CourtSide
import com.picklecourt.app.engine.CourtStatus
import com.picklecourt.app.engine.EngineResult
import com.picklecourt.app.engine.MatchFormat
import com.picklecourt.app.engine.MatchSession
import com.picklecourt.app.engine.PickleballScoringEngine
import com.picklecourt.app.engine.RallyEvent
import com.picklecourt.app.engine.RotationMode
import com.picklecourt.app.engine.Team
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.concurrent.thread

// ---------------- What the web page receives ----------------

data class LiveTeam(
    val names: List<String>,
    val score: Int,
    val serving: Boolean,
    val right: String? = null,
    val left: String? = null,
    /** "right" / "left" when this team is serving, else null. */
    val serveFrom: String? = null
)

data class LiveCourt(
    val id: Long,
    val name: String,
    val status: String,
    val doubles: Boolean? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val endsSwapped: Boolean = false,
    val midpointScore: Int? = null,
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
    val defaultRotation: String,
    val rotations: List<LiveRotation>,
    val courts: List<LiveCourt>,
    val queue: List<LiveQueued>,
    val waiting: Int,
    val sittingOut: Int
)

data class LiveRotation(val id: String, val label: String, val description: String)

/** Body of POST /api/action from a scorer phone. */
data class ActionRequest(
    val pin: String? = null,
    val courtId: Long? = null,
    val action: String? = null,
    val team: String? = null,
    val mode: String? = null,
    val doubles: Boolean? = null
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
 * GET  /            -> live scoreboard page (assets/live.html), view-only
 * GET  /score       -> court scorer page (assets/score.html), needs the scorer PIN
 * GET  /api/state   -> current courts + queue as JSON
 * POST /api/action  -> scorer action (point, side out, undo, ...), needs the scorer PIN
 * The host phone's database is the single source of truth; every action is applied
 * atomically to the latest saved score.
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
    private var scorerPage: ByteArray = ByteArray(0)
    private val failedPins = ConcurrentHashMap<String, Int>()

    private val _pin = MutableStateFlow(newPin())
    /** 4-digit PIN scorers must enter. Viewers don't need it. */
    val pin: StateFlow<String> = _pin.asStateFlow()

    fun regeneratePin() {
        _pin.value = newPin()
        failedPins.clear()
    }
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
            scorerPage = context.assets.open("score.html").use { it.readBytes() }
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
            combine(repo.courts, repo.activeMatches, repo.queue, repo.settings) { courts, matches, queue, settings ->
                buildSnapshot(courts, matches, queue, settings.defaultRotation)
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
                var contentLength = 0
                while (true) {
                    val header = reader.readLine()
                    if (header.isNullOrEmpty()) break
                    if (header.startsWith("Content-Length:", ignoreCase = true)) {
                        contentLength = header.substringAfter(':').trim().toIntOrNull() ?: 0
                    }
                }
                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0) ?: "GET"
                val path = (parts.getOrNull(1) ?: "/").substringBefore('?')
                val client = s.inetAddress?.hostAddress ?: "?"

                val (status, type, body) = when {
                    method == "POST" && path == "/api/action" -> {
                        val len = contentLength.coerceIn(0, 8192)
                        val buf = CharArray(len)
                        var read = 0
                        while (read < len) {
                            val n = reader.read(buf, read, len - read)
                            if (n < 0) break
                            read += n
                        }
                        val reply = handleAction(String(buf, 0, read), client)
                        Triple("200 OK", "application/json; charset=utf-8", reply.toByteArray(Charsets.UTF_8))
                    }
                    method != "GET" && method != "HEAD" ->
                        Triple("405 Method Not Allowed", "text/plain", "Not allowed".toByteArray())
                    path == "/score" || path == "/score.html" ->
                        Triple("200 OK", "text/html; charset=utf-8", scorerPage)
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

    private fun handleAction(json: String, client: String): String {
        val req = try {
            gson.fromJson(json, ActionRequest::class.java)
        } catch (_: Exception) {
            null
        } ?: return reply(false, "Bad request")

        val fails = failedPins[client] ?: 0
        if (fails >= 8) return reply(false, "Too many wrong PINs. Ask the host for the scorer PIN, then reload.")
        if (req.pin == null || req.pin != _pin.value) {
            failedPins[client] = fails + 1
            return reply(false, "WRONG_PIN")
        }
        failedPins.remove(client)
        if (req.action == "CHECK_PIN") return reply(true)

        val courtId = req.courtId ?: return reply(false, "Pick a court first")
        return try {
            runBlocking { applyAction(courtId, req) }
        } catch (e: Exception) {
            reply(false, e.message ?: "Something went wrong")
        }
    }

    private suspend fun applyAction(courtId: Long, req: ActionRequest): String {
        val E = PickleballScoringEngine
        fun plain(f: (MatchSession) -> MatchSession): (MatchSession) -> Pair<MatchSession, Set<RallyEvent>> =
            { sess -> f(sess) to emptySet() }
        fun rally(f: (MatchSession) -> EngineResult): (MatchSession) -> Pair<MatchSession, Set<RallyEvent>> =
            { sess -> f(sess).let { r -> r.session to r.events } }

        val block: ((MatchSession) -> Pair<MatchSession, Set<RallyEvent>>)? = when (req.action) {
            "POINT" -> rally { E.servingTeamWinsRally(it) }
            "FAULT" -> rally { E.receivingTeamWinsRally(it) }
            "UNDO" -> plain { E.undo(it) }
            "REDO" -> plain { E.redo(it) }
            "ENDS" -> plain { E.switchEnds(it) }
            "SIDES" -> {
                val team = if (req.team == "B") Team.B else Team.A
                plain { E.switchCourtSides(it, team) }
            }
            else -> null
        }
        if (block != null) {
            val result = repo.mutateMatch(courtId, block) ?: return reply(false, "No match on this court right now")
            return reply(true, events = result.second.map { it.name })
        }
        return when (req.action) {
            "ROTATE" -> {
                val mode = RotationMode.fromName(req.mode)
                if (repo.completeMatch(courtId, mode)) reply(true) else reply(false, "The match isn't finished yet")
            }
            "SEND_NEXT" -> {
                val format = if (req.doubles == false) MatchFormat.SINGLES else MatchFormat.DOUBLES
                if (repo.sendToCourt(courtId, format)) reply(true)
                else reply(false, "Need ${if (format == MatchFormat.DOUBLES) 4 else 2} players ready in the queue")
            }
            else -> reply(false, "Unknown action")
        }
    }

    private fun reply(ok: Boolean, error: String? = null, events: List<String> = emptyList()): String =
        gson.toJson(mapOf("ok" to ok, "error" to error, "events" to events))

    private fun buildSnapshot(
        courts: List<com.picklecourt.app.data.db.CourtEntity>,
        matches: List<com.picklecourt.app.data.db.ActiveMatchEntity>,
        queue: List<com.picklecourt.app.data.db.QueuedPlayer>,
        defaultRotation: String
    ): LiveSnapshot {
        val byCourt = matches.associateBy { it.courtId }
        val liveCourts = courts.map { court ->
            val st = byCourt[court.id]?.session?.state
            val sess = byCourt[court.id]?.session
            if (st == null || sess == null) {
                LiveCourt(id = court.id, name = court.name, status = CourtStatus.EMPTY.name)
            } else {
                fun team(t: Team): LiveTeam {
                    val ts = st.team(t)
                    val serving = !st.isFinished && st.servingTeam == t
                    val right: String?
                    val left: String?
                    if (st.isDoubles) {
                        right = ts.right?.name
                        left = ts.left?.name
                    } else {
                        right = if (st.singlesSide == CourtSide.RIGHT) ts.right?.name else null
                        left = if (st.singlesSide == CourtSide.LEFT) ts.right?.name else null
                    }
                    return LiveTeam(
                        names = ts.players.map { it.name },
                        score = ts.score,
                        serving = serving,
                        right = right,
                        left = left,
                        serveFrom = if (serving) st.serverSide?.name?.lowercase() else null
                    )
                }
                LiveCourt(
                    id = court.id,
                    name = court.name,
                    status = st.courtStatus.name,
                    doubles = st.isDoubles,
                    canUndo = sess.canUndo,
                    canRedo = sess.canRedo,
                    endsSwapped = st.endsSwapped,
                    midpointScore = st.midpointScore,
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
            defaultRotation = RotationMode.fromName(defaultRotation).name,
            rotations = RotationMode.entries.map { LiveRotation(it.name, it.label, it.description) },
            courts = liveCourts,
            queue = liveQueue,
            waiting = liveQueue.count { !it.sittingOut },
            sittingOut = liveQueue.count { it.sittingOut }
        )
    }

    companion object {
        private val random = SecureRandom()
        fun newPin(): String = String.format("%04d", random.nextInt(10000))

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
