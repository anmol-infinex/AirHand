package com.airhand.gesturecontrol.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.airhand.gesturecontrol.R
import com.airhand.gesturecontrol.core.SettingsRepository
import com.airhand.gesturecontrol.databinding.ActivityMainBinding
import com.airhand.gesturecontrol.model.AppSettings
import com.airhand.gesturecontrol.model.GestureAction
import com.airhand.gesturecontrol.model.GestureEvent
import com.airhand.gesturecontrol.model.HandLandmarkPoint
import com.airhand.gesturecontrol.service.GestureAccessibilityService
import com.airhand.gesturecontrol.service.HandTrackingService
import java.util.Locale

class MainActivity : AppCompatActivity(), HandTrackingService.TrackingListener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var settingsRepo: SettingsRepository
    private var currentSettings = AppSettings()

    private val requestCameraLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshPermissionsUi()
        }

    private val requestNotificationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // Optional notification permission for foreground controls
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        settingsRepo = SettingsRepository(this)
        currentSettings = settingsRepo.load()

        setupControls()
        buildMappingRows()
        refreshPermissionsUi()
        updateServiceButton(HandTrackingService.isRunning, paused = false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        HandTrackingService.listener = this
        refreshPermissionsUi()
        updateServiceButton(HandTrackingService.isRunning, paused = false)
    }

    override fun onPause() {
        if (HandTrackingService.listener === this) {
            HandTrackingService.listener = null
        }
        super.onPause()
    }

    private fun setupControls() {
        binding.btnCameraPerm.setOnClickListener {
            requestCameraLauncher.launch(Manifest.permission.CAMERA)
        }

        binding.btnAccessibilityPerm.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnToggleService.setOnClickListener {
            if (HandTrackingService.isRunning) {
                HandTrackingService.stop(this)
                binding.handPreviewView.clear()
                updateServiceButton(running = false, paused = false)
            } else {
                if (!hasCameraPermission()) {
                    requestCameraLauncher.launch(Manifest.permission.CAMERA)
                    return@setOnClickListener
                }
                binding.txtErrorBanner.visibility = View.GONE
                HandTrackingService.start(this)
                updateServiceButton(running = true, paused = false)
            }
        }

        // Sensitivity slider (1.0x .. 2.5x)
        val sensProgress = ((currentSettings.cursorSensitivity - 1.0f) * 100f).toInt().coerceIn(0, 150)
        binding.seekSensitivity.progress = sensProgress
        binding.txtSensitivityLabel.text = String.format(
            Locale.US,
            "Cursor Sensitivity: %.2f×",
            currentSettings.cursorSensitivity
        )
        binding.seekSensitivity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val sens = 1.0f + progress / 100f
                binding.txtSensitivityLabel.text = String.format(Locale.US, "Cursor Sensitivity: %.2f×", sens)
                if (fromUser) {
                    currentSettings = currentSettings.copy(cursorSensitivity = sens)
                    persistAndNotify()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        // Smoothing slider (0% .. 100%)
        val smoothProgress = (currentSettings.smoothingStrength * 100f).toInt().coerceIn(0, 100)
        binding.seekSmoothing.progress = smoothProgress
        binding.txtSmoothingLabel.text = "Smoothing: $smoothProgress%"
        binding.seekSmoothing.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.txtSmoothingLabel.text = "Smoothing: $progress%"
                if (fromUser) {
                    currentSettings = currentSettings.copy(smoothingStrength = progress / 100f)
                    persistAndNotify()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        // Switches
        binding.switchMirror.isChecked = currentSettings.mirrorCamera
        binding.switchMirror.setOnCheckedChangeListener { _, checked ->
            currentSettings = currentSettings.copy(mirrorCamera = checked)
            persistAndNotify()
        }

        binding.switchCursor.isChecked = currentSettings.showCursorOverlay
        binding.switchCursor.setOnCheckedChangeListener { _, checked ->
            currentSettings = currentSettings.copy(showCursorOverlay = checked)
            persistAndNotify()
        }

        binding.switchMiniPreview.isChecked = currentSettings.showMiniPreview
        binding.switchMiniPreview.setOnCheckedChangeListener { _, checked ->
            currentSettings = currentSettings.copy(showMiniPreview = checked)
            persistAndNotify()
        }

        binding.switchHaptics.isChecked = currentSettings.hapticFeedback
        binding.switchHaptics.setOnCheckedChangeListener { _, checked ->
            currentSettings = currentSettings.copy(hapticFeedback = checked)
            persistAndNotify()
        }

        binding.btnResetMappings.setOnClickListener {
            currentSettings = settingsRepo.resetDefaults()
            buildMappingRows()
            binding.seekSensitivity.progress = ((currentSettings.cursorSensitivity - 1.0f) * 100f).toInt()
            binding.seekSmoothing.progress = (currentSettings.smoothingStrength * 100f).toInt()
            binding.switchMirror.isChecked = currentSettings.mirrorCamera
            binding.switchCursor.isChecked = currentSettings.showCursorOverlay
            binding.switchMiniPreview.isChecked = currentSettings.showMiniPreview
            binding.switchHaptics.isChecked = currentSettings.hapticFeedback
            HandTrackingService.notifySettingsChanged(this)
        }
    }

    private fun buildMappingRows() {
        binding.containerMappings.removeAllViews()
        val actions = GestureAction.entries
        val labels = actions.map { it.label }
        val inflater = LayoutInflater.from(this)

        AppSettings.MAPPABLE_POSES.forEach { pose ->
            val row = inflater.inflate(R.layout.item_gesture_map, binding.containerMappings, false)
            row.findViewById<TextView>(R.id.txtGestureName).text = pose.displayName
            row.findViewById<TextView>(R.id.txtGestureHint).text = pose.hint
            val spinner = row.findViewById<Spinner>(R.id.spinnerAction)

            val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            spinner.adapter = adapter

            val currentAction = currentSettings.mappings[pose] ?: GestureAction.NONE
            val initialIndex = actions.indexOf(currentAction).coerceAtLeast(0)
            spinner.setSelection(initialIndex, false)

            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val selected = actions[position]
                    if (currentSettings.mappings[pose] != selected) {
                        val updatedMap = currentSettings.mappings.toMutableMap().apply {
                            put(pose, selected)
                        }
                        currentSettings = currentSettings.copy(mappings = updatedMap)
                        settingsRepo.saveMapping(pose, selected)
                        HandTrackingService.notifySettingsChanged(this@MainActivity)
                    }
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }

            binding.containerMappings.addView(row)
        }
    }

    private fun persistAndNotify() {
        settingsRepo.save(currentSettings)
        HandTrackingService.notifySettingsChanged(this)
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun refreshPermissionsUi() {
        val camOk = hasCameraPermission()
        binding.txtCameraStatus.text = if (camOk) "Front Camera Access — Ready" else "Front Camera Access — Required"
        binding.txtCameraStatus.setTextColor(
            ContextCompat.getColor(this, if (camOk) R.color.accent_emerald else R.color.text_secondary)
        )
        binding.btnCameraPerm.text = if (camOk) "Done" else "Allow"
        binding.btnCameraPerm.isEnabled = !camOk

        val accOk = GestureAccessibilityService.isConnected()
        binding.txtAccessibilityStatus.text = if (accOk) {
            "Accessibility Control — Connected"
        } else {
            "Accessibility Control — Enable for other apps"
        }
        binding.txtAccessibilityStatus.setTextColor(
            ContextCompat.getColor(this, if (accOk) R.color.accent_emerald else R.color.accent_amber)
        )
        binding.btnAccessibilityPerm.text = if (accOk) "On" else "Enable"
    }

    private fun updateServiceButton(running: Boolean, paused: Boolean) {
        when {
            running && paused -> {
                binding.txtStatusPill.text = "Paused"
                binding.txtStatusPill.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
                binding.btnToggleService.text = "Stop Hand Gesture Control"
                binding.btnToggleService.setBackgroundColor(ContextCompat.getColor(this, R.color.accent_rose))
            }
            running -> {
                binding.txtStatusPill.text = "Active"
                binding.txtStatusPill.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
                binding.btnToggleService.text = "Stop Hand Gesture Control"
                binding.btnToggleService.setBackgroundColor(ContextCompat.getColor(this, R.color.accent_rose))
            }
            else -> {
                binding.txtStatusPill.text = "Stopped"
                binding.txtStatusPill.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
                binding.btnToggleService.text = "Start Hand Gesture Control"
                binding.btnToggleService.setBackgroundColor(ContextCompat.getColor(this, R.color.accent_emerald))
            }
        }
    }

    override fun onServiceStateChanged(running: Boolean, paused: Boolean) {
        runOnUiThread { updateServiceButton(running, paused) }
    }

    override fun onGestureEvent(
        event: GestureEvent,
        landmarks: List<HandLandmarkPoint>?,
        mirror: Boolean,
        paused: Boolean
    ) {
        runOnUiThread {
            when (event) {
                is GestureEvent.CursorMove -> {
                    binding.txtActivePose.text = if (paused) "Paused (Hold ✋)" else event.pose.displayName
                    binding.handPreviewView.updateFrame(
                        rawLandmarks = landmarks,
                        mirror = mirror,
                        cursor = event.point,
                        pose = event.pose,
                        progress = event.holdProgress
                    )
                }
                is GestureEvent.HandLost -> {
                    binding.txtActivePose.text = "No hand"
                    binding.handPreviewView.clear()
                }
                is GestureEvent.Tap -> binding.txtLastAction.text = "Last action: Tap"
                is GestureEvent.DragStart -> binding.txtLastAction.text = "Last action: Grab App (Dragging)"
                is GestureEvent.DragMove -> Unit
                is GestureEvent.DragEnd -> binding.txtLastAction.text = "Last action: Drop App"
                is GestureEvent.TriggerGesture -> {
                    binding.txtLastAction.text = "Last action: ${event.pose.displayName} → ${event.action.label}"
                }
            }
        }
    }

    override fun onStatusError(message: String) {
        runOnUiThread {
            binding.txtErrorBanner.visibility = View.VISIBLE
            binding.txtErrorBanner.text = message
        }
    }
}
