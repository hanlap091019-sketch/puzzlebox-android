package com.hanlap.puzzlebox.games.nonogram

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import com.hanlap.puzzlebox.ui.ZoomableBoardView
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

enum class NonogramTool { FILL, CROSS, PAN }

class NonogramBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ZoomableBoardView(context, attrs, defStyleAttr) {

    var puzzle: NonogramPuzzle = NonogramGenerator.generate(5)
        private set

    // 0 = empty, 1 = filled, 2 = cross (X)
    private var state = Array(0) { IntArray(0) }
    private val undoStack = ArrayDeque<Triple<Int, Int, Int>>()

    private var rowRuns: Array<List<IntRange>> = emptyArray()
    private var colRuns: Array<List<IntRange>> = emptyArray()

    var tool: NonogramTool = NonogramTool.FILL
    var mistakes = 0
        private set
    var solved = false
        private set

    private var cellSize = 54f
    private var clueMarginLeft = 180f
    private var clueMarginTop = 180f
    private var boardPadding = 16f

    // Straight-line brush drag state
    private var dragStartR = -1
    private var dragStartC = -1
    private var dragAxis = 0 // 0=undecided, 1=row locked, 2=col locked
    private var dragLastR = -1
    private var dragLastC = -1

    var onStateChanged: ((filledCorrect: Int, totalTarget: Int, mistakes: Int, solved: Boolean, title: String) -> Unit)? = null

