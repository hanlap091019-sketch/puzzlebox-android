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

        val (title, grid) = if (useCuratedFirst && size == 5 && rng.nextFloat() < 0.75f) {
            val (t, rows) = curated5.random(rng)
            t to parseGrid(rows)
        } else if (useCuratedFirst && size == 10 && rng.nextFloat() < 0.6f) {
            val (t, rows) = curated10.random(rng)
            t to parseGrid(rows)
        } else {
            val density = when {
                size <= 5 -> 0.58f
                size <= 10 -> 0.56f
                size <= 15 -> 0.54f
                else -> 0.52f
            }
            val g = Array(size) { BooleanArray(size) }
            // Generate clustered, pleasant shapes rather than pure white noise
            for (r in 0 until size) {
                var run = false
                for (c in 0 until size) {
                    val prob = if (run) density + 0.14f else density - 0.08f
                    run = rng.nextFloat() < prob
                    g[r][c] = run
                }
            }
            // Ensure no empty row or column
            for (r in 0 until size) {
                if (g[r].none { it }) g[r][rng.nextInt(size)] = true
            }
            for (c in 0 until size) {
                var hasAny = false
                for (r in 0 until size) if (g[r][c]) hasAny = true
                if (!hasAny) g[rng.nextInt(size)][c] = true
            }
            "Ngẫu nhiên ${size}×${size}" to g
        }

        val rowClues = Array(size) { r -> computeClues(grid[r]) }
        val colClues = Array(size) { c ->
            val col = BooleanArray(size) { r -> grid[r][c] }
            computeClues(col)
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
            if (v) {
                count++
            } else if (count > 0) {
                clues.add(count)
                count = 0
            }
        }
        if (count > 0) clues.add(count)
        return if (clues.isEmpty()) intArrayOf(0) else clues.toIntArray()
    }
}
