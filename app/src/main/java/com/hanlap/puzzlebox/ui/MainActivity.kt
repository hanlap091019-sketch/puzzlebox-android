package com.hanlap.puzzlebox.ui

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.hanlap.puzzlebox.BuildConfig
import com.hanlap.puzzlebox.databinding.ActivityMainBinding
import com.hanlap.puzzlebox.games.bridges.BridgesActivity
import com.hanlap.puzzlebox.games.caro.CaroActivity
import com.hanlap.puzzlebox.games.chess.ChessActivity
import com.hanlap.puzzlebox.games.minesweeper.MinesweeperActivity
import com.hanlap.puzzlebox.games.nonogram.NonogramActivity
import com.hanlap.puzzlebox.games.slitherlink.SlitherlinkActivity
import com.hanlap.puzzlebox.games.sudoku.SudokuActivity
import com.hanlap.puzzlebox.games.xiangqi.XiangqiActivity
import com.hanlap.puzzlebox.update.AppUpdater

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        EdgeToEdgeHelper.applySystemBarInsets(binding.root)

        binding.tvVersion.text = "v${BuildConfig.VERSION_NAME}"
        binding.btnUpdate.setOnClickListener {
            AppUpdater.checkForUpdates(this, manual = true)
        }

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
        binding.cardChess.setOnClickListener {
            startActivity(Intent(this, ChessActivity::class.java))
        }
        binding.cardXiangqi.setOnClickListener {
            startActivity(Intent(this, XiangqiActivity::class.java))
        }
        binding.cardBridges.setOnClickListener {
            startActivity(Intent(this, BridgesActivity::class.java))
        }
        binding.cardSlitherlink.setOnClickListener {
            startActivity(Intent(this, SlitherlinkActivity::class.java))
        }

        // Silent background check on startup
        AppUpdater.checkForUpdates(this, manual = false)
    }
}
