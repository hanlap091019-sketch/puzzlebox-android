package com.hanlap.puzzlebox.games.sudoku

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import com.hanlap.puzzlebox.ui.ZoomableBoardView
import kotlin.math.floor

class SudokuBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ZoomableBoardView(context, attrs, defStyleAttr) {

    var puzzle: SudokuPuzzle = SudokuGenerator.generate(SudokuGenerator.presets[2])
        private set

    private var values = IntArray(0)
    private var notes = Array(0) { 0 } // bitmask: bit (num-1)
    private var selectedIndex = -1
    var notesMode = false
    var solved = false
        private set
    var mistakes = 0
        private set

    private data class Move(val idx: Int, val prevVal: Int, val prevNote: Int)
    private val undoStack = ArrayDeque<Move>()

    var onStateChanged: ((counts: IntArray, mistakes: Int, solved: Boolean) -> Unit)? = null

    private val cellSize = 86f
    private val boardPadding = 16f
    private val rect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A") }
    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#182235") }
    private val peerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#212E46") }
    private val sameDigitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2F3A63") }
    private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4C1D95") }
    private val conflictBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5C1D24") }
    private val selectedBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A78BFA")
        style = Paint.Style.STROKE
        strokeWidth = 4.5f
    }
    private val thinGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        strokeWidth = 2f
    }
    private val boxGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        strokeWidth = 5f
    }
    private val givenTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val userTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A78BFA")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val conflictTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FB7185")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val noteTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }

    init {
        newGame(SudokuGenerator.presets[2])
    }

    fun newGame(preset: SudokuPreset) {
        puzzle = SudokuGenerator.generate(preset)
        values = puzzle.initial.clone()
        notes = Array(preset.size * preset.size) { 0 }
        undoStack.clear()
        selectedIndex = -1
        solved = false
        mistakes = 0
        val total = preset.size * cellSize + boardPadding * 2f
        setWorldSize(total, total, resetCamera = true)
        notifyState()
    }

    override fun onBoardTap(worldX: Float, worldY: Float) {
        val n = puzzle.preset.size
        val c = floor((worldX - boardPadding) / cellSize).toInt()
        val r = floor((worldY - boardPadding) / cellSize).toInt()
        if (r in 0 until n && c in 0 until n) {
            selectedIndex = r * n + c
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            invalidate()
        }
    }

    fun inputNumber(num: Int) {
        if (solved || selectedIndex < 0) return
        if (puzzle.initial[selectedIndex] != 0) return

        val prevVal = values[selectedIndex]
        val prevNote = notes[selectedIndex]

        if (notesMode) {
            if (values[selectedIndex] != 0) return
            undoStack.addLast(Move(selectedIndex, prevVal, prevNote))
            val bit = 1 shl (num - 1)
            notes[selectedIndex] = prevNote xor bit
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        } else {
            if (prevVal == num) return
            undoStack.addLast(Move(selectedIndex, prevVal, prevNote))
            values[selectedIndex] = num
            notes[selectedIndex] = 0
            if (num != puzzle.solution[selectedIndex]) {
                mistakes++
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            } else {
                clearMatchingNotes(selectedIndex, num)
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            checkSolved()
        }
        notifyState()
        invalidate()
    }

    fun erase() {
        if (solved || selectedIndex < 0) return
        if (puzzle.initial[selectedIndex] != 0) return
        if (values[selectedIndex] == 0 && notes[selectedIndex] == 0) return
        undoStack.addLast(Move(selectedIndex, values[selectedIndex], notes[selectedIndex]))
        values[selectedIndex] = 0
        notes[selectedIndex] = 0
        notifyState()
        invalidate()
    }

    fun undo() {
        if (undoStack.isEmpty() || solved) return
        val m = undoStack.removeLast()
        values[m.idx] = m.prevVal
        notes[m.idx] = m.prevNote
        selectedIndex = m.idx
        notifyState()
        invalidate()
    }

    fun hint() {
        if (solved) return
        val targetIdx = if (selectedIndex >= 0 && values[selectedIndex] != puzzle.solution[selectedIndex]) {
            selectedIndex
        } else {
            val candidates = values.indices.filter { values[it] != puzzle.solution[it] }
            if (candidates.isEmpty()) return
            candidates.random()
        }
        selectedIndex = targetIdx
        undoStack.addLast(Move(targetIdx, values[targetIdx], notes[targetIdx]))
        val num = puzzle.solution[targetIdx]
        values[targetIdx] = num
        notes[targetIdx] = 0
        clearMatchingNotes(targetIdx, num)
        checkSolved()
        notifyState()
        invalidate()
    }

    private fun clearMatchingNotes(idx: Int, num: Int) {
        val n = puzzle.preset.size
        val br = puzzle.preset.boxRows
        val bc = puzzle.preset.boxCols
        val r = idx / n
        val c = idx % n
        val bit = 1 shl (num - 1)
        for (i in 0 until n) {
            notes[r * n + i] = notes[r * n + i] and bit.inv()
            notes[i * n + c] = notes[i * n + c] and bit.inv()
        }
        val sr = (r / br) * br
        val sc = (c / bc) * bc
        for (dr in 0 until br) {
            for (dc in 0 until bc) {
                notes[(sr + dr) * n + (sc + dc)] = notes[(sr + dr) * n + (sc + dc)] and bit.inv()
            }
        }
    }

    private fun hasConflict(idx: Int): Boolean {
        val v = values[idx]
        if (v == 0) return false
        val n = puzzle.preset.size
        val br = puzzle.preset.boxRows
        val bc = puzzle.preset.boxCols
        val r = idx / n
        val c = idx % n

        for (i in 0 until n) {
            if (i != c && values[r * n + i] == v) return true
            if (i != r && values[i * n + c] == v) return true
        }
        val sr = (r / br) * br
        val sc = (c / bc) * bc
        for (dr in 0 until br) {
            for (dc in 0 until bc) {
                val ni = (sr + dr) * n + (sc + dc)
                if (ni != idx && values[ni] == v) return true
            }
        }
        return false
    }

    private fun checkSolved() {
        for (i in values.indices) {
            if (values[i] != puzzle.solution[i]) return
        }
        solved = true
    }

    private fun notifyState() {
        val n = puzzle.preset.size
        val counts = IntArray(n + 1)
        for (v in values) {
            if (v in 1..n) counts[v]++
        }
        onStateChanged?.invoke(counts, mistakes, solved)
    }

    fun serialize(): String {
        val presetIdx = SudokuGenerator.presets.indexOf(puzzle.preset).coerceAtLeast(0)
        return listOf(
            presetIdx.toString(),
            mistakes.toString(),
            if (solved) "1" else "0",
            puzzle.solution.joinToString(""),
            puzzle.initial.joinToString(""),
            values.joinToString(""),
            notes.joinToString(",")
        ).joinToString("|")
    }

    fun restore(data: String): Boolean {
        return try {
            val parts = data.split('|')
            if (parts.size < 7) return false
            val presetIdx = parts[0].toInt().coerceIn(0, SudokuGenerator.presets.lastIndex)
            val preset = SudokuGenerator.presets[presetIdx]
            val n2 = preset.size * preset.size
            if (parts[3].length != n2 || parts[4].length != n2 || parts[5].length != n2) return false
            val sol = IntArray(n2) { parts[3][it] - '0' }
            val init = IntArray(n2) { parts[4][it] - '0' }
            val vals = IntArray(n2) { parts[5][it] - '0' }
            val noteTokens = parts[6].split(',')
            if (noteTokens.size != n2) return false

            puzzle = SudokuPuzzle(preset, sol, init)
            values = vals
            notes = Array(n2) { noteTokens[it].toIntOrNull() ?: 0 }
            mistakes = parts[1].toInt()
            solved = parts[2] == "1"
            selectedIndex = -1
            undoStack.clear()

            val total = preset.size * cellSize + boardPadding * 2f
            setWorldSize(total, total, resetCamera = true)
            notifyState()
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun onDrawBoard(canvas: Canvas) {
        val n = puzzle.preset.size
        val br = puzzle.preset.boxRows
        val bc = puzzle.preset.boxCols

        rect.set(0f, 0f, worldWidth, worldHeight)
        canvas.drawRoundRect(rect, 18f, 18f, bgPaint)

        val selR = if (selectedIndex >= 0) selectedIndex / n else -1
        val selC = if (selectedIndex >= 0) selectedIndex % n else -1
        val selVal = if (selectedIndex >= 0) values[selectedIndex] else 0

        givenTextPaint.textSize = cellSize * 0.56f
        userTextPaint.textSize = cellSize * 0.56f
        conflictTextPaint.textSize = cellSize * 0.56f
        val mainOffset = (givenTextPaint.descent() + givenTextPaint.ascent()) * 0.5f

        val noteCols = if (n <= 4) 2 else 3
        val noteRows = if (n <= 4) 2 else if (n <= 6) 2 else 3
        noteTextPaint.textSize = cellSize * (if (n <= 4) 0.28f else 0.22f)
        val noteOffset = (noteTextPaint.descent() + noteTextPaint.ascent()) * 0.5f

        for (r in 0 until n) {
            for (c in 0 until n) {
                val i = r * n + c
                val x = boardPadding + c * cellSize
                val y = boardPadding + r * cellSize
                val v = values[i]
                val isSelected = (i == selectedIndex)
                val isSameBox = selR >= 0 && (r / br == selR / br) && (c / bc == selC / bc)
                val isPeer = selR >= 0 && (r == selR || c == selC || isSameBox)
                val isSameDigit = selVal > 0 && v == selVal
                val isConflict = hasConflict(i)

                val bg = when {
                    isSelected -> selectedPaint
                    isConflict -> conflictBgPaint
                    isSameDigit -> sameDigitPaint
                    isPeer -> peerPaint
                    else -> cellPaint
                }
                rect.set(x, y, x + cellSize, y + cellSize)
                canvas.drawRect(rect, bg)

                if (v != 0) {
                    val p = when {
                        isConflict -> conflictTextPaint
                        puzzle.initial[i] != 0 -> givenTextPaint
                        else -> userTextPaint
                    }
                    canvas.drawText(v.toString(), x + cellSize * 0.5f, y + cellSize * 0.5f - mainOffset, p)
                } else if (notes[i] != 0) {
                    val mask = notes[i]
                    val nw = cellSize / noteCols
                    val nh = cellSize / noteRows
                    for (num in 1..n) {
                        if ((mask and (1 shl (num - 1))) != 0) {
                            val idx0 = num - 1
                            val nr = idx0 / noteCols
                            val nc = idx0 % noteCols
                            val nx = x + (nc + 0.5f) * nw
                            val ny = y + (nr + 0.5f) * nh - noteOffset
                            canvas.drawText(num.toString(), nx, ny, noteTextPaint)
                        }
                    }
                }
            }
        }

        // Grid lines
        val end = boardPadding + n * cellSize
        for (i in 0..n) {
            val pos = boardPadding + i * cellSize
            val vp = if (i % bc == 0 || i == n) boxGridPaint else thinGridPaint
            val hp = if (i % br == 0 || i == n) boxGridPaint else thinGridPaint
            canvas.drawLine(pos, boardPadding, pos, end, vp)
            canvas.drawLine(boardPadding, pos, end, pos, hp)
        }

        // Selection ring
        if (selectedIndex >= 0) {
            val sx = boardPadding + selC * cellSize
            val sy = boardPadding + selR * cellSize
            rect.set(sx + 2f, sy + 2f, sx + cellSize - 2f, sy + cellSize - 2f)
            canvas.drawRect(rect, selectedBorderPaint)
        }
    }
}
