package com.callmelive.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.callmelive.CallMeLiveApplication
import com.callmelive.camera.CameraEngine
import com.callmelive.camera.CameraEngineState
import com.callmelive.diagnostics.DeviceValidationReport
import com.callmelive.diagnostics.DiagnosticsCollector
import com.callmelive.databinding.ActivityMainBinding
import com.callmelive.rendering.GpuWarpRenderer
import com.callmelive.transformation.WarpEffectId

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var cameraEngine: CameraEngine
    private lateinit var diagnosticsCollector: DiagnosticsCollector
    private var resumePreviewWhenPossible = false
    private val mainHandler = Handler(Looper.getMainLooper())

    private val diagnosticsTicker = object : Runnable {
        override fun run() {
            binding.diagnosticsText.text = diagnosticsCollector.snapshot().format()
            mainHandler.postDelayed(this, DIAGNOSTICS_INTERVAL_MS)
        }
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                onPermissionGranted()
            } else {
                showPermissionUi()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as CallMeLiveApplication
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        diagnosticsCollector = app.diagnosticsCollector
        cameraEngine = CameraEngine(applicationContext, this, app.framePipeline, app.performanceMonitor)
        cameraEngine.setStateListener(CameraEngine.StateListener { state ->
            onCameraStateChanged(state)
        })

        binding.startStopButton.setOnClickListener { toggleCamera() }
        binding.switchCameraButton.setOnClickListener {
            cameraEngine.switchCamera(binding.previewView)
        }
        binding.grantButton.setOnClickListener { requestCameraPermission() }
        binding.saveReportButton.setOnClickListener { saveValidationReport() }
        setupWarpControls()

        if (hasCameraPermission()) {
            onPermissionGranted()
        } else {
            showPermissionUi()
            requestCameraPermission()
        }
    }

    override fun onStart() {
        super.onStart()
        if (resumePreviewWhenPossible && hasCameraPermission()) {
            resumePreviewWhenPossible = false
            cameraEngine.start(binding.previewView)
        }
    }

    override fun onResume() {
        super.onResume()
        mainHandler.post(diagnosticsTicker)
        binding.warpOverlayView.onResume()
    }

    override fun onPause() {
        super.onPause()
        mainHandler.removeCallbacks(diagnosticsTicker)
        binding.warpOverlayView.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (cameraEngine.isRunning) {
            resumePreviewWhenPossible = true
            cameraEngine.stop()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        (application as CallMeLiveApplication).warpRendererSlot.clear()
        warpRenderer?.release()
        cameraEngine.release()
        cameraEngine.setStateListener(null)
    }

    private var warpRenderer: GpuWarpRenderer? = null

    private fun setupWarpControls() {
        val app = application as CallMeLiveApplication
        warpRenderer = try {
            GpuWarpRenderer(
                binding.warpOverlayView,
                onActiveChanged = { active ->
                    binding.warpOverlayView.visibility = if (active) View.VISIBLE else View.GONE
                },
                onMeshCopied = { meshCopyNanos ->
                    app.performanceMonitor.onWarpStage(
                        com.callmelive.performance.WarpStage.MESH_COPY, meshCopyNanos,
                    )
                },
            )
        } catch (t: Throwable) {
            Log.w(TAG, "GPU warp renderer unavailable: ${t.message}")
            null
        }
        app.warpRendererSlot.renderer = warpRenderer

        binding.warpSwitch.setOnCheckedChangeListener { _, checked ->
            app.warpController.setEnabled(checked)
        }
        binding.warpEffectButton.setOnClickListener {
            val effect = app.warpController.cycleEffect()
            binding.warpEffectButton.text = effectLabel(effect)
        }
        binding.warpIntensityBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    app.warpController.setIntensity(progress / 100f)
                    binding.warpIntensityValue.text = getString(
                        com.callmelive.R.string.warp_intensity_format, progress,
                    )
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        binding.warpResetButton.setOnClickListener {
            app.warpController.resetIntensity()
            binding.warpIntensityBar.progress = 0
            binding.warpIntensityValue.text = getString(com.callmelive.R.string.warp_intensity_zero)
        }
    }

    private fun effectLabel(effect: WarpEffectId): String = when (effect) {
        WarpEffectId.FACE_WIDTH -> getString(com.callmelive.R.string.warp_effect_face_width)
        WarpEffectId.NONE -> getString(com.callmelive.R.string.warp_effect_none)
    }

    private fun toggleCamera() {
        if (cameraEngine.isRunning) {
            cameraEngine.stop()
        } else {
            cameraEngine.start(binding.previewView)
        }
    }

    /**
     * Exports the device-validation report (BUILD 003.1) to the app-private
     * external files directory, retrievable with `adb pull`. The snapshot is
     * taken on the UI thread for consistency; the file write runs on a worker
     * thread. The report holds performance counters and device identifiers
     * only — never frames, landmarks or coordinates.
     */
    private fun saveValidationReport() {
        val json = diagnosticsCollector.validationReportJson(System.currentTimeMillis())
        Thread {
            val file = DeviceValidationReport.save(applicationContext, json, System.currentTimeMillis())
            mainHandler.post {
                val message = if (file != null) {
                    getString(com.callmelive.R.string.report_saved, file.name)
                } else {
                    getString(com.callmelive.R.string.report_save_failed)
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun onCameraStateChanged(state: CameraEngineState) {
        when (state) {
            is CameraEngineState.Idle -> {
                binding.statusText.text = getString(com.callmelive.R.string.status_idle)
                binding.cameraActiveBadge.visibility = View.GONE
                binding.errorText.visibility = View.GONE
                binding.startStopButton.text = getString(com.callmelive.R.string.start_camera)
            }
            is CameraEngineState.Starting -> {
                binding.statusText.text = getString(com.callmelive.R.string.status_starting)
                binding.errorText.visibility = View.GONE
            }
            is CameraEngineState.Running -> {
                binding.statusText.text = getString(com.callmelive.R.string.status_running)
                binding.cameraActiveBadge.visibility = View.VISIBLE
                binding.errorText.visibility = View.GONE
                binding.startStopButton.text = getString(com.callmelive.R.string.stop_camera)
            }
            is CameraEngineState.Error -> {
                binding.statusText.text = getString(com.callmelive.R.string.status_error)
                binding.errorText.text = getString(com.callmelive.R.string.error_camera_init)
                binding.errorText.visibility = View.VISIBLE
                binding.cameraActiveBadge.visibility = View.GONE
                binding.startStopButton.text = getString(com.callmelive.R.string.start_camera)
            }
        }
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestCameraPermission() {
        permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun onPermissionGranted() {
        binding.permissionOverlay.visibility = View.GONE
        binding.startStopButton.isEnabled = true
        binding.switchCameraButton.isEnabled = true
        binding.warpPanel.visibility = View.VISIBLE
        updatePerceptionStatus()
    }

    private fun updatePerceptionStatus() {
        val app = application as CallMeLiveApplication
        val status = if (app.facePerceiver is com.callmelive.perception.OnDeviceFacePerceiver) {
            getString(com.callmelive.R.string.perception_active)
        } else {
            getString(com.callmelive.R.string.perception_unavailable)
        }
        binding.aiStatusText.text = status
    }

    private fun showPermissionUi() {
        binding.permissionOverlay.visibility = View.VISIBLE
        binding.startStopButton.isEnabled = false
        binding.switchCameraButton.isEnabled = false
        binding.warpPanel.visibility = View.GONE
        binding.permissionBody.text = if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            getString(com.callmelive.R.string.permission_rationale_body)
        } else {
            getString(com.callmelive.R.string.permission_denied_settings)
        }
    }

    companion object {
        private const val TAG = "MainActivity"
        private const val DIAGNOSTICS_INTERVAL_MS = 500L
    }
}
