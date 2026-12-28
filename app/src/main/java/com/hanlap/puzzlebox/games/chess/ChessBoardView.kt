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
import kotlin.math.abs
import kotlin.math.floor
import kotlin.random.Random

enum class ChessMode(val label: String, val shortLabel: String) {
    AI_EASY("Đấu máy • Dễ", "AI Dễ"),
    AI_MEDIUM("Đấu máy • Vừa", "AI Vừa"),
    AI_HARD("Đấu máy • Khó", "AI Khó"),
    PVP("2 người chơi", "2 Người")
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

    var mode: ChessMode = ChessMode.AI_MEDIUM

    private var board = IntArray(64)
    private var whiteTurn = true
    private var castling = 0b1111 // WK=1, WQ=2, BK=4, BQ=8
    private var epSquare = -1 // en passant target square index or -1
    private var selected = -1
    private var legalTargets: List<ChessMove> = emptyList()
    private var lastMove: ChessMove? = null
    private var aiThinking = false
    private var gameStatus = "" // "", "CHECK", "WHITE_WIN", "BLACK_WIN", "DRAW"

    private data class Snapshot(
        val board: IntArray,
        val whiteTurn: Boolean,
        val castling: Int,
        val epSquare: Int,
        val lastMove: ChessMove?
    )
    private val undoStack = ArrayList<Snapshot>()
    private val aiHandler = Handler(Looper.getMainLooper())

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
        newGame(ChessMode.AI_MEDIUM)
    }

    private fun idx(r: Int, c: Int) = r * 8 + c

    fun newGame(newMode: ChessMode) {
        aiHandler.removeCallbacksAndMessages(null)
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
            aiThinking = true
            updateStatusAndNotify()
            aiHandler.postDelayed({
                val aiMove = chooseAiMove()
                aiThinking = false
                if (aiMove != null) {
                    executeMove(aiMove)
                } else {
                    updateStatusAndNotify()
                    invalidate()
                }
            }, 140L)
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

        // Double pawn push sets en passant square
        if (absP == 1 && abs(m.tr - m.fr) == 2) {
            newEp = idx((m.fr + m.tr) / 2, m.fc)
        }

        // Castling rook move
        if (absP == 6 && abs(m.tc - m.fc) == 2) {
            if (m.tc == 6) { // kingside
                b[idx(m.fr, 5)] = b[idx(m.fr, 7)]
                b[idx(m.fr, 7)] = 0
            } else if (m.tc == 2) { // queenside
                b[idx(m.fr, 3)] = b[idx(m.fr, 0)]
                b[idx(m.fr, 0)] = 0
            }
        }

        // Update castling rights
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
        // Pawns
        val pr = if (byWhite) r + 1 else r - 1
        if (pr in 0..7) {
            if (c - 1 >= 0 && b[idx(pr, c - 1)] == 1 * sign) return true
            if (c + 1 <= 7 && b[idx(pr, c + 1)] == 1 * sign) return true
        }
        // Knights
        val kn = arrayOf(-2 to -1, -2 to 1, -1 to -2, -1 to 2, 1 to -2, 1 to 2, 2 to -1, 2 to 1)
        for ((dr, dc) in kn) {
            val nr = r + dr; val nc = c + dc
            if (nr in 0..7 && nc in 0..7 && b[idx(nr, nc)] == 2 * sign) return true
        }
        // King
        for (dr in -1..1) for (dc in -1..1) {
            if (dr == 0 && dc == 0) continue
            val nr = r + dr; val nc = c + dc
            if (nr in 0..7 && nc in 0..7 && b[idx(nr, nc)] == 6 * sign) return true
        }
        // Orthogonal (Rook / Queen)
        val orth = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
        for ((dr, dc) in orth) {
            var nr = r + dr; var nc = c + dc
            while (nr in 0..7 && nc in 0..7) {
                val p = b[idx(nr, nc)]
                if (p != 0) {
                    if (p == 4 * sign || p == 5 * sign) return true
                    break
                }
                nr += dr; nc += dc
            }
        }
        // Diagonal (Bishop / Queen)
        val diag = arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
        for ((dr, dc) in diag) {
            var nr = r + dr; var nc = c + dc
            while (nr in 0..7 && nc in 0..7) {
                val p = b[idx(nr, nc)]
                if (p != 0) {
                    if (p == 3 * sign || p == 5 * sign) return true
                    break
                }
                nr += dr; nc += dc
            }
        }
        return false
    }

    private fun generateLegalMoves(b: IntArray, white: Boolean, cRights: Int, ep: Int): List<ChessMove> {
        val pseudo = ArrayList<ChessMove>()
        val sign = if (white) 1 else -1

        for (i in 0..63) {
            val p = b[i]
            if (p == 0 || (white && p < 0) || (!white && p > 0)) continue
            val r = i / 8; val c = i % 8
            when (abs(p)) {
                1 -> { // Pawn
                    val dir = if (white) -1 else 1
                    val startRow = if (white) 6 else 1
                    val promoRow = if (white) 0 else 7
                    val nr = r + dir
                    if (nr in 0..7) {
                        if (b[idx(nr, c)] == 0) {
                            if (nr == promoRow) pseudo.add(ChessMove(r, c, nr, c, 5 * sign))
                            else pseudo.add(ChessMove(r, c, nr, c))
                            if (r == startRow && b[idx(r + dir * 2, c)] == 0) {
                                pseudo.add(ChessMove(r, c, r + dir * 2, c))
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
                2 -> { // Knight
                    val kn = arrayOf(-2 to -1, -2 to 1, -1 to -2, -1 to 2, 1 to -2, 1 to 2, 2 to -1, 2 to 1)
                    for ((dr, dc) in kn) {
                        val nr = r + dr; val nc = c + dc
                        if (nr in 0..7 && nc in 0..7) {
                            val t = b[idx(nr, nc)]
                            if (t == 0 || (white && t < 0) || (!white && t > 0)) pseudo.add(ChessMove(r, c, nr, nc))
                        }
                    }
                }
                3, 4, 5 -> { // Sliding
                    val dirs = when (abs(p)) {
                        3 -> arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
                        4 -> arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
                        else -> arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1, -1 to 0, 1 to 0, 0 to -1, 0 to 1)
                    }
                    for ((dr, dc) in dirs) {
                        var nr = r + dr; var nc = c + dc
                        while (nr in 0..7 && nc in 0..7) {
                            val t = b[idx(nr, nc)]
                            if (t == 0) {
                                pseudo.add(ChessMove(r, c, nr, nc))
                            } else {
                                if ((white && t < 0) || (!white && t > 0)) pseudo.add(ChessMove(r, c, nr, nc))
                                break
                            }
                            nr += dr; nc += dc
                        }
                    }
                }
                6 -> { // King
                    for (dr in -1..1) for (dc in -1..1) {
                        if (dr == 0 && dc == 0) continue
                        val nr = r + dr; val nc = c + dc
                        if (nr in 0..7 && nc in 0..7) {
                            val t = b[idx(nr, nc)]
                            if (t == 0 || (white && t < 0) || (!white && t > 0)) pseudo.add(ChessMove(r, c, nr, nc))
                        }
                    }
                    // Castling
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

        val legal = ArrayList<ChessMove>(pseudo.size)
        for (m in pseudo) {
            val copy = b.clone()
            applyMove(copy, m, cRights, ep)
            if (!isKingInCheck(copy, white)) legal.add(m)
        }
        return legal
    }

    private fun evaluate(b: IntArray): Int {
        var score = 0
        for (i in 0..63) {
            val p = b[i]
            if (p == 0) continue
            val r = i / 8; val c = i % 8
            val mat = when (abs(p)) {
                1 -> 100
                2 -> 320
                3 -> 330
                4 -> 500
                5 -> 900
                6 -> 20000
                else -> 0
            }
            val centerBonus = (3 - abs(3.5f - c).toInt()).coerceAtLeast(0) + (3 - abs(3.5f - r).toInt()).coerceAtLeast(0)
            val advanceBonus = if (abs(p) == 1) (if (p > 0) (6 - r) * 8 else (r - 1) * 8) else 0
            val valP = mat + centerBonus * (if (abs(p) == 2 || abs(p) == 1) 5 else 2) + advanceBonus
            score += if (p > 0) valP else -valP
        }
        return score
    }

    private fun chooseAiMove(): ChessMove? {
        val moves = generateLegalMoves(board, whiteTurn, castling, epSquare)
        if (moves.isEmpty()) return null
        if (mode == ChessMode.AI_EASY && Random.nextFloat() < 0.35f) {
            return moves.random()
        }
        val depth = when (mode) {
            ChessMode.AI_EASY -> 1
            ChessMode.AI_MEDIUM -> 2
            ChessMode.AI_HARD -> 3
            ChessMode.PVP -> 1
        }
        var bestMove = moves.first()
        var bestScore = Int.MAX_VALUE // AI plays Black (minimizing)
        val shuffled = moves.shuffled()
        for (m in shuffled) {
            val copy = board.clone()
            val (nc, nep) = applyMove(copy, m, castling, epSquare)
            val s = minimax(copy, depth - 1, Int.MIN_VALUE, Int.MAX_VALUE, true, nc, nep)
            if (s < bestScore) {
                bestScore = s
                bestMove = m
            }
        }
        return bestMove
    }

    private fun minimax(b: IntArray, depth: Int, alphaIn: Int, betaIn: Int, maximizing: Boolean, cRights: Int, ep: Int): Int {
        if (depth == 0) return evaluate(b)
        val moves = generateLegalMoves(b, maximizing, cRights, ep)
        if (moves.isEmpty()) {
            return if (isKingInCheck(b, maximizing)) {
                if (maximizing) -100_000 - depth else 100_000 + depth
            } else 0
        }
        var alpha = alphaIn
        var beta = betaIn
        if (maximizing) {
            var best = Int.MIN_VALUE
            for (m in moves) {
                val copy = b.clone()
                val (nc, nep) = applyMove(copy, m, cRights, ep)
                best = maxOf(best, minimax(copy, depth - 1, alpha, beta, false, nc, nep))
                alpha = maxOf(alpha, best)
                if (beta <= alpha) break
            }
            return best
        } else {
            var best = Int.MAX_VALUE
            for (m in moves) {
                val copy = b.clone()
                val (nc, nep) = applyMove(copy, m, cRights, ep)
                best = minOf(best, minimax(copy, depth - 1, alpha, beta, true, nc, nep))
                beta = minOf(beta, best)
                if (beta <= alpha) break
            }
            return best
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
            mode = ChessMode.valueOf(parts[0])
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

        // Legal move markers
        for (m in legalTargets) {
            val cx = boardPadding + (m.tc + 0.5f) * cellSize
            val cy = boardPadding + (m.tr + 0.5f) * cellSize
            if (board[idx(m.tr, m.tc)] != 0) {
                canvas.drawCircle(cx, cy, cellSize * 0.42f, ringPaint)
            } else {
                canvas.drawCircle(cx, cy, cellSize * 0.16f, dotPaint)
            }
        }

        // File labels a-h
        for (c in 0..7) {
            val cx = boardPadding + (c + 0.5f) * cellSize
            canvas.drawText(('a' + c).toString(), cx, worldHeight - 8f, labelPaint)
        }
    }

    override fun onDetachedFromWindow() {
        aiHandler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }
}
