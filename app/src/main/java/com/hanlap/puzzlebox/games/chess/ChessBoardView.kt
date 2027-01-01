package com.hanlap.puzzlebox.games.chess

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import com.hanlap.puzzlebox.ui.ZoomableBoardView
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.floor
import kotlin.random.Random

enum class ChessMode(val level: Int, val label: String, val shortLabel: String) {
    AI_1(1, "AI Cấp 1 • Tập chơi", "AI 1"),
    AI_2(2, "AI Cấp 2 • Rất dễ", "AI 2"),
    AI_3(3, "AI Cấp 3 • Dễ", "AI 3"),
    AI_4(4, "AI Cấp 4 • Khá dễ", "AI 4"),
    AI_5(5, "AI Cấp 5 • Trung bình", "AI 5"),
    AI_6(6, "AI Cấp 6 • Khá", "AI 6"),
    AI_7(7, "AI Cấp 7 • Khó", "AI 7"),
    AI_8(8, "AI Cấp 8 • Rất khó", "AI 8"),
    AI_9(9, "AI Cấp 9 • Cao thủ", "AI 9"),
    AI_10(10, "AI Cấp 10 • Siêu khó", "AI 10"),
    PVP(0, "2 người chơi", "2 Người");

    companion object {
        fun fromSaved(name: String): ChessMode = when (name) {
            "AI_EASY" -> AI_2
            "AI_MEDIUM" -> AI_5
            "AI_HARD" -> AI_8
            else -> values().firstOrNull { it.name == name } ?: AI_5
        }
    }
}

// Piece encoding: 0 = empty, >0 = White, <0 = Black
// 1=Pawn, 2=Knight, 3=Bishop, 4=Rook, 5=Queen, 6=King
data class ChessMove(
    val fr: Int, val fc: Int,
    val tr: Int, val tc: Int,
    val promo: Int = 0
)

class ChessBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ZoomableBoardView(context, attrs, defStyleAttr) {

    var mode: ChessMode = ChessMode.AI_5

    private var board = IntArray(64)
    private var whiteTurn = true
    private var castling = 0b1111 // WK=1, WQ=2, BK=4, BQ=8
    private var epSquare = -1 // en passant target square index or -1
    private var selected = -1
    private var legalTargets: List<ChessMove> = emptyList()
    private var lastMove: ChessMove? = null
    private var aiThinking = false
    @Volatile
    private var aiGeneration = 0
    private var gameStatus = "" // "", "CHECK", "WHITE_WIN", "BLACK_WIN", "DRAW"

    private data class Snapshot(
        val board: IntArray,
        val whiteTurn: Boolean,
        val castling: Int,
        val epSquare: Int,
        val lastMove: ChessMove?
    )
    private val undoStack = ArrayList<Snapshot>()
    private val mainHandler = Handler(Looper.getMainLooper())

    var onStateChanged: ((whiteTurn: Boolean, status: String, moveCount: Int, aiThinking: Boolean) -> Unit)? = null
    var onPromotionNeeded: ((fr: Int, fc: Int, tr: Int, tc: Int) -> Unit)? = null

    private val cellSize = 86f
    private val boardPadding = 28f
    private val rect = RectF()

