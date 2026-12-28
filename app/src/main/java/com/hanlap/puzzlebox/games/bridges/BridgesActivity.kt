package com.hanlap.puzzlebox.games.bridges

import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.hanlap.puzzlebox.R
import com.hanlap.puzzlebox.data.GameStateStore
import com.hanlap.puzzlebox.databinding.ActivityBridgesBinding
import com.hanlap.puzzlebox.ui.EdgeToEdgeHelper

class BridgesActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBridgesBinding
    private val saveKey = "bridges_state"
    private val sizes = listOf(7, 9, 11, 14)
    private var currentSize = 7

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBridgesBinding.inflate(layoutInflater)
        setContentView(binding.root)
        EdgeToEdgeHelper.applySystemBarInsets(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSize.setOnClickListener { showSizeDialog() }
        binding.btnHint.setOnClickListener { binding.boardView.hint() }
        binding.btnUndo.setOnClickListener { binding.boardView.undo() }
        binding.btnResetZoom.setOnClickListener { binding.boardView.resetZoom() }
        binding.btnNewGame.setOnClickListener { startGame(currentSize) }

        binding.boardView.onStateChanged = { done, total, solved ->
            if (solved) {
                binding.tvStatus.text = "🎉 Hoàn thành Nối Cầu ($done/$total đảo)!"
                binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
            } else {
                binding.tvStatus.text = "Đảo xong: $done/$total • Chạm 2 đảo để nối 1–2 cầu"
                binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            }
            saveGameState()
        }

        if (!restoreGameState()) {
            startGame(currentSize)
        }
    }

    private fun startGame(size: Int) {
        currentSize = size
        binding.btnSize.text = "${size}×${size} ▾"
        binding.boardView.newPuzzle(size)
        saveGameState()
    }

    private fun saveGameState() {
        GameStateStore.save(this, saveKey, binding.boardView.serialize())
    }

    private fun restoreGameState(): Boolean {
        val raw = GameStateStore.load(this, saveKey) ?: return false
        val ok = binding.boardView.restore(raw)
        if (ok) {
            currentSize = binding.boardView.puzzle.size
            binding.btnSize.text = "${currentSize}×${currentSize} ▾"
        }
        return ok
    }

    private fun showSizeDialog() {
        val labels = arrayOf("7×7 • Dễ", "9×9 • Vừa", "11×11 • Khó", "14×14 • Rất lớn")
        AlertDialog.Builder(this)
            .setTitle("Chọn kích thước Nối Cầu")
            .setSingleChoiceItems(labels, sizes.indexOf(currentSize)) { d, i ->
                d.dismiss()
                startGame(sizes[i])
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    override fun onPause() {
        saveGameState()
        super.onPause()
    }
}
