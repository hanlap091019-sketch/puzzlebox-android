package com.hanlap.puzzlebox.games.caro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import com.hanlap.puzzlebox.ui.ZoomableBoardView
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.floor
import kotlin.random.Random

enum class CaroMode(val level: Int, val label: String, val shortLabel: String) {
    AI_1(1, "AI Cấp 1 • Tập chơi", "AI 1"),
    AI_2(2, "AI Cấp 2 • Rất dễ", "AI 2"),
    AI_3(3, "AI Cấp 3 • Dễ", "AI 3"),
    AI_4(4, "AI Cấp 4 • Khá dễ", "AI 4"),
    AI_5(5, "AI Cấp 5 • Trung bình", "AI 5"),
    AI_6(6, "AI Cấp 6 • Khá", "AI 6"),
    AI_7(7, "AI Cấp 7 • Khó", "AI 7"),
    AI_8(8, "AI Cấp 8 • Rất khó", "AI 8"),
    AI_9(9, "AI Cấp 9 • Cao thủ", "AI 9"),
    AI_10(10, "AI Cấp 10 • Siêu khó", "AI 10"),
    PVP(0, "2 người chơi", "2 Người");

    companion object {
        fun fromSaved(name: String): CaroMode = when (name) {
            "AI_EASY" -> AI_2
            "AI_MEDIUM" -> AI_5
            "AI_HARD" -> AI_8
            else -> values().firstOrNull { it.name == name } ?: AI_5
        }
    }
}

enum class CaroBoardType(val label: String, val shortLabel: String) {
    CLASSIC_3X3("3×3 • Cổ điển (3 quân thắng)", "3×3"),
    INFINITE("∞ Vô hạn (5 quân thắng, tự mở rộng)", "∞ Vô hạn")
}

class CaroBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ZoomableBoardView(context, attrs, defStyleAttr) {

    var boardType: CaroBoardType = CaroBoardType.INFINITE
        private set
    var mode: CaroMode = CaroMode.AI_5

    // Coordinate bounds in virtual grid space (can expand infinitely in INFINITE mode)
    private var minR = -7
    private var maxR = 7
    private var minC = -7
    private var maxC = 7

    // Key = packed (r, c) -> 1 (X) or 2 (O)
    private val cells = HashMap<Long, Int>()
    private val history = ArrayList<Pair<Int, Int>>()

    private var currentPlayer = 1
    private var winner = 0 // 0=ongoing, 1=X, 2=O, 3=draw (only 3x3)
    private var winningLine: List<Pair<Int, Int>> = emptyList()
    private var aiThinking = false
    @Volatile
    private var aiGeneration = 0

    private val mainHandler = Handler(Looper.getMainLooper())

    var onStateChanged: ((currentPlayer: Int, winner: Int, moveCount: Int, aiThinking: Boolean, boardInfo: String) -> Unit)? = null

