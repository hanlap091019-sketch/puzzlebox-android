package com.hanlap.puzzlebox.games.caro

import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.hanlap.puzzlebox.R
import com.hanlap.puzzlebox.data.GameStateStore
import com.hanlap.puzzlebox.data.Prefs
import com.hanlap.puzzlebox.databinding.ActivityCaroBinding
import com.hanlap.puzzlebox.ui.EdgeToEdgeHelper

class CaroActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCaroBinding
    private val saveKey = "caro_state"

    private var currentType = CaroBoardType.INFINITE
    private var currentMode = CaroMode.AI_MEDIUM

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCaroBinding.inflate(layoutInflater)
        setContentView(binding.root)
        EdgeToEdgeHelper.applySystemBarInsets(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSize.setOnClickListener { showSizeDialog() }
        binding.btnMode.setOnClickListener { showModeDialog() }
        binding.btnUndo.setOnClickListener { binding.boardView.undo() }
        binding.btnResetZoom.setOnClickListener { binding.boardView.resetZoom() }
        binding.btnNewGame.setOnClickListener { startGame() }

        binding.boardView.onStateChanged = { player, winner, moves, aiThinking, boardInfo ->
            binding.tvMoves.text = "Nước: $moves ($boardInfo)"
            when (winner) {
                1 -> {
                    Prefs.incCaroScore(this, "X")
                    updateScores()
                    val need = if (currentType == CaroBoardType.CLASSIC_3X3) "3" else "5"
                    binding.tvStatus.text = "🎉 X chiến thắng! ($need quân liên tiếp)"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
                }
                2 -> {
                    Prefs.incCaroScore(this, "O")
                    updateScores()
                    binding.tvStatus.text = if (currentMode == CaroMode.PVP) "🎉 O chiến thắng!" else "🤖 Máy (O) chiến thắng!"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_rose))
                }
                3 -> {
                    binding.tvStatus.text = "🤝 Hòa!"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
                }
                else -> {
                    if (aiThinking) {
                        binding.tvStatus.text = "🤖 Máy đang suy nghĩ..."
                    } else {
                        val turn = if (player == 1) "✕ (X)" else if (currentMode == CaroMode.PVP) "○ (O)" else "Máy (O)"
                        val hint = if (currentType == CaroBoardType.INFINITE) "Đánh gần biên bàn tự mở rộng" else "3 quân thẳng hàng thắng"
                        binding.tvStatus.text = "Lượt $turn • $hint"
                    }
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
                }
            }
            saveGameState()
        }

        updateScores()
        if (!restoreGameState()) {
            startGame()
        }
    }

    private fun startGame() {
        updateHeaderButtons()
        binding.boardView.newGame(currentType, currentMode)
        saveGameState()
    }

    private fun updateHeaderButtons() {
        binding.btnSize.text = "${currentType.shortLabel} ▾"
        binding.btnMode.text = when (currentMode) {
            CaroMode.AI_EASY -> "AI Dễ ▾"
            CaroMode.AI_MEDIUM -> "AI Vừa ▾"
            CaroMode.AI_HARD -> "AI Khó ▾"
            CaroMode.PVP -> "2 Người ▾"
        }
    }

    private fun saveGameState() {
        GameStateStore.save(this, saveKey, binding.boardView.serialize())
    }

    private fun restoreGameState(): Boolean {
        val raw = GameStateStore.load(this, saveKey) ?: return false
        val ok = binding.boardView.restore(raw)
        if (ok) {
            currentType = binding.boardView.boardType
            currentMode = binding.boardView.mode
            updateHeaderButtons()
        }
        return ok
    }

    private fun updateScores() {
        binding.tvScoreX.text = "✕ Thắng: ${Prefs.getCaroScore(this, "X")}"
        binding.tvScoreO.text = "○ Thắng: ${Prefs.getCaroScore(this, "O")}"
    }

    private fun showSizeDialog() {
        val types = CaroBoardType.values()
        val labels = types.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn kiểu bàn Caro")
            .setSingleChoiceItems(labels, types.indexOf(currentType)) { d, i ->
                d.dismiss()
                currentType = types[i]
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

    override fun onPause() {
        saveGameState()
        super.onPause()
    }
}
