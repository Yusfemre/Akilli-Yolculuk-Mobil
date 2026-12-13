package com.bluetech.smartcharge

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.bluetech.smartcharge.databinding.ActivitySplashBinding
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Bluetech Charge kurumsal açılış ekranı.
 */
class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.layoutBrandCenter.alpha = 0f
        binding.layoutBrandCenter.scaleX = 0.92f
        binding.layoutBrandCenter.scaleY = 0.92f
        binding.layoutBrandCenter.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(480L)
            .start()

        lifecycleScope.launch {
            delay(900L)
            startActivity(Intent(this@SplashActivity, MainActivity::class.java))
            finish()
        }
    }
}
