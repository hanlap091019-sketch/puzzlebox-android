package com.hanlap.puzzlebox.games.nonogram

import kotlin.random.Random

data class NonogramPuzzle(
    val title: String,
    val size: Int,
    val solution: Array<BooleanArray>,
    val rowClues: Array<IntArray>,
    val colClues: Array<IntArray>
)

object NonogramGenerator {

    private val curated5 = listOf(
        "Trái tim" to listOf(
            "01010",
            "11111",
            "11111",
            "01110",
            "00100"
        ),
        "Ngôi nhà" to listOf(
            "00100",
            "01110",
            "11111",
            "10101",
            "11111"
        ),
        "Mặt cười" to listOf(
            "01010",
            "01010",
            "00000",
            "10001",
            "01110"
        ),
        "Cây thông" to listOf(
            "00100",
            "01110",
            "11111",
            "00100",
            "01110"
        ),
        "Mũi tên" to listOf(
            "00100",
            "00110",
            "11111",
            "00110",
            "00100"
        )
    )

    private val curated10 = listOf(
        "Trái tim lớn" to listOf(
            "0110001100",
            "1111011110",
            "1111111110",
            "1111111110",
            "1111111110",
            "0111111100",
            "0011111000",
            "0001110000",
            "0000100000",
            "0000000000"
        ),
        "Ngôi sao" to listOf(
            "0000110000",
            "0000110000",
            "0001111000",
            "1111111111",
            "0111111110",
            "0011111100",
            "0011111100",
            "0111001110",
            "1110000111",
            "1000000001"
        ),
        "Con thuyền" to listOf(
            "0000100000",
            "0000110000",
            "0000111000",
            "0000111100",
            "0000111110",
            "0000100000",
            "1111111111",
            "0111111110",
            "0011111100",
            "0000000000"
        )
    )

    fun generate(size: Int, useCuratedFirst: Boolean = true): NonogramPuzzle {
        val rng = Random(System.nanoTime())

        if (useCuratedFirst && size == 5 && rng.nextFloat() < 0.6f) {
            val (t, rows) = curated5.random(rng)
            val g = parseGrid(rows)
            val p = buildPuzzle(t, size, g)
            if (isLogicallySolvable(p) == size * size) return p
        } else if (useCuratedFirst && size == 10 && rng.nextFloat() < 0.45f) {
            val (t, rows) = curated10.random(rng)
            val g = parseGrid(rows)
            val p = buildPuzzle(t, size, g)
            if (isLogicallySolvable(p) == size * size) return p
        }

        // Generate clustered puzzle verified by iterative line-constraint solver
        val maxAttempts = when {
            size <= 5 -> 60
            size <= 10 -> 45
            size <= 15 -> 16
            else -> 8
        }

        var bestPuzzle: NonogramPuzzle? = null
        var bestSolvedCells = -1
        val targetCells = size * size

        repeat(maxAttempts) {
            val g = makeRandomGrid(size, rng)
            val candidate = buildPuzzle("Logic ${size}×${size}", size, g)
            val solvedCount = isLogicallySolvable(candidate)
            if (solvedCount == targetCells) {
                return candidate
            }
            if (solvedCount > bestSolvedCells) {
                bestSolvedCells = solvedCount
                bestPuzzle = candidate
            }
        }
        return bestPuzzle ?: buildPuzzle("Ngẫu nhiên ${size}×${size}", size, makeRandomGrid(size, rng))
    }

    private fun makeRandomGrid(size: Int, rng: Random): Array<BooleanArray> {
        // Higher density yields much higher line-solvability for larger grids
        val density = when {
            size <= 5 -> 0.62f
            size <= 10 -> 0.64f
            size <= 15 -> 0.68f
            else -> 0.72f
        }
        val g = Array(size) { BooleanArray(size) }
        for (r in 0 until size) {
            var run = false
            for (c in 0 until size) {
                val prob = if (run) density + 0.16f else density - 0.10f
                run = rng.nextFloat() < prob.coerceIn(0.2f, 0.9f)
                g[r][c] = run
            }
        }
        // Guarantee no empty row/col
        for (r in 0 until size) {
            if (g[r].none { it }) g[r][rng.nextInt(size)] = true
        }
        for (c in 0 until size) {
            var any = false
            for (r in 0 until size) if (g[r][c]) any = true
            if (!any) g[rng.nextInt(size)][c] = true
        }
        return g
    }

    fun buildPuzzle(title: String, size: Int, grid: Array<BooleanArray>): NonogramPuzzle {
        val rowClues = Array(size) { r -> computeClues(grid[r]) }
        val colClues = Array(size) { c ->
            computeClues(BooleanArray(size) { r -> grid[r][c] })
        }
        return NonogramPuzzle(title, size, grid, rowClues, colClues)
    }

    private fun parseGrid(rows: List<String>): Array<BooleanArray> {
        val n = rows.size
        return Array(n) { r ->
            BooleanArray(n) { c -> rows[r][c] == '1' }
        }
    }

    fun computeClues(line: BooleanArray): IntArray {
        val clues = ArrayList<Int>()
        var count = 0
        for (v in line) {
            if (v) count++
            else if (count > 0) {
                clues.add(count)
                count = 0
            }
        }
        if (count > 0) clues.add(count)
        return if (clues.isEmpty()) intArrayOf(0) else clues.toIntArray()
    }

