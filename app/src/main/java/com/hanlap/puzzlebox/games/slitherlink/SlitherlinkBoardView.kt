package com.hanlap.puzzlebox.games.slitherlink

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

class SlitherlinkBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ZoomableBoardView(context, attrs, defStyleAttr) {

    var puzzle: SlitherlinkPuzzle = SlitherlinkGenerator.generate(5)
        private set

    // 0 = empty, 1 = line, 2 = cross (X)
    private var hEdges = Array(0) { IntArray(0) }
    private var vEdges = Array(0) { IntArray(0) }
    private val undoStack = ArrayDeque<Triple<Boolean, Pair<Int, Int>, Int>>() // isH, (r,c), prev
    var solved = false
        private set

    var onStateChanged: ((doneClues: Int, totalClues: Int, solved: Boolean) -> Unit)? = null

    private val cellSize = 90f
    private val boardPadding = 48f
    private val rect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0B1120") }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CBD5E1") }
    private val faintEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        strokeWidth = 3f
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#14B8A6")
        strokeWidth = 10f
        strokeCap = Paint.Cap.ROUND
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        strokeWidth = 4f
        strokeCap = Paint.Cap.ROUND
    }
    private val cluePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    init {
        newPuzzle(5)
    }

    fun newPuzzle(size: Int) {
        puzzle = SlitherlinkGenerator.generate(size)
        hEdges = Array(size + 1) { IntArray(size) }
        vEdges = Array(size) { IntArray(size + 1) }
        undoStack.clear()
        solved = false
        autoCrossZeroCells()
        val total = size * cellSize + boardPadding * 2f
        setWorldSize(total, total, resetCamera = true)
        notifyState()
    }

    private fun autoCrossZeroCells() {
        val n = puzzle.size
        for (r in 0 until n) {
            for (c in 0 until n) {
                if (puzzle.clues[r][c] == 0) {
                    if (hEdges[r][c] == 0) hEdges[r][c] = 2
                    if (hEdges[r + 1][c] == 0) hEdges[r + 1][c] = 2
                    if (vEdges[r][c] == 0) vEdges[r][c] = 2
                    if (vEdges[r][c + 1] == 0) vEdges[r][c + 1] = 2
                }
            }
        }
    }

    private fun findNearestEdge(worldX: Float, worldY: Float): Triple<Boolean, Int, Int>? {
        val n = puzzle.size
        val lx = worldX - boardPadding
        val ly = worldY - boardPadding
        val threshold = cellSize * 0.34f
        var bestDist = threshold
        var best: Triple<Boolean, Int, Int>? = null

        for (r in 0..n) {
            val ey = r * cellSize
            for (c in 0 until n) {
                val ex = (c + 0.5f) * cellSize
                val d = abs(ly - ey)
                if (lx in (c * cellSize + cellSize * 0.14f)..((c + 1) * cellSize - cellSize * 0.14f) && d < bestDist) {
                    bestDist = d
                    best = Triple(true, r, c)
                }
            }
        }
        for (r in 0 until n) {
            val ey = (r + 0.5f) * cellSize
            for (c in 0..n) {
                val ex = c * cellSize
                val d = abs(lx - ex)
                if (ly in (r * cellSize + cellSize * 0.14f)..((r + 1) * cellSize - cellSize * 0.14f) && d < bestDist) {
                    bestDist = d
                    best = Triple(false, r, c)
                }
            }
        }
        return best
    }

    override fun onBoardTap(worldX: Float, worldY: Float) {
        if (solved) return
        val edge = findNearestEdge(worldX, worldY) ?: return
        val (isH, r, c) = edge
        val arr = if (isH) hEdges else vEdges
        val prev = arr[r][c]
        val next = (prev + 1) % 3
        undoStack.addLast(Triple(isH, r to c, prev))
        arr[r][c] = next
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        checkSolved()
        notifyState()
        invalidate()
    }

    override fun onBoardLongPress(worldX: Float, worldY: Float) {
        if (solved) return
        val edge = findNearestEdge(worldX, worldY) ?: return
        val (isH, r, c) = edge
        val arr = if (isH) hEdges else vEdges
        val prev = arr[r][c]
        val next = if (prev == 2) 0 else 2
        undoStack.addLast(Triple(isH, r to c, prev))
        arr[r][c] = next
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        checkSolved()
        notifyState()
        invalidate()
    }

    fun undo() {
        if (undoStack.isEmpty() || solved) return
        val (isH, pos, prev) = undoStack.removeLast()
        if (isH) hEdges[pos.first][pos.second] = prev
        else vEdges[pos.first][pos.second] = prev
        notifyState()
        invalidate()
    }

    fun hint() {
        if (solved) return
        val n = puzzle.size
        for (r in 0..n) {
            for (c in 0 until n) {
                val want = if (puzzle.solH[r][c]) 1 else 2
                if (puzzle.solH[r][c] && hEdges[r][c] != 1) {
                    undoStack.addLast(Triple(true, r to c, hEdges[r][c]))
                    hEdges[r][c] = want
                    checkSolved()
                    notifyState()
                    invalidate()
                    return
                }
            }
        }
        for (r in 0 until n) {
            for (c in 0..n) {
                if (puzzle.solV[r][c] && vEdges[r][c] != 1) {
                    undoStack.addLast(Triple(false, r to c, vEdges[r][c]))
                    vEdges[r][c] = 1
                    checkSolved()
                    notifyState()
                    invalidate()
                    return
                }
            }
        }
    }

    private fun countCellEdges(r: Int, c: Int): Int {
        var cnt = 0
        if (hEdges[r][c] == 1) cnt++
        if (hEdges[r + 1][c] == 1) cnt++
        if (vEdges[r][c] == 1) cnt++
        if (vEdges[r][c + 1] == 1) cnt++
        return cnt
    }

    private fun checkSolved() {
        val n = puzzle.size
        for (r in 0 until n) {
            for (c in 0 until n) {
                val clue = puzzle.clues[r][c]
                if (clue >= 0 && countCellEdges(r, c) != clue) return
            }
        }
        // Check single closed loop
        val adj = HashMap<Int, MutableList<Int>>()
        fun vId(r: Int, c: Int) = r * (n + 1) + c
        fun addE(u: Int, v: Int) {
            adj.getOrPut(u) { ArrayList(2) }.add(v)
            adj.getOrPut(v) { ArrayList(2) }.add(u)
        }
        var edgeCount = 0
        for (r in 0..n) for (c in 0 until n) if (hEdges[r][c] == 1) { addE(vId(r, c), vId(r, c + 1)); edgeCount++ }
        for (r in 0 until n) for (c in 0..n) if (vEdges[r][c] == 1) { addE(vId(r, c), vId(r + 1, c)); edgeCount++ }
        if (edgeCount == 0 || adj.values.any { it.size != 2 }) return

        val start = adj.keys.first()
        val visited = HashSet<Int>()
        val stack = ArrayDeque<Int>()
        stack.add(start)
        visited.add(start)
        while (stack.isNotEmpty()) {
            val u = stack.removeLast()
            for (v in adj[u] ?: emptyList()) if (visited.add(v)) stack.add(v)
        }
        if (visited.size == adj.size) solved = true
    }

    private fun notifyState() {
        val n = puzzle.size
        var total = 0; var done = 0
        for (r in 0 until n) for (c in 0 until n) {
            val clue = puzzle.clues[r][c]
            if (clue >= 0) {
                total++
                if (countCellEdges(r, c) == clue) done++
            }
        }
        onStateChanged?.invoke(done, total, solved)
    }

    fun serialize(): String {
        val n = puzzle.size
        val clueStr = buildString { for (r in 0 until n) for (c in 0 until n) append(if (puzzle.clues[r][c] < 0) '.' else puzzle.clues[r][c]) }
        val solHStr = buildString { for (r in 0..n) for (c in 0 until n) append(if (puzzle.solH[r][c]) '1' else '0') }
        val solVStr = buildString { for (r in 0 until n) for (c in 0..n) append(if (puzzle.solV[r][c]) '1' else '0') }
        val hStr = buildString { for (r in 0..n) for (c in 0 until n) append(hEdges[r][c]) }
        val vStr = buildString { for (r in 0 until n) for (c in 0..n) append(vEdges[r][c]) }
        return "$n|${if (solved) 1 else 0}|$clueStr|$solHStr|$solVStr|$hStr|$vStr"
    }

    fun restore(data: String): Boolean {
        return try {
            val parts = data.split('|')
            if (parts.size < 7) return false
            val n = parts[0].toInt()
            solved = parts[1] == "1"
            val clues = Array(n) { r -> IntArray(n) { c -> val ch = parts[2][r * n + c]; if (ch == '.') -1 else ch - '0' } }
            val solH = Array(n + 1) { r -> BooleanArray(n) { c -> parts[3][r * n + c] == '1' } }
            val solV = Array(n) { r -> BooleanArray(n + 1) { c -> parts[4][r * (n + 1) + c] == '1' } }
            hEdges = Array(n + 1) { r -> IntArray(n) { c -> parts[5][r * n + c] - '0' } }
            vEdges = Array(n) { r -> IntArray(n + 1) { c -> parts[6][r * (n + 1) + c] - '0' } }
            puzzle = SlitherlinkPuzzle(n, clues, solH, solV)
            undoStack.clear()
            autoCrossZeroCells()
            val total = n * cellSize + boardPadding * 2f
            setWorldSize(total, total, resetCamera = true)
            notifyState()
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun onDrawBoard(canvas: Canvas) {
        val n = puzzle.size
        rect.set(0f, 0f, worldWidth, worldHeight)
        canvas.drawRoundRect(rect, 18f, 18f, bgPaint)

        // Horizontal edges
        for (r in 0..n) {
            val y = boardPadding + r * cellSize
            for (c in 0 until n) {
                val x1 = boardPadding + c * cellSize
                val x2 = x1 + cellSize
                when (hEdges[r][c]) {
                    1 -> canvas.drawLine(x1, y, x2, y, linePaint)
                    2 -> {
                        canvas.drawLine(x1, y, x2, y, faintEdgePaint)
                        val mx = (x1 + x2) * 0.5f
                        val d = 8f
                        canvas.drawLine(mx - d, y - d, mx + d, y + d, crossPaint)
                        canvas.drawLine(mx + d, y - d, mx - d, y + d, crossPaint)
                    }
                    else -> canvas.drawLine(x1, y, x2, y, faintEdgePaint)
                }
            }
        }

        // Vertical edges
        for (r in 0 until n) {
            val y1 = boardPadding + r * cellSize
            val y2 = y1 + cellSize
            for (c in 0..n) {
                val x = boardPadding + c * cellSize
                when (vEdges[r][c]) {
                    1 -> canvas.drawLine(x, y1, x, y2, linePaint)
                    2 -> {
                        canvas.drawLine(x, y1, x, y2, faintEdgePaint)
                        val my = (y1 + y2) * 0.5f
                        val d = 8f
                        canvas.drawLine(x - d, my - d, x + d, my + d, crossPaint)
                        canvas.drawLine(x + d, my - d, x - d, my + d, crossPaint)
                    }
                    else -> canvas.drawLine(x, y1, x, y2, faintEdgePaint)
                }
            }
        }

        // Dots
        for (r in 0..n) {
            for (c in 0..n) {
                canvas.drawCircle(boardPadding + c * cellSize, boardPadding + r * cellSize, 7f, dotPaint)
            }
        }

        // Clues
        cluePaint.textSize = cellSize * 0.44f
        val offset = (cluePaint.descent() + cluePaint.ascent()) * 0.5f
        for (r in 0 until n) {
            for (c in 0 until n) {
                val clue = puzzle.clues[r][c]
                if (clue < 0) continue
                val cnt = countCellEdges(r, c)
                cluePaint.color = when {
                    cnt == clue -> Color.parseColor("#34D399")
                    cnt > clue -> Color.parseColor("#FB7185")
                    else -> Color.parseColor("#F8FAFC")
                }
                val cx = boardPadding + (c + 0.5f) * cellSize
                val cy = boardPadding + (r + 0.5f) * cellSize - offset
                canvas.drawText(clue.toString(), cx, cy, cluePaint)
            }
        }
    }
}
