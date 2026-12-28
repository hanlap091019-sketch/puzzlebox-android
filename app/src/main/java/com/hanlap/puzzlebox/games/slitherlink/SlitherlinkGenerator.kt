package com.hanlap.puzzlebox.games.slitherlink

import kotlin.random.Random

data class SlitherlinkPuzzle(
    val size: Int,
    // -1 = hidden clue, 0..3 = visible clue
    val clues: Array<IntArray>,
    val solH: Array<BooleanArray>, // (size+1) x size
    val solV: Array<BooleanArray>  // size x (size+1)
)

object SlitherlinkGenerator {

    fun generate(size: Int): SlitherlinkPuzzle {
        val rng = Random(System.nanoTime())
        val region = Array(size) { BooleanArray(size) }
        val targetCells = (size * size * rng.nextDouble(0.42, 0.58)).toInt().coerceAtLeast(4)

        // Start from random cell and grow a connected region with NO holes or pinched vertices
        val sr = rng.nextInt(size)
        val sc = rng.nextInt(size)
        region[sr][sc] = true
        val frontier = ArrayList<Pair<Int, Int>>()
        var count = 1

        fun addNeighbors(r: Int, c: Int) {
            val dirs = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
            for ((dr, dc) in dirs) {
                val nr = r + dr; val nc = c + dc
                if (nr in 0 until size && nc in 0 until size && !region[nr][nc]) {
                    val p = nr to nc
                    if (p !in frontier) frontier.add(p)
                }
            }
        }
        addNeighbors(sr, sc)

        fun isSimpleBoundaryAfterAdding(r: Int, c: Int): Boolean {
            region[r][c] = true
            val ok = hasSingleSimpleLoop(size, region)
            region[r][c] = false
            return ok
        }

        var guard = 0
        while (count < targetCells && frontier.isNotEmpty() && guard < 400) {
            guard++
            val idx = rng.nextInt(frontier.size)
            val (r, c) = frontier.removeAt(idx)
            if (region[r][c]) continue
            if (isSimpleBoundaryAfterAdding(r, c)) {
                region[r][c] = true
                count++
                addNeighbors(r, c)
            }
        }

        val solH = Array(size + 1) { BooleanArray(size) }
        val solV = Array(size) { BooleanArray(size + 1) }

        for (r in 0..size) {
            for (c in 0 until size) {
                val above = if (r > 0) region[r - 1][c] else false
                val below = if (r < size) region[r][c] else false
                solH[r][c] = (above != below)
            }
        }
        for (r in 0 until size) {
            for (c in 0..size) {
                val left = if (c > 0) region[r][c - 1] else false
                val right = if (c < size) region[r][c] else false
                solV[r][c] = (left != right)
            }
        }

        // Compute cell clues (0..3) and hide ~30% randomly
        val showProb = when {
            size <= 5 -> 0.78f
            size <= 7 -> 0.72f
            else -> 0.68f
        }
        val clues = Array(size) { r ->
            IntArray(size) { c ->
                var cnt = 0
                if (solH[r][c]) cnt++
                if (solH[r + 1][c]) cnt++
                if (solV[r][c]) cnt++
                if (solV[r][c + 1]) cnt++
                if (rng.nextFloat() < showProb) cnt else -1
            }
        }

        return SlitherlinkPuzzle(size, clues, solH, solV)
    }

    private fun hasSingleSimpleLoop(size: Int, region: Array<BooleanArray>): Boolean {
        val adj = HashMap<Int, MutableList<Int>>()
        fun vId(r: Int, c: Int) = r * (size + 1) + c
        fun addEdge(u: Int, v: Int) {
            adj.getOrPut(u) { ArrayList(2) }.add(v)
            adj.getOrPut(v) { ArrayList(2) }.add(u)
        }

        var edgeCount = 0
        for (r in 0..size) {
            for (c in 0 until size) {
                val above = if (r > 0) region[r - 1][c] else false
                val below = if (r < size) region[r][c] else false
                if (above != below) {
                    addEdge(vId(r, c), vId(r, c + 1))
                    edgeCount++
                }
            }
        }
        for (r in 0 until size) {
            for (c in 0..size) {
                val left = if (c > 0) region[r][c - 1] else false
                val right = if (c < size) region[r][c] else false
                if (left != right) {
                    addEdge(vId(r, c), vId(r + 1, c))
                    edgeCount++
                }
            }
        }
        if (edgeCount == 0) return false
        if (adj.values.any { it.size != 2 }) return false

        // Verify single connected cycle
        val start = adj.keys.first()
        val visited = HashSet<Int>()
        val stack = ArrayDeque<Int>()
        stack.add(start)
        visited.add(start)
        while (stack.isNotEmpty()) {
            val u = stack.removeLast()
            for (v in adj[u] ?: emptyList()) {
                if (visited.add(v)) stack.add(v)
            }
        }
        return visited.size == adj.size
    }
}
