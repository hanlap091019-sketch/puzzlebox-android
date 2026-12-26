package com.hanlap.puzzlebox.games.caro

import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.hanlap.puzzlebox.R
import com.hanlap.puzzlebox.data.Prefs
import com.hanlap.puzzlebox.databinding.ActivityCaroBinding

class CaroActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCaroBinding

    private val sizes = listOf(11, 15, 19, 25)
    private var currentSize = 15
    private var currentMode = CaroMode.AI_MEDIUM

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCaroBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSize.setOnClickListener { showSizeDialog() }
        binding.btnMode.setOnClickListener { showModeDialog() }
        binding.btnUndo.setOnClickListener { binding.boardView.undo() }
        binding.btnResetZoom.setOnClickListener { binding.boardView.resetZoom() }
        binding.btnNewGame.setOnClickListener { startGame() }

        binding.boardView.onStateChanged = { player, winner, moves, aiThinking ->
            binding.tvMoves.text = "Nước: $moves"
            when (winner) {
                1 -> {
                    Prefs.incCaroScore(this, "X")
                    updateScores()
                    binding.tvStatus.text = "🎉 X chiến thắng! (5 quân liên tiếp)"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
                }
                2 -> {
                    Prefs.incCaroScore(this, "O")
                    updateScores()
                    binding.tvStatus.text = if (currentMode == CaroMode.PVP) "🎉 O chiến thắng!" else "🤖 Máy (O) chiến thắng!"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_rose))
                }
                3 -> {
                    binding.tvStatus.text = "🤝 Hòa! Bàn cờ đã đầy."
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
                }
                else -> {
                    if (aiThinking) {
                        binding.tvStatus.text = "🤖 Máy đang suy nghĩ..."
                    } else {
                        val turn = if (player == 1) "✕ (X)" else if (currentMode == CaroMode.PVP) "○ (O)" else "Máy (O)"
                        binding.tvStatus.text = "Lượt của $turn • Chụm 2 ngón để phóng to"
                    }
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
                }
            }
        }

        updateScores()
        startGame()
    }

    private fun startGame() {
        binding.btnSize.text = "${currentSize}×${currentSize} ▾"
        binding.btnMode.text = when (currentMode) {
            CaroMode.AI_EASY -> "AI Dễ ▾"
            CaroMode.AI_MEDIUM -> "AI Vừa ▾"
            CaroMode.AI_HARD -> "AI Khó ▾"
            CaroMode.PVP -> "2 Người ▾"
        }
        binding.boardView.newGame(currentSize, currentMode)
    }

    private fun updateScores() {
        binding.tvScoreX.text = "✕ Thắng: ${Prefs.getCaroScore(this, "X")}"
        binding.tvScoreO.text = "○ Thắng: ${Prefs.getCaroScore(this, "O")}"
    }

    private fun showSizeDialog() {
        val labels = sizes.map { "${it}×${it}" + if (it == 15) " (Chuẩn)" else if (it == 25) " (Siêu lớn)" else "" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn kích thước bàn Caro")
            .setSingleChoiceItems(labels, sizes.indexOf(currentSize)) { d, i ->
                d.dismiss()
                currentSize = sizes[i]
                startGame()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun showModeDialog() {
        val modes = CaroMode.values()
        val labels = modes.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn chế độ chơi")
            .setSingleChoiceItems(labels, modes.indexOf(currentMode)) { d, i ->
                d.dismiss()
                currentMode = modes[i]
                startGame()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }
}
