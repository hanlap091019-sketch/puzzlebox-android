package com.hanlap.puzzlebox.games.bridges

import kotlin.random.Random

data class Island(val id: Int, val r: Int, val c: Int, val target: Int)

data class BridgeEdge(val a: Int, val b: Int, val count: Int) // a < b

data class BridgesPuzzle(
    val size: Int,
    val islands: List<Island>,
    val solution: List<BridgeEdge>
)

object BridgesGenerator {

    fun generate(size: Int): BridgesPuzzle {
        val rng = Random(System.nanoTime())
        val targetIslands = when {
            size <= 7 -> 11
            size <= 9 -> 16
            size <= 11 -> 22
            else -> 30
        }

        val coords = ArrayList<Pair<Int, Int>>()
        val used = Array(size) { BooleanArray(size) }

        fun addIsland(r: Int, c: Int): Int? {
            if (r !in 0 until size || c !in 0 until size || used[r][c]) return null
            // Avoid directly adjacent islands so bridges are always visible
            if (r > 0 && used[r - 1][c]) return null
            if (r + 1 < size && used[r + 1][c]) return null
            if (c > 0 && used[r][c - 1]) return null
            if (c + 1 < size && used[r][c + 1]) return null
            used[r][c] = true
            coords.add(r to c)
            return coords.lastIndex
        }

        // Start from center-ish island and grow planar non-crossing connected tree
        val startR = rng.nextInt(size)
        val startC = rng.nextInt(size)
        addIsland(startR, startC)

        val edges = HashMap<Pair<Int, Int>, Int>()
        val hSegs = ArrayList<Triple<Int, Int, Int>>() // row, c1, c2
        val vSegs = ArrayList<Triple<Int, Int, Int>>() // col, r1, r2

        fun crosses(r1: Int, c1: Int, r2: Int, c2: Int): Boolean {
            if (r1 == r2) {
                val cMin = minOf(c1, c2)
                val cMax = maxOf(c1, c2)
                for (c in (cMin + 1) until cMax) if (used[r1][c]) return true
                for ((col, vr1, vr2) in vSegs) {
                    if (col in (cMin + 1) until cMax && r1 in (vr1 + 1) until vr2) return true
                }
            } else {
                val rMin = minOf(r1, r2)
                val rMax = maxOf(r1, r2)
                for (r in (rMin + 1) until rMax) if (used[r][c1]) return true
                for ((row, hc1, hc2) in hSegs) {
                    if (row in (rMin + 1) until rMax && c1 in (hc1 + 1) until hc2) return true
                }
            }
            return false
        }

        val dirs = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
        var attempts = 0
        while (coords.size < targetIslands && attempts < 400) {
            attempts++
            val baseIdx = rng.nextInt(coords.size)
            val (br, bc) = coords[baseIdx]
            val (dr, dc) = dirs[rng.nextInt(4)]
            val dist = rng.nextInt(2, (size / 2).coerceAtLeast(3) + 1)
            val nr = br + dr * dist
            val nc = bc + dc * dist
            if (nr !in 0 until size || nc !in 0 until size) continue
            if (crosses(br, bc, nr, nc)) continue
            val newIdx = addIsland(nr, nc) ?: continue

            val cnt = if (rng.nextFloat() < 0.45f) 2 else 1
            val a = minOf(baseIdx, newIdx)
            val b = maxOf(baseIdx, newIdx)
            edges[a to b] = cnt
            if (br == nr) hSegs.add(Triple(br, minOf(bc, nc), maxOf(bc, nc)))
            else vSegs.add(Triple(bc, minOf(br, nr), maxOf(br, nr)))
        }

        // Add a few extra non-crossing edges between aligned islands for richer puzzles
        for (i in coords.indices) {
            for (j in i + 1 until coords.size) {
                if (edges.containsKey(i to j)) continue
                val (r1, c1) = coords[i]
                val (r2, c2) = coords[j]
                if (r1 != r2 && c1 != c2) continue
                if (crosses(r1, c1, r2, c2)) continue
                if (rng.nextFloat() < 0.25f) {
                    edges[i to j] = if (rng.nextFloat() < 0.4f) 2 else 1
                    if (r1 == r2) hSegs.add(Triple(r1, minOf(c1, c2), maxOf(c1, c2)))
                    else vSegs.add(Triple(c1, minOf(r1, r2), maxOf(r1, r2)))
                }
            }
        }

        val deg = IntArray(coords.size)
        val solution = ArrayList<BridgeEdge>()
        for ((pair, cnt) in edges) {
            deg[pair.first] += cnt
            deg[pair.second] += cnt
            solution.add(BridgeEdge(pair.first, pair.second, cnt))
        }

        val islands = coords.mapIndexed { id, (r, c) -> Island(id, r, c, deg[id]) }
        return BridgesPuzzle(size, islands, solution)
    }
}
