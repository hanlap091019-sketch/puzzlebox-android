package com.hanlap.puzzlebox.games.xiangqi

import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.hanlap.puzzlebox.R
import com.hanlap.puzzlebox.data.GameStateStore
import com.hanlap.puzzlebox.databinding.ActivityXiangqiBinding
import com.hanlap.puzzlebox.ui.EdgeToEdgeHelper

class XiangqiActivity : AppCompatActivity() {

    private lateinit var binding: ActivityXiangqiBinding
    private val saveKey = "xiangqi_state"
    private var currentMode = XiangqiMode.AI_5

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityXiangqiBinding.inflate(layoutInflater)
        setContentView(binding.root)
        EdgeToEdgeHelper.applySystemBarInsets(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnMode.setOnClickListener { showModeDialog() }
        binding.btnUndo.setOnClickListener { binding.boardView.undo() }
        binding.btnResetZoom.setOnClickListener { binding.boardView.resetZoom() }
        binding.btnNewGame.setOnClickListener { startGame() }

        binding.boardView.onStateChanged = { redTurn, status, _, aiThinking ->
            val side = if (redTurn) "Đỏ" else "Đen"
            when (status) {
                "RED_WIN" -> {
                    binding.tvStatus.text = "🎉 Chiếu bí! Quân Đỏ thắng!"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
                }
                "BLACK_WIN" -> {
                    binding.tvStatus.text = "🎉 Chiếu bí! Quân Đen thắng!"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_rose))
                }
                "CHECK" -> {
                    binding.tvStatus.text = "⚠ Chiếu tướng! Lượt $side"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_rose))
                }
                else -> {
                    binding.tvStatus.text = if (aiThinking) "🤖 ${currentMode.shortLabel} đang suy nghĩ..." else "Lượt $side • Chụm 2 ngón zoom, kéo 2 ngón trượt"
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
        val modes = XiangqiMode.values()
        val labels = modes.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn chế độ Cờ Tướng")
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
