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
import kotlin.math.floor
import kotlin.math.max
import kotlin.random.Random

enum class CaroMode(val label: String) {
    AI_EASY("Đấu máy • Dễ"),
    AI_MEDIUM("Đấu máy • Vừa"),
    AI_HARD("Đấu máy • Khó"),
    PVP("2 người chơi")
}

class CaroBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ZoomableBoardView(context, attrs, defStyleAttr) {

    var boardSize = 15
        private set
    var mode = CaroMode.AI_MEDIUM

    // 0 = empty, 1 = X, 2 = O
    private var board = IntArray(0)
    private val history = ArrayList<Int>()
    private var currentPlayer = 1
    private var winner = 0 // 0 = ongoing, 1 = X, 2 = O, 3 = draw
    private var winningLine: List<Pair<Int, Int>> = emptyList()
    private var aiThinking = false

    private val aiHandler = Handler(Looper.getMainLooper())

    var onStateChanged: ((currentPlayer: Int, winner: Int, moveCount: Int, aiThinking: Boolean) -> Unit)? = null

    private val cellSize = 62f
    private val boardPadding = 24f
    private val rect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111827") }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        strokeWidth = 2f
    }
    private val majorGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#475569")
        strokeWidth = 2.6f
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
        newGame(15, CaroMode.AI_MEDIUM)
    }

    fun newGame(size: Int, newMode: CaroMode) {
        aiHandler.removeCallbacksAndMessages(null)
        boardSize = size
        mode = newMode
        board = IntArray(size * size)
        history.clear()
        currentPlayer = 1
        winner = 0
        winningLine = emptyList()
        aiThinking = false
        setWorldSize(
            size * cellSize + boardPadding * 2f,
            size * cellSize + boardPadding * 2f,
            resetCamera = true
        )
        notifyState()
    }

    fun undo() {
        if (history.isEmpty() || aiThinking) return
        if (mode != CaroMode.PVP && currentPlayer == 1 && history.size >= 2) {
            // Undo AI + player move
            repeat(2) {
                if (history.isNotEmpty()) {
                    val last = history.removeAt(history.lastIndex)
                    board[last] = 0
                }
            }
            currentPlayer = 1
        } else {
            val last = history.removeAt(history.lastIndex)
            board[last] = 0
            currentPlayer = if (currentPlayer == 1) 2 else 1
        }
        winner = 0
        winningLine = emptyList()
        notifyState()
        invalidate()
    }

    private fun idx(r: Int, c: Int) = r * boardSize + c

    override fun onBoardTap(worldX: Float, worldY: Float) {
        if (winner != 0 || aiThinking) return
        if (mode != CaroMode.PVP && currentPlayer == 2) return

        val c = floor((worldX - boardPadding) / cellSize).toInt()
        val r = floor((worldY - boardPadding) / cellSize).toInt()
        if (r !in 0 until boardSize || c !in 0 until boardSize) return
        if (board[idx(r, c)] != 0) return

        placePiece(r, c)

        if (winner == 0 && mode != CaroMode.PVP && currentPlayer == 2) {
            aiThinking = true
            notifyState()
            aiHandler.postDelayed({
                val (ar, ac) = chooseAiMove()
                aiThinking = false
                if (winner == 0 && ar in 0 until boardSize && ac in 0 until boardSize && board[idx(ar, ac)] == 0) {
                    placePiece(ar, ac)
                }
            }, 180L)
        }
    }

    private fun placePiece(r: Int, c: Int) {
        val i = idx(r, c)
        board[i] = currentPlayer
        history.add(i)
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

        val line = findWinningLine(r, c, currentPlayer)
        if (line != null) {
            winner = currentPlayer
            winningLine = line
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        } else if (history.size == boardSize * boardSize) {
            winner = 3
        } else {
            currentPlayer = if (currentPlayer == 1) 2 else 1
        }
        notifyState()
        invalidate()
    }

    private fun findWinningLine(r: Int, c: Int, player: Int): List<Pair<Int, Int>>? {
        val dirs = arrayOf(intArrayOf(0, 1), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, -1))
        for (d in dirs) {
            val dr = d[0]
            val dc = d[1]
            val cells = ArrayList<Pair<Int, Int>>()
            cells.add(r to c)

            var nr = r + dr
            var nc = c + dc
            while (nr in 0 until boardSize && nc in 0 until boardSize && board[idx(nr, nc)] == player) {
                cells.add(nr to nc)
                nr += dr
                nc += dc
            }
            nr = r - dr
            nc = c - dc
            while (nr in 0 until boardSize && nc in 0 until boardSize && board[idx(nr, nc)] == player) {
                cells.add(0, nr to nc)
                nr -= dr
                nc -= dc
            }
            if (cells.size >= 5) return cells
        }
        return null
    }

    private fun chooseAiMove(): Pair<Int, Int> {
        if (history.isEmpty()) {
            val center = boardSize / 2
            return center to center
        }

        // Gather candidate empty cells within radius 2 of existing stones
        val candidates = ArrayList<Pair<Int, Int>>()
        val seen = BooleanArray(boardSize * boardSize)
        val radius = 2
        for (pos in history) {
            val pr = pos / boardSize
            val pc = pos % boardSize
            for (dr in -radius..radius) {
                for (dc in -radius..radius) {
                    val nr = pr + dr
                    val nc = pc + dc
                    if (nr in 0 until boardSize && nc in 0 until boardSize) {
                        val ni = idx(nr, nc)
                        if (!seen[ni] && board[ni] == 0) {
                            seen[ni] = true
                            candidates.add(nr to nc)
                        }
                    }
                }
            }
        }
        if (candidates.isEmpty()) {
            val center = boardSize / 2
            return center to center
        }

        var bestScore = Long.MIN_VALUE
        var bestMove = candidates[0]
        val defenseWeight = when (mode) {
            CaroMode.AI_EASY -> 0.55
            CaroMode.AI_MEDIUM -> 0.92
            CaroMode.AI_HARD -> 1.12
            CaroMode.PVP -> 1.0
        }
        val noise = when (mode) {
            CaroMode.AI_EASY -> 400
            CaroMode.AI_MEDIUM -> 25
            CaroMode.AI_HARD -> 5
            CaroMode.PVP -> 0
        }
        val center = boardSize / 2f

        for ((r, c) in candidates) {
            val attack = evaluateCell(r, c, 2)
            val defend = evaluateCell(r, c, 1)
            val distBonus = (boardSize - (kotlin.math.abs(r - center) + kotlin.math.abs(c - center))).toLong()
            val score = (attack + defend * defenseWeight).toLong() + distBonus +
                (if (noise > 0) Random.nextInt(noise) else 0)
            if (score > bestScore) {
                bestScore = score
                bestMove = r to c
            }
        }
        return bestMove
    }

    private fun evaluateCell(r: Int, c: Int, player: Int): Long {
        val dirs = arrayOf(intArrayOf(0, 1), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, -1))
        var total = 0L
        for (d in dirs) {
            val dr = d[0]
            val dc = d[1]
            var count = 1
            var openEnds = 0

            var nr = r + dr
            var nc = c + dc
            while (nr in 0 until boardSize && nc in 0 until boardSize && board[idx(nr, nc)] == player) {
                count++
                nr += dr
                nc += dc
            }
            if (nr in 0 until boardSize && nc in 0 until boardSize && board[idx(nr, nc)] == 0) openEnds++

            nr = r - dr
            nc = c - dc
            while (nr in 0 until boardSize && nc in 0 until boardSize && board[idx(nr, nc)] == player) {
                count++
                nr -= dr
                nc -= dc
            }
            if (nr in 0 until boardSize && nc in 0 until boardSize && board[idx(nr, nc)] == 0) openEnds++

            total += patternScore(count, openEnds)
        }
        return total
    }

    private fun patternScore(count: Int, openEnds: Int): Long {
        return when {
            count >= 5 -> 1_000_000L
            count == 4 && openEnds == 2 -> 120_000L
            count == 4 && openEnds == 1 -> 20_000L
            count == 3 && openEnds == 2 -> 12_000L
            count == 3 && openEnds == 1 -> 1_200L
            count == 2 && openEnds == 2 -> 800L
            count == 2 && openEnds == 1 -> 120L
            count == 1 && openEnds == 2 -> 25L
            else -> 0L
        }
    }

    private fun notifyState() {
        onStateChanged?.invoke(currentPlayer, winner, history.size, aiThinking)
    }

    override fun onDrawBoard(canvas: Canvas) {
        rect.set(0f, 0f, worldWidth, worldHeight)
        canvas.drawRoundRect(rect, 18f, 18f, bgPaint)
        canvas.drawRoundRect(rect, 18f, 18f, borderPaint)

        val endX = boardPadding + boardSize * cellSize
        val endY = boardPadding + boardSize * cellSize

        for (i in 0..boardSize) {
            val pos = boardPadding + i * cellSize
            val p = if (i % 5 == 0) majorGridPaint else gridPaint
            canvas.drawLine(pos, boardPadding, pos, endY, p)
            canvas.drawLine(boardPadding, pos, endX, pos, p)
        }

        // Center star dot
        val mid = boardSize / 2
        val cxMid = boardPadding + (mid + 0.5f) * cellSize
        canvas.drawCircle(cxMid, cxMid, 6f, dotPaint)

        // Highlight last move
        val lastIdx = history.lastOrNull() ?: -1
        if (lastIdx >= 0) {
            val lr = lastIdx / boardSize
            val lc = lastIdx % boardSize
            val lx = boardPadding + lc * cellSize
            val ly = boardPadding + lr * cellSize
            rect.set(lx + 2f, ly + 2f, lx + cellSize - 2f, ly + cellSize - 2f)
            canvas.drawRoundRect(rect, 8f, 8f, lastMovePaint)
            canvas.drawRoundRect(rect, 8f, 8f, lastMoveBorderPaint)
        }

        // Draw pieces
        val pad = cellSize * 0.24f
        val radius = cellSize * 0.28f
        for (r in 0 until boardSize) {
            for (c in 0 until boardSize) {
                val p = board[idx(r, c)]
                if (p == 0) continue
                val x = boardPadding + c * cellSize
                val y = boardPadding + r * cellSize
                val cx = x + cellSize * 0.5f
                val cy = y + cellSize * 0.5f
                if (p == 1) {
                    canvas.drawLine(x + pad, y + pad, x + cellSize - pad, y + cellSize - pad, xPaint)
                    canvas.drawLine(x + cellSize - pad, y + pad, x + pad, y + cellSize - pad, xPaint)
                } else {
                    canvas.drawCircle(cx, cy, radius, oPaint)
                }
            }
        }

        // Draw winning line
        if (winningLine.size >= 2) {
            val first = winningLine.first()
            val last = winningLine.last()
            val sx = boardPadding + (first.second + 0.5f) * cellSize
            val sy = boardPadding + (first.first + 0.5f) * cellSize
            val ex = boardPadding + (last.second + 0.5f) * cellSize
            val ey = boardPadding + (last.first + 0.5f) * cellSize
            canvas.drawLine(sx, sy, ex, ey, winLinePaint)
        }
    }

    override fun onDetachedFromWindow() {
        aiHandler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }
}
