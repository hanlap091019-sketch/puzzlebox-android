package com.hanlap.puzzlebox.games.nonogram

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.hanlap.puzzlebox.R
import com.hanlap.puzzlebox.data.GameStateStore
import com.hanlap.puzzlebox.data.Prefs
import com.hanlap.puzzlebox.databinding.ActivityNonogramBinding
import com.hanlap.puzzlebox.ui.EdgeToEdgeHelper

class NonogramActivity : AppCompatActivity() {

    private lateinit var binding: ActivityNonogramBinding
    private val saveKey = "nonogram_state"

    private val sizes = listOf(5, 10, 15, 20)
    private var currentSize = 10

    private var elapsedSeconds = 0
    private var timerRunning = false
    private val timerHandler = Handler(Looper.getMainLooper())
    private val timerRunnable = object : Runnable {
        override fun run() {
            if (timerRunning) {
                elapsedSeconds++
                binding.tvTimer.text = "⏱ ${Prefs.formatTime(elapsedSeconds)}"
                timerHandler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityNonogramBinding.inflate(layoutInflater)
        setContentView(binding.root)
        EdgeToEdgeHelper.applySystemBarInsets(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSize.setOnClickListener { showSizeDialog() }
        binding.btnHint.setOnClickListener { binding.boardView.hint() }
        binding.btnUndo.setOnClickListener { binding.boardView.undo() }
        binding.btnResetZoom.setOnClickListener { binding.boardView.resetZoom() }
        binding.btnNewGame.setOnClickListener { startGame(currentSize) }

        binding.btnFill.setOnClickListener {
            binding.boardView.tool = NonogramTool.FILL
            updateToolButtons()
        }
        binding.btnCross.setOnClickListener {
            binding.boardView.tool = NonogramTool.CROSS
            updateToolButtons()
        }
        binding.btnPan.setOnClickListener {
            binding.boardView.tool = NonogramTool.PAN
            updateToolButtons()
        }

        binding.boardView.onStateChanged = { filled, target, mistakes, solved, title ->
            binding.tvProgress.text = "▦ $filled/$target"
            binding.tvMistakes.text = "✕ Lỗi: $mistakes"
            if (solved) {
                stopTimer()
                binding.tvStatus.text = "🎉 Hoàn thành \"$title\" trong ${Prefs.formatTime(elapsedSeconds)}!"
                binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
            } else {
                binding.tvStatus.text = "$title • Vuốt 1 ngón bôi hàng loạt • Chụm 2 ngón zoom"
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
        stopTimer()
        elapsedSeconds = 0
        binding.tvTimer.text = "⏱ 00:00"
        binding.btnSize.text = "${size}×${size} ▾"
        binding.boardView.tool = NonogramTool.FILL
        updateToolButtons()
        binding.boardView.newPuzzle(size)
        startTimer()
        saveGameState()
    }

    private fun saveGameState() {
        GameStateStore.save(this, saveKey, "$elapsedSeconds#${binding.boardView.serialize()}")
    }

    private fun restoreGameState(): Boolean {
        val raw = GameStateStore.load(this, saveKey) ?: return false
        val parts = raw.split('#', limit = 2)
        if (parts.size < 2) return false
        val savedTime = parts[0].toIntOrNull() ?: 0
        val ok = binding.boardView.restore(parts[1])
        if (ok) {
            currentSize = binding.boardView.puzzle.size
            elapsedSeconds = savedTime
            binding.btnSize.text = "${currentSize}×${currentSize} ▾"
            binding.tvTimer.text = "⏱ ${Prefs.formatTime(elapsedSeconds)}"
            binding.boardView.tool = NonogramTool.FILL
            updateToolButtons()
            if (!binding.boardView.solved) startTimer()
        }
        return ok
    }

    private fun startTimer() {
        if (!timerRunning) {
            timerRunning = true
            timerHandler.postDelayed(timerRunnable, 1000L)
        }
    }

    private fun updateToolButtons() {
        val t = binding.boardView.tool
        val inactive = ContextCompat.getColor(this, R.color.bg_surface_elevated)

        binding.btnFill.setBackgroundColor(if (t == NonogramTool.FILL) ContextCompat.getColor(this, R.color.nonogram_accent) else inactive)
        binding.btnFill.alpha = if (t == NonogramTool.FILL) 1f else 0.7f

        binding.btnCross.setBackgroundColor(if (t == NonogramTool.CROSS) ContextCompat.getColor(this, R.color.accent_amber) else inactive)
        binding.btnCross.alpha = if (t == NonogramTool.CROSS) 1f else 0.7f

        binding.btnPan.setBackgroundColor(if (t == NonogramTool.PAN) ContextCompat.getColor(this, R.color.accent_indigo) else inactive)
        binding.btnPan.alpha = if (t == NonogramTool.PAN) 1f else 0.7f
    }

    private fun showSizeDialog() {
        val labels = arrayOf(
            "5×5 • Khởi động",
            "10×10 • Cơ bản",
            "15×15 • Trung bình",
            "20×20 • Thử thách"
        )
        AlertDialog.Builder(this)
            .setTitle("Chọn kích thước Nonogram")
            .setSingleChoiceItems(labels, sizes.indexOf(currentSize)) { d, i ->
                d.dismiss()
                startGame(sizes[i])
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun stopTimer() {
        timerRunning = false
        timerHandler.removeCallbacks(timerRunnable)
    }

    override fun onPause() {
        saveGameState()
        super.onPause()
    }

    override fun onDestroy() {
        stopTimer()
        super.onDestroy()
    }
}
