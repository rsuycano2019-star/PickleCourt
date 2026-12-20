package com.picklecourt.app.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextPaint
import android.text.TextUtils
import com.picklecourt.app.data.db.MatchHistoryEntity
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One leaderboard line for the exported image. */
data class LeaderLine(
    val name: String,
    val color: Int,
    val wins: Int,
    val losses: Int,
    val winPct: Int,
    val skill: Double = 3.0,
    /** e.g. "In queue #3", "Sitting out", "On court · Court 1", "Resting", "Roster" */
    val status: String = ""
) {
    val games: Int get() = wins + losses
}

enum class SaveTarget { DOWNLOADS, PICTURES }

data class SaveResult(val uri: Uri?, val location: String)

object HistoryExport {

    /** Most recent matches drawn in the image (keeps the bitmap a safe size). The CSV has all of them. */
    const val MAX_IMAGE_MATCHES = 40

    /** Safety cap for players drawn in the image. The CSV always has every player. */
    const val MAX_IMAGE_PLAYERS = 300

    private fun stamp(): String = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())

    fun csvFileName(): String = "PickleCourt_History_${stamp()}.csv"
    fun imageFileName(): String = "PickleCourt_History_${stamp()}.png"

    // ---------------------------------------------------------------- CSV

    fun buildCsv(matches: List<MatchHistoryEntity>, players: List<LeaderLine>): String {
        val sb = StringBuilder()
        sb.append('\uFEFF') // UTF-8 BOM so Excel shows names correctly

        // ---- Section 1: every player
        sb.append(cell("PLAYERS (${players.size})")).append("\r\n")
        sb.append(
            listOf("Rank", "Player", "Skill", "Status", "Games", "Wins", "Losses", "Win %")
                .joinToString(",") { cell(it) }
        ).append("\r\n")
        players.forEachIndexed { i, p ->
            sb.append(
                listOf(
                    (i + 1).toString(),
                    p.name,
                    String.format(Locale.US, "%.2f", p.skill),
                    p.status,
                    p.games.toString(),
                    p.wins.toString(),
                    p.losses.toString(),
                    if (p.games == 0) "" else p.winPct.toString()
                ).joinToString(",") { cell(it) }
            ).append("\r\n")
        }
        sb.append("\r\n")

        // ---- Section 2: every match
        sb.append(cell("MATCHES (${matches.size})")).append("\r\n")
        val header = listOf(
            "Match", "Date", "Time", "Court", "Format",
            "Team A", "Team B", "Score A", "Score B",
            "Winner", "Winning Players", "Target Score", "Win By 2", "Duration (min)"
        )
        sb.append(header.joinToString(",") { cell(it) }).append("\r\n")

        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val time = SimpleDateFormat("HH:mm", Locale.US)
        matches.sortedBy { it.endedAt }.forEachIndexed { i, h ->
            val winner = when (h.winner) {
                "A" -> "Team A"
                "B" -> "Team B"
                else -> "Tie"
            }
            val winningPlayers = when (h.winner) {
                "A" -> h.teamANames
                "B" -> h.teamBNames
                else -> emptyList()
            }.joinToString(" & ")
            val row = listOf(
                (i + 1).toString(),
                date.format(Date(h.endedAt)),
                time.format(Date(h.endedAt)),
                h.courtName,
                if (h.format == "DOUBLES") "Doubles" else "Singles",
                h.teamANames.joinToString(" & "),
                h.teamBNames.joinToString(" & "),
                h.scoreA.toString(),
                h.scoreB.toString(),
                winner,
                winningPlayers,
                h.targetScore.toString(),
                if (h.winByTwo) "Yes" else "No",
                ((h.endedAt - h.startedAt) / 60_000L).coerceAtLeast(0).toString()
            )
            sb.append(row.joinToString(",") { cell(it) }).append("\r\n")
        }
        return sb.toString()
    }

    /** Escapes a CSV cell and neutralises spreadsheet formulas in names. */
    private fun cell(raw: String): String {
        var s = raw
        if (s.isNotEmpty() && s[0] in charArrayOf('=', '+', '-', '@') && s.toDoubleOrNull() == null) s = "'$s"
        return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + s.replace("\"", "\"\"") + "\""
        } else s
    }

    // ---------------------------------------------------------------- Image

    private const val CHARCOAL = 0xFF111418.toInt()
    private const val SURFACE = 0xFF232A33.toInt()
    private const val OUTLINE = 0xFF2A323C.toInt()
    private const val VOLT = 0xFFC6FF00.toInt()
    private const val SKY = 0xFF38BDF8.toInt()
    private const val AMBER = 0xFFFFB020.toInt()
    private const val EMERALD = 0xFF10B981.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val GRAY = 0xFFAAB4C0.toInt()
    private const val MUTED = 0xFF6B7684.toInt()

    private fun text(color: Int, size: Float, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            textAlign = align
            typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
        }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private fun fit(s: String, p: TextPaint, width: Float): String =
        TextUtils.ellipsize(s, p, width, TextUtils.TruncateAt.END).toString()

    fun renderImage(matches: List<MatchHistoryEntity>, leaders: List<LeaderLine>): Bitmap {
        val w = 1080
        val pad = 48f
        val right = w - pad

        val shown = matches.sortedByDescending { it.endedAt }.take(MAX_IMAGE_MATCHES)
        val topLeaders = leaders.take(MAX_IMAGE_PLAYERS)

        val headerH = 230f
        val rowH = 84f
        val leaderH = if (topLeaders.isEmpty()) 0f else 70f + topLeaders.size * rowH + 30f
        val cardH = 220f
        val gap = 18f
        val matchesH = 70f + shown.size * (cardH + gap)
        val footerH = 90f
        val h = (pad + headerH + leaderH + matchesH + footerH).toInt()

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(CHARCOAL)

        var y = pad

        // ---- Header
        c.drawCircle(right - 40f, y + 40f, 40f, fill(VOLT))
        val hole = fill(CHARCOAL)
        listOf(0f to -18f, 0f to 18f, -18f to 0f, 18f to 0f, 0f to 0f).forEach { (dx, dy) ->
            c.drawCircle(right - 40f + dx, y + 40f + dy, 5f, hole)
        }
        c.drawText("PickleCourt", pad, y + 60f, text(VOLT, 64f, bold = true))
        c.drawText("Match History", pad, y + 118f, text(WHITE, 42f, bold = true))
        val generated = SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault()).format(Date())
        c.drawText(
            "Generated $generated · ${matches.size} matches",
            pad, y + 164f, text(GRAY, 28f)
        )
        c.drawRect(pad, y + 198f, right, y + 200f, fill(OUTLINE))
        y += headerH

        // ---- Leaderboard
        if (topLeaders.isNotEmpty()) {
            val more = if (leaders.size > topLeaders.size) " · FIRST ${topLeaders.size} (ALL IN CSV)" else ""
            c.drawText("PLAYERS (${leaders.size})$more", pad, y + 36f, text(GRAY, 26f, bold = true))
            y += 70f
            topLeaders.forEachIndexed { i, l ->
                c.drawRoundRect(RectF(pad, y, right, y + rowH - 8f), 18f, 18f, fill(SURFACE))
                val mid = y + (rowH - 8f) / 2f
                val rankColor = when {
                    l.games == 0 -> MUTED
                    i == 0 -> AMBER
                    i == 1 -> 0xFFCBD5E1.toInt()
                    i == 2 -> 0xFFD08B5B.toInt()
                    else -> GRAY
                }
                c.drawText("${i + 1}", pad + 40f, mid + 11f, text(rankColor, 32f, bold = true, align = Paint.Align.CENTER))
                c.drawCircle(pad + 96f, mid, 13f, fill(l.color))
                val nameP = text(WHITE, 30f, bold = true)
                c.drawText(fit(l.name, nameP, 470f), pad + 124f, mid - 2f, nameP)
                val statusColor = when {
                    l.status.startsWith("In queue") -> VOLT
                    l.status.startsWith("On court") -> EMERALD
                    l.status.startsWith("Sitting") -> AMBER
                    else -> MUTED
                }
                val subP = text(statusColor, 22f)
                val sub = String.format(Locale.US, "★ %.2f", l.skill) + (if (l.status.isNotEmpty()) " · ${l.status}" else "")
                c.drawText(fit(sub, subP, 470f), pad + 124f, mid + 28f, subP)
                c.drawText(
                    if (l.games == 0) "No games" else "${l.wins}W – ${l.losses}L",
                    right - 170f, mid + 10f, text(if (l.games == 0) MUTED else WHITE, 28f, align = Paint.Align.RIGHT)
                )
                c.drawText(
                    if (l.games == 0) "—" else "${l.winPct}%",
                    right - 24f, mid + 10f,
                    text(if (l.games > 0 && l.winPct >= 50) EMERALD else GRAY, 28f, bold = true, align = Paint.Align.RIGHT)
                )
                y += rowH
            }
            y += 30f
        }

        // ---- Matches
        val label = if (shown.size < matches.size)
            "RECENT MATCHES · LATEST ${shown.size} OF ${matches.size} (ALL IN CSV)"
        else "MATCHES"
        c.drawText(label, pad, y + 36f, text(GRAY, 26f, bold = true))
        y += 70f

        val metaDate = SimpleDateFormat("MMM d · h:mm a", Locale.getDefault())
        shown.forEach { m ->
            c.drawRoundRect(RectF(pad, y, right, y + cardH), 28f, 28f, fill(SURFACE))
            val inner = pad + 28f
            val innerRight = right - 28f

            c.drawText(
                "${m.courtName} · ${if (m.format == "DOUBLES") "Doubles" else "Singles"}",
                inner, y + 46f, text(GRAY, 26f)
            )
            c.drawText(metaDate.format(Date(m.endedAt)), innerRight, y + 46f, text(MUTED, 24f, align = Paint.Align.RIGHT))

            drawTeam(c, m.teamANames, m.scoreA, m.winner == "A", VOLT, inner, innerRight, y + 104f)
            drawTeam(c, m.teamBNames, m.scoreB, m.winner == "B", SKY, inner, innerRight, y + 158f)

            val minutes = ((m.endedAt - m.startedAt) / 60_000L).coerceAtLeast(0)
            val foot = "to ${m.targetScore}" + (if (m.winByTwo) " · win by 2" else "") + " · $minutes min" +
                if (m.winner.isEmpty()) " · tie" else ""
            c.drawText(foot, inner, y + 202f, text(MUTED, 22f))
            y += cardH + gap
        }

        // ---- Footer
        c.drawText(
            "Made with PickleCourt · 100% offline",
            w / 2f, h - 40f, text(MUTED, 24f, align = Paint.Align.CENTER)
        )
        return bmp
    }

    private fun drawTeam(
        c: Canvas,
        names: List<String>,
        score: Int,
        winner: Boolean,
        teamColor: Int,
        left: Float,
        right: Float,
        baseline: Float
    ) {
        c.drawRoundRect(RectF(left, baseline - 34f, left + 8f, baseline + 6f), 4f, 4f, fill(teamColor))
        val scoreP = text(if (winner) teamColor else MUTED, 46f, bold = true, align = Paint.Align.RIGHT)
        c.drawText("$score", right, baseline + 4f, scoreP)

        var nameRight = right - 90f
        if (winner) {
            val pillP = text(CHARCOAL, 22f, bold = true, align = Paint.Align.CENTER)
            val pill = RectF(right - 170f, baseline - 28f, right - 90f, baseline + 4f)
            c.drawRoundRect(pill, 16f, 16f, fill(AMBER))
            c.drawText("WIN", pill.centerX(), baseline - 4f, pillP)
            nameRight = right - 186f
        }
        val nameP = text(if (winner) WHITE else GRAY, 32f, bold = winner)
        c.drawText(fit(names.joinToString(" & "), nameP, nameRight - (left + 24f)), left + 24f, baseline, nameP)
    }

    // ---------------------------------------------------------------- Saving & sharing

    /**
     * Android 10+: saves to the shared Downloads/PickleCourt or Pictures/PickleCourt folder (no permission needed).
     * Android 8–9: saves to the app's own folder on the phone storage.
     */
    fun save(
        context: Context,
        fileName: String,
        mime: String,
        target: SaveTarget,
        write: (OutputStream) -> Unit
    ): SaveResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val (collection, dir) = when (target) {
                SaveTarget.DOWNLOADS -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS
                SaveTarget.PICTURES -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/PickleCourt")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: error("Couldn't create the file")
            try {
                resolver.openOutputStream(uri)?.use(write) ?: error("Couldn't open the file")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            return SaveResult(uri, "$dir/PickleCourt")
        } else {
            val dirType = if (target == SaveTarget.DOWNLOADS) Environment.DIRECTORY_DOWNLOADS else Environment.DIRECTORY_PICTURES
            val dir = context.getExternalFilesDir(dirType) ?: context.filesDir
            val file = File(dir, fileName)
            FileOutputStream(file).use(write)
            return SaveResult(null, file.absolutePath)
        }
    }

    fun share(context: Context, uri: Uri, mime: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(Intent.createChooser(send, "Share match history"))
        } catch (_: Exception) {
        }
    }
}