    /**
     * Returns contiguous (start, endInclusive) runs of true cells in a solution line.
     */
    fun computeRuns(line: BooleanArray): List<IntRange> {
        val runs = ArrayList<IntRange>()
        var start = -1
        for (i in line.indices) {
            if (line[i] && start < 0) {
                start = i
            } else if (!line[i] && start >= 0) {
                runs.add(start until i)
                start = -1
            }
        }
        if (start >= 0) runs.add(start..line.lastIndex)
        return runs
    }

    /**
     * Fast iterative line-deduction solver.
     * Board values: -1 = unknown, 0 = empty, 1 = filled.
     * Returns the number of cells logically determined (== size*size means 100% logically solvable).
     */
    fun isLogicallySolvable(puzzle: NonogramPuzzle): Int {
        val n = puzzle.size
        val board = Array(n) { IntArray(n) { -1 } }
        var changed = true
        var iterations = 0
        val maxIter = n * 4

        while (changed && iterations < maxIter) {
            changed = false
            iterations++

            for (r in 0 until n) {
                val res = deduceLine(board[r], puzzle.rowClues[r]) ?: return 0
                for (c in 0 until n) {
                    if (board[r][c] == -1 && res[c] != -1) {
                        board[r][c] = res[c]
                        changed = true
                    }
                }
            }

            for (c in 0 until n) {
                val col = IntArray(n) { r -> board[r][c] }
                val res = deduceLine(col, puzzle.colClues[c]) ?: return 0
                for (r in 0 until n) {
                    if (board[r][c] == -1 && res[r] != -1) {
                        board[r][c] = res[r]
                        changed = true
                    }
                }
            }
        }

        var known = 0
        for (r in 0 until n) {
            for (c in 0 until n) {
                if (board[r][c] != -1) known++
            }
        }
        return known
    }

    /**
     * Deduces forced cells (0 or 1) using DP overlap intersection over all valid placements.
     */
    private fun deduceLine(line: IntArray, clues: IntArray): IntArray? {
        val n = line.size
        val k = if (clues.size == 1 && clues[0] == 0) 0 else clues.size
        if (k == 0) {
            val out = IntArray(n) { 0 }
            for (i in 0 until n) if (line[i] == 1) return null
            return out
        }

        // Fast exact overlap via forward/backward DP reachability
        val canEmpty = BooleanArray(n)
        val canFill = BooleanArray(n)

        // Precompute suffix minimum length required for clues[j..k-1]
        val minSuffix = IntArray(k + 1)
        for (j in k - 1 downTo 0) {
            minSuffix[j] = clues[j] + (if (j == k - 1) 0 else 1 + minSuffix[j + 1])
        }

        // DP memoization for feasibility: state (pos, clueIdx) -> -1 unknown, 0 false, 1 true
        val memo = Array(n + 1) { IntArray(k + 1) { -1 } }

        fun canPlace(pos: Int, idx: Int): Boolean {
            if (idx == k) {
                for (i in pos until n) if (line[i] == 1) return false
                return true
            }
            if (pos + minSuffix[idx] > n) return false
            val cached = memo[pos][idx]
            if (cached != -1) return cached == 1

            var ok = false
            // Option 1: leave pos empty
            if (line[pos] != 1 && canPlace(pos + 1, idx)) {
                ok = true
            }
            // Option 2: start clue[idx] at pos
            val len = clues[idx]
            if (!ok && pos + len <= n) {
                var valid = true
                for (i in pos until pos + len) {
                    if (line[i] == 0) {
                        valid = false
                        break
                    }
                }
                if (valid) {
                    if (pos + len == n) {
                        if (canPlace(n, idx + 1)) ok = true
                    } else if (line[pos + len] != 1 && canPlace(pos + len + 1, idx + 1)) {
                        ok = true
                    }
                }
            }
            memo[pos][idx] = if (ok) 1 else 0
            return ok
        }

        if (!canPlace(0, 0)) return null

        // Walk reachable transitions to mark canEmpty / canFill
        val visited = Array(n + 1) { BooleanArray(k + 1) }
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.add(0 to 0)
        visited[0][0] = true

        while (stack.isNotEmpty()) {
            val (pos, idx) = stack.removeLast()
            if (idx == k) {
                for (i in pos until n) canEmpty[i] = true
                continue
            }
            if (pos >= n) continue

            // Empty transition
            if (line[pos] != 1 && canPlace(pos + 1, idx)) {
                canEmpty[pos] = true
                if (!visited[pos + 1][idx]) {
                    visited[pos + 1][idx] = true
                    stack.add(pos + 1 to idx)
                }
            }
            // Fill transition
            val len = clues[idx]
            if (pos + len <= n) {
                var valid = true
                for (i in pos until pos + len) {
                    if (line[i] == 0) {
                        valid = false
                        break
                    }
                }
                if (valid) {
                    val nextPos = if (pos + len == n) n else pos + len + 1
                    val sepOk = (pos + len == n) || (line[pos + len] != 1)
                    if (sepOk && canPlace(nextPos, idx + 1)) {
                        for (i in pos until pos + len) canFill[i] = true
                        if (pos + len < n) canEmpty[pos + len] = true
                        if (!visited[nextPos][idx + 1]) {
                            visited[nextPos][idx + 1] = true
                            stack.add(nextPos to idx + 1)
                        }
                    }
                }
            }
        }

        val out = IntArray(n) { -1 }
        for (i in 0 until n) {
            if (canFill[i] && !canEmpty[i]) out[i] = 1
            else if (canEmpty[i] && !canFill[i]) out[i] = 0
        }
        return out
    }
}
