package com.hanlap.puzzlebox.games.xiangqi

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import com.hanlap.puzzlebox.ui.ZoomableBoardView
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

enum class XiangqiMode(val level: Int, val label: String, val shortLabel: String) {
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
        fun fromSaved(name: String): XiangqiMode = when (name) {
            "AI_EASY" -> AI_2
            "AI_MEDIUM" -> AI_5
            "AI_HARD" -> AI_8
            else -> values().firstOrNull { it.name == name } ?: AI_5
        }
    }
}

// Piece encoding: >0 Red (bottom, moves first), <0 Black (top)
// 1=Soldier, 2=Cannon, 3=Chariot, 4=Horse, 5=Elephant, 6=Advisor, 7=General
data class XMove(val fr: Int, val fc: Int, val tr: Int, val tc: Int)

class XiangqiBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ZoomableBoardView(context, attrs, defStyleAttr) {

    private val rows = 10
    private val cols = 9
    var mode: XiangqiMode = XiangqiMode.AI_5

    private var board = IntArray(rows * cols)
    private var redTurn = true
    private var selected = -1
    private var legalTargets: List<XMove> = emptyList()
    private var lastMove: XMove? = null
    private var aiThinking = false
    @Volatile
    private var aiGeneration = 0
    private var gameStatus = "" // "", "CHECK", "RED_WIN", "BLACK_WIN"

    private data class Snapshot(val board: IntArray, val redTurn: Boolean, val lastMove: XMove?)
    private val undoStack = ArrayList<Snapshot>()
    private val mainHandler = Handler(Looper.getMainLooper())

    var onStateChanged: ((redTurn: Boolean, status: String, moveCount: Int, aiThinking: Boolean) -> Unit)? = null

    private val cellSize = 82f
    private val boardPadding = 58f
    private val rect = RectF()

