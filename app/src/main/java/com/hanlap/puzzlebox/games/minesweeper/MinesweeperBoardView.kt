package com.hanlap.puzzlebox.games.minesweeper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import com.hanlap.puzzlebox.ui.ZoomableBoardView
import kotlin.math.floor
import kotlin.random.Random

data class MinesweeperPreset(
    val label: String,
    val rows: Int,
    val cols: Int,
    val mines: Int
)

enum class GameStatus { READY, PLAYING, WON, LOST }

class MinesweeperBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ZoomableBoardView(context, attrs, defStyleAttr) {

    var rows = 9
        private set
    var cols = 9
        private set
    var totalMines = 10
        private set

    var flagMode = false
    var status = GameStatus.READY
        private set

    var onStateChanged: ((remainingMines: Int, status: GameStatus) -> Unit)? = null
    var onFirstMove: (() -> Unit)? = null

    private var cellSize = 64f
    private var boardPadding = 16f

    private var mines = BooleanArray(0)
    private var revealed = BooleanArray(0)
    private var flagged = BooleanArray(0)
    private var adjacent = IntArray(0)
    private var explodedIndex = -1
    private var firstClickDone = false
    private var revealedCount = 0
    private var flaggedCount = 0

    private val rect = RectF()
    private val path = Path()

