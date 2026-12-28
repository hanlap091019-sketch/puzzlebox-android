package com.hanlap.puzzlebox.games.slitherlink

import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.hanlap.puzzlebox.R
import com.hanlap.puzzlebox.data.GameStateStore
import com.hanlap.puzzlebox.databinding.ActivitySlitherlinkBinding
import com.hanlap.puzzlebox.ui.EdgeToEdgeHelper

class SlitherlinkActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySlitherlinkBinding
    private val saveKey = "slitherlink_state"
    private val sizes = listOf(5, 7, 10)
    private var currentSize = 5

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySlitherlinkBinding.inflate(layoutInflater)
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
                binding.tvStatus.text = "🎉 Hoàn thành vòng kín ($done/$total ô)!"
                binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
            } else {
                binding.tvStatus.text = "Ô đạt: $done/$total • Chạm cạnh để nối nét / X"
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
        val labels = arrayOf("5×5 • Dễ", "7×7 • Vừa", "10×10 • Khó")
        AlertDialog.Builder(this)
            .setTitle("Chọn kích thước Nối Vòng")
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