    private val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CBD5E1") }
    private val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#475569") }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A") }
    private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#88F59E0B") }
    private val lastMovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5538BDF8") }
    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#AAEF4444") }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#AA10B981") }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CCEF4444")
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val whitePieceBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F8FAFC") }
    private val whitePieceBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val blackPieceBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A") }
    private val blackPieceBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val pieceTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textAlign = Paint.Align.CENTER
        textSize = 20f
    }

    init {
        setWorldSize(8 * cellSize + boardPadding * 2f, 8 * cellSize + boardPadding * 2f, resetCamera = true)
        newGame(ChessMode.AI_5)
    }

    private fun idx(r: Int, c: Int) = r * 8 + c

    fun newGame(newMode: ChessMode) {
        aiGeneration++
        mainHandler.removeCallbacksAndMessages(null)
        mode = newMode
        board = intArrayOf(
            -4, -2, -3, -5, -6, -3, -2, -4,
            -1, -1, -1, -1, -1, -1, -1, -1,
             0,  0,  0,  0,  0,  0,  0,  0,
             0,  0,  0,  0,  0,  0,  0,  0,
             0,  0,  0,  0,  0,  0,  0,  0,
             0,  0,  0,  0,  0,  0,  0,  0,
             1,  1,  1,  1,  1,  1,  1,  1,
             4,  2,  3,  5,  6,  3,  2,  4
        )
        whiteTurn = true
        castling = 0b1111
        epSquare = -1
        selected = -1
        legalTargets = emptyList()
        lastMove = null
        aiThinking = false
        undoStack.clear()
        updateStatusAndNotify()
        invalidate()
    }

    fun undo() {
        if (undoStack.isEmpty() || aiThinking) return
        aiGeneration++
        val steps = if (mode != ChessMode.PVP && whiteTurn && undoStack.size >= 2) 2 else 1
        repeat(steps) {
            if (undoStack.isNotEmpty()) {
                val snap = undoStack.removeAt(undoStack.lastIndex)
                board = snap.board
                whiteTurn = snap.whiteTurn
                castling = snap.castling
                epSquare = snap.epSquare
                lastMove = snap.lastMove
            }
        }
        selected = -1
        legalTargets = emptyList()
        updateStatusAndNotify()
        invalidate()
    }

    fun completePromotion(fr: Int, fc: Int, tr: Int, tc: Int, pieceType: Int) {
        val promo = if (whiteTurn) pieceType else -pieceType
        executeMove(ChessMove(fr, fc, tr, tc, promo))
    }

    override fun onBoardTap(worldX: Float, worldY: Float) {
        if (aiThinking || gameStatus == "WHITE_WIN" || gameStatus == "BLACK_WIN" || gameStatus == "DRAW") return
        if (mode != ChessMode.PVP && !whiteTurn) return

        val c = floor((worldX - boardPadding) / cellSize).toInt()
        val r = floor((worldY - boardPadding) / cellSize).toInt()
        if (r !in 0..7 || c !in 0..7) return
        val sq = idx(r, c)

        if (selected >= 0) {
            val matching = legalTargets.filter { it.tr == r && it.tc == c }
            if (matching.isNotEmpty()) {
                val isPromo = matching.any { it.promo != 0 }
                if (isPromo) {
                    val m = matching.first()
                    onPromotionNeeded?.invoke(m.fr, m.fc, m.tr, m.tc)
                } else {
                    executeMove(matching.first())
                }
                return
            }
        }

        val p = board[sq]
        if ((whiteTurn && p > 0) || (!whiteTurn && p < 0)) {
            selected = sq
            legalTargets = generateLegalMoves(board, whiteTurn, castling, epSquare).filter { it.fr == r && it.fc == c }
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            invalidate()
        } else {
            selected = -1
            legalTargets = emptyList()
            invalidate()
        }
    }

    private fun executeMove(m: ChessMove) {
        undoStack.add(Snapshot(board.clone(), whiteTurn, castling, epSquare, lastMove))
        val res = applyMove(board, m, castling, epSquare)
        castling = res.first
        epSquare = res.second
        lastMove = m
        whiteTurn = !whiteTurn
        selected = -1
        legalTargets = emptyList()
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        updateStatusAndNotify()
        invalidate()

        if (mode != ChessMode.PVP && !whiteTurn && (gameStatus == "" || gameStatus == "CHECK")) {
            launchAiMove()
        }
    }

    private fun launchAiMove() {
        aiThinking = true
        updateStatusAndNotify()
        val gen = ++aiGeneration
        val boardCopy = board.clone()
        val cCopy = castling
        val epCopy = epSquare
        val level = mode.level

        thread {
            val aiMove = chooseAiMove(boardCopy, cCopy, epCopy, level)
            mainHandler.post {
                if (gen != aiGeneration) return@post
                aiThinking = false
                if (aiMove != null && (gameStatus == "" || gameStatus == "CHECK")) {
                    executeMove(aiMove)
                } else {
                    updateStatusAndNotify()
                    invalidate()
                }
            }
        }
    }

    private fun applyMove(b: IntArray, m: ChessMove, cRights: Int, ep: Int): Pair<Int, Int> {
        val from = idx(m.fr, m.fc)
        val to = idx(m.tr, m.tc)
        val piece = b[from]
        val absP = abs(piece)
        var newCastling = cRights
        var newEp = -1

        // En passant capture
        if (absP == 1 && to == ep && b[to] == 0) {
            val capRow = if (piece > 0) m.tr + 1 else m.tr - 1
            b[idx(capRow, m.tc)] = 0
        }

        b[to] = if (m.promo != 0) m.promo else piece
        b[from] = 0

        if (absP == 1 && abs(m.tr - m.fr) == 2) {
            newEp = idx((m.fr + m.tr) / 2, m.fc)
        }

        // Castling rook move
        if (absP == 6 && abs(m.tc - m.fc) == 2) {
            if (m.tc == 6) {
                b[idx(m.fr, 5)] = b[idx(m.fr, 7)]
                b[idx(m.fr, 7)] = 0
            } else if (m.tc == 2) {
                b[idx(m.fr, 3)] = b[idx(m.fr, 0)]
                b[idx(m.fr, 0)] = 0
            }
        }

        if (piece == 6) newCastling = newCastling and (0b0011.inv())
        if (piece == -6) newCastling = newCastling and (0b1100.inv())
        if (from == idx(7, 7) || to == idx(7, 7)) newCastling = newCastling and (1.inv())
        if (from == idx(7, 0) || to == idx(7, 0)) newCastling = newCastling and (2.inv())
        if (from == idx(0, 7) || to == idx(0, 7)) newCastling = newCastling and (4.inv())
        if (from == idx(0, 0) || to == idx(0, 0)) newCastling = newCastling and (8.inv())

        return newCastling to newEp
    }

    private fun updateStatusAndNotify() {
        val legal = generateLegalMoves(board, whiteTurn, castling, epSquare)
        val inCheck = isKingInCheck(board, whiteTurn)
        gameStatus = when {
            legal.isEmpty() && inCheck -> if (whiteTurn) "BLACK_WIN" else "WHITE_WIN"
            legal.isEmpty() -> "DRAW"
            inCheck -> "CHECK"
            else -> ""
        }
        onStateChanged?.invoke(whiteTurn, gameStatus, undoStack.size, aiThinking)
    }

    private fun isKingInCheck(b: IntArray, white: Boolean): Boolean {
        val target = if (white) 6 else -6
        var kr = -1
        var kc = -1
        for (i in 0..63) {
            if (b[i] == target) {
                kr = i / 8; kc = i % 8; break
            }
        }
        if (kr == -1) return true
        return isSquareAttacked(b, kr, kc, !white)
    }

    private fun isSquareAttacked(b: IntArray, r: Int, c: Int, byWhite: Boolean): Boolean {
        val sign = if (byWhite) 1 else -1
        val pr = if (byWhite) r + 1 else r - 1
        if (pr in 0..7) {
            if (c - 1 >= 0 && b[idx(pr, c - 1)] == 1 * sign) return true
            if (c + 1 <= 7 && b[idx(pr, c + 1)] == 1 * sign) return true
        }
        for (i in KNIGHT_DR.indices) {
            val nr = r + KNIGHT_DR[i]; val nc = c + KNIGHT_DC[i]
            if (nr in 0..7 && nc in 0..7 && b[idx(nr, nc)] == 2 * sign) return true
        }
        for (dr in -1..1) for (dc in -1..1) {
            if (dr == 0 && dc == 0) continue
            val nr = r + dr; val nc = c + dc
            if (nr in 0..7 && nc in 0..7 && b[idx(nr, nc)] == 6 * sign) return true
        }
        for (i in ORTH_DR.indices) {
            var nr = r + ORTH_DR[i]; var nc = c + ORTH_DC[i]
            while (nr in 0..7 && nc in 0..7) {
                val p = b[idx(nr, nc)]
                if (p != 0) {
                    if (p == 4 * sign || p == 5 * sign) return true
                    break
                }
                nr += ORTH_DR[i]; nc += ORTH_DC[i]
            }
        }
        for (i in DIAG_DR.indices) {
            var nr = r + DIAG_DR[i]; var nc = c + DIAG_DC[i]
            while (nr in 0..7 && nc in 0..7) {
                val p = b[idx(nr, nc)]
                if (p != 0) {
                    if (p == 3 * sign || p == 5 * sign) return true
                    break
                }
                nr += DIAG_DR[i]; nc += DIAG_DC[i]
            }
        }
        return false
    }

    private fun generateLegalMoves(
        b: IntArray,
        white: Boolean,
        cRights: Int,
        ep: Int,
        capturesOnly: Boolean = false
    ): List<ChessMove> {
        val pseudo = ArrayList<ChessMove>(if (capturesOnly) 12 else 36)
        val sign = if (white) 1 else -1

        for (i in 0..63) {
            val p = b[i]
            if (p == 0 || (white && p < 0) || (!white && p > 0)) continue
            val r = i / 8; val c = i % 8
            when (abs(p)) {
                1 -> {
                    val dir = if (white) -1 else 1
                    val startRow = if (white) 6 else 1
                    val promoRow = if (white) 0 else 7
                    val nr = r + dir
                    if (nr in 0..7) {
                        if (b[idx(nr, c)] == 0) {
                            if (nr == promoRow) {
                                pseudo.add(ChessMove(r, c, nr, c, 5 * sign))
                            } else if (!capturesOnly) {
                                pseudo.add(ChessMove(r, c, nr, c))
                                if (r == startRow && b[idx(r + dir * 2, c)] == 0) {
                                    pseudo.add(ChessMove(r, c, r + dir * 2, c))
                                }
                            }
                        }
                        for (dc in intArrayOf(-1, 1)) {
                            val nc = c + dc
                            if (nc !in 0..7) continue
                            val t = b[idx(nr, nc)]
                            val isCap = (t != 0 && ((white && t < 0) || (!white && t > 0)))
                            val isEp = (idx(nr, nc) == ep)
                            if (isCap || isEp) {
                                if (nr == promoRow) pseudo.add(ChessMove(r, c, nr, nc, 5 * sign))
                                else pseudo.add(ChessMove(r, c, nr, nc))
                            }
                        }
                    }
                }
                2 -> {
                    for (k in KNIGHT_DR.indices) {
                        val nr = r + KNIGHT_DR[k]; val nc = c + KNIGHT_DC[k]
                        if (nr in 0..7 && nc in 0..7) {
                            val t = b[idx(nr, nc)]
                            val isCap = (t != 0 && ((white && t < 0) || (!white && t > 0)))
                            if (isCap || (!capturesOnly && t == 0)) pseudo.add(ChessMove(r, c, nr, nc))
                        }
                    }
                }
                3, 4, 5 -> {
                    val drs = when (abs(p)) {
                        3 -> DIAG_DR
                        4 -> ORTH_DR
                        else -> ALL_DR
                    }
                    val dcs = when (abs(p)) {
                        3 -> DIAG_DC
                        4 -> ORTH_DC
                        else -> ALL_DC
                    }
                    for (k in drs.indices) {
                        var nr = r + drs[k]; var nc = c + dcs[k]
                        while (nr in 0..7 && nc in 0..7) {
                            val t = b[idx(nr, nc)]
                            if (t == 0) {
                                if (!capturesOnly) pseudo.add(ChessMove(r, c, nr, nc))
                            } else {
                                if ((white && t < 0) || (!white && t > 0)) pseudo.add(ChessMove(r, c, nr, nc))
                                break
                            }
                            nr += drs[k]; nc += dcs[k]
                        }
                    }
                }
                6 -> {
                    for (dr in -1..1) for (dc in -1..1) {
                        if (dr == 0 && dc == 0) continue
                        val nr = r + dr; val nc = c + dc
                        if (nr in 0..7 && nc in 0..7) {
                            val t = b[idx(nr, nc)]
                            val isCap = (t != 0 && ((white && t < 0) || (!white && t > 0)))
                            if (isCap || (!capturesOnly && t == 0)) pseudo.add(ChessMove(r, c, nr, nc))
                        }
                    }
                    if (!capturesOnly) {
                        val homeRow = if (white) 7 else 0
                        if (r == homeRow && c == 4 && !isSquareAttacked(b, homeRow, 4, !white)) {
                            val kBit = if (white) 1 else 4
                            val qBit = if (white) 2 else 8
                            if ((cRights and kBit) != 0 &&
                                b[idx(homeRow, 5)] == 0 && b[idx(homeRow, 6)] == 0 &&
                                !isSquareAttacked(b, homeRow, 5, !white) &&
                                !isSquareAttacked(b, homeRow, 6, !white)
                            ) {
                                pseudo.add(ChessMove(homeRow, 4, homeRow, 6))
                            }
                            if ((cRights and qBit) != 0 &&
                                b[idx(homeRow, 1)] == 0 && b[idx(homeRow, 2)] == 0 && b[idx(homeRow, 3)] == 0 &&
                                !isSquareAttacked(b, homeRow, 3, !white) &&
                                !isSquareAttacked(b, homeRow, 2, !white)
                            ) {
                                pseudo.add(ChessMove(homeRow, 4, homeRow, 2))
                            }
                        }
                    }
                }
            }
        }

        val legal = ArrayList<ChessMove>(pseudo.size)
        for (m in pseudo) {
            val copy = b.clone()
            applyMove(copy, m, cRights, ep)
            if (!isKingInCheck(copy, white)) legal.add(m)
        }
        return legal
    }

    private fun pieceValue(p: Int): Int = when (abs(p)) {
        1 -> 100
        2 -> 320
        3 -> 335
        4 -> 500
        5 -> 900
        6 -> 20000
        else -> 0
    }

    private fun evaluate(b: IntArray): Int {
        var score = 0
        var whiteBishops = 0
        var blackBishops = 0
        var materialNoKing = 0

        for (i in 0..63) {
            val p = b[i]
            if (p == 0) continue
            val ap = abs(p)
            if (ap in 1..5) materialNoKing += pieceValue(p)
            if (p == 3) whiteBishops++
            else if (p == -3) blackBishops++
        }
        val isEndgame = materialNoKing <= 2600

        for (i in 0..63) {
            val p = b[i]
            if (p == 0) continue
            val isW = p > 0
            val ap = abs(p)
            val pstIdx = if (isW) i else ((7 - i / 8) * 8 + (i % 8))
            val pst = when (ap) {
                1 -> PST_PAWN[pstIdx]
                2 -> PST_KNIGHT[pstIdx]
                3 -> PST_BISHOP[pstIdx]
                4 -> PST_ROOK[pstIdx]
                5 -> PST_QUEEN[pstIdx]
                6 -> if (isEndgame) PST_KING_EG[pstIdx] else PST_KING_MG[pstIdx]
                else -> 0
            }
            val total = pieceValue(p) + pst
            score += if (isW) total else -total
        }
        if (whiteBishops >= 2) score += 35
        if (blackBishops >= 2) score -= 35
        return score
    }

    private fun moveOrderScore(b: IntArray, m: ChessMove): Int {
        val victim = abs(b[idx(m.tr, m.tc)])
        val attacker = abs(b[idx(m.fr, m.fc)])
        var s = 0
        if (victim != 0) s += 10_000 + victim * 100 - attacker * 10
        if (m.promo != 0) s += 9_000 + abs(m.promo) * 100
        if (attacker == 6 && abs(m.tc - m.fc) == 2) s += 500 // castling bonus
        val center = (3 - abs(3.5f - m.tc).toInt()).coerceAtLeast(0) + (3 - abs(3.5f - m.tr).toInt()).coerceAtLeast(0)
        return s + center * 5
    }

    private fun chooseAiMove(b: IntArray, cRights: Int, ep: Int, level: Int): ChessMove? {
        val moves = generateLegalMoves(b, false, cRights, ep)
        if (moves.isEmpty()) return null

        // Easy random blunder probability for beginner levels
        val randomChance = when (level) {
            1 -> 0.60f
            2 -> 0.32f
            3 -> 0.14f
            4 -> 0.05f
            else -> 0f
        }
        if (randomChance > 0f && Random.nextFloat() < randomChance) {
            return moves.random()
        }

        val maxDepth = when (level) {
            1 -> 1
            2 -> 1
            3 -> 2
            4 -> 2
            5 -> 3
            6 -> 3
            7 -> 4
            8 -> 4
            9 -> 5
            else -> 6 // Level 10: ultra strong
        }
        val useQuiescence = level >= 3
        val qDepthMax = when {
            level <= 4 -> 2
            level <= 7 -> 4
            else -> 6
        }
        val timeBudgetMs = when (level) {
            1, 2 -> 100L
            3 -> 160L
            4 -> 240L
            5 -> 380L
            6 -> 580L
            7 -> 850L
            8 -> 1300L
            9 -> 2000L
            else -> 3200L
        }
        val deadline = System.currentTimeMillis() + timeBudgetMs

        val orderedRoot = moves.sortedByDescending { moveOrderScore(b, it) }
        var bestMove = orderedRoot.first()

        for (depth in 1..maxDepth) {
            if (System.currentTimeMillis() >= deadline && depth > 1) break
            var iterBestMove = bestMove
            var iterBestScore = Int.MAX_VALUE // AI plays Black (minimizing)
            var alpha = -1_000_000
            var beta = 1_000_000
            var timedOut = false

            val candidates = if (depth > 1) {
                listOf(bestMove) + orderedRoot.filter { it != bestMove }
            } else {
                orderedRoot
            }

            for (m in candidates) {
                if (System.currentTimeMillis() >= deadline && depth > 1) {
                    timedOut = true
                    break
                }
                val copy = b.clone()
                val (nc, nep) = applyMove(copy, m, cRights, ep)
                val s = minimax(copy, depth - 1, alpha, beta, maximizing = true, nc, nep, useQuiescence, qDepthMax, deadline)
                if (s < iterBestScore) {
                    iterBestScore = s
                    iterBestMove = m
                }
                if (s < beta) beta = s
                if (iterBestScore <= -90_000) break
            }

            if (!timedOut) {
                bestMove = iterBestMove
                if (iterBestScore <= -90_000) break
            }
        }
        return bestMove
    }

    private fun minimax(
        b: IntArray,
        depth: Int,
        alphaIn: Int,
        betaIn: Int,
        maximizing: Boolean,
        cRights: Int,
        ep: Int,
        useQ: Boolean,
        qDepthMax: Int,
        deadline: Long
    ): Int {
        if (System.currentTimeMillis() >= deadline) return evaluate(b)
        if (depth <= 0) {
            return if (useQ) quiescence(b, alphaIn, betaIn, maximizing, cRights, ep, qDepthMax, deadline)
            else evaluate(b)
        }

        val moves = generateLegalMoves(b, maximizing, cRights, ep)
        if (moves.isEmpty()) {
            return if (isKingInCheck(b, maximizing)) {
                if (maximizing) -100_000 - depth else 100_000 + depth
            } else 0
        }

        val ordered = moves.sortedByDescending { moveOrderScore(b, it) }
        var alpha = alphaIn
        var beta = betaIn

        if (maximizing) {
            var best = Int.MIN_VALUE / 2
            for (m in ordered) {
                val copy = b.clone()
                val (nc, nep) = applyMove(copy, m, cRights, ep)
                val s = minimax(copy, depth - 1, alpha, beta, false, nc, nep, useQ, qDepthMax, deadline)
                if (s > best) best = s
                if (s > alpha) alpha = s
                if (beta <= alpha) break
            }
            return best
        } else {
            var best = Int.MAX_VALUE / 2
            for (m in ordered) {
                val copy = b.clone()
                val (nc, nep) = applyMove(copy, m, cRights, ep)
                val s = minimax(copy, depth - 1, alpha, beta, true, nc, nep, useQ, qDepthMax, deadline)
                if (s < best) best = s
                if (s < beta) beta = s
                if (beta <= alpha) break
            }
            return best
        }
    }

    private fun quiescence(
        b: IntArray,
        alphaIn: Int,
        betaIn: Int,
        maximizing: Boolean,
        cRights: Int,
        ep: Int,
        qDepth: Int,
        deadline: Long
    ): Int {
        val standPat = evaluate(b)
        if (qDepth <= 0 || System.currentTimeMillis() >= deadline) return standPat

        var alpha = alphaIn
        var beta = betaIn
        if (maximizing) {
            if (standPat >= beta) return beta
            if (standPat > alpha) alpha = standPat
        } else {
            if (standPat <= alpha) return alpha
            if (standPat < beta) beta = standPat
        }

        val captures = generateLegalMoves(b, maximizing, cRights, ep, capturesOnly = true)
            .sortedByDescending { moveOrderScore(b, it) }

        if (maximizing) {
            for (m in captures) {
                val copy = b.clone()
                val (nc, nep) = applyMove(copy, m, cRights, ep)
                val score = quiescence(copy, alpha, beta, false, nc, nep, qDepth - 1, deadline)
                if (score >= beta) return beta
                if (score > alpha) alpha = score
            }
            return alpha
        } else {
            for (m in captures) {
                val copy = b.clone()
                val (nc, nep) = applyMove(copy, m, cRights, ep)
                val score = quiescence(copy, alpha, beta, true, nc, nep, qDepth - 1, deadline)
                if (score <= alpha) return alpha
                if (score < beta) beta = score
            }
            return beta
        }
    }

    fun serialize(): String {
        val lm = lastMove?.let { "${it.fr},${it.fc},${it.tr},${it.tc},${it.promo}" } ?: ""
        return "${mode.name}|${if (whiteTurn) 1 else 0}|$castling|$epSquare|${board.joinToString(",")}|$lm|${undoStack.size}"
    }

    fun restore(data: String): Boolean {
        return try {
            val parts = data.split('|')
            if (parts.size < 6) return false
            mode = ChessMode.fromSaved(parts[0])
            whiteTurn = parts[1] == "1"
            castling = parts[2].toInt()
            epSquare = parts[3].toInt()
            val vals = parts[4].split(',')
            if (vals.size != 64) return false
            board = IntArray(64) { vals[it].toInt() }
            lastMove = if (parts[5].isNotBlank()) {
                val p = parts[5].split(',').map { it.toInt() }
                if (p.size == 5) ChessMove(p[0], p[1], p[2], p[3], p[4]) else null
            } else null
            selected = -1
            legalTargets = emptyList()
            undoStack.clear()
            updateStatusAndNotify()
            invalidate()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun pieceGlyph(p: Int): String = when (p) {
        1 -> "♙"; 2 -> "♘"; 3 -> "♗"; 4 -> "♖"; 5 -> "♕"; 6 -> "♔"
        -1 -> "♟"; -2 -> "♞"; -3 -> "♝"; -4 -> "♜"; -5 -> "♛"; -6 -> "♚"
        else -> ""
    }

    override fun onDrawBoard(canvas: Canvas) {
        rect.set(0f, 0f, worldWidth, worldHeight)
        canvas.drawRoundRect(rect, 18f, 18f, bgPaint)

        val checkKingSq = if (gameStatus == "CHECK" || gameStatus == "WHITE_WIN" || gameStatus == "BLACK_WIN") {
            val target = if (whiteTurn) 6 else -6
            board.indexOfFirst { it == target }
        } else -1

        pieceTextPaint.textSize = cellSize * 0.62f
        val textOffset = (pieceTextPaint.descent() + pieceTextPaint.ascent()) * 0.5f

        for (r in 0..7) {
            for (c in 0..7) {
                val sq = idx(r, c)
                val x = boardPadding + c * cellSize
                val y = boardPadding + r * cellSize
                rect.set(x, y, x + cellSize, y + cellSize)
                canvas.drawRect(rect, if ((r + c) % 2 == 0) lightPaint else darkPaint)

                if (lastMove != null && ((lastMove!!.fr == r && lastMove!!.fc == c) || (lastMove!!.tr == r && lastMove!!.tc == c))) {
                    canvas.drawRect(rect, lastMovePaint)
                }
                if (sq == selected) canvas.drawRect(rect, selectedPaint)
                if (sq == checkKingSq) canvas.drawRect(rect, checkPaint)

                val p = board[sq]
                if (p != 0) {
                    val cx = x + cellSize * 0.5f
                    val cy = y + cellSize * 0.5f
                    val rad = cellSize * 0.39f
                    if (p > 0) {
                        canvas.drawCircle(cx, cy, rad, whitePieceBg)
                        canvas.drawCircle(cx, cy, rad, whitePieceBorder)
                        pieceTextPaint.color = Color.parseColor("#0F172A")
                    } else {
                        canvas.drawCircle(cx, cy, rad, blackPieceBg)
                        canvas.drawCircle(cx, cy, rad, blackPieceBorder)
                        pieceTextPaint.color = Color.parseColor("#F8FAFC")
                    }
                    canvas.drawText(pieceGlyph(p), cx, cy - textOffset, pieceTextPaint)
                }
            }
        }

        for (m in legalTargets) {
            val cx = boardPadding + (m.tc + 0.5f) * cellSize
            val cy = boardPadding + (m.tr + 0.5f) * cellSize
            if (board[idx(m.tr, m.tc)] != 0) {
                canvas.drawCircle(cx, cy, cellSize * 0.42f, ringPaint)
            } else {
                canvas.drawCircle(cx, cy, cellSize * 0.16f, dotPaint)
            }
        }

        for (c in 0..7) {
            val cx = boardPadding + (c + 0.5f) * cellSize
            canvas.drawText(('a' + c).toString(), cx, worldHeight - 8f, labelPaint)
        }
    }

    override fun onDetachedFromWindow() {
        aiGeneration++
        mainHandler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    companion object {
        private val KNIGHT_DR = intArrayOf(-2, -2, -1, -1, 1, 1, 2, 2)
        private val KNIGHT_DC = intArrayOf(-1, 1, -2, 2, -2, 2, -1, 1)
        private val ORTH_DR = intArrayOf(-1, 1, 0, 0)
        private val ORTH_DC = intArrayOf(0, 0, -1, 1)
        private val DIAG_DR = intArrayOf(-1, -1, 1, 1)
        private val DIAG_DC = intArrayOf(-1, 1, -1, 1)
        private val ALL_DR = intArrayOf(-1, -1, 1, 1, -1, 1, 0, 0)
        private val ALL_DC = intArrayOf(-1, 1, -1, 1, 0, 0, -1, 1)

        // Piece-Square Tables (from White's perspective, index 0 = a8, 63 = h1)
        private val PST_PAWN = intArrayOf(
             0,  0,  0,  0,  0,  0,  0,  0,
            50, 50, 50, 50, 50, 50, 50, 50,
            10, 10, 20, 30, 30, 20, 10, 10,
             5,  5, 10, 27, 27, 10,  5,  5,
             0,  0,  0, 24, 24,  0,  0,  0,
             5, -5,-10,  0,  0,-10, -5,  5,
             5, 10, 10,-20,-20, 10, 10,  5,
             0,  0,  0,  0,  0,  0,  0,  0
        )
        private val PST_KNIGHT = intArrayOf(
            -50,-40,-30,-30,-30,-30,-40,-50,
            -40,-20,  0,  0,  0,  0,-20,-40,
            -30,  0, 12, 16, 16, 12,  0,-30,
            -30,  5, 16, 22, 22, 16,  5,-30,
            -30,  0, 16, 22, 22, 16,  0,-30,
            -30,  5, 12, 16, 16, 12,  5,-30,
            -40,-20,  0,  5,  5,  0,-20,-40,
            -50,-40,-30,-30,-30,-30,-40,-50
        )
        private val PST_BISHOP = intArrayOf(
            -20,-10,-10,-10,-10,-10,-10,-20,
            -10,  0,  0,  0,  0,  0,  0,-10,
            -10,  0,  6, 12, 12,  6,  0,-10,
            -10,  6,  6, 12, 12,  6,  6,-10,
            -10,  0, 12, 12, 12, 12,  0,-10,
            -10, 10, 10, 10, 10, 10, 10,-10,
            -10,  6,  0,  0,  0,  0,  6,-10,
            -20,-10,-10,-10,-10,-10,-10,-20
        )
        private val PST_ROOK = intArrayOf(
             0,  0,  2,  6,  6,  2,  0,  0,
             6, 12, 12, 12, 12, 12, 12,  6,
            -5,  0,  0,  0,  0,  0,  0, -5,
            -5,  0,  0,  0,  0,  0,  0, -5,
            -5,  0,  0,  0,  0,  0,  0, -5,
            -5,  0,  0,  0,  0,  0,  0, -5,
            -5,  0,  0,  0,  0,  0,  0, -5,
             0,  0,  0,  8,  8,  0,  0,  0
        )
        private val PST_QUEEN = intArrayOf(
            -20,-10,-10, -5, -5,-10,-10,-20,
            -10,  0,  0,  0,  0,  0,  0,-10,
            -10,  0,  5,  5,  5,  5,  0,-10,
             -5,  0,  5,  5,  5,  5,  0, -5,
              0,  0,  5,  5,  5,  5,  0, -5,
            -10,  5,  5,  5,  5,  5,  0,-10,
            -10,  0,  5,  0,  0,  0,  0,-10,
            -20,-10,-10, -5, -5,-10,-10,-20
        )
        private val PST_KING_MG = intArrayOf(
            -30,-40,-40,-50,-50,-40,-40,-30,
            -30,-40,-40,-50,-50,-40,-40,-30,
            -30,-40,-40,-50,-50,-40,-40,-30,
            -30,-40,-40,-50,-50,-40,-40,-30,
            -20,-30,-30,-40,-40,-30,-30,-20,
            -10,-20,-20,-20,-20,-20,-20,-10,
             20, 20,  0,  0,  0,  0, 20, 20,
             20, 32, 10,  0,  0, 10, 32, 20
        )
        private val PST_KING_EG = intArrayOf(
            -50,-40,-30,-20,-20,-30,-40,-50,
            -30,-20,-10,  0,  0,-10,-20,-30,
            -30,-10, 20, 30, 30, 20,-10,-30,
            -30,-10, 30, 40, 40, 30,-10,-30,
            -30,-10, 30, 40, 40, 30,-10,-30,
            -30,-10, 20, 30, 30, 20,-10,-30,
            -30,-30,  0,  0,  0,  0,-30,-30,
            -50,-30,-30,-30,-30,-30,-30,-50
        )
    }
}