    private val boardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2B2118") }
    private val boardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A16207")
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B48A5A")
        strokeWidth = 2.6f
    }
    private val riverBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E293B") }
    private val riverTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textAlign = Paint.Align.CENTER
        textSize = 36f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    private val pieceFillRed = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FEF3C7") }
    private val pieceFillBlack = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F1F5F9") }
    private val pieceBorderRed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DC2626")
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val pieceBorderBlack = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val selectedRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val lastMovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4438BDF8")
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CC10B981") }
    private val capRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CCEF4444")
        style = Paint.Style.STROKE
        strokeWidth = 5.5f
    }
    private val checkRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }

    init {
        setWorldSize((cols - 1) * cellSize + boardPadding * 2f, (rows - 1) * cellSize + boardPadding * 2f, resetCamera = true)
        newGame(XiangqiMode.AI_5)
    }

    private fun idx(r: Int, c: Int) = r * cols + c

    fun newGame(newMode: XiangqiMode) {
        aiGeneration++
        mainHandler.removeCallbacksAndMessages(null)
        mode = newMode
        board = intArrayOf(
            -3, -4, -5, -6, -7, -6, -5, -4, -3,
             0,  0,  0,  0,  0,  0,  0,  0,  0,
             0, -2,  0,  0,  0,  0,  0, -2,  0,
            -1,  0, -1,  0, -1,  0, -1,  0, -1,
             0,  0,  0,  0,  0,  0,  0,  0,  0,
             0,  0,  0,  0,  0,  0,  0,  0,  0,
             1,  0,  1,  0,  1,  0,  1,  0,  1,
             0,  2,  0,  0,  0,  0,  0,  2,  0,
             0,  0,  0,  0,  0,  0,  0,  0,  0,
             3,  4,  5,  6,  7,  6,  5,  4,  3
        )
        redTurn = true
        selected = -1
        legalTargets = emptyList()
        lastMove = null
        aiThinking = false
        undoStack.clear()
        updateStatusAndNotify()
        invalidate()
    }

    fun undo() {
        if (undoStack.isEmpty() || aiThinking) return
        aiGeneration++
        val steps = if (mode != XiangqiMode.PVP && redTurn && undoStack.size >= 2) 2 else 1
        repeat(steps) {
            if (undoStack.isNotEmpty()) {
                val snap = undoStack.removeAt(undoStack.lastIndex)
                board = snap.board
                redTurn = snap.redTurn
                lastMove = snap.lastMove
            }
        }
        selected = -1
        legalTargets = emptyList()
        updateStatusAndNotify()
        invalidate()
    }

    override fun onBoardTap(worldX: Float, worldY: Float) {
        if (aiThinking || gameStatus == "RED_WIN" || gameStatus == "BLACK_WIN") return
        if (mode != XiangqiMode.PVP && !redTurn) return

        val c = ((worldX - boardPadding) / cellSize).roundToInt()
        val r = ((worldY - boardPadding) / cellSize).roundToInt()
        if (r !in 0 until rows || c !in 0 until cols) return
        val sq = idx(r, c)

        if (selected >= 0) {
            val m = legalTargets.firstOrNull { it.tr == r && it.tc == c }
            if (m != null) {
                executeMove(m)
                return
            }
        }

        val p = board[sq]
        if ((redTurn && p > 0) || (!redTurn && p < 0)) {
            selected = sq
            legalTargets = generateLegalMoves(board, redTurn).filter { it.fr == r && it.fc == c }
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            invalidate()
        } else {
            selected = -1
            legalTargets = emptyList()
            invalidate()
        }
    }

    private fun executeMove(m: XMove) {
        undoStack.add(Snapshot(board.clone(), redTurn, lastMove))
        board[idx(m.tr, m.tc)] = board[idx(m.fr, m.fc)]
        board[idx(m.fr, m.fc)] = 0
        lastMove = m
        redTurn = !redTurn
        selected = -1
        legalTargets = emptyList()
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        updateStatusAndNotify()
        invalidate()

        if (mode != XiangqiMode.PVP && !redTurn && (gameStatus == "" || gameStatus == "CHECK")) {
            launchAiMove()
        }
    }

    private fun launchAiMove() {
        aiThinking = true
        updateStatusAndNotify()
        val gen = ++aiGeneration
        val boardCopy = board.clone()
        val level = mode.level

        thread {
            val aiMove = chooseAiMove(boardCopy, level)
            mainHandler.post {
                if (gen != aiGeneration) return@post
                aiThinking = false
                if (aiMove != null && (gameStatus == "" || gameStatus == "CHECK")) {
                    executeMove(aiMove)
                } else {
                    updateStatusAndNotify()
                    invalidate()
                }
            }
        }
    }

    private fun updateStatusAndNotify() {
        val legal = generateLegalMoves(board, redTurn)
        val inCheck = isGeneralInCheck(board, redTurn)
        gameStatus = when {
            legal.isEmpty() -> if (redTurn) "BLACK_WIN" else "RED_WIN"
            inCheck -> "CHECK"
            else -> ""
        }
        onStateChanged?.invoke(redTurn, gameStatus, undoStack.size, aiThinking)
    }

    /**
     * Fast direct check detection from the general's square (no full enemy move gen).
     */
    private fun isGeneralInCheck(b: IntArray, red: Boolean): Boolean {
        val sign = if (red) 1 else -1
        val opp = -sign
        val rowStart = if (red) 7 else 0
        val rowEnd = if (red) 9 else 2

        var gr = -1; var gc = -1
        for (r in rowStart..rowEnd) {
            for (c in 3..5) {
                if (b[idx(r, c)] == 7 * sign) {
                    gr = r; gc = c; break
                }
            }
            if (gr != -1) break
        }
        if (gr == -1) return true

        // 1. Orthogonal rays (Chariot, Cannon, and Flying General)
        for (k in ORTH_DR.indices) {
            val dr = ORTH_DR[k]; val dc = ORTH_DC[k]
            var nr = gr + dr; var nc = gc + dc
            var screenSeen = false
            while (nr in 0 until rows && nc in 0 until cols) {
                val p = b[idx(nr, nc)]
                if (p != 0) {
                    if (!screenSeen) {
                        if (p == 3 * opp || p == 7 * opp) return true
                        screenSeen = true
                    } else {
                        if (p == 2 * opp) return true
                        break
                    }
                }
                nr += dr; nc += dc
            }
        }

        // 2. Enemy Horse attacks (reverse-check leg blocking)
        for (j in HORSE_ATTACK_OFFSETS) {
            val hr = gr + j[0]; val hc = gc + j[1]
            val legR = gr + j[2]; val legC = gc + j[3]
            if (hr in 0 until rows && hc in 0 until cols &&
                b[idx(hr, hc)] == 4 * opp && b[idx(legR, legC)] == 0
            ) {
                return true
            }
        }

        // 3. Enemy Soldier attacks
        val enemyPawnForwardRow = if (red) gr - 1 else gr + 1
        if (enemyPawnForwardRow in 0 until rows && b[idx(enemyPawnForwardRow, gc)] == 1 * opp) return true
        if (gc - 1 >= 0 && b[idx(gr, gc - 1)] == 1 * opp) return true
        if (gc + 1 < cols && b[idx(gr, gc + 1)] == 1 * opp) return true

        return false
    }

    private fun generateLegalMoves(b: IntArray, red: Boolean, capturesOnly: Boolean = false): List<XMove> {
        val pseudo = generatePseudoMoves(b, red, capturesOnly)
        val legal = ArrayList<XMove>(pseudo.size)
        for (m in pseudo) {
            val from = idx(m.fr, m.fc)
            val to = idx(m.tr, m.tc)
            val cap = b[to]
            b[to] = b[from]
            b[from] = 0
            if (!isGeneralInCheck(b, red)) legal.add(m)
            b[from] = b[to]
            b[to] = cap
        }
        return legal
    }

    private fun generatePseudoMoves(b: IntArray, red: Boolean, capturesOnly: Boolean): List<XMove> {
        val moves = ArrayList<XMove>(if (capturesOnly) 12 else 40)
        fun isEnemy(t: Int) = if (red) t < 0 else t > 0
        fun canLand(t: Int) = if (capturesOnly) isEnemy(t) else (t == 0 || isEnemy(t))

        for (i in b.indices) {
            val p = b[i]
            if (p == 0 || (red && p < 0) || (!red && p > 0)) continue
            val r = i / cols; val c = i % cols
            when (abs(p)) {
                1 -> {
                    val dr = if (red) -1 else 1
                    val nr = r + dr
                    if (nr in 0 until rows && canLand(b[idx(nr, c)])) moves.add(XMove(r, c, nr, c))
                    val crossed = if (red) r <= 4 else r >= 5
                    if (crossed) {
                        if (c - 1 >= 0 && canLand(b[idx(r, c - 1)])) moves.add(XMove(r, c, r, c - 1))
                        if (c + 1 < cols && canLand(b[idx(r, c + 1)])) moves.add(XMove(r, c, r, c + 1))
                    }
                }
                2 -> {
                    for (k in ORTH_DR.indices) {
                        var nr = r + ORTH_DR[k]; var nc = c + ORTH_DC[k]
                        var jumped = false
                        while (nr in 0 until rows && nc in 0 until cols) {
                            val t = b[idx(nr, nc)]
                            if (!jumped) {
                                if (t == 0) {
                                    if (!capturesOnly) moves.add(XMove(r, c, nr, nc))
                                } else {
                                    jumped = true
                                }
                            } else {
                                if (t != 0) {
                                    if (isEnemy(t)) moves.add(XMove(r, c, nr, nc))
                                    break
                                }
                            }
                            nr += ORTH_DR[k]; nc += ORTH_DC[k]
                        }
                    }
                }
                3 -> {
                    for (k in ORTH_DR.indices) {
                        var nr = r + ORTH_DR[k]; var nc = c + ORTH_DC[k]
                        while (nr in 0 until rows && nc in 0 until cols) {
                            val t = b[idx(nr, nc)]
                            if (t == 0) {
                                if (!capturesOnly) moves.add(XMove(r, c, nr, nc))
                            } else {
                                if (isEnemy(t)) moves.add(XMove(r, c, nr, nc))
                                break
                            }
                            nr += ORTH_DR[k]; nc += ORTH_DC[k]
                        }
                    }
                }
                4 -> {
                    for (j in HORSE_JUMPS) {
                        val legR = r + j[2]; val legC = c + j[3]
                        val nr = r + j[0]; val nc = c + j[1]
                        if (nr in 0 until rows && nc in 0 until cols && b[idx(legR, legC)] == 0 && canLand(b[idx(nr, nc)])) {
                            moves.add(XMove(r, c, nr, nc))
                        }
                    }
                }
                5 -> {
                    for (k in DIAG_DR.indices) {
                        val dr = DIAG_DR[k]; val dc = DIAG_DC[k]
                        val nr = r + dr * 2; val nc = c + dc * 2
                        val eyeR = r + dr; val eyeC = c + dc
                        val sideOk = if (red) nr >= 5 else nr <= 4
                        if (nr in 0 until rows && nc in 0 until cols && sideOk && b[idx(eyeR, eyeC)] == 0 && canLand(b[idx(nr, nc)])) {
                            moves.add(XMove(r, c, nr, nc))
                        }
                    }
                }
                6 -> {
                    for (k in DIAG_DR.indices) {
                        val nr = r + DIAG_DR[k]; val nc = c + DIAG_DC[k]
                        val rowOk = if (red) nr in 7..9 else nr in 0..2
                        if (rowOk && nc in 3..5 && canLand(b[idx(nr, nc)])) moves.add(XMove(r, c, nr, nc))
                    }
                }
                7 -> {
                    for (k in ORTH_DR.indices) {
                        val nr = r + ORTH_DR[k]; val nc = c + ORTH_DC[k]
                        val rowOk = if (red) nr in 7..9 else nr in 0..2
                        if (rowOk && nc in 3..5 && canLand(b[idx(nr, nc)])) moves.add(XMove(r, c, nr, nc))
                    }
                }
            }
        }
        return moves
    }

    private fun pieceValue(p: Int): Int = when (abs(p)) {
        1 -> 100
        2 -> 460
        3 -> 950
        4 -> 420
        5 -> 210
        6 -> 210
        7 -> 20000
        else -> 0
    }

    private fun evaluate(b: IntArray): Int {
        var score = 0
        for (i in b.indices) {
            val p = b[i]
            if (p == 0) continue
            val isRed = p > 0
            val ap = abs(p)
            val r = i / cols
            val c = i % cols
            val relR = if (isRed) r else (9 - r) // 0 = enemy back rank, 9 = own back rank
            val symC = if (c <= 4) c else (8 - c) // 0 = edge, 4 = center file

            val pst = when (ap) {
                1 -> { // Soldier: big bonus after crossing river (relR <= 4) and centralizing
                    if (relR <= 4) 90 + (4 - relR) * 20 + symC * 12 else relR.let { (6 - it) * 6 }
                }
                2 -> { // Cannon: central file & enemy rank pressure
                    (if (symC == 4) 30 else symC * 6) + (if (relR in 2..4) 18 else 0)
                }
                3 -> { // Chariot: active open/enemy ranks & near center
                    (if (relR <= 4) 28 else 0) + (if (relR in 1..2) 20 else 0) + symC * 5
                }
                4 -> { // Horse: centralized & advanced
                    (symC * 10) + (if (relR in 2..5) 26 else if (relR == 6) 10 else 0)
                }
                5 -> if (relR == 7) 12 else 0
                6 -> if (relR == 8 && symC == 4) 14 else 0
                7 -> if (relR == 9 && symC == 4) 10 else 0
                else -> 0
            }
            val total = pieceValue(p) + pst
            score += if (isRed) total else -total
        }
        return score
    }

    private fun moveOrderScore(b: IntArray, m: XMove): Int {
        val victim = b[idx(m.tr, m.tc)]
        val attacker = b[idx(m.fr, m.fc)]
        var s = 0
        if (victim != 0) s += 10_000 + pieceValue(victim) * 10 - pieceValue(attacker)
        val center = 4 - abs(4 - m.tc)
        if (abs(attacker) == 1 && ((attacker > 0 && m.tr <= 4) || (attacker < 0 && m.tr >= 5))) s += 150
        return s + center * 6
    }

    private fun chooseAiMove(b: IntArray, level: Int): XMove? {
        val moves = generateLegalMoves(b, false)
        if (moves.isEmpty()) return null

        val randomChance = when (level) {
            1 -> 0.60f
            2 -> 0.32f
            3 -> 0.14f
            4 -> 0.05f
            else -> 0f
        }
        if (randomChance > 0f && Random.nextFloat() < randomChance) {
            return moves.random()
        }

        val maxDepth = when (level) {
            1 -> 1
            2 -> 1
            3 -> 2
            4 -> 2
            5 -> 3
            6 -> 3
            7 -> 3
            8 -> 4
            9 -> 4
            else -> 5 // Level 10: ultra strong
        }
        val useQuiescence = level >= 3
        val qDepthMax = when {
            level <= 4 -> 2
            level <= 7 -> 3
            else -> 5
        }
        val timeBudgetMs = when (level) {
            1, 2 -> 100L
            3 -> 160L
            4 -> 240L
            5 -> 400L
            6 -> 650L
            7 -> 950L
            8 -> 1500L
            9 -> 2200L
            else -> 3200L
        }
        val deadline = System.currentTimeMillis() + timeBudgetMs

        val orderedRoot = moves.sortedByDescending { moveOrderScore(b, it) }
        var bestMove = orderedRoot.first()

        for (depth in 1..maxDepth) {
            if (System.currentTimeMillis() >= deadline && depth > 1) break
            var iterBestMove = bestMove
            var iterBestScore = Int.MAX_VALUE // AI plays Black (minimizing)
            var alpha = -1_000_000
            var beta = 1_000_000
            var timedOut = false

            val candidates = if (depth > 1) {
                listOf(bestMove) + orderedRoot.filter { it != bestMove }
            } else {
                orderedRoot
            }

            for (m in candidates) {
                if (System.currentTimeMillis() >= deadline && depth > 1) {
                    timedOut = true
                    break
                }
                val from = idx(m.fr, m.fc)
                val to = idx(m.tr, m.tc)
                val cap = b[to]
                b[to] = b[from]
                b[from] = 0
                val s = minimax(b, depth - 1, alpha, beta, maximizing = true, useQuiescence, qDepthMax, deadline)
                b[from] = b[to]
                b[to] = cap

                if (s < iterBestScore) {
                    iterBestScore = s
                    iterBestMove = m
                }
                if (s < beta) beta = s
                if (iterBestScore <= -90_000) break
            }

            if (!timedOut) {
                bestMove = iterBestMove
                if (iterBestScore <= -90_000) break
            }
        }
        return bestMove
    }

    private fun minimax(
        b: IntArray,
        depth: Int,
        alphaIn: Int,
        betaIn: Int,
        maximizing: Boolean,
        useQ: Boolean,
        qDepthMax: Int,
        deadline: Long
    ): Int {
        if (System.currentTimeMillis() >= deadline) return evaluate(b)
        if (depth <= 0) {
            return if (useQ) quiescence(b, alphaIn, betaIn, maximizing, qDepthMax, deadline)
            else evaluate(b)
        }

        val moves = generateLegalMoves(b, maximizing)
        if (moves.isEmpty()) {
            return if (maximizing) -100_000 - depth else 100_000 + depth
        }

        val ordered = moves.sortedByDescending { moveOrderScore(b, it) }
        var alpha = alphaIn
        var beta = betaIn

        if (maximizing) {
            var best = Int.MIN_VALUE / 2
            for (m in ordered) {
                val from = idx(m.fr, m.fc)
                val to = idx(m.tr, m.tc)
                val cap = b[to]
                b[to] = b[from]
                b[from] = 0
                val s = minimax(b, depth - 1, alpha, beta, false, useQ, qDepthMax, deadline)
                b[from] = b[to]
                b[to] = cap
                if (s > best) best = s
                if (s > alpha) alpha = s
                if (beta <= alpha) break
            }
            return best
        } else {
            var best = Int.MAX_VALUE / 2
            for (m in ordered) {
                val from = idx(m.fr, m.fc)
                val to = idx(m.tr, m.tc)
                val cap = b[to]
                b[to] = b[from]
                b[from] = 0
                val s = minimax(b, depth - 1, alpha, beta, true, useQ, qDepthMax, deadline)
                b[from] = b[to]
                b[to] = cap
                if (s < best) best = s
                if (s < beta) beta = s
                if (beta <= alpha) break
            }
            return best
        }
    }

    private fun quiescence(
        b: IntArray,
        alphaIn: Int,
        betaIn: Int,
        maximizing: Boolean,
        qDepth: Int,
        deadline: Long
    ): Int {
        val standPat = evaluate(b)
        if (qDepth <= 0 || System.currentTimeMillis() >= deadline) return standPat

        var alpha = alphaIn
        var beta = betaIn
        if (maximizing) {
            if (standPat >= beta) return beta
            if (standPat > alpha) alpha = standPat
        } else {
            if (standPat <= alpha) return alpha
            if (standPat < beta) beta = standPat
        }

        val captures = generateLegalMoves(b, maximizing, capturesOnly = true)
            .sortedByDescending { moveOrderScore(b, it) }

        if (maximizing) {
            for (m in captures) {
                val from = idx(m.fr, m.fc)
                val to = idx(m.tr, m.tc)
                val cap = b[to]
                b[to] = b[from]
                b[from] = 0
                val score = quiescence(b, alpha, beta, false, qDepth - 1, deadline)
                b[from] = b[to]
                b[to] = cap
                if (score >= beta) return beta
                if (score > alpha) alpha = score
            }
            return alpha
        } else {
            for (m in captures) {
                val from = idx(m.fr, m.fc)
                val to = idx(m.tr, m.tc)
                val cap = b[to]
                b[to] = b[from]
                b[from] = 0
                val score = quiescence(b, alpha, beta, true, qDepth - 1, deadline)
                b[from] = b[to]
                b[to] = cap
                if (score <= alpha) return alpha
                if (score < beta) beta = score
            }
            return beta
        }
    }

    private fun pieceChar(p: Int): String = when (p) {
        1 -> "兵"; 2 -> "炮"; 3 -> "俥"; 4 -> "傌"; 5 -> "相"; 6 -> "仕"; 7 -> "帥"
        -1 -> "卒"; -2 -> "砲"; -3 -> "車"; -4 -> "馬"; -5 -> "象"; -6 -> "士"; -7 -> "將"
        else -> ""
    }

    fun serialize(): String {
        val lm = lastMove?.let { "${it.fr},${it.fc},${it.tr},${it.tc}" } ?: ""
        return "${mode.name}|${if (redTurn) 1 else 0}|${board.joinToString(",")}|$lm"
    }

    fun restore(data: String): Boolean {
        return try {
            val parts = data.split('|')
            if (parts.size < 4) return false
            mode = XiangqiMode.fromSaved(parts[0])
            redTurn = parts[1] == "1"
            val vals = parts[2].split(',')
            if (vals.size != rows * cols) return false
            board = IntArray(rows * cols) { vals[it].toInt() }
            lastMove = if (parts[3].isNotBlank()) {
                val m = parts[3].split(',').map { it.toInt() }
                if (m.size == 4) XMove(m[0], m[1], m[2], m[3]) else null
            } else null
            selected = -1
            legalTargets = emptyList()
            undoStack.clear()
            updateStatusAndNotify()
            invalidate()
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun onDrawBoard(canvas: Canvas) {
        rect.set(0f, 0f, worldWidth, worldHeight)
        canvas.drawRoundRect(rect, 20f, 20f, boardBgPaint)
        canvas.drawRoundRect(rect, 20f, 20f, boardBorderPaint)

        val endX = boardPadding + (cols - 1) * cellSize
        val endY = boardPadding + (rows - 1) * cellSize
        val riverTop = boardPadding + 4 * cellSize
        val riverBot = boardPadding + 5 * cellSize

        rect.set(boardPadding, riverTop, endX, riverBot)
        canvas.drawRect(rect, riverBgPaint)

        for (r in 0 until rows) {
            val y = boardPadding + r * cellSize
            canvas.drawLine(boardPadding, y, endX, y, gridPaint)
        }
        for (c in 0 until cols) {
            val x = boardPadding + c * cellSize
            if (c == 0 || c == cols - 1) {
                canvas.drawLine(x, boardPadding, x, endY, gridPaint)
            } else {
                canvas.drawLine(x, boardPadding, x, riverTop, gridPaint)
                canvas.drawLine(x, riverBot, x, endY, gridPaint)
            }
        }
        val pxL = boardPadding + 3 * cellSize
        val pxR = boardPadding + 5 * cellSize
        canvas.drawLine(pxL, boardPadding, pxR, boardPadding + 2 * cellSize, gridPaint)
        canvas.drawLine(pxR, boardPadding, pxL, boardPadding + 2 * cellSize, gridPaint)
        canvas.drawLine(pxL, boardPadding + 7 * cellSize, pxR, endY, gridPaint)
        canvas.drawLine(pxR, boardPadding + 7 * cellSize, pxL, endY, gridPaint)

        val ry = (riverTop + riverBot) * 0.5f - (riverTextPaint.descent() + riverTextPaint.ascent()) * 0.5f
        canvas.drawText("楚 河", boardPadding + 2f * cellSize, ry, riverTextPaint)
        canvas.drawText("漢 界", boardPadding + 6f * cellSize, ry, riverTextPaint)

        lastMove?.let {
            val fx = boardPadding + it.fc * cellSize
            val fy = boardPadding + it.fr * cellSize
            val tx = boardPadding + it.tc * cellSize
            val ty = boardPadding + it.tr * cellSize
            canvas.drawCircle(fx, fy, cellSize * 0.36f, lastMovePaint)
            canvas.drawCircle(tx, ty, cellSize * 0.44f, lastMovePaint)
        }

        val radius = cellSize * 0.42f
        textPaint.textSize = cellSize * 0.46f
        val textOffset = (textPaint.descent() + textPaint.ascent()) * 0.5f
        val checkGeneral = if (gameStatus == "CHECK" || gameStatus == "RED_WIN" || gameStatus == "BLACK_WIN") {
            if (redTurn) 7 else -7
        } else 0

        for (i in board.indices) {
            val p = board[i]
            if (p == 0) continue
            val r = i / cols; val c = i % cols
            val cx = boardPadding + c * cellSize
            val cy = boardPadding + r * cellSize
            canvas.drawCircle(cx, cy, radius, if (p > 0) pieceFillRed else pieceFillBlack)
            canvas.drawCircle(cx, cy, radius, if (p > 0) pieceBorderRed else pieceBorderBlack)
            if (i == selected) canvas.drawCircle(cx, cy, radius + 4f, selectedRingPaint)
            if (p == checkGeneral) canvas.drawCircle(cx, cy, radius + 6f, checkRingPaint)

            textPaint.color = if (p > 0) Color.parseColor("#DC2626") else Color.parseColor("#0F172A")
            canvas.drawText(pieceChar(p), cx, cy - textOffset, textPaint)
        }

        for (m in legalTargets) {
            val cx = boardPadding + m.tc * cellSize
            val cy = boardPadding + m.tr * cellSize
            if (board[idx(m.tr, m.tc)] != 0) canvas.drawCircle(cx, cy, radius + 2f, capRingPaint)
            else canvas.drawCircle(cx, cy, cellSize * 0.14f, dotPaint)
        }
    }

    override fun onDetachedFromWindow() {
        aiGeneration++
        mainHandler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    companion object {
        private val ORTH_DR = intArrayOf(-1, 1, 0, 0)
        private val ORTH_DC = intArrayOf(0, 0, -1, 1)
        private val DIAG_DR = intArrayOf(-1, -1, 1, 1)
        private val DIAG_DC = intArrayOf(-1, 1, -1, 1)
        private val HORSE_JUMPS = arrayOf(
            intArrayOf(-2, -1, -1, 0), intArrayOf(-2, 1, -1, 0),
            intArrayOf(2, -1, 1, 0), intArrayOf(2, 1, 1, 0),
            intArrayOf(-1, -2, 0, -1), intArrayOf(1, -2, 0, -1),
            intArrayOf(-1, 2, 0, 1), intArrayOf(1, 2, 0, 1)
        )
        // Reverse offsets from General square to enemy Horse + its blocking leg
        private val HORSE_ATTACK_OFFSETS = arrayOf(
            intArrayOf(-2, -1, -1, -1), intArrayOf(-2, 1, -1, 1),
            intArrayOf(2, -1, 1, -1), intArrayOf(2, 1, 1, 1),
            intArrayOf(-1, -2, -1, -1), intArrayOf(1, -2, 1, -1),
            intArrayOf(-1, 2, -1, 1), intArrayOf(1, 2, 1, 1)
        )
    }
}
