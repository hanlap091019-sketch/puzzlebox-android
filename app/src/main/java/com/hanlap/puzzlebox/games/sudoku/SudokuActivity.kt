package com.hanlap.puzzlebox.games.sudoku

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.hanlap.puzzlebox.R
import com.hanlap.puzzlebox.data.GameStateStore
import com.hanlap.puzzlebox.data.Prefs
import com.hanlap.puzzlebox.databinding.ActivitySudokuBinding
import com.hanlap.puzzlebox.ui.EdgeToEdgeHelper

class SudokuActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySudokuBinding
    private val saveKey = "sudoku_state"
    private var currentPreset = SudokuGenerator.presets[2] // 9x9 Easy
    private val numButtons = ArrayList<Button>()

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
        binding = ActivitySudokuBinding.inflate(layoutInflater)
        setContentView(binding.root)
        EdgeToEdgeHelper.applySystemBarInsets(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSize.setOnClickListener { showSizeDialog() }
        binding.btnErase.setOnClickListener { binding.boardView.erase() }
        binding.btnHint.setOnClickListener { binding.boardView.hint() }
        binding.btnUndo.setOnClickListener { binding.boardView.undo() }
        binding.btnResetZoom.setOnClickListener { binding.boardView.resetZoom() }
        binding.btnNewGame.setOnClickListener { startGame(currentPreset) }

        binding.btnNotes.setOnClickListener {
            binding.boardView.notesMode = !binding.boardView.notesMode
            updateNotesButton()
        }

        binding.boardView.onStateChanged = { counts, mistakes, solved ->
            binding.tvMistakes.text = "✕ Lỗi: $mistakes"
            updateNumPadBadges(counts)
            if (solved) {
                stopTimer()
                val key = "sudoku_${currentPreset.shortLabel}"
                val isBest = Prefs.saveBestTime(this, key, elapsedSeconds)
                updateBestTime()
                binding.tvStatus.text = if (isBest) "🎉 Hoàn thành! Kỷ lục mới: ${Prefs.formatTime(elapsedSeconds)}" else "🎉 Hoàn thành Sudoku trong ${Prefs.formatTime(elapsedSeconds)}!"
                binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
            } else {
                binding.tvStatus.text = "Chọn ô rồi nhấn số • Chụm 2 ngón để phóng to"
                binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            }
            saveGameState()
        }

        if (!restoreGameState()) {
            startGame(currentPreset)
        }
    }

    private fun startGame(preset: SudokuPreset) {
        currentPreset = preset
        stopTimer()
        elapsedSeconds = 0
        binding.tvTimer.text = "⏱ 00:00"
        binding.btnSize.text = "${preset.shortLabel} ▾"
        binding.boardView.notesMode = false
        updateNotesButton()
        buildNumPad(preset.size)
        updateBestTime()
        binding.boardView.newGame(preset)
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
        val tempIdx = parts[1].substringBefore('|').toIntOrNull() ?: return false
        currentPreset = SudokuGenerator.presets[tempIdx.coerceIn(0, SudokuGenerator.presets.lastIndex)]
        buildNumPad(currentPreset.size)
        val ok = binding.boardView.restore(parts[1])
        if (ok) {
            elapsedSeconds = savedTime
            binding.btnSize.text = "${currentPreset.shortLabel} ▾"
            binding.tvTimer.text = "⏱ ${Prefs.formatTime(elapsedSeconds)}"
            updateBestTime()
            updateNotesButton()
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

    private fun buildNumPad(size: Int) {
        binding.numPad.removeAllViews()
        numButtons.clear()
        val marginPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 2.5f, resources.displayMetrics
        ).toInt()
        val heightPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 46f, resources.displayMetrics
        ).toInt()

        for (num in 1..size) {
            val btn = Button(this).apply {
                text = num.toString()
                isAllCaps = false
                textSize = if (size <= 6) 17f else 14f
                setTextColor(ContextCompat.getColor(this@SudokuActivity, R.color.text_primary))
                setBackgroundResource(R.drawable.bg_numpad_btn)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 0)
                setOnClickListener { binding.boardView.inputNumber(num) }
            }
            val lp = LinearLayout.LayoutParams(0, heightPx, 1f).apply {
                leftMargin = marginPx
                rightMargin = marginPx
            }
            binding.numPad.addView(btn, lp)
            numButtons.add(btn)
        }
    }

    private fun updateNumPadBadges(counts: IntArray) {
        val size = currentPreset.size
        for (i in numButtons.indices) {
            val num = i + 1
            val remaining = size - counts.getOrElse(num) { 0 }
            val btn = numButtons[i]
            if (remaining <= 0) {
                btn.alpha = 0.35f
                btn.text = "$num"
            } else {
                btn.alpha = 1f
                btn.text = "$num\n($remaining)"
                btn.textSize = if (size <= 6) 12f else 10.5f
            }
        }
    }

    private fun updateNotesButton() {
        if (binding.boardView.notesMode) {
            binding.btnNotes.text = "✎ Nháp: BẬT"
            binding.btnNotes.setBackgroundColor(ContextCompat.getColor(this, R.color.accent_violet))
        } else {
            binding.btnNotes.text = "✎ Nháp"
            binding.btnNotes.setBackgroundColor(ContextCompat.getColor(this, R.color.bg_surface_elevated))
        }
    }

    private fun updateBestTime() {
        val key = "sudoku_${currentPreset.shortLabel}"
        val best = Prefs.getBestTime(this, key)
        binding.tvBest.text = if (best >= 0) "🏆 ${Prefs.formatTime(best)}" else "🏆 --:--"
    }

    private fun showSizeDialog() {
        val labels = SudokuGenerator.presets.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn kích thước & độ khó Sudoku")
            .setSingleChoiceItems(labels, SudokuGenerator.presets.indexOf(currentPreset)) { d, i ->
                d.dismiss()
                startGame(SudokuGenerator.presets[i])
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
