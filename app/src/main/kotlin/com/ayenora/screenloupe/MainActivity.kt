package com.ayenora.screenloupe

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : Activity() {

    private lateinit var overlayButton: Button
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private lateinit var explanation: TextView
    private lateinit var status: TextView

    @Suppress("DEPRECATION")
    private val projectionRequest = 1
    @Suppress("DEPRECATION")
    private val overlaySettingsRequest = 2

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        overlayButton = findViewById(R.id.overlay_button)
        startButton = findViewById(R.id.start_button)
        stopButton = findViewById(R.id.stop_button)
        explanation = findViewById(R.id.explanation)
        status = findViewById(R.id.status)

        overlayButton.setOnClickListener {
            @Suppress("DEPRECATION")
            startActivityForResult(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                ),
                overlaySettingsRequest
            )
        }

        startButton.setOnClickListener { requestCaptureConsent() }
        stopButton.setOnClickListener {
            stopService(Intent(this, MagnifierService::class.java))
            refreshState()
        }

        refreshState()
    }

    override fun onResume() {
        super.onResume()
        refreshState()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            overlaySettingsRequest -> refreshState()
            projectionRequest -> {
                if (resultCode == RESULT_OK && data != null) {
                    val intent = Intent(this, MagnifierService::class.java)
                        .setAction(MagnifierService.ACTION_START)
                        .putExtra(MagnifierService.EXTRA_RESULT_CODE, resultCode)
                        .putExtra(MagnifierService.EXTRA_RESULT_DATA, data)
                    startForegroundService(intent)
                    status.text = getString(R.string.magnifier_running)
                } else {
                    status.text = getString(R.string.overlay_missing)
                }
                refreshState()
            }
        }
    }

    private fun requestCaptureConsent() {
        if (!Settings.canDrawOverlays(this)) {
            status.text = getString(R.string.overlay_missing)
            return
        }
        val manager = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(manager.createScreenCaptureIntent(), projectionRequest)
    }

    private fun refreshState() {
        val overlayGranted = Settings.canDrawOverlays(this)
        val running = MagnifierService.isRunning
        explanation.text = if (overlayGranted) {
            getString(R.string.capture_consent)
        } else {
            getString(R.string.overlay_needed)
        }
        overlayButton.visibility = if (overlayGranted) View.GONE else View.VISIBLE
        startButton.isEnabled = overlayGranted && !running
        stopButton.isEnabled = running
    }
}
