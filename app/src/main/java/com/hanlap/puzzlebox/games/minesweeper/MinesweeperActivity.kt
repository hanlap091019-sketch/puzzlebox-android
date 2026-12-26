package com.hanlap.puzzlebox.games.minesweeper

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.hanlap.puzzlebox.R
import com.hanlap.puzzlebox.data.GameStateStore
import com.hanlap.puzzlebox.data.Prefs
import com.hanlap.puzzlebox.databinding.ActivityMinesweeperBinding
import com.hanlap.puzzlebox.ui.EdgeToEdgeHelper

class MinesweeperActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMinesweeperBinding
    private val saveKey = "minesweeper_state"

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
        EdgeToEdgeHelper.applySystemBarInsets(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSize.setOnClickListener { showSizeDialog() }
        binding.btnNewGame.setOnClickListener { startGame(currentPreset) }
        binding.btnResetZoom.setOnClickListener { binding.boardView.resetZoom() }

        binding.btnModeOpen.setOnClickListener {
            binding.boardView.flagMode = false
            updateModeButtons()
        }
        binding.btnModeBomb.setOnClickListener {
            binding.boardView.flagMode = true
            updateModeButtons()
        }

        binding.boardView.onFirstMove = {
            startTimer()
        }

        binding.boardView.onStateChanged = { remaining, status ->
            binding.tvMines.text = "💣 $remaining"
            when (status) {
                GameStatus.READY -> {
                    binding.tvStatus.text = "Chọn 'Mở' hoặc 'Bom' • Nhấn giữ để đánh dấu nhanh"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
                }
                GameStatus.PLAYING -> {
                    binding.tvStatus.text = "Đang chơi • Chạm số đã mở để mở nhanh ô kề"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
                }
                GameStatus.WON -> {
                    stopTimer()
                    val key = "ms_${currentPreset.rows}x${currentPreset.cols}_${currentPreset.mines}"
                    val isBest = Prefs.saveBestTime(this, key, elapsedSeconds)
                    updateBestTime()
                    binding.tvStatus.text = if (isBest) "🎉 Thắng! Kỷ lục mới: ${Prefs.formatTime(elapsedSeconds)}" else "🎉 Chiến thắng trong ${Prefs.formatTime(elapsedSeconds)}!"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
                }
                GameStatus.LOST -> {
                    stopTimer()
                    binding.tvStatus.text = "💥 Trúng mìn rồi! Nhấn 'Mới' để chơi lại"
                    binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_rose))
                }
            }
            saveGameState()
        }

        if (!restoreGameState()) {
            startGame(currentPreset)
        }
    }

    private fun startGame(preset: MinesweeperPreset) {
        currentPreset = preset
        stopTimer()
        elapsedSeconds = 0
        binding.tvTimer.text = "⏱ 00:00"
        binding.btnSize.text = "${preset.rows}×${preset.cols} ▾"
        binding.boardView.flagMode = false
        updateModeButtons()
        updateBestTime()
        binding.boardView.newGame(preset.rows, preset.cols, preset.mines)
        saveGameState()
    }

    private fun saveGameState() {
        val payload = "${presets.indexOf(currentPreset)}#$elapsedSeconds#${binding.boardView.serialize()}"
        GameStateStore.save(this, saveKey, payload)
    }

    private fun restoreGameState(): Boolean {
        val raw = GameStateStore.load(this, saveKey) ?: return false
        val parts = raw.split('#', limit = 3)
        if (parts.size < 3) return false
        val presetIdx = parts[0].toIntOrNull()?.coerceIn(0, presets.lastIndex) ?: return false
        val savedTime = parts[1].toIntOrNull() ?: 0
        currentPreset = presets[presetIdx]
        elapsedSeconds = savedTime
        binding.btnSize.text = "${currentPreset.rows}×${currentPreset.cols} ▾"
        binding.tvTimer.text = "⏱ ${Prefs.formatTime(elapsedSeconds)}"
        updateBestTime()
        updateModeButtons()
        val ok = binding.boardView.restore(parts[2])
        if (ok && binding.boardView.status == GameStatus.PLAYING) {
            startTimer()
        }
        return ok
    }

    private fun startTimer() {
        if (!timerRunning) {
            timerRunning = true
            timerHandler.postDelayed(timerRunnable, 1000L)
        }
    }

    private fun updateBestTime() {
        val key = "ms_${currentPreset.rows}x${currentPreset.cols}_${currentPreset.mines}"
        val best = Prefs.getBestTime(this, key)
        binding.tvBest.text = if (best >= 0) "🏆 ${Prefs.formatTime(best)}" else "🏆 --:--"
    }

    private fun updateModeButtons() {
        val isFlag = binding.boardView.flagMode
        val inactive = ContextCompat.getColor(this, R.color.bg_surface_elevated)
        binding.btnModeOpen.setBackgroundColor(
            if (!isFlag) ContextCompat.getColor(this, R.color.accent_emerald) else inactive
        )
        binding.btnModeOpen.alpha = if (!isFlag) 1f else 0.72f
        binding.btnModeBomb.setBackgroundColor(
            if (isFlag) ContextCompat.getColor(this, R.color.minesweeper_accent) else inactive
        )
        binding.btnModeBomb.alpha = if (isFlag) 1f else 0.72f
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

    override fun onPause() {
        saveGameState()
        super.onPause()
    }

    override fun onDestroy() {
        stopTimer()
        super.onDestroy()
    }
}
