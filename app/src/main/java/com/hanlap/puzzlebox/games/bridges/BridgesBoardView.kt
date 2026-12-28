package com.hanlap.puzzlebox.games.bridges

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
import kotlin.math.hypot

class BridgesBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ZoomableBoardView(context, attrs, defStyleAttr) {

    var puzzle: BridgesPuzzle = BridgesGenerator.generate(7)
        private set

    // key: (a, b) with a < b -> 1 or 2 bridges
    private val bridges = HashMap<Pair<Int, Int>, Int>()
    private val undoStack = ArrayDeque<Triple<Int, Int, Int>>() // a, b, prevCount
    private var selectedIsland = -1
    var solved = false
        private set

    var onStateChanged: ((doneIslands: Int, totalIslands: Int, solved: Boolean) -> Unit)? = null

    private val cellSize = 82f
    private val boardPadding = 52f
    private val rect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0B1120") }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        strokeWidth = 2f
    }
    private val bridgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        strokeWidth = 7f
        strokeCap = Paint.Cap.ROUND
    }
    private val islandFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E293B") }
    private val islandDonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#065F46") }
    private val islandErrorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#7F1D1D") }
    private val islandBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val selectedBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    init {
        newPuzzle(7)
    }

    fun newPuzzle(size: Int) {
        puzzle = BridgesGenerator.generate(size)
        bridges.clear()
        undoStack.clear()
        selectedIsland = -1
        solved = false
        val total = (size - 1) * cellSize + boardPadding * 2f
        setWorldSize(total, total, resetCamera = true)
        notifyState()
    }

    private fun cx(c: Int) = boardPadding + c * cellSize
    private fun cy(r: Int) = boardPadding + r * cellSize

    private fun currentDegree(id: Int): Int {
        var sum = 0
        for ((k, cnt) in bridges) {
            if (k.first == id || k.second == id) sum += cnt
        }
        return sum
    }

    private fun canConnect(a: Int, b: Int): Boolean {
        if (a == b) return false
        val ia = puzzle.islands[a]
        val ib = puzzle.islands[b]
        if (ia.r != ib.r && ia.c != ib.c) return false

        // No intermediate island between a and b
        if (ia.r == ib.r) {
            val cMin = minOf(ia.c, ib.c)
            val cMax = maxOf(ia.c, ib.c)
            for (other in puzzle.islands) {
                if (other.r == ia.r && other.c in (cMin + 1) until cMax) return false
            }
            // No crossing existing vertical bridge
            for ((k, cnt) in bridges) {
                if (cnt == 0) continue
                val p1 = puzzle.islands[k.first]; val p2 = puzzle.islands[k.second]
                if (p1.c == p2.c && p1.c in (cMin + 1) until cMax) {
                    val rMin = minOf(p1.r, p2.r); val rMax = maxOf(p1.r, p2.r)
                    if (ia.r in (rMin + 1) until rMax) return false
                }
            }
        } else {
            val rMin = minOf(ia.r, ib.r)
            val rMax = maxOf(ia.r, ib.r)
            for (other in puzzle.islands) {
                if (other.c == ia.c && other.r in (rMin + 1) until rMax) return false
            }
            for ((k, cnt) in bridges) {
                if (cnt == 0) continue
                val p1 = puzzle.islands[k.first]; val p2 = puzzle.islands[k.second]
                if (p1.r == p2.r && p1.r in (rMin + 1) until rMax) {
                    val cMin = minOf(p1.c, p2.c); val cMax = maxOf(p1.c, p2.c)
                    if (ia.c in (cMin + 1) until cMax) return false
                }
            }
        }
        return true
    }

    private fun toggleBridge(aIn: Int, bIn: Int) {
        val a = minOf(aIn, bIn)
        val b = maxOf(aIn, bIn)
        if (!canConnect(a, b)) return
        val key = a to b
        val prev = bridges[key] ?: 0
        val next = (prev + 1) % 3
        undoStack.addLast(Triple(a, b, prev))
        if (next == 0) bridges.remove(key) else bridges[key] = next
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        checkSolved()
        notifyState()
        invalidate()
    }

    override fun onBoardTap(worldX: Float, worldY: Float) {
        if (solved) return
        val hitRadius = cellSize * 0.44f

        // 1. Check island tap
        val hitIsland = puzzle.islands.minByOrNull { hypot(worldX - cx(it.c), worldY - cy(it.r)) }
        if (hitIsland != null && hypot(worldX - cx(hitIsland.c), worldY - cy(hitIsland.r)) <= hitRadius) {
            if (selectedIsland == -1) {
                selectedIsland = hitIsland.id
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            } else if (selectedIsland == hitIsland.id) {
                selectedIsland = -1
            } else if (canConnect(selectedIsland, hitIsland.id)) {
                toggleBridge(selectedIsland, hitIsland.id)
                selectedIsland = -1
            } else {
                selectedIsland = hitIsland.id
            }
            invalidate()
            return
        }

        // 2. Tap directly on corridor between two aligned islands
        for (i in puzzle.islands.indices) {
            for (j in i + 1 until puzzle.islands.size) {
                if (!canConnect(i, j)) continue
                val a = puzzle.islands[i]; val b = puzzle.islands[j]
                if (a.r == b.r) {
                    val y = cy(a.r)
                    val x1 = cx(minOf(a.c, b.c))
                    val x2 = cx(maxOf(a.c, b.c))
                    if (worldX in (x1 + hitRadius * 0.6f)..(x2 - hitRadius * 0.6f) && abs(worldY - y) < cellSize * 0.32f) {
                        toggleBridge(i, j)
                        selectedIsland = -1
                        return
                    }
                } else if (a.c == b.c) {
                    val x = cx(a.c)
                    val y1 = cy(minOf(a.r, b.r))
                    val y2 = cy(maxOf(a.r, b.r))
                    if (worldY in (y1 + hitRadius * 0.6f)..(y2 - hitRadius * 0.6f) && abs(worldX - x) < cellSize * 0.32f) {
                        toggleBridge(i, j)
                        selectedIsland = -1
                        return
                    }
                }
            }
        }

        selectedIsland = -1
        invalidate()
    }

    fun undo() {
        if (undoStack.isEmpty() || solved) return
        val (a, b, prev) = undoStack.removeLast()
        if (prev == 0) bridges.remove(a to b) else bridges[a to b] = prev
        notifyState()
        invalidate()
    }

    fun hint() {
        if (solved) return
        val wrongOrMissing = puzzle.solution.firstOrNull { (bridges[it.a to it.b] ?: 0) != it.count } ?: return
        val key = wrongOrMissing.a to wrongOrMissing.b
        val prev = bridges[key] ?: 0
        undoStack.addLast(Triple(wrongOrMissing.a, wrongOrMissing.b, prev))
        bridges[key] = wrongOrMissing.count
        checkSolved()
        notifyState()
        invalidate()
    }

    private fun checkSolved() {
        if (puzzle.islands.any { currentDegree(it.id) != it.target }) return
        // Check single connected component
        val visited = BooleanArray(puzzle.islands.size)
        val q = ArrayDeque<Int>()
        q.add(0)
        visited[0] = true
        var count = 1
        while (q.isNotEmpty()) {
            val u = q.removeFirst()
            for ((k, cnt) in bridges) {
                if (cnt <= 0) continue
                val v = if (k.first == u) k.second else if (k.second == u) k.first else continue
                if (!visited[v]) {
                    visited[v] = true
                    count++
                    q.add(v)
                }
            }
        }
        if (count == puzzle.islands.size) solved = true
    }

    private fun notifyState() {
        val done = puzzle.islands.count { currentDegree(it.id) == it.target }
        onStateChanged?.invoke(done, puzzle.islands.size, solved)
    }

    fun serialize(): String {
        val islStr = puzzle.islands.joinToString(";") { "${it.r},${it.c},${it.target}" }
        val solStr = puzzle.solution.joinToString(";") { "${it.a},${it.b},${it.count}" }
        val brStr = bridges.entries.joinToString(";") { "${it.key.first},${it.key.second},${it.value}" }
        return "${puzzle.size}|${if (solved) 1 else 0}|$islStr|$solStr|$brStr"
    }

    fun restore(data: String): Boolean {
        return try {
            val parts = data.split('|')
            if (parts.size < 5) return false
            val size = parts[0].toInt()
            solved = parts[1] == "1"
            val islands = parts[2].split(';').filter { it.isNotBlank() }.mapIndexed { id, s ->
                val p = s.split(',')
                Island(id, p[0].toInt(), p[1].toInt(), p[2].toInt())
            }
            val sol = parts[3].split(';').filter { it.isNotBlank() }.map { s ->
                val p = s.split(',')
                BridgeEdge(p[0].toInt(), p[1].toInt(), p[2].toInt())
            }
            puzzle = BridgesPuzzle(size, islands, sol)
            bridges.clear()
            if (parts[4].isNotBlank()) {
                for (s in parts[4].split(';')) {
                    val p = s.split(',')
                    if (p.size == 3) bridges[p[0].toInt() to p[1].toInt()] = p[2].toInt()
                }
            }
            selectedIsland = -1
            undoStack.clear()
            val total = (size - 1) * cellSize + boardPadding * 2f
            setWorldSize(total, total, resetCamera = true)
            notifyState()
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun onDrawBoard(canvas: Canvas) {
        rect.set(0f, 0f, worldWidth, worldHeight)
        canvas.drawRoundRect(rect, 18f, 18f, bgPaint)

        val n = puzzle.size
        val end = boardPadding + (n - 1) * cellSize
        for (i in 0 until n) {
            val pos = boardPadding + i * cellSize
            canvas.drawLine(pos, boardPadding, pos, end, gridPaint)
            canvas.drawLine(boardPadding, pos, end, pos, gridPaint)
        }

        // Bridges
        for ((k, cnt) in bridges) {
            val a = puzzle.islands[k.first]
            val b = puzzle.islands[k.second]
            val ax = cx(a.c); val ay = cy(a.r)
            val bx = cx(b.c); val by = cy(b.r)
            if (cnt == 1) {
                canvas.drawLine(ax, ay, bx, by, bridgePaint)
            } else if (cnt == 2) {
                val off = 7f
                if (a.r == b.r) {
                    canvas.drawLine(ax, ay - off, bx, by - off, bridgePaint)
                    canvas.drawLine(ax, ay + off, bx, by + off, bridgePaint)
                } else {
                    canvas.drawLine(ax - off, ay, bx - off, by, bridgePaint)
                    canvas.drawLine(ax + off, ay, bx + off, by, bridgePaint)
                }
            }
        }

        // Islands
        val rad = cellSize * 0.34f
        textPaint.textSize = cellSize * 0.38f
        val offset = (textPaint.descent() + textPaint.ascent()) * 0.5f

        for (isl in puzzle.islands) {
            val x = cx(isl.c); val y = cy(isl.r)
            val deg = currentDegree(isl.id)
            val fill = when {
                deg == isl.target -> islandDonePaint
                deg > isl.target -> islandErrorPaint
                else -> islandFillPaint
            }
            canvas.drawCircle(x, y, rad, fill)
            canvas.drawCircle(x, y, rad, if (isl.id == selectedIsland) selectedBorderPaint else islandBorderPaint)
            textPaint.color = if (deg == isl.target) Color.parseColor("#6EE7B7") else Color.parseColor("#F8FAFC")
            canvas.drawText(isl.target.toString(), x, y - offset, textPaint)
        }
    }
}