    private var cellSize = 62f
    private val boardPadding = 24f
    private val rect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111827") }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        strokeWidth = 2f
    }
    private val majorGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#475569")
        strokeWidth = 3f
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#475569")
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val xPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.STROKE
        strokeWidth = 8.5f
        strokeCap = Paint.Cap.ROUND
    }
    private val oPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FB7185")
        style = Paint.Style.STROKE
        strokeWidth = 8.5f
    }
    private val lastMovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#33FBBF24")
        style = Paint.Style.FILL
    }
    private val lastMoveBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FBBF24")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val winLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#10B981")
        strokeWidth = 10f
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#64748B") }

    init {
        newGame(CaroBoardType.INFINITE, CaroMode.AI_5)
    }

    private fun key(r: Int, c: Int): Long = (r.toLong() shl 32) or (c.toLong() and 0xFFFFFFFFL)

    private fun rowsCount(): Int = maxR - minR + 1
    private fun colsCount(): Int = maxC - minC + 1
    private fun winTarget(): Int = if (boardType == CaroBoardType.CLASSIC_3X3) 3 else 5

    fun newGame(type: CaroBoardType, newMode: CaroMode) {
        aiGeneration++
        mainHandler.removeCallbacksAndMessages(null)
        boardType = type
        mode = newMode
        cells.clear()
        history.clear()
        currentPlayer = 1
        winner = 0
        winningLine = emptyList()
        aiThinking = false

        if (type == CaroBoardType.CLASSIC_3X3) {
            minR = 0; maxR = 2
            minC = 0; maxC = 2
            cellSize = 140f
        } else {
            minR = -7; maxR = 7
            minC = -7; maxC = 7
            cellSize = 62f
        }

        setWorldSize(
            colsCount() * cellSize + boardPadding * 2f,
            rowsCount() * cellSize + boardPadding * 2f,
            resetCamera = true
        )
        notifyState()
    }

    fun undo() {
        if (history.isEmpty() || aiThinking) return
        aiGeneration++
        if (mode != CaroMode.PVP && currentPlayer == 1 && history.size >= 2) {
            repeat(2) {
                if (history.isNotEmpty()) {
                    val last = history.removeAt(history.lastIndex)
                    cells.remove(key(last.first, last.second))
                }
            }
            currentPlayer = 1
        } else {
            val last = history.removeAt(history.lastIndex)
            cells.remove(key(last.first, last.second))
            currentPlayer = if (currentPlayer == 1) 2 else 1
        }
        winner = 0
        winningLine = emptyList()
        notifyState()
        invalidate()
    }

    override fun onBoardTap(worldX: Float, worldY: Float) {
        if (winner != 0 || aiThinking) return
        if (mode != CaroMode.PVP && currentPlayer == 2) return

        val colOffset = floor((worldX - boardPadding) / cellSize).toInt()
        val rowOffset = floor((worldY - boardPadding) / cellSize).toInt()
        val r = minR + rowOffset
        val c = minC + colOffset

        if (r !in minR..maxR || c !in minC..maxC) return
        if (cells.containsKey(key(r, c))) return

        placePiece(r, c)

        if (winner == 0 && mode != CaroMode.PVP && currentPlayer == 2) {
            launchAiMove()
        }
    }

    private fun launchAiMove() {
        aiThinking = true
        notifyState()
        val gen = ++aiGeneration
        val cellsCopy = HashMap(cells)
        val historyCopy = ArrayList(history)
        val typeSnapshot = boardType
        val level = mode.level

        thread {
            val move = chooseAiMove(cellsCopy, historyCopy, typeSnapshot, level)
            mainHandler.post {
                if (gen != aiGeneration) return@post
                aiThinking = false
                if (winner == 0 && !cells.containsKey(key(move.first, move.second))) {
                    placePiece(move.first, move.second)
                } else {
                    notifyState()
                }
            }
        }
    }

    private fun placePiece(r: Int, c: Int) {
        cells[key(r, c)] = currentPlayer
        history.add(r to c)
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

        if (boardType == CaroBoardType.INFINITE) {
            maybeExpandBounds(r, c)
        }

        val line = findWinningLine(cells, r, c, currentPlayer, winTarget())
        if (line != null) {
            winner = currentPlayer
            winningLine = line
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        } else if (boardType == CaroBoardType.CLASSIC_3X3 && history.size == 9) {
            winner = 3
        } else {
            currentPlayer = if (currentPlayer == 1) 2 else 1
        }
        notifyState()
        invalidate()
    }

    private fun maybeExpandBounds(r: Int, c: Int) {
        val margin = 2
        val grow = 4
        var expandTop = 0
        var expandBottom = 0
        var expandLeft = 0
        var expandRight = 0

        if (r - minR <= margin) expandTop = grow
        if (maxR - r <= margin) expandBottom = grow
        if (c - minC <= margin) expandLeft = grow
        if (maxC - c <= margin) expandRight = grow

        if (expandTop > 0 || expandBottom > 0 || expandLeft > 0 || expandRight > 0) {
            minR -= expandTop
            maxR += expandBottom
            minC -= expandLeft
            maxC += expandRight

            val newW = colsCount() * cellSize + boardPadding * 2f
            val newH = rowsCount() * cellSize + boardPadding * 2f
            expandWorldSize(newW, newH, expandLeft * cellSize, expandTop * cellSize)
        }
    }

    private fun findWinningLine(
        board: Map<Long, Int>,
        r: Int,
        c: Int,
        player: Int,
        need: Int
    ): List<Pair<Int, Int>>? {
        val dirs = DIRS
        for (d in dirs) {
            val dr = d[0]
            val dc = d[1]
            val line = ArrayList<Pair<Int, Int>>()
            line.add(r to c)

            var nr = r + dr
            var nc = c + dc
            while (board[key(nr, nc)] == player) {
                line.add(nr to nc)
                nr += dr
                nc += dc
            }
            nr = r - dr
            nc = c - dc
            while (board[key(nr, nc)] == player) {
                line.add(0, nr to nc)
                nr -= dr
                nc -= dc
            }
            if (line.size >= need) return line
        }
        return null
    }

    private fun isWinQuick(board: Map<Long, Int>, r: Int, c: Int, player: Int, need: Int): Boolean {
        for (d in DIRS) {
            val dr = d[0]
            val dc = d[1]
            var count = 1
            var nr = r + dr
            var nc = c + dc
            while (board[key(nr, nc)] == player) {
                count++
                if (count >= need) return true
                nr += dr
                nc += dc
            }
            nr = r - dr
            nc = c - dc
            while (board[key(nr, nc)] == player) {
                count++
                if (count >= need) return true
                nr -= dr
                nc -= dc
            }
        }
        return false
    }

    private fun chooseAiMove(
        board: HashMap<Long, Int>,
        hist: List<Pair<Int, Int>>,
        type: CaroBoardType,
        level: Int
    ): Pair<Int, Int> {
        if (type == CaroBoardType.CLASSIC_3X3) {
            return choose3x3AiMove(board, level)
        }
        if (hist.isEmpty()) return 0 to 0

        val candidates = generateCandidates(board, hist, radius = 2)
        if (candidates.isEmpty()) return 0 to 0

        // 1. Immediate win in 1 move
        for ((r, c) in candidates) {
            if (isWinQuick(board, r, c, 2, 5)) return r to c
        }

        // 2. Immediate block opponent win in 1 move (levels >= 2)
        if (level >= 2) {
            for ((r, c) in candidates) {
                if (isWinQuick(board, r, c, 1, 5)) return r to c
            }
        }

        // 3. Score every candidate tactically (attack + defense + fork detection)
        val defenseWeight = when {
            level <= 2 -> 0.65
            level <= 4 -> 0.85
            level <= 6 -> 1.00
            level <= 8 -> 1.08
            else -> 1.15
        }

        data class ScoredMove(val r: Int, val c: Int, val atk: Long, val def: Long, val total: Long)
        val scored = ArrayList<ScoredMove>(candidates.size)
        for ((r, c) in candidates) {
            val atk = evaluateMoveTactical(board, r, c, 2)
            val def = evaluateMoveTactical(board, r, c, 1)
            val centerBonus = (16 - (abs(r) + abs(c))).coerceAtLeast(0).toLong()
            val total = (atk + def * defenseWeight).toLong() + centerBonus
            scored.add(ScoredMove(r, c, atk, def, total))
        }
        scored.sortByDescending { it.total }

        // 4. For levels >= 4, immediately take winning fork/live-4 or block opponent's live-4/double-3/4-3
        if (level >= 4) {
            val killerAtk = scored.firstOrNull { it.atk >= SCORE_LIVE4 }
            if (killerAtk != null) return killerAtk.r to killerAtk.c

            val urgentDef = scored.maxByOrNull { it.def }
            if (urgentDef != null && urgentDef.def >= SCORE_LIVE4) {
                return urgentDef.r to urgentDef.c
            }

            if (level >= 6) {
                val forkAtk = scored.firstOrNull { it.atk >= SCORE_FORK_43 }
                if (forkAtk != null) return forkAtk.r to forkAtk.c

                val forkDef = scored.maxByOrNull { it.def }
                if (forkDef != null && forkDef.def >= SCORE_FORK_43) {
                    return forkDef.r to forkDef.c
                }
            }
        }

        // Shallow levels (1..3): pick among top candidates with controlled randomness
        if (level <= 3) {
            val noise = when (level) {
                1 -> 6500
                2 -> 1800
                else -> 450
            }
            val pool = scored.take(if (level == 1) 6 else 4)
            return pool.maxByOrNull { it.total + Random.nextInt(noise) }?.let { it.r to it.c }
                ?: (scored[0].r to scored[0].c)
        }

        // Deep Alpha-Beta Iterative Deepening search for levels 4..10
        val maxDepth = when (level) {
            4 -> 2
            5 -> 2
            6 -> 3
            7 -> 3
            8 -> 4
            9 -> 5
            else -> 6 // Level 10: ultra strong
        }
        val beamWidth = when (level) {
            4 -> 7
            5 -> 9
            6 -> 10
            7 -> 11
            8 -> 12
            9 -> 13
            else -> 14
        }
        val timeBudgetMs = when (level) {
            4 -> 180L
            5 -> 300L
            6 -> 450L
            7 -> 650L
            8 -> 1000L
            9 -> 1500L
            else -> 2200L
        }
        val deadline = System.currentTimeMillis() + timeBudgetMs
        val rootList = scored.take(beamWidth).map { it.r to it.c }

        var bestMove = rootList.first()
        val mutHist = ArrayList(hist)

        for (depth in 1..maxDepth) {
            if (System.currentTimeMillis() >= deadline && depth > 1) break
            var iterBestMove = bestMove
            var iterBestScore = Long.MIN_VALUE
            var alpha = Long.MIN_VALUE / 4
            val beta = Long.MAX_VALUE / 4
            var timedOut = false

            for ((r, c) in rootList) {
                if (System.currentTimeMillis() >= deadline && depth > 1) {
                    timedOut = true
                    break
                }
                val k = key(r, c)
                board[k] = 2
                mutHist.add(r to c)
                val s = if (isWinQuick(board, r, c, 2, 5)) {
                    SCORE_WIN + depth
                } else {
                    alphaBetaInfinite(board, mutHist, depth - 1, alpha, beta, maximizing = false, beamWidth, deadline)
                }
                mutHist.removeAt(mutHist.lastIndex)
                board.remove(k)

                if (s > iterBestScore) {
                    iterBestScore = s
                    iterBestMove = r to c
                }
                if (s > alpha) alpha = s
                if (s >= SCORE_WIN) break
            }

            if (!timedOut) {
                bestMove = iterBestMove
                if (iterBestScore >= SCORE_WIN) break
            }
        }

        // Tiny randomness only at level 4-5 to keep progression smooth
        if (level == 4 && Random.nextFloat() < 0.15f && rootList.size >= 2) {
            return rootList[1]
        }
        return bestMove
    }

    private fun alphaBetaInfinite(
        board: HashMap<Long, Int>,
        hist: ArrayList<Pair<Int, Int>>,
        depth: Int,
        alphaIn: Long,
        betaIn: Long,
        maximizing: Boolean,
        beamWidth: Int,
        deadline: Long
    ): Long {
        if (depth <= 0 || System.currentTimeMillis() >= deadline) {
            return evaluateBoardGlobal(board, hist)
        }

        val player = if (maximizing) 2 else 1
        val opp = if (maximizing) 1 else 2
        val rawCandidates = generateCandidates(board, hist, radius = 2)
        if (rawCandidates.isEmpty()) return 0L

        // Instant win check
        for ((r, c) in rawCandidates) {
            if (isWinQuick(board, r, c, player, 5)) {
                return if (maximizing) (SCORE_WIN + depth) else -(SCORE_WIN + depth)
            }
        }

        val ordered = rawCandidates
            .map { (r, c) ->
                val a = evaluateMoveTactical(board, r, c, player)
                val d = evaluateMoveTactical(board, r, c, opp)
                Triple(r, c, a + (d * 105L) / 100L)
            }
            .sortedByDescending { it.third }
            .take(beamWidth)

        var alpha = alphaIn
        var beta = betaIn

        if (maximizing) {
            var best = Long.MIN_VALUE / 4
            for ((r, c, _) in ordered) {
                val k = key(r, c)
                board[k] = 2
                hist.add(r to c)
                val v = alphaBetaInfinite(board, hist, depth - 1, alpha, beta, false, beamWidth, deadline)
                hist.removeAt(hist.lastIndex)
                board.remove(k)
                if (v > best) best = v
                if (v > alpha) alpha = v
                if (beta <= alpha) break
            }
            return best
        } else {
            var best = Long.MAX_VALUE / 4
            for ((r, c, _) in ordered) {
                val k = key(r, c)
                board[k] = 1
                hist.add(r to c)
                val v = alphaBetaInfinite(board, hist, depth - 1, alpha, beta, true, beamWidth, deadline)
                hist.removeAt(hist.lastIndex)
                board.remove(k)
                if (v < best) best = v
                if (v < beta) beta = v
                if (beta <= alpha) break
            }
            return best
        }
    }

    private fun generateCandidates(board: Map<Long, Int>, hist: List<Pair<Int, Int>>, radius: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        val seen = HashSet<Long>()
        for ((pr, pc) in hist) {
            for (dr in -radius..radius) {
                for (dc in -radius..radius) {
                    val nr = pr + dr
                    val nc = pc + dc
                    val k = key(nr, nc)
                    if (!board.containsKey(k) && seen.add(k)) {
                        out.add(nr to nc)
                    }
                }
            }
        }
        return out
    }

    private fun evaluateBoardGlobal(board: Map<Long, Int>, hist: List<Pair<Int, Int>>): Long {
        val candidates = generateCandidates(board, hist, radius = 1)
        var maxAi = 0L
        var maxHu = 0L
        var sumAi = 0L
        var sumHu = 0L
        for ((r, c) in candidates) {
            val ai = evaluateMoveTactical(board, r, c, 2)
            val hu = evaluateMoveTactical(board, r, c, 1)
            if (ai > maxAi) maxAi = ai
            if (hu > maxHu) maxHu = hu
            sumAi += ai / 10L
            sumHu += hu / 10L
        }
        return (maxAi + sumAi) - (maxHu * 112L) / 100L - sumHu
    }

    /**
     * Evaluates placing `player` at (r, c), including combo/fork bonuses (4-3, double-3, double-4).
     */
    private fun evaluateMoveTactical(board: Map<Long, Int>, r: Int, c: Int, player: Int): Long {
        var total = 0L
        var live4 = 0
        var dead4 = 0
        var live3 = 0

        for (d in DIRS) {
            val dr = d[0]
            val dc = d[1]
            var count = 1
            var openEnds = 0

            // Forward contiguous
            var nr = r + dr
            var nc = c + dc
            while (board[key(nr, nc)] == player) {
                count++
                nr += dr
                nc += dc
            }
            val fwdEmpty = !board.containsKey(key(nr, nc))
            if (fwdEmpty) {
                openEnds++
            }
            // Check single-gap extension forward (e.g. X_XX)
            var fwdGapCount = 0
            if (fwdEmpty) {
                var gr = nr + dr
                var gc = nc + dc
                while (board[key(gr, gc)] == player) {
                    fwdGapCount++
                    gr += dr
                    gc += dc
                }
            }

            // Backward contiguous
            nr = r - dr
            nc = c - dc
            while (board[key(nr, nc)] == player) {
                count++
                nr -= dr
                nc -= dc
            }
            val bwdEmpty = !board.containsKey(key(nr, nc))
            if (bwdEmpty) {
                openEnds++
            }
            var bwdGapCount = 0
            if (bwdEmpty) {
                var gr = nr - dr
                var gc = nc - dc
                while (board[key(gr, gc)] == player) {
                    bwdGapCount++
                    gr -= dr
                    gc -= dc
                }
            }

            when {
                count >= 5 -> total += SCORE_WIN
                count == 4 && openEnds == 2 -> {
                    total += SCORE_LIVE4
                    live4++
                }
                count == 4 && openEnds == 1 -> {
                    total += SCORE_DEAD4
                    dead4++
                }
                count == 3 && openEnds == 2 -> {
                    total += SCORE_LIVE3
                    live3++
                }
                count == 3 && openEnds == 1 -> total += 2_200L
                count == 2 && openEnds == 2 -> total += 1_500L
                count == 2 && openEnds == 1 -> total += 220L
                count == 1 && openEnds == 2 -> total += 40L
            }

            // Broken 4 / broken 3 threat bonus
            val bestGap = maxOf(fwdGapCount, bwdGapCount)
            if (count < 5 && bestGap > 0) {
                val combined = count + bestGap
                if (combined >= 4) {
                    total += 45_000L
                    dead4++
                } else if (combined == 3 && openEnds == 2) {
                    total += 16_000L
                    live3++
                }
            }
        }

        // Winning combination / fork bonuses
        if (dead4 >= 2) total += SCORE_FORK_44
        else if (dead4 >= 1 && live3 >= 1) total += SCORE_FORK_43
        else if (live3 >= 2) total += SCORE_FORK_33
        if (live4 >= 1) total += 200_000L

        return total
    }

    private fun choose3x3AiMove(board: HashMap<Long, Int>, level: Int): Pair<Int, Int> {
        val empties = ArrayList<Pair<Int, Int>>()
        for (r in 0..2) {
            for (c in 0..2) {
                if (!board.containsKey(key(r, c))) empties.add(r to c)
            }
        }
        if (empties.isEmpty()) return 0 to 0

        // Mistake chance decreases smoothly from Level 1 (85%) -> Level 8..10 (0% unbeatable minimax)
        val randomChance = when {
            level == 1 -> 0.85f
            level == 2 -> 0.65f
            level == 3 -> 0.45f
            level == 4 -> 0.30f
            level == 5 -> 0.20f
            level == 6 -> 0.12f
            level == 7 -> 0.05f
            else -> 0f
        }
        if (Random.nextFloat() < randomChance) {
            return empties.random()
        }

        var bestMove = empties.first()
        var bestScore = Int.MIN_VALUE
        for ((r, c) in empties.shuffled()) {
            val k = key(r, c)
            board[k] = 2
            val s = minimax3x3(board, maximizing = false, depth = 0)
            board.remove(k)
            if (s > bestScore) {
                bestScore = s
                bestMove = r to c
            }
        }
        return bestMove
    }

    private fun minimax3x3(board: HashMap<Long, Int>, maximizing: Boolean, depth: Int): Int {
        // Check terminal state
        val lastPlayer = if (maximizing) 1 else 2
        for (r in 0..2) for (c in 0..2) {
            if (board[key(r, c)] == lastPlayer && isWinQuick(board, r, c, lastPlayer, 3)) {
                return if (lastPlayer == 2) (10 - depth) else (depth - 10)
            }
        }
        if (board.size == 9) return 0

        var best = if (maximizing) Int.MIN_VALUE else Int.MAX_VALUE
        for (r in 0..2) {
            for (c in 0..2) {
                val k = key(r, c)
                if (board.containsKey(k)) continue
                board[k] = if (maximizing) 2 else 1
                val s = minimax3x3(board, !maximizing, depth + 1)
                board.remove(k)
                best = if (maximizing) maxOf(best, s) else minOf(best, s)
            }
        }
        return best
    }

    private fun notifyState() {
        val info = if (boardType == CaroBoardType.CLASSIC_3X3) "3×3" else "${rowsCount()}×${colsCount()}"
        onStateChanged?.invoke(currentPlayer, winner, history.size, aiThinking, info)
    }

    fun serialize(): String {
        val movesStr = history.joinToString(";") { (r, c) ->
            val p = cells[key(r, c)] ?: 1
            "$r,$c,$p"
        }
        return "${boardType.name}|${mode.name}|$minR|$maxR|$minC|$maxC|$currentPlayer|$winner|$movesStr"
    }

    fun restore(data: String): Boolean {
        return try {
            val parts = data.split('|', limit = 9)
            if (parts.size < 9) return false
            boardType = CaroBoardType.valueOf(parts[0])
            mode = CaroMode.fromSaved(parts[1])
            minR = parts[2].toInt()
            maxR = parts[3].toInt()
            minC = parts[4].toInt()
            maxC = parts[5].toInt()
            currentPlayer = parts[6].toInt()
            winner = parts[7].toInt()
            cellSize = if (boardType == CaroBoardType.CLASSIC_3X3) 140f else 62f

            cells.clear()
            history.clear()
            winningLine = emptyList()

            if (parts[8].isNotBlank()) {
                for (token in parts[8].split(';')) {
                    val m = token.split(',')
                    if (m.size == 3) {
                        val r = m[0].toInt()
                        val c = m[1].toInt()
                        val p = m[2].toInt()
                        cells[key(r, c)] = p
                        history.add(r to c)
                    }
                }
            }
            if (winner == 1 || winner == 2) {
                val last = history.lastOrNull()
                if (last != null) {
                    winningLine = findWinningLine(cells, last.first, last.second, winner, winTarget()) ?: emptyList()
                }
            }

            setWorldSize(
                colsCount() * cellSize + boardPadding * 2f,
                rowsCount() * cellSize + boardPadding * 2f,
                resetCamera = true
            )
            notifyState()
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun onDrawBoard(canvas: Canvas) {
        val rows = rowsCount()
        val cols = colsCount()
        rect.set(0f, 0f, worldWidth, worldHeight)
        canvas.drawRoundRect(rect, 18f, 18f, bgPaint)
        canvas.drawRoundRect(rect, 18f, 18f, borderPaint)

        val endX = boardPadding + cols * cellSize
        val endY = boardPadding + rows * cellSize

        for (i in 0..cols) {
            val px = boardPadding + i * cellSize
            val cWorld = minC + i
            val p = if (boardType == CaroBoardType.CLASSIC_3X3 || cWorld % 5 == 0) majorGridPaint else gridPaint
            canvas.drawLine(px, boardPadding, px, endY, p)
        }
        for (i in 0..rows) {
            val py = boardPadding + i * cellSize
            val rWorld = minR + i
            val p = if (boardType == CaroBoardType.CLASSIC_3X3 || rWorld % 5 == 0) majorGridPaint else gridPaint
            canvas.drawLine(boardPadding, py, endX, py, p)
        }

        if (boardType == CaroBoardType.INFINITE && 0 in minR..maxR && 0 in minC..maxC) {
            val cxMid = boardPadding + (0 - minC + 0.5f) * cellSize
            val cyMid = boardPadding + (0 - minR + 0.5f) * cellSize
            canvas.drawCircle(cxMid, cyMid, 6f, dotPaint)
        }

        val last = history.lastOrNull()
        if (last != null) {
            val lx = boardPadding + (last.second - minC) * cellSize
            val ly = boardPadding + (last.first - minR) * cellSize
            rect.set(lx + 2f, ly + 2f, lx + cellSize - 2f, ly + cellSize - 2f)
            canvas.drawRoundRect(rect, 8f, 8f, lastMovePaint)
            canvas.drawRoundRect(rect, 8f, 8f, lastMoveBorderPaint)
        }

        val pad = cellSize * 0.24f
        val radius = cellSize * 0.28f
        xPaint.strokeWidth = cellSize * 0.13f
        oPaint.strokeWidth = cellSize * 0.13f

        for ((k, p) in cells) {
            val r = (k shr 32).toInt()
            val c = k.toInt()
            val x = boardPadding + (c - minC) * cellSize
            val y = boardPadding + (r - minR) * cellSize
            val cx = x + cellSize * 0.5f
            val cy = y + cellSize * 0.5f
            if (p == 1) {
                canvas.drawLine(x + pad, y + pad, x + cellSize - pad, y + cellSize - pad, xPaint)
                canvas.drawLine(x + cellSize - pad, y + pad, x + pad, y + cellSize - pad, xPaint)
            } else {
                canvas.drawCircle(cx, cy, radius, oPaint)
            }
        }

        if (winningLine.size >= 2) {
            val first = winningLine.first()
            val lastW = winningLine.last()
            val sx = boardPadding + (first.second - minC + 0.5f) * cellSize
            val sy = boardPadding + (first.first - minR + 0.5f) * cellSize
            val ex = boardPadding + (lastW.second - minC + 0.5f) * cellSize
            val ey = boardPadding + (lastW.first - minR + 0.5f) * cellSize
            winLinePaint.strokeWidth = cellSize * 0.15f
            canvas.drawLine(sx, sy, ex, ey, winLinePaint)
        }
    }

    override fun onDetachedFromWindow() {
        aiGeneration++
        mainHandler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    companion object {
        private val DIRS = arrayOf(intArrayOf(0, 1), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, -1))
        private const val SCORE_WIN = 50_000_000L
        private const val SCORE_LIVE4 = 2_000_000L
        private const val SCORE_FORK_44 = 1_500_000L
        private const val SCORE_FORK_43 = 1_000_000L
        private const val SCORE_FORK_33 = 350_000L
        private const val SCORE_DEAD4 = 120_000L
        private const val SCORE_LIVE3 = 35_000L
    }
}
