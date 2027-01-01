package com.hanlap.puzzlebox.games.chess

import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.hanlap.puzzlebox.R
import com.hanlap.puzzlebox.data.GameStateStore
import com.hanlap.puzzlebox.databinding.ActivityChessBinding
import com.hanlap.puzzlebox.ui.EdgeToEdgeHelper

class ChessActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChessBinding
    private val saveKey = "chess_state"
    private var currentMode = ChessMode.AI_5

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChessBinding.inflate(layoutInflater)
        setContentView(binding.root)
        EdgeToEdgeHelper.applySystemBarInsets(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnMode.setOnClickListener { showModeDialog() }
        binding.btnUndo.setOnClickListener { binding.boardView.undo() }
        binding.btnResetZoom.setOnClickListener { binding.boardView.resetZoom() }
        binding.btnNewGame.setOnClickListener { startGame() }

        binding.boardView.onPromotionNeeded = { fr, fc, tr, tc ->
            val items = arrayOf("♕ Hậu", "♖ Xe", "♗ Tượng", "♘ Mã")
            val types = intArrayOf(5, 4, 3, 2)
            AlertDialog.Builder(this)
                .setTitle("Phong cấp tốt")
                .setItems(items) { _, i ->
                    binding.boardView.completePromotion(fr, fc, tr, tc, types[i])
                }
                .setCancelable(false)
                .show()
        }

        binding.boardView.onStateChanged = { whiteTurn, status, _, aiThinking ->
            val side = if (whiteTurn) "Trắng" else "Đen"
            when (status) {
                "WHITE_WIN" -> {
                    binding.tvStatus.text = "🎉 Chiếu hết! Quân Trắng thắng!"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
                }
                "BLACK_WIN" -> {
                    binding.tvStatus.text = "🎉 Chiếu hết! Quân Đen thắng!"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_rose))
                }
                "DRAW" -> {
                    binding.tvStatus.text = "🤝 Hòa cờ (Stalemate)!"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
                }
                "CHECK" -> {
                    binding.tvStatus.text = "⚠ Chiếu tướng! Lượt $side"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_rose))
                }
                else -> {
                    binding.tvStatus.text = if (aiThinking) "🤖 ${currentMode.shortLabel} đang tính nước đi..." else "Lượt $side • Chọn quân để xem nước đi hợp lệ"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
                }
            }
            saveGameState()
        }

        if (!restoreGameState()) {
            startGame()
        }
    }

    private fun startGame() {
        binding.btnMode.text = "${currentMode.shortLabel} ▾"
        binding.boardView.newGame(currentMode)
        saveGameState()
    }

    private fun saveGameState() {
        GameStateStore.save(this, saveKey, binding.boardView.serialize())
    }

    private fun restoreGameState(): Boolean {
        val raw = GameStateStore.load(this, saveKey) ?: return false
        val ok = binding.boardView.restore(raw)
        if (ok) {
            currentMode = binding.boardView.mode
            binding.btnMode.text = "${currentMode.shortLabel} ▾"
        }
        return ok
    }

    private fun showModeDialog() {
        val modes = ChessMode.values()
        val labels = modes.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn chế độ Cờ Vua")
            .setSingleChoiceItems(labels, modes.indexOf(currentMode)) { d, i ->
                d.dismiss()
                currentMode = modes[i]
                startGame()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    override fun onPause() {
        saveGameState()
        super.onPause()
    }
}
