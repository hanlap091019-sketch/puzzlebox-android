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
import kotlin.math.abs
import kotlin.math.floor
import kotlin.random.Random

enum class CaroMode(val label: String) {
    AI_EASY("Đấu máy • Dễ"),
    AI_MEDIUM("Đấu máy • Vừa"),
    AI_HARD("Đấu máy • Khó"),
    PVP("2 người chơi")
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
    var mode: CaroMode = CaroMode.AI_MEDIUM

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

    private val aiHandler = Handler(Looper.getMainLooper())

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
        newGame(CaroBoardType.INFINITE, CaroMode.AI_MEDIUM)
    }

    private fun key(r: Int, c: Int): Long = (r.toLong() shl 32) or (c.toLong() and 0xFFFFFFFFL)

    private fun rowsCount(): Int = maxR - minR + 1
    private fun colsCount(): Int = maxC - minC + 1
    private fun winTarget(): Int = if (boardType == CaroBoardType.CLASSIC_3X3) 3 else 5

    fun newGame(type: CaroBoardType, newMode: CaroMode) {
        aiHandler.removeCallbacksAndMessages(null)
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
            aiThinking = true
            notifyState()
            aiHandler.postDelayed({
                val (ar, ac) = chooseAiMove()
                aiThinking = false
                if (winner == 0 && !cells.containsKey(key(ar, ac))) {
                    placePiece(ar, ac)
                }
            }, 160L)
        }
    }

    private fun placePiece(r: Int, c: Int) {
        cells[key(r, c)] = currentPlayer
        history.add(r to c)
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

        // Auto-expand infinite board when placing near any border
        if (boardType == CaroBoardType.INFINITE) {
            maybeExpandBounds(r, c)
        }

        val line = findWinningLine(r, c, currentPlayer)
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
            // Shift camera so existing stones remain completely stationary on screen
            expandWorldSize(newW, newH, expandLeft * cellSize, expandTop * cellSize)
        }
    }

    private fun findWinningLine(r: Int, c: Int, player: Int): List<Pair<Int, Int>>? {
        val need = winTarget()
        val dirs = arrayOf(intArrayOf(0, 1), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, -1))
        for (d in dirs) {
            val dr = d[0]
            val dc = d[1]
            val line = ArrayList<Pair<Int, Int>>()
            line.add(r to c)

            var nr = r + dr
            var nc = c + dc
            while (cells[key(nr, nc)] == player) {
                line.add(nr to nc)
                nr += dr
                nc += dc
            }
            nr = r - dr
            nc = c - dc
            while (cells[key(nr, nc)] == player) {
                line.add(0, nr to nc)
                nr -= dr
                nc -= dc
            }
            if (line.size >= need) return line
        }
        return null
    }

    private fun chooseAiMove(): Pair<Int, Int> {
        if (boardType == CaroBoardType.CLASSIC_3X3) {
            return choose3x3AiMove()
        }
        if (history.isEmpty()) return 0 to 0

        val candidates = ArrayList<Pair<Int, Int>>()
        val seen = HashSet<Long>()
        val radius = 2
        for ((pr, pc) in history) {
            for (dr in -radius..radius) {
                for (dc in -radius..radius) {
                    val nr = pr + dr
                    val nc = pc + dc
                    val k = key(nr, nc)
                    if (!cells.containsKey(k) && seen.add(k)) {
                        candidates.add(nr to nc)
                    }
                }
            }
        }
        if (candidates.isEmpty()) return 0 to 0

        var bestScore = Long.MIN_VALUE
        var bestMove = candidates[0]
        val defenseWeight = when (mode) {
            CaroMode.AI_EASY -> 0.55
            CaroMode.AI_MEDIUM -> 0.94
            CaroMode.AI_HARD -> 1.14
            CaroMode.PVP -> 1.0
        }
        val noise = when (mode) {
            CaroMode.AI_EASY -> 350
            CaroMode.AI_MEDIUM -> 25
            CaroMode.AI_HARD -> 4
            CaroMode.PVP -> 0
        }

        for ((r, c) in candidates) {
            val attack = evaluateInfiniteCell(r, c, 2)
            val defend = evaluateInfiniteCell(r, c, 1)
            val centerBonus = (20 - (abs(r) + abs(c))).coerceAtLeast(0).toLong()
            val score = (attack + defend * defenseWeight).toLong() + centerBonus +
                (if (noise > 0) Random.nextInt(noise) else 0)
            if (score > bestScore) {
                bestScore = score
                bestMove = r to c
            }
        }
        return bestMove
    }

    private fun choose3x3AiMove(): Pair<Int, Int> {
        val empties = ArrayList<Pair<Int, Int>>()
        for (r in 0..2) {
            for (c in 0..2) {
                if (!cells.containsKey(key(r, c))) empties.add(r to c)
            }
        }
        if (empties.isEmpty()) return 0 to 0
        if (mode == CaroMode.AI_EASY && Random.nextFloat() < 0.45f) {
            return empties.random()
        }
        // Win immediately if possible
        for ((r, c) in empties) {
            cells[key(r, c)] = 2
            val win = findWinningLine(r, c, 2) != null
            cells.remove(key(r, c))
            if (win) return r to c
        }
        // Block X win
        for ((r, c) in empties) {
            cells[key(r, c)] = 1
            val win = findWinningLine(r, c, 1) != null
            cells.remove(key(r, c))
            if (win) return r to c
        }
        if (!cells.containsKey(key(1, 1))) return 1 to 1
        val corners = listOf(0 to 0, 0 to 2, 2 to 0, 2 to 2).filter { !cells.containsKey(key(it.first, it.second)) }
        if (corners.isNotEmpty() && mode == CaroMode.AI_HARD) return corners.random()
        return empties.random()
    }

    private fun evaluateInfiniteCell(r: Int, c: Int, player: Int): Long {
        val dirs = arrayOf(intArrayOf(0, 1), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, -1))
        var total = 0L
        for (d in dirs) {
            val dr = d[0]
            val dc = d[1]
            var count = 1
            var openEnds = 0

            var nr = r + dr
            var nc = c + dc
            while (cells[key(nr, nc)] == player) {
                count++
                nr += dr
                nc += dc
            }
            if (!cells.containsKey(key(nr, nc))) openEnds++

            nr = r - dr
            nc = c - dc
            while (cells[key(nr, nc)] == player) {
                count++
                nr -= dr
                nc -= dc
            }
            if (!cells.containsKey(key(nr, nc))) openEnds++

            total += when {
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
        return total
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
            mode = CaroMode.valueOf(parts[1])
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
                    winningLine = findWinningLine(last.first, last.second, winner) ?: emptyList()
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

        // Origin dot for infinite mode
        if (boardType == CaroBoardType.INFINITE && 0 in minR..maxR && 0 in minC..maxC) {
            val cxMid = boardPadding + (0 - minC + 0.5f) * cellSize
            val cyMid = boardPadding + (0 - minR + 0.5f) * cellSize
            canvas.drawCircle(cxMid, cyMid, 6f, dotPaint)
        }

        // Last move highlight
        val last = history.lastOrNull()
        if (last != null) {
            val lx = boardPadding + (last.second - minC) * cellSize
            val ly = boardPadding + (last.first - minR) * cellSize
            rect.set(lx + 2f, ly + 2f, lx + cellSize - 2f, ly + cellSize - 2f)
            canvas.drawRoundRect(rect, 8f, 8f, lastMovePaint)
            canvas.drawRoundRect(rect, 8f, 8f, lastMoveBorderPaint)
        }

        // Pieces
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

        // Winning line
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
        aiHandler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }
}
