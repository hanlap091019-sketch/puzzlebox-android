package com.hanlap.puzzlebox.games.minesweeper

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.hanlap.puzzlebox.R
import com.hanlap.puzzlebox.data.Prefs
import com.hanlap.puzzlebox.databinding.ActivityMinesweeperBinding

class MinesweeperActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMinesweeperBinding

    private val presets = listOf(
        MinesweeperPreset("9×9 • Dễ (10 mìn)", 9, 9, 10),
        MinesweeperPreset("12×12 • Vừa (20 mìn)", 12, 12, 20),
        MinesweeperPreset("16×16 • Khó (40 mìn)", 16, 16, 40),
        MinesweeperPreset("20×20 • Rất khó (65 mìn)", 20, 20, 65),
        MinesweeperPreset("24×16 • Dài (70 mìn)", 24, 16, 70),
        MinesweeperPreset("24×24 • Siêu lớn (110 mìn)", 24, 24, 110)
    )

    private var currentPreset = presets[0]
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
        binding = ActivityMinesweeperBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSize.setOnClickListener { showSizeDialog() }
        binding.btnNewGame.setOnClickListener { startGame(currentPreset) }
        binding.btnResetZoom.setOnClickListener { binding.boardView.resetZoom() }

        binding.btnMode.setOnClickListener {
            binding.boardView.flagMode = !binding.boardView.flagMode
            updateModeButton()
        }

        binding.boardView.onFirstMove = {
            if (!timerRunning) {
                timerRunning = true
                timerHandler.postDelayed(timerRunnable, 1000L)
            }
        }

        binding.boardView.onStateChanged = { remaining, status ->
            binding.tvMines.text = "💣 $remaining"
            when (status) {
                GameStatus.READY -> {
                    binding.tvStatus.text = "Chạm để mở ô • Nhấn giữ để cắm cờ • Chụm 2 ngón zoom"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
                }
                GameStatus.PLAYING -> {
                    binding.tvStatus.text = "Đang chơi • Chạm vào số đã mở để mở nhanh ô kề"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
                }
                GameStatus.WON -> {
                    stopTimer()
                    val key = "ms_${currentPreset.rows}x${currentPreset.cols}_${currentPreset.mines}"
                    val isBest = Prefs.saveBestTime(this, key, elapsedSeconds)
                    updateBestTime()
                    binding.tvStatus.text = if (isBest) "🎉 Chiến thắng! Kỷ lục mới: ${Prefs.formatTime(elapsedSeconds)}" else "🎉 Chiến thắng trong ${Prefs.formatTime(elapsedSeconds)}!"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
                }
                GameStatus.LOST -> {
                    stopTimer()
                    binding.tvStatus.text = "💥 Trúng mìn rồi! Nhấn 'Ván mới' để chơi lại"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_rose))
                }
            }
        }

        startGame(currentPreset)
    }

    private fun startGame(preset: MinesweeperPreset) {
        currentPreset = preset
        stopTimer()
        elapsedSeconds = 0
        binding.tvTimer.text = "⏱ 00:00"
        binding.btnSize.text = "${preset.rows}×${preset.cols} ▾"
        binding.boardView.flagMode = false
        updateModeButton()
        updateBestTime()
        binding.boardView.newGame(preset.rows, preset.cols, preset.mines)
    }

    private fun updateBestTime() {
        val key = "ms_${currentPreset.rows}x${currentPreset.cols}_${currentPreset.mines}"
        val best = Prefs.getBestTime(this, key)
        binding.tvBest.text = if (best >= 0) "🏆 ${Prefs.formatTime(best)}" else "🏆 --:--"
    }

    private fun updateModeButton() {
        if (binding.boardView.flagMode) {
            binding.btnMode.text = "🚩 Cắm cờ"
            binding.btnMode.setBackgroundColor(ContextCompat.getColor(this, R.color.accent_amber))
        } else {
            binding.btnMode.text = "⛏ Mở ô"
            binding.btnMode.setBackgroundColor(ContextCompat.getColor(this, R.color.minesweeper_accent))
        }
    }

    private fun showSizeDialog() {
        val items = presets.map { it.label }.toTypedArray()
        val selected = presets.indexOf(currentPreset)
        AlertDialog.Builder(this)
            .setTitle("Chọn kích thước Dò Mìn")
            .setSingleChoiceItems(items, selected) { dialog, which ->
                dialog.dismiss()
                startGame(presets[which])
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