    private val rect = RectF()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0B1120") }
    private val cellEmptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E293B") }
    private val cellFilledPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#10B981") }
    private val clueBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#172033") }
    private val clueDoneBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F2A22") }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        strokeWidth = 2f
    }
    private val majorGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        strokeWidth = 4f
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        strokeWidth = 4.2f
        strokeCap = Paint.Cap.ROUND
    }
    private val clueTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    init {
        newPuzzle(5)
    }

    fun newPuzzle(size: Int) {
        puzzle = NonogramGenerator.generate(size)
        initPuzzleState()
    }

    private fun initPuzzleState() {
        val size = puzzle.size
        state = Array(size) { IntArray(size) }
        undoStack.clear()
        mistakes = 0
        solved = false
        recomputeRunsAndMetrics()
        autoCrossZeroClues()
        notifyState()
    }

    private fun autoCrossZeroClues() {
        val n = puzzle.size
        for (r in 0 until n) {
            val clues = puzzle.rowClues[r]
            if (clues.size == 1 && clues[0] == 0) {
                for (c in 0 until n) {
                    if (state[r][c] == 0) state[r][c] = 2
                }
            }
        }
        for (c in 0 until n) {
            val clues = puzzle.colClues[c]
            if (clues.size == 1 && clues[0] == 0) {
                for (r in 0 until n) {
                    if (state[r][c] == 0) state[r][c] = 2
                }
            }
        }
    }

    private fun recomputeRunsAndMetrics() {
        val size = puzzle.size
        rowRuns = Array(size) { r -> NonogramGenerator.computeRuns(puzzle.solution[r]) }
        colRuns = Array(size) { c ->
            NonogramGenerator.computeRuns(BooleanArray(size) { r -> puzzle.solution[r][c] })
        }
        val maxRowClues = puzzle.rowClues.maxOfOrNull { it.size } ?: 1
        val maxColClues = puzzle.colClues.maxOfOrNull { it.size } ?: 1

        clueMarginLeft = max(cellSize * 2.2f, maxRowClues * (cellSize * 0.62f) + 28f)
        clueMarginTop = max(cellSize * 2.2f, maxColClues * (cellSize * 0.58f) + 28f)

        val w = clueMarginLeft + size * cellSize + boardPadding * 2f
        val h = clueMarginTop + size * cellSize + boardPadding * 2f
        setWorldSize(w, h, resetCamera = true)
    }

    fun undo() {
        if (undoStack.isEmpty() || solved) return
        val (r, c, prev) = undoStack.removeLast()
        state[r][c] = prev
        notifyState()
        invalidate()
    }

    fun hint() {
        if (solved) return
        val n = puzzle.size
        val candidates = ArrayList<Pair<Int, Int>>()
        for (r in 0 until n) {
            for (c in 0 until n) {
                if (puzzle.solution[r][c] && state[r][c] != 1) {
                    candidates.add(r to c)
                }
            }
        }
        if (candidates.isNotEmpty()) {
            val (r, c) = candidates.random()
            undoStack.addLast(Triple(r, c, state[r][c]))
            state[r][c] = 1
            checkAutoCrossForCell(r, c)
            checkSolved()
            notifyState()
            invalidate()
        }
    }

    private fun worldToCell(worldX: Float, worldY: Float): Pair<Int, Int>? {
        val c = floor((worldX - boardPadding - clueMarginLeft) / cellSize).toInt()
        val r = floor((worldY - boardPadding - clueMarginTop) / cellSize).toInt()
        return if (r in 0 until puzzle.size && c in 0 until puzzle.size) r to c else null
    }

    override fun canStartBrushDrag(worldX: Float, worldY: Float): Boolean {
        if (solved || tool == NonogramTool.PAN) return false
        return worldToCell(worldX, worldY) != null
    }

    override fun onBrushDragStart(worldX: Float, worldY: Float) {
        val cell = worldToCell(worldX, worldY) ?: return
        dragStartR = cell.first
        dragStartC = cell.second
        dragLastR = cell.first
        dragLastC = cell.second
        dragAxis = 0
        applyAction(cell.first, cell.second, tool == NonogramTool.FILL)
    }

    override fun onBrushDragMove(worldX: Float, worldY: Float) {
        val cell = worldToCell(worldX, worldY) ?: return
        var r = cell.first
        var c = cell.second
        if (dragAxis == 0) {
            val dr = abs(r - dragStartR)
            val dc = abs(c - dragStartC)
            if (dr == 0 && dc == 0) return
            dragAxis = if (dc >= dr) 1 else 2 // lock row or column
        }
        if (dragAxis == 1) r = dragStartR else c = dragStartC
        if (r == dragLastR && c == dragLastC) return
        dragLastR = r
        dragLastC = c
        applyAction(r, c, tool == NonogramTool.FILL)
    }

    override fun onBrushDragEnd() {
        dragStartR = -1
        dragStartC = -1
        dragLastR = -1
        dragLastC = -1
        dragAxis = 0
    }

    override fun onBoardTap(worldX: Float, worldY: Float) {
        if (solved || tool == NonogramTool.PAN) return
        val cell = worldToCell(worldX, worldY) ?: return
        applyAction(cell.first, cell.second, tool == NonogramTool.FILL)
    }

    override fun onBoardLongPress(worldX: Float, worldY: Float) {
        if (solved || tool == NonogramTool.PAN) return
        val cell = worldToCell(worldX, worldY) ?: return
        applyAction(cell.first, cell.second, tool != NonogramTool.FILL)
    }

    private fun applyAction(r: Int, c: Int, isFill: Boolean) {
        val current = state[r][c]
        if (isFill) {
            if (current == 1) return
            undoStack.addLast(Triple(r, c, current))
            if (puzzle.solution[r][c]) {
                state[r][c] = 1
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                checkAutoCrossForCell(r, c)
                checkSolved()
            } else {
                // Wrong fill -> mark as X and count mistake
                state[r][c] = 2
                mistakes++
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        } else {
            if (current == 1 && puzzle.solution[r][c]) return
            undoStack.addLast(Triple(r, c, current))
            state[r][c] = if (current == 2) 0 else 2
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        notifyState()
        invalidate()
    }

    private fun isRowRunDone(r: Int, run: IntRange): Boolean {
        for (c in run) {
            if (state[r][c] != 1) return false
        }
        return true
    }

    private fun isColRunDone(c: Int, run: IntRange): Boolean {
        for (r in run) {
            if (state[r][c] != 1) return false
        }
        return true
    }

    private fun isRowComplete(r: Int): Boolean {
        for (c in 0 until puzzle.size) {
            if (puzzle.solution[r][c] && state[r][c] != 1) return false
        }
        return true
    }

    private fun isColComplete(c: Int): Boolean {
        for (r in 0 until puzzle.size) {
            if (puzzle.solution[r][c] && state[r][c] != 1) return false
        }
        return true
    }

    /**
     * When a specific clue run (e.g. '4' in '5 4') is filled accurately,
     * auto-cross its immediate empty boundary cells!
     * And when the whole row/col is complete, auto-cross all remaining empty cells.
     */
    private fun checkAutoCrossForCell(r: Int, c: Int) {
        val n = puzzle.size

        // Check completed individual row runs
        for (run in rowRuns[r]) {
            if (isRowRunDone(r, run)) {
                val left = run.first - 1
                val right = run.last + 1
                if (left >= 0 && !puzzle.solution[r][left] && state[r][left] == 0) state[r][left] = 2
                if (right < n && !puzzle.solution[r][right] && state[r][right] == 0) state[r][right] = 2
            }
        }
        if (isRowComplete(r)) {
            for (cc in 0 until n) {
                if (!puzzle.solution[r][cc] && state[r][cc] == 0) state[r][cc] = 2
            }
        }

        // Check completed individual col runs
        for (run in colRuns[c]) {
            if (isColRunDone(c, run)) {
                val top = run.first - 1
                val bottom = run.last + 1
                if (top >= 0 && !puzzle.solution[top][c] && state[top][c] == 0) state[top][c] = 2
                if (bottom < n && !puzzle.solution[bottom][c] && state[bottom][c] == 0) state[bottom][c] = 2
            }
        }
        if (isColComplete(c)) {
            for (rr in 0 until n) {
                if (!puzzle.solution[rr][c] && state[rr][c] == 0) state[rr][c] = 2
            }
        }
    }

    private fun checkSolved() {
        val n = puzzle.size
        for (r in 0 until n) {
            for (c in 0 until n) {
                if (puzzle.solution[r][c] && state[r][c] != 1) return
            }
        }
        solved = true
        for (r in 0 until n) {
            for (c in 0 until n) {
                if (!puzzle.solution[r][c]) state[r][c] = 2
            }
        }
    }

    private fun notifyState() {
        var target = 0
        var filled = 0
        for (r in 0 until puzzle.size) {
            for (c in 0 until puzzle.size) {
                if (puzzle.solution[r][c]) {
                    target++
                    if (state[r][c] == 1) filled++
                }
            }
        }
        onStateChanged?.invoke(filled, target, mistakes, solved, puzzle.title)
    }

    fun serialize(): String {
        val n = puzzle.size
        val solStr = buildString(n * n) {
            for (r in 0 until n) for (c in 0 until n) append(if (puzzle.solution[r][c]) '1' else '0')
        }
        val stateStr = buildString(n * n) {
            for (r in 0 until n) for (c in 0 until n) append(state[r][c])
        }
        return "$n|${puzzle.title.replace('|', ' ')}|$mistakes|${if (solved) 1 else 0}|$solStr|$stateStr"
    }

    fun restore(data: String): Boolean {
        return try {
            val parts = data.split('|', limit = 6)
            if (parts.size < 6) return false
            val n = parts[0].toInt()
            val title = parts[1]
            val m = parts[2].toInt()
            val isSolved = parts[3] == "1"
            val solStr = parts[4]
            val stStr = parts[5]
            if (solStr.length != n * n || stStr.length != n * n) return false

            val sol = Array(n) { r -> BooleanArray(n) { c -> solStr[r * n + c] == '1' } }
            puzzle = NonogramGenerator.buildPuzzle(title, n, sol)
            state = Array(n) { r -> IntArray(n) { c -> stStr[r * n + c] - '0' } }
            undoStack.clear()
            mistakes = m
            solved = isSolved
            recomputeRunsAndMetrics()
            autoCrossZeroClues()
            notifyState()
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun onDrawBoard(canvas: Canvas) {
        val n = puzzle.size
        val originX = boardPadding + clueMarginLeft
        val originY = boardPadding + clueMarginTop

        rect.set(0f, 0f, worldWidth, worldHeight)
        canvas.drawRoundRect(rect, 18f, 18f, bgPaint)

        rect.set(boardPadding, boardPadding, originX, originY)
        canvas.drawRoundRect(rect, 10f, 10f, clueBgPaint)

        clueTextPaint.textSize = cellSize * 0.42f
        val textOffset = (clueTextPaint.descent() + clueTextPaint.ascent()) * 0.5f

        // Row clues with PER-CLUE green highlighting
        for (r in 0 until n) {
            val rowDone = isRowComplete(r)
            val y = originY + r * cellSize
            rect.set(boardPadding, y + 1.5f, originX - 4f, y + cellSize - 1.5f)
            canvas.drawRoundRect(rect, 6f, 6f, if (rowDone) clueDoneBgPaint else clueBgPaint)

            val clues = puzzle.rowClues[r]
            val runs = rowRuns[r]
            val step = cellSize * 0.56f
            var tx = originX - 24f
            for (k in clues.lastIndex downTo 0) {
                val runDone = if (k < runs.size) isRowRunDone(r, runs[k]) else rowDone
                clueTextPaint.color = if (runDone) Color.parseColor("#34D399") else Color.parseColor("#E2E8F0")
                canvas.drawText(clues[k].toString(), tx, y + cellSize * 0.5f - textOffset, clueTextPaint)
                tx -= step
            }
        }

        // Col clues with PER-CLUE green highlighting
        for (c in 0 until n) {
            val colDone = isColComplete(c)
            val x = originX + c * cellSize
            rect.set(x + 1.5f, boardPadding, x + cellSize - 1.5f, originY - 4f)
            canvas.drawRoundRect(rect, 6f, 6f, if (colDone) clueDoneBgPaint else clueBgPaint)

            val clues = puzzle.colClues[c]
            val runs = colRuns[c]
            val step = cellSize * 0.52f
            var ty = originY - 22f
            for (k in clues.lastIndex downTo 0) {
                val runDone = if (k < runs.size) isColRunDone(c, runs[k]) else colDone
                clueTextPaint.color = if (runDone) Color.parseColor("#34D399") else Color.parseColor("#E2E8F0")
                canvas.drawText(clues[k].toString(), x + cellSize * 0.5f, ty - textOffset, clueTextPaint)
                ty -= step
            }
        }

        // Cells
        for (r in 0 until n) {
            for (c in 0 until n) {
                val x = originX + c * cellSize
                val y = originY + r * cellSize
                rect.set(x + 2f, y + 2f, x + cellSize - 2f, y + cellSize - 2f)
                when (state[r][c]) {
                    1 -> canvas.drawRoundRect(rect, 5f, 5f, cellFilledPaint)
                    2 -> {
                        canvas.drawRoundRect(rect, 5f, 5f, cellEmptyPaint)
                        val pad = cellSize * 0.3f
                        canvas.drawLine(x + pad, y + pad, x + cellSize - pad, y + cellSize - pad, crossPaint)
                        canvas.drawLine(x + cellSize - pad, y + pad, x + pad, y + cellSize - pad, crossPaint)
                    }
                    else -> canvas.drawRoundRect(rect, 5f, 5f, cellEmptyPaint)
                }
            }
        }

        // Grid lines
        val endX = originX + n * cellSize
        val endY = originY + n * cellSize
        for (i in 0..n) {
            val px = originX + i * cellSize
            val py = originY + i * cellSize
            val p = if (i % 5 == 0 || i == n) majorGridPaint else gridPaint
            canvas.drawLine(px, originY, px, endY, p)
            canvas.drawLine(originX, py, endX, py, p)
        }
    }

    override fun onDrawOverlay(canvas: Canvas) {
        val n = puzzle.size
        val originX = boardPadding + clueMarginLeft
        val originY = boardPadding + clueMarginTop
        val screenOriginX = translateX + originX * scaleFactor
        val screenOriginY = translateY + originY * scaleFactor

        val pinLeft = screenOriginX < clueMarginLeft * scaleFactor
        val pinTop = screenOriginY < clueMarginTop * scaleFactor
        if (!pinLeft && !pinTop) return

        val scaledCell = cellSize * scaleFactor
        clueTextPaint.textSize = (cellSize * 0.40f) * scaleFactor
        val textOffset = (clueTextPaint.descent() + clueTextPaint.ascent()) * 0.5f

        val leftW = (clueMarginLeft * scaleFactor).coerceAtMost(width * 0.36f)
        val topH = (clueMarginTop * scaleFactor).coerceAtMost(height * 0.30f)

        if (pinLeft) {
            canvas.save()
            canvas.clipRect(0f, if (pinTop) topH else 0f, leftW, height.toFloat())
            for (r in 0 until n) {
                val rowDone = isRowComplete(r)
                val sy = translateY + (originY + r * cellSize) * scaleFactor
                if (sy + scaledCell < 0f || sy > height) continue
                rect.set(2f, sy + 1f, leftW - 2f, sy + scaledCell - 1f)
                canvas.drawRoundRect(rect, 5f, 5f, if (rowDone) clueDoneBgPaint else clueBgPaint)
                val clues = puzzle.rowClues[r]
                val runs = rowRuns[r]
                val step = cellSize * 0.52f * scaleFactor
                var tx = leftW - 14f * scaleFactor
                for (k in clues.lastIndex downTo 0) {
                    if (tx < 8f) break
                    val runDone = if (k < runs.size) isRowRunDone(r, runs[k]) else rowDone
                    clueTextPaint.color = if (runDone) Color.parseColor("#34D399") else Color.parseColor("#E2E8F0")
                    canvas.drawText(clues[k].toString(), tx, sy + scaledCell * 0.5f - textOffset, clueTextPaint)
                    tx -= step
                }
            }
            canvas.restore()
        }

        if (pinTop) {
            canvas.save()
            canvas.clipRect(if (pinLeft) leftW else 0f, 0f, width.toFloat(), topH)
            for (c in 0 until n) {
                val colDone = isColComplete(c)
                val sx = translateX + (originX + c * cellSize) * scaleFactor
                if (sx + scaledCell < 0f || sx > width) continue
                rect.set(sx + 1f, 2f, sx + scaledCell - 1f, topH - 2f)
                canvas.drawRoundRect(rect, 5f, 5f, if (colDone) clueDoneBgPaint else clueBgPaint)
                val clues = puzzle.colClues[c]
                val runs = colRuns[c]
                val step = cellSize * 0.48f * scaleFactor
                var ty = topH - 12f * scaleFactor
                for (k in clues.lastIndex downTo 0) {
                    if (ty < 8f) break
                    val runDone = if (k < runs.size) isColRunDone(c, runs[k]) else colDone
                    clueTextPaint.color = if (runDone) Color.parseColor("#34D399") else Color.parseColor("#E2E8F0")
                    canvas.drawText(clues[k].toString(), sx + scaledCell * 0.5f, ty - textOffset, clueTextPaint)
                    ty -= step
                }
            }
            canvas.restore()
        }

        if (pinLeft && pinTop) {
            rect.set(0f, 0f, leftW, topH)
            canvas.drawRect(rect, bgPaint)
        }
    }
}
