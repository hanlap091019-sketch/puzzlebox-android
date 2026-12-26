package com.hanlap.puzzlebox.games.nonogram

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.hanlap.puzzlebox.R
import com.hanlap.puzzlebox.data.Prefs
import com.hanlap.puzzlebox.databinding.ActivityNonogramBinding

class NonogramActivity : AppCompatActivity() {

    private lateinit var binding: ActivityNonogramBinding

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

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSize.setOnClickListener { showSizeDialog() }
        binding.btnHint.setOnClickListener { binding.boardView.hint() }
        binding.btnUndo.setOnClickListener { binding.boardView.undo() }
        binding.btnResetZoom.setOnClickListener { binding.boardView.resetZoom() }
        binding.btnNewGame.setOnClickListener { startGame(currentSize) }

        binding.btnMode.setOnClickListener {
            binding.boardView.fillMode = !binding.boardView.fillMode
            updateModeButton()
        }

        binding.boardView.onStateChanged = { filled, target, mistakes, solved, title ->
            binding.tvProgress.text = "▦ $filled/$target"
            binding.tvMistakes.text = "✕ Lỗi: $mistakes"
            if (solved) {
                stopTimer()
                binding.tvStatus.text = "🎉 Hoàn thành \"$title\" trong ${Prefs.formatTime(elapsedSeconds)}!"
                binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
            } else {
                binding.tvStatus.text = "$title • Chạm để tô, nhấn giữ đánh dấu X"
                binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            }
        }

        startGame(currentSize)
    }

    private fun startGame(size: Int) {
        currentSize = size
        stopTimer()
        elapsedSeconds = 0
        binding.tvTimer.text = "⏱ 00:00"
        binding.btnSize.text = "${size}×${size} ▾"
        binding.boardView.fillMode = true
        updateModeButton()
        binding.boardView.newPuzzle(size)
        timerRunning = true
        timerHandler.postDelayed(timerRunnable, 1000L)
    }

    private fun updateModeButton() {
        if (binding.boardView.fillMode) {
            binding.btnMode.text = "■ Tô ô"
            binding.btnMode.setBackgroundColor(ContextCompat.getColor(this, R.color.nonogram_accent))
        } else {
            binding.btnMode.text = "✕ Đánh dấu"
            binding.btnMode.setBackgroundColor(ContextCompat.getColor(this, R.color.accent_amber))
        }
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

    override fun onDestroy() {
        stopTimer()
        super.onDestroy()
    }
}
