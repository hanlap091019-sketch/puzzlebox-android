package com.hanlap.puzzlebox.ui

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.hanlap.puzzlebox.BuildConfig
import com.hanlap.puzzlebox.databinding.ActivityMainBinding
import com.hanlap.puzzlebox.games.caro.CaroActivity
import com.hanlap.puzzlebox.games.minesweeper.MinesweeperActivity
import com.hanlap.puzzlebox.games.nonogram.NonogramActivity
import com.hanlap.puzzlebox.games.sudoku.SudokuActivity

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        EdgeToEdgeHelper.applySystemBarInsets(binding.root)

        binding.tvVersion.text = "v${BuildConfig.VERSION_NAME}"

        binding.cardMinesweeper.setOnClickListener {
            startActivity(Intent(this, MinesweeperActivity::class.java))
        }
        binding.cardCaro.setOnClickListener {
            startActivity(Intent(this, CaroActivity::class.java))
        }
        binding.cardNonogram.setOnClickListener {
            startActivity(Intent(this, NonogramActivity::class.java))
        }
        binding.cardSudoku.setOnClickListener {
            startActivity(Intent(this, SudokuActivity::class.java))
        }
    }
}
