package com.hanlap.puzzlebox.games.sudoku

import kotlin.random.Random

data class SudokuPreset(
    val label: String,
    val shortLabel: String,
    val size: Int,
    val boxRows: Int,
    val boxCols: Int,
    val blanks: Int
)

data class SudokuPuzzle(
    val preset: SudokuPreset,
    val solution: IntArray,
    val initial: IntArray
)

object SudokuGenerator {

    val presets = listOf(
        SudokuPreset("4×4 • Khởi động", "4×4", 4, 2, 2, 6),
        SudokuPreset("6×6 • Cơ bản", "6×6", 6, 2, 3, 14),
        SudokuPreset("9×9 • Dễ", "9×9 Dễ", 9, 3, 3, 36),
        SudokuPreset("9×9 • Trung bình", "9×9 Vừa", 9, 3, 3, 45),
        SudokuPreset("9×9 • Khó", "9×9 Khó", 9, 3, 3, 51),
        SudokuPreset("9×9 • Chuyên gia", "9×9 Pro", 9, 3, 3, 56)
    )

    fun generate(preset: SudokuPreset): SudokuPuzzle {
        val rng = Random(System.nanoTime())
        val n = preset.size
        val board = IntArray(n * n)
        fillBoard(board, 0, n, preset.boxRows, preset.boxCols, rng)
        val solution = board.clone()

        val initial = solution.clone()
        val indices = (0 until n * n).toMutableList()
        indices.shuffle(rng)

        var removed = 0
        for (idx in indices) {
            if (removed >= preset.blanks) break
            val backup = initial[idx]
            initial[idx] = 0
            // Guarantee UNIQUE solution so player never has to guess between multiple valid answers!
            if (countSolutions(initial.clone(), n, preset.boxRows, preset.boxCols, 2) == 1) {
                removed++
            } else {
                initial[idx] = backup
            }
        }

        return SudokuPuzzle(preset, solution, initial)
    }

    /**
     * Counts valid solutions up to `limit` using Minimum Remaining Values (MRV) heuristic
     * so uniqueness checking is near-instant on mobile.
     */
    private fun countSolutions(
        board: IntArray,
        n: Int,
        boxRows: Int,
        boxCols: Int,
        limit: Int
    ): Int {
        var bestPos = -1
        var bestCount = n + 1
        var bestMask = 0
        val allBits = (1 shl n) - 1

        for (pos in board.indices) {
            if (board[pos] != 0) continue
            val r = pos / n
            val c = pos % n
            var used = 0
            for (i in 0 until n) {
                val rv = board[r * n + i]
                if (rv != 0) used = used or (1 shl (rv - 1))
                val cv = board[i * n + c]
                if (cv != 0) used = used or (1 shl (cv - 1))
            }
            val br = (r / boxRows) * boxRows
            val bc = (c / boxCols) * boxCols
            for (dr in 0 until boxRows) {
                for (dc in 0 until boxCols) {
                    val bv = board[(br + dr) * n + (bc + dc)]
                    if (bv != 0) used = used or (1 shl (bv - 1))
                }
            }
            val availMask = allBits and used.inv()
            val count = Integer.bitCount(availMask)
            if (count == 0) return 0
            if (count < bestCount) {
                bestCount = count
                bestPos = pos
                bestMask = availMask
                if (count == 1) break
            }
        }

        if (bestPos == -1) return 1

        var solutions = 0
        for (num in 1..n) {
            if ((bestMask and (1 shl (num - 1))) == 0) continue
            board[bestPos] = num
            solutions += countSolutions(board, n, boxRows, boxCols, limit - solutions)
            board[bestPos] = 0
            if (solutions >= limit) return solutions
        }
        return solutions
    }

    private fun fillBoard(
        board: IntArray,
        pos: Int,
        n: Int,
        boxRows: Int,
        boxCols: Int,
        rng: Random
    ): Boolean {
        if (pos == n * n) return true
        val r = pos / n
        val c = pos % n
        val nums = (1..n).toMutableList()
        nums.shuffle(rng)
        for (num in nums) {
            if (isValid(board, r, c, num, n, boxRows, boxCols)) {
                board[pos] = num
                if (fillBoard(board, pos + 1, n, boxRows, boxCols, rng)) return true
                board[pos] = 0
            }
        }
        return false
    }

    fun isValid(
        board: IntArray,
        r: Int,
        c: Int,
        num: Int,
        n: Int,
        boxRows: Int,
        boxCols: Int
    ): Boolean {
        for (i in 0 until n) {
            if (board[r * n + i] == num) return false
            if (board[i * n + c] == num) return false
        }
        val br = (r / boxRows) * boxRows
        val bc = (c / boxCols) * boxCols
        for (dr in 0 until boxRows) {
            for (dc in 0 until boxCols) {
                if (board[(br + dr) * n + (bc + dc)] == num) return false
            }
        }
        return true
    }
}
