package com.picklecourt.app.engine

enum class RotationMode(val label: String, val description: String) {
    WINNERS_STAY(
        "Winners Stay",
        "Winners hold the court. Losers go to the back. Next up challenges."
    ),
    LOSERS_TO_QUEUE(
        "Losers to Queue",
        "Losers go to the back. Winners split up and each partner a new player."
    ),
    ALL_TO_QUEUE(
        "All to Queue",
        "Everyone goes to the back. The next group in line takes the court."
    ),
    REMATCH(
        "Rematch",
        "Same teams run it back from 0-0-2. Losers serve first."
    );

    companion object {
        /** Saved setting name -> mode. Falls back to All to Queue. */
        fun fromName(name: String?): RotationMode =
            entries.firstOrNull { it.name == name } ?: ALL_TO_QUEUE
    }
}

data class QueueCandidate(
    val playerId: Long,
    val position: Int,
    val isNextUp: Boolean = false,
    val groupTag: String? = null
)

/**
 * What happens after a finished match.
 * fixedA / fixedB = players who stay on court (in right, left order).
 * toQueue = players appended to the back of the queue, in order.
 */
data class RotationPlan(
    val fixedA: List<Long>,
    val fixedB: List<Long>,
    val toQueue: List<Long>,
    val firstServing: Team,
    val isRematch: Boolean
)

object QueueRotation {

    /** "Next Up" players first, then by queue position. */
    fun orderCandidates(candidates: List<QueueCandidate>): List<QueueCandidate> =
        candidates.sortedWith(
            compareByDescending<QueueCandidate> { it.isNextUp }.thenBy { it.position }
        )

    /**
     * Fills both teams up to 2 (doubles) or 1 (singles) players.
     * Grouped pairs are kept on the same team when possible; if that's
     * impossible, it retries treating everyone as individuals.
     * Returns (teamA ids, teamB ids) or null if not enough players.
     */
    fun fillTeams(
        candidates: List<QueueCandidate>,
        format: MatchFormat,
        fixedA: List<Long> = emptyList(),
        fixedB: List<Long> = emptyList()
    ): Pair<List<Long>, List<Long>>? {
        val perTeam = if (format == MatchFormat.DOUBLES) 2 else 1
        return tryFill(candidates, perTeam, fixedA, fixedB, respectPairs = format == MatchFormat.DOUBLES)
            ?: tryFill(candidates, perTeam, fixedA, fixedB, respectPairs = false)
    }

    private fun tryFill(
        candidates: List<QueueCandidate>,
        perTeam: Int,
        fixedA: List<Long>,
        fixedB: List<Long>,
        respectPairs: Boolean
    ): Pair<List<Long>, List<Long>>? {
        if (fixedA.size > perTeam || fixedB.size > perTeam) return null
        val a = fixedA.toMutableList()
        val b = fixedB.toMutableList()
        val used = (fixedA + fixedB).toMutableSet()

        val ordered = orderCandidates(candidates).filter { it.playerId !in used }
        for (unit in buildUnits(ordered, respectPairs)) {
            if (a.size == perTeam && b.size == perTeam) break
            val ids = unit.filter { it !in used }
            if (ids.isEmpty()) continue
            when {
                perTeam - a.size >= ids.size -> a += ids
                perTeam - b.size >= ids.size -> b += ids
                else -> continue
            }
            used += ids
        }
        return if (a.size == perTeam && b.size == perTeam) a.toList() to b.toList() else null
    }

    private fun buildUnits(ordered: List<QueueCandidate>, respectPairs: Boolean): List<List<Long>> {
        if (!respectPairs) return ordered.map { listOf(it.playerId) }
        val units = mutableListOf<List<Long>>()
        val seen = mutableSetOf<Long>()
        for (c in ordered) {
            if (c.playerId in seen) continue
            val tag = c.groupTag
            val unit = if (tag != null) {
                ordered.filter { it.groupTag == tag }.map { it.playerId }.take(2)
            } else {
                listOf(c.playerId)
            }
            seen += unit
            units += unit
        }
        return units
    }

    fun plan(state: MatchState, mode: RotationMode): RotationPlan {
        val a = state.teamA.players.map { it.playerId }
        val b = state.teamB.players.map { it.playerId }
        val winner = state.winner
        fun ids(t: Team) = if (t == Team.A) a else b

        val allToQueue = RotationPlan(
            fixedA = emptyList(),
            fixedB = emptyList(),
            toQueue = if (winner == null) a + b else ids(winner) + ids(winner.other()),
            firstServing = Team.A,
            isRematch = false
        )

        return when (mode) {
            RotationMode.REMATCH -> RotationPlan(
                fixedA = a,
                fixedB = b,
                toQueue = emptyList(),
                firstServing = winner?.other() ?: Team.A,
                isRematch = true
            )

            RotationMode.ALL_TO_QUEUE -> allToQueue

            RotationMode.WINNERS_STAY -> {
                if (winner == null) return allToQueue
                val loser = winner.other()
                RotationPlan(
                    fixedA = if (winner == Team.A) a else emptyList(),
                    fixedB = if (winner == Team.B) b else emptyList(),
                    toQueue = ids(loser),
                    firstServing = loser,
                    isRematch = false
                )
            }

            RotationMode.LOSERS_TO_QUEUE -> {
                if (winner == null) return allToQueue
                val w = ids(winner)
                val loser = winner.other()
                if (w.size < 2) {
                    RotationPlan(
                        fixedA = if (winner == Team.A) w else emptyList(),
                        fixedB = if (winner == Team.B) w else emptyList(),
                        toQueue = ids(loser),
                        firstServing = loser,
                        isRematch = false
                    )
                } else {
                    RotationPlan(
                        fixedA = listOf(w[0]),
                        fixedB = listOf(w[1]),
                        toQueue = ids(loser),
                        firstServing = Team.A,
                        isRematch = false
                    )
                }
            }
        }
    }
}