    private val boardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111827") }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val hiddenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#273449") }
    private val hiddenHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#334155") }
    private val revealedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A") }
    private val revealedAltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#131C31") }
    private val explodedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#991B1B") }
    private val wrongFlagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#7F1D1D") }
    private val flagPolePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        strokeWidth = 4f
        strokeCap = Paint.Cap.ROUND
    }
    private val flagClothPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F43F5E") }
    private val minePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E2E8F0") }
    private val mineCenterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F43F5E") }
    private val xPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FB7185")
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }
    private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val numberColors = intArrayOf(
        Color.TRANSPARENT,
        Color.parseColor("#38BDF8"), // 1
        Color.parseColor("#34D399"), // 2
        Color.parseColor("#FB7185"), // 3
        Color.parseColor("#A78BFA"), // 4
        Color.parseColor("#FBBF24"), // 5
        Color.parseColor("#2DD4BF"), // 6
        Color.parseColor("#F472B6"), // 7
        Color.parseColor("#CBD5E1")  // 8
    )

    init {
        newGame(9, 9, 10)
    }

    fun newGame(rows: Int, cols: Int, minesCount: Int) {
        this.rows = rows
        this.cols = cols
        this.totalMines = minesCount.coerceAtMost(rows * cols - 10).coerceAtLeast(1)

        val size = rows * cols
        mines = BooleanArray(size)
        revealed = BooleanArray(size)
        flagged = BooleanArray(size)
        adjacent = IntArray(size)
        explodedIndex = -1
        firstClickDone = false
        revealedCount = 0
        flaggedCount = 0
        status = GameStatus.READY

        setWorldSize(
            cols * cellSize + boardPadding * 2f,
            rows * cellSize + boardPadding * 2f,
            resetCamera = true
        )
        notifyState()
    }

    private fun idx(r: Int, c: Int) = r * cols + c

    private fun generateMines(safeR: Int, safeC: Int) {
        val candidates = ArrayList<Int>(rows * cols)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val isSafeZone = kotlin.math.abs(r - safeR) <= 1 && kotlin.math.abs(c - safeC) <= 1
                if (!isSafeZone) candidates.add(idx(r, c))
            }
        }
        // Fallback if board is very dense
        if (candidates.size < totalMines) {
            candidates.clear()
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    if (!(r == safeR && c == safeC)) candidates.add(idx(r, c))
                }
            }
        }
        candidates.shuffle(Random(System.nanoTime()))
        for (i in 0 until totalMines) {
            mines[candidates[i]] = true
        }
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                var count = 0
                for (dr in -1..1) {
                    for (dc in -1..1) {
                        if (dr == 0 && dc == 0) continue
                        val nr = r + dr
                        val nc = c + dc
                        if (nr in 0 until rows && nc in 0 until cols && mines[idx(nr, nc)]) count++
                    }
                }
                adjacent[idx(r, c)] = count
            }
        }
        firstClickDone = true
    }

    override fun onBoardTap(worldX: Float, worldY: Float) {
        if (status == GameStatus.WON || status == GameStatus.LOST) return
        val c = floor((worldX - boardPadding) / cellSize).toInt()
        val r = floor((worldY - boardPadding) / cellSize).toInt()
        if (r !in 0 until rows || c !in 0 until cols) return

        val i = idx(r, c)
        if (revealed[i]) {
            if (!flagMode && adjacent[i] > 0) {
                chordCell(r, c)
            }
            return
        }

        if (flagMode) {
            toggleFlag(i)
        } else {
            revealCell(r, c)
        }
    }

    override fun onBoardLongPress(worldX: Float, worldY: Float) {
        if (status == GameStatus.WON || status == GameStatus.LOST) return
        val c = floor((worldX - boardPadding) / cellSize).toInt()
        val r = floor((worldY - boardPadding) / cellSize).toInt()
        if (r !in 0 until rows || c !in 0 until cols) return

        val i = idx(r, c)
        if (!revealed[i]) {
            toggleFlag(i)
        } else if (adjacent[i] > 0) {
            chordCell(r, c)
        }
    }

    private fun toggleFlag(i: Int) {
        flagged[i] = !flagged[i]
        flaggedCount += if (flagged[i]) 1 else -1
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        notifyState()
        invalidate()
    }

    private fun chordCell(r: Int, c: Int) {
        val i = idx(r, c)
        var flagCount = 0
        for (dr in -1..1) {
            for (dc in -1..1) {
                val nr = r + dr
                val nc = c + dc
                if (nr in 0 until rows && nc in 0 until cols && flagged[idx(nr, nc)]) {
                    flagCount++
                }
            }
        }
        if (flagCount == adjacent[i]) {
            for (dr in -1..1) {
                for (dc in -1..1) {
                    val nr = r + dr
                    val nc = c + dc
                    if (nr in 0 until rows && nc in 0 until cols) {
                        val ni = idx(nr, nc)
                        if (!revealed[ni] && !flagged[ni]) {
                            revealCell(nr, nc)
                        }
                    }
                }
            }
        }
    }

    private fun revealCell(startR: Int, startC: Int) {
        val startIdx = idx(startR, startC)
        if (revealed[startIdx] || flagged[startIdx]) return

        if (!firstClickDone) {
            generateMines(startR, startC)
            status = GameStatus.PLAYING
            onFirstMove?.invoke()
        }

        if (mines[startIdx]) {
            explodedIndex = startIdx
            status = GameStatus.LOST
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            notifyState()
            invalidate()
            return
        }

        val queue = ArrayDeque<Pair<Int, Int>>()
        queue.add(startR to startC)
        revealed[startIdx] = true
        revealedCount++

        while (queue.isNotEmpty()) {
            val (r, c) = queue.removeFirst()
            if (adjacent[idx(r, c)] != 0) continue
            for (dr in -1..1) {
                for (dc in -1..1) {
                    val nr = r + dr
                    val nc = c + dc
                    if (nr in 0 until rows && nc in 0 until cols) {
                        val ni = idx(nr, nc)
                        if (!revealed[ni] && !flagged[ni] && !mines[ni]) {
                            revealed[ni] = true
                            revealedCount++
                            if (adjacent[ni] == 0) {
                                queue.add(nr to nc)
                            }
                        }
                    }
                }
            }
        }

        if (revealedCount == rows * cols - totalMines) {
            status = GameStatus.WON
            for (k in mines.indices) {
                if (mines[k] && !flagged[k]) {
                    flagged[k] = true
                    flaggedCount++
                }
            }
        }
        notifyState()
        invalidate()
    }

    private fun notifyState() {
        onStateChanged?.invoke(totalMines - flaggedCount, status)
    }

    fun serialize(): String {
        val sb = StringBuilder()
        sb.append(rows).append('|').append(cols).append('|').append(totalMines).append('|')
        sb.append(if (firstClickDone) 1 else 0).append('|')
        sb.append(status.name).append('|')
        sb.append(explodedIndex).append('|')
        sb.append(mines.joinToString("") { if (it) "1" else "0" }).append('|')
        sb.append(revealed.joinToString("") { if (it) "1" else "0" }).append('|')
        sb.append(flagged.joinToString("") { if (it) "1" else "0" })
        return sb.toString()
    }

    fun restore(data: String): Boolean {
        return try {
            val parts = data.split('|')
            if (parts.size < 9) return false
            val r = parts[0].toInt()
            val c = parts[1].toInt()
            val m = parts[2].toInt()
            val first = parts[3] == "1"
            val st = GameStatus.valueOf(parts[4])
            val exp = parts[5].toInt()
            val size = r * c
            if (parts[6].length != size || parts[7].length != size || parts[8].length != size) return false

            rows = r
            cols = c
            totalMines = m
            firstClickDone = first
            status = st
            explodedIndex = exp
            mines = BooleanArray(size) { parts[6][it] == '1' }
            revealed = BooleanArray(size) { parts[7][it] == '1' }
            flagged = BooleanArray(size) { parts[8][it] == '1' }
            adjacent = IntArray(size)
            revealedCount = revealed.count { it }
            flaggedCount = flagged.count { it }

            if (firstClickDone) {
                for (rr in 0 until rows) {
                    for (cc in 0 until cols) {
                        var count = 0
                        for (dr in -1..1) {
                            for (dc in -1..1) {
                                if (dr == 0 && dc == 0) continue
                                val nr = rr + dr
                                val nc = cc + dc
                                if (nr in 0 until rows && nc in 0 until cols && mines[idx(nr, nc)]) count++
                            }
                        }
                        adjacent[idx(rr, cc)] = count
                    }
                }
            }

            setWorldSize(
                cols * cellSize + boardPadding * 2f,
                rows * cellSize + boardPadding * 2f,
                resetCamera = true
            )
            notifyState()
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun onDrawBoard(canvas: Canvas) {
        rect.set(0f, 0f, worldWidth, worldHeight)
        canvas.drawRoundRect(rect, 18f, 18f, boardBgPaint)
        canvas.drawRoundRect(rect, 18f, 18f, borderPaint)

        numPaint.textSize = cellSize * 0.56f
        val textOffset = (numPaint.descent() + numPaint.ascent()) * 0.5f

        val gap = 3.2f
        val corner = 8f

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val i = idx(r, c)
                val x = boardPadding + c * cellSize
                val y = boardPadding + r * cellSize
                rect.set(x + gap, y + gap, x + cellSize - gap, y + cellSize - gap)

                if (revealed[i]) {
                    val bg = if ((r + c) % 2 == 0) revealedPaint else revealedAltPaint
                    canvas.drawRoundRect(rect, corner, corner, bg)
                    val n = adjacent[i]
                    if (n > 0) {
                        numPaint.color = numberColors[n]
                        canvas.drawText(n.toString(), x + cellSize * 0.5f, y + cellSize * 0.5f - textOffset, numPaint)
                    }
                } else {
                    val isExploded = (i == explodedIndex)
                    val isWrongFlag = (status == GameStatus.LOST && flagged[i] && !mines[i])
                    val tilePaint = when {
                        isExploded -> explodedPaint
                        isWrongFlag -> wrongFlagPaint
                        else -> hiddenPaint
                    }
                    canvas.drawRoundRect(rect, corner, corner, tilePaint)
                    if (!isExploded && !isWrongFlag) {
                        // Subtle top bevel highlight
                        canvas.drawLine(rect.left + corner, rect.top + 1.5f, rect.right - corner, rect.top + 1.5f, hiddenHighlightPaint)
                    }

                    val cx = x + cellSize * 0.5f
                    val cy = y + cellSize * 0.5f

                    if (status == GameStatus.LOST && mines[i]) {
                        drawMine(canvas, cx, cy, cellSize * 0.24f)
                    } else if (flagged[i]) {
                        drawFlag(canvas, cx, cy, cellSize * 0.56f)
                        if (isWrongFlag) {
                            val d = cellSize * 0.26f
                            canvas.drawLine(cx - d, cy - d, cx + d, cy + d, xPaint)
                            canvas.drawLine(cx + d, cy - d, cx - d, cy + d, xPaint)
                        }
                    }
                }
            }
        }
    }

    private fun drawFlag(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        val poleX = cx - s * 0.18f
        canvas.drawLine(poleX, cy - s * 0.42f, poleX, cy + s * 0.42f, flagPolePaint)
        canvas.drawLine(cx - s * 0.36f, cy + s * 0.42f, cx + s * 0.2f, cy + s * 0.42f, flagPolePaint)
        path.reset()
        path.moveTo(poleX + 1f, cy - s * 0.42f)
        path.lineTo(cx + s * 0.36f, cy - s * 0.16f)
        path.lineTo(poleX + 1f, cy + s * 0.08f)
        path.close()
        canvas.drawPath(path, flagClothPaint)
    }

    private fun drawMine(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        canvas.drawCircle(cx, cy, r, minePaint)
        val spike = r * 1.45f
        flagPolePaint.strokeWidth = 3.5f
        canvas.drawLine(cx - spike, cy, cx + spike, cy, flagPolePaint)
        canvas.drawLine(cx, cy - spike, cx, cy + spike, flagPolePaint)
        val d = spike * 0.7f
        canvas.drawLine(cx - d, cy - d, cx + d, cy + d, flagPolePaint)
        canvas.drawLine(cx + d, cy - d, cx - d, cy + d, flagPolePaint)
        canvas.drawCircle(cx, cy, r * 0.38f, mineCenterPaint)
        flagPolePaint.strokeWidth = 4f
    }
}
