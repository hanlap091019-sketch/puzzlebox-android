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
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

enum class XiangqiMode(val label: String, val shortLabel: String) {
    AI_EASY("Đấu máy • Dễ", "AI Dễ"),
    AI_MEDIUM("Đấu máy • Vừa", "AI Vừa"),
    AI_HARD("Đấu máy • Khó", "AI Khó"),
    PVP("2 người chơi", "2 Người")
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
    var mode: XiangqiMode = XiangqiMode.AI_MEDIUM

    private var board = IntArray(rows * cols)
    private var redTurn = true
    private var selected = -1
    private var legalTargets: List<XMove> = emptyList()
    private var lastMove: XMove? = null
    private var aiThinking = false
    private var gameStatus = "" // "", "CHECK", "RED_WIN", "BLACK_WIN"

    private data class Snapshot(val board: IntArray, val redTurn: Boolean, val lastMove: XMove?)
    private val undoStack = ArrayList<Snapshot>()
    private val aiHandler = Handler(Looper.getMainLooper())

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
        newGame(XiangqiMode.AI_MEDIUM)
    }

    private fun idx(r: Int, c: Int) = r * cols + c

    fun newGame(newMode: XiangqiMode) {
        aiHandler.removeCallbacksAndMessages(null)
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
            aiThinking = true
            updateStatusAndNotify()
            aiHandler.postDelayed({
                val aiMove = chooseAiMove()
                aiThinking = false
                if (aiMove != null) executeMove(aiMove)
                else {
                    updateStatusAndNotify()
                    invalidate()
                }
            }, 150L)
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

    private fun isGeneralsFacing(b: IntArray): Boolean {
        var rr = -1; var rc = -1; var br = -1; var bc = -1
        for (r in 0..9) for (c in 3..5) {
            val p = b[idx(r, c)]
            if (p == 7) { rr = r; rc = c }
            else if (p == -7) { br = r; bc = c }
        }
        if (rr == -1 || br == -1 || rc != bc) return false
        for (r in (br + 1) until rr) {
            if (b[idx(r, rc)] != 0) return false
        }
        return true
    }

    private fun isGeneralInCheck(b: IntArray, red: Boolean): Boolean {
        if (isGeneralsFacing(b)) return true
        val target = if (red) 7 else -7
        var gr = -1; var gc = -1
        for (i in b.indices) {
            if (b[i] == target) {
                gr = i / cols; gc = i % cols; break
            }
        }
        if (gr == -1) return true
        val oppMoves = generatePseudoMoves(b, !red)
        return oppMoves.any { it.tr == gr && it.tc == gc }
    }

    private fun generateLegalMoves(b: IntArray, red: Boolean): List<XMove> {
        val pseudo = generatePseudoMoves(b, red)
        val legal = ArrayList<XMove>(pseudo.size)
        for (m in pseudo) {
            val copy = b.clone()
            copy[idx(m.tr, m.tc)] = copy[idx(m.fr, m.fc)]
            copy[idx(m.fr, m.fc)] = 0
            if (!isGeneralInCheck(copy, red)) legal.add(m)
        }
        return legal
    }

    private fun generatePseudoMoves(b: IntArray, red: Boolean): List<XMove> {
        val moves = ArrayList<XMove>()
        fun isEnemy(t: Int) = if (red) t < 0 else t > 0
        fun canLand(t: Int) = t == 0 || isEnemy(t)

        for (i in b.indices) {
            val p = b[i]
            if (p == 0 || (red && p < 0) || (!red && p > 0)) continue
            val r = i / cols; val c = i % cols
            when (abs(p)) {
                1 -> { // Soldier
                    val dr = if (red) -1 else 1
                    val nr = r + dr
                    if (nr in 0 until rows && canLand(b[idx(nr, c)])) moves.add(XMove(r, c, nr, c))
                    val crossed = if (red) r <= 4 else r >= 5
                    if (crossed) {
                        if (c - 1 >= 0 && canLand(b[idx(r, c - 1)])) moves.add(XMove(r, c, r, c - 1))
                        if (c + 1 < cols && canLand(b[idx(r, c + 1)])) moves.add(XMove(r, c, r, c + 1))
                    }
                }
                2 -> { // Cannon
                    val dirs = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
                    for ((dr, dc) in dirs) {
                        var nr = r + dr; var nc = c + dc
                        var jumped = false
                        while (nr in 0 until rows && nc in 0 until cols) {
                            val t = b[idx(nr, nc)]
                            if (!jumped) {
                                if (t == 0) moves.add(XMove(r, c, nr, nc))
                                else jumped = true
                            } else {
                                if (t != 0) {
                                    if (isEnemy(t)) moves.add(XMove(r, c, nr, nc))
                                    break
                                }
                            }
                            nr += dr; nc += dc
                        }
                    }
                }
                3 -> { // Chariot
                    val dirs = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
                    for ((dr, dc) in dirs) {
                        var nr = r + dr; var nc = c + dc
                        while (nr in 0 until rows && nc in 0 until cols) {
                            val t = b[idx(nr, nc)]
                            if (t == 0) moves.add(XMove(r, c, nr, nc))
                            else {
                                if (isEnemy(t)) moves.add(XMove(r, c, nr, nc))
                                break
                            }
                            nr += dr; nc += dc
                        }
                    }
                }
                4 -> { // Horse with leg blocking
                    val jumps = arrayOf(
                        intArrayOf(-2, -1, -1, 0), intArrayOf(-2, 1, -1, 0),
                        intArrayOf(2, -1, 1, 0), intArrayOf(2, 1, 1, 0),
                        intArrayOf(-1, -2, 0, -1), intArrayOf(1, -2, 0, -1),
                        intArrayOf(-1, 2, 0, 1), intArrayOf(1, 2, 0, 1)
                    )
                    for (j in jumps) {
                        val legR = r + j[2]; val legC = c + j[3]
                        val nr = r + j[0]; val nc = c + j[1]
                        if (nr in 0 until rows && nc in 0 until cols && b[idx(legR, legC)] == 0 && canLand(b[idx(nr, nc)])) {
                            moves.add(XMove(r, c, nr, nc))
                        }
                    }
                }
                5 -> { // Elephant with eye blocking & river limit
                    val steps = arrayOf(-2 to -2, -2 to 2, 2 to -2, 2 to 2)
                    for ((dr, dc) in steps) {
                        val nr = r + dr; val nc = c + dc
                        val eyeR = r + dr / 2; val eyeC = c + dc / 2
                        val sideOk = if (red) nr >= 5 else nr <= 4
                        if (nr in 0 until rows && nc in 0 until cols && sideOk && b[idx(eyeR, eyeC)] == 0 && canLand(b[idx(nr, nc)])) {
                            moves.add(XMove(r, c, nr, nc))
                        }
                    }
                }
                6 -> { // Advisor inside palace
                    val steps = arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
                    for ((dr, dc) in steps) {
                        val nr = r + dr; val nc = c + dc
                        val rowOk = if (red) nr in 7..9 else nr in 0..2
                        if (rowOk && nc in 3..5 && canLand(b[idx(nr, nc)])) moves.add(XMove(r, c, nr, nc))
                    }
                }
                7 -> { // General inside palace
                    val steps = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
                    for ((dr, dc) in steps) {
                        val nr = r + dr; val nc = c + dc
                        val rowOk = if (red) nr in 7..9 else nr in 0..2
                        if (rowOk && nc in 3..5 && canLand(b[idx(nr, nc)])) moves.add(XMove(r, c, nr, nc))
                    }
                }
            }
        }
        return moves
    }

    private fun evaluate(b: IntArray): Int {
        var score = 0
        for (i in b.indices) {
            val p = b[i]
            if (p == 0) continue
            val r = i / cols
            val base = when (abs(p)) {
                1 -> 100 + (if (p > 0) (if (r <= 4) 90 else 0) else (if (r >= 5) 90 else 0))
                2 -> 450
                3 -> 900
                4 -> 400
                5 -> 200
                6 -> 200
                7 -> 20000
                else -> 0
            }
            score += if (p > 0) base else -base
        }
        return score
    }

    private fun chooseAiMove(): XMove? {
        val moves = generateLegalMoves(board, redTurn)
        if (moves.isEmpty()) return null
        if (mode == XiangqiMode.AI_EASY && Random.nextFloat() < 0.35f) return moves.random()
        val depth = when (mode) {
            XiangqiMode.AI_EASY -> 1
            XiangqiMode.AI_MEDIUM -> 2
            XiangqiMode.AI_HARD -> 2 // depth 2 with capture ordering stays snappy on 9x10
            XiangqiMode.PVP -> 1
        }
        val ordered = moves.sortedByDescending { abs(board[idx(it.tr, it.tc)]) }
        var bestMove = ordered.first()
        var bestScore = Int.MAX_VALUE // AI plays Black (minimizing)
        for (m in ordered) {
            val copy = board.clone()
            copy[idx(m.tr, m.tc)] = copy[idx(m.fr, m.fc)]
            copy[idx(m.fr, m.fc)] = 0
            val s = minimax(copy, depth - 1, Int.MIN_VALUE, Int.MAX_VALUE, true)
            if (s < bestScore) {
                bestScore = s
                bestMove = m
            }
        }
        return bestMove
    }

    private fun minimax(b: IntArray, depth: Int, alphaIn: Int, betaIn: Int, maximizing: Boolean): Int {
        if (depth == 0) return evaluate(b)
        val moves = generateLegalMoves(b, maximizing)
        if (moves.isEmpty()) return if (maximizing) -100_000 else 100_000
        var alpha = alphaIn
        var beta = betaIn
        if (maximizing) {
            var best = Int.MIN_VALUE
            for (m in moves) {
                val copy = b.clone()
                copy[idx(m.tr, m.tc)] = copy[idx(m.fr, m.fc)]
                copy[idx(m.fr, m.fc)] = 0
                best = maxOf(best, minimax(copy, depth - 1, alpha, beta, false))
                alpha = maxOf(alpha, best)
                if (beta <= alpha) break
            }
            return best
        } else {
            var best = Int.MAX_VALUE
            for (m in moves) {
                val copy = b.clone()
                copy[idx(m.tr, m.tc)] = copy[idx(m.fr, m.fc)]
                copy[idx(m.fr, m.fc)] = 0
                best = minOf(best, minimax(copy, depth - 1, alpha, beta, true))
                beta = minOf(beta, best)
                if (beta <= alpha) break
            }
            return best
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
            mode = XiangqiMode.valueOf(parts[0])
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

        // River background
        rect.set(boardPadding, riverTop, endX, riverBot)
        canvas.drawRect(rect, riverBgPaint)

        // Horizontal lines
        for (r in 0 until rows) {
            val y = boardPadding + r * cellSize
            canvas.drawLine(boardPadding, y, endX, y, gridPaint)
        }
        // Vertical lines (broken across river except edges)
        for (c in 0 until cols) {
            val x = boardPadding + c * cellSize
            if (c == 0 || c == cols - 1) {
                canvas.drawLine(x, boardPadding, x, endY, gridPaint)
            } else {
                canvas.drawLine(x, boardPadding, x, riverTop, gridPaint)
                canvas.drawLine(x, riverBot, x, endY, gridPaint)
            }
        }
        // Palace diagonals
        val pxL = boardPadding + 3 * cellSize
        val pxR = boardPadding + 5 * cellSize
        canvas.drawLine(pxL, boardPadding, pxR, boardPadding + 2 * cellSize, gridPaint)
        canvas.drawLine(pxR, boardPadding, pxL, boardPadding + 2 * cellSize, gridPaint)
        canvas.drawLine(pxL, boardPadding + 7 * cellSize, pxR, endY, gridPaint)
        canvas.drawLine(pxR, boardPadding + 7 * cellSize, pxL, endY, gridPaint)

        // River text
        val ry = (riverTop + riverBot) * 0.5f - (riverTextPaint.descent() + riverTextPaint.ascent()) * 0.5f
        canvas.drawText("楚 河", boardPadding + 2f * cellSize, ry, riverTextPaint)
        canvas.drawText("漢 界", boardPadding + 6f * cellSize, ry, riverTextPaint)

        // Last move highlight
        lastMove?.let {
            val fx = boardPadding + it.fc * cellSize
            val fy = boardPadding + it.fr * cellSize
            val tx = boardPadding + it.tc * cellSize
            val ty = boardPadding + it.tr * cellSize
            canvas.drawCircle(fx, fy, cellSize * 0.36f, lastMovePaint)
            canvas.drawCircle(tx, ty, cellSize * 0.44f, lastMovePaint)
        }

        // Pieces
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

        // Legal move markers
        for (m in legalTargets) {
            val cx = boardPadding + m.tc * cellSize
            val cy = boardPadding + m.tr * cellSize
            if (board[idx(m.tr, m.tc)] != 0) canvas.drawCircle(cx, cy, radius + 2f, capRingPaint)
            else canvas.drawCircle(cx, cy, cellSize * 0.14f, dotPaint)
        }
    }

    override fun onDetachedFromWindow() {
        aiHandler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }
}
