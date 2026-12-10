package com.pixel.notiwidget.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.DynamicColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.pixel.notiwidget.R
import com.pixel.notiwidget.data.NotificationRepository
import com.pixel.notiwidget.data.WidgetPreferences
import com.pixel.notiwidget.service.LockStateKeepAliveService
import com.pixel.notiwidget.util.AppErrorLogger
import com.pixel.notiwidget.widget.NotiWidgetProvider
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvCount: TextView
    private lateinit var tvKeepAliveStatus: TextView
    private lateinit var tvErrorLogCount: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppErrorLogger.init(this)
        DynamicColors.applyToActivityIfAvailable(this)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        val root = findViewById<View>(R.id.main_root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val pad = (20 * resources.displayMetrics.density).toInt()
            v.setPadding(pad, systemBars.top + pad, pad, systemBars.bottom + pad)
            insets
        }

        tvStatus = findViewById(R.id.tv_listener_status)
        tvCount = findViewById(R.id.tv_active_count)
        tvKeepAliveStatus = findViewById(R.id.tv_keepalive_status)
        tvErrorLogCount = findViewById(R.id.tv_error_log_count)

        setupStyleControls()
        setupPermissionButtons()
        setupErrorLogControls()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    NotificationRepository.isListenerConnected,
                    NotificationRepository.notifications,
                    NotificationRepository.isKeepAliveRunning,
                ) { connected, list, keepAlive ->
                    Triple(connected, list.size, keepAlive)
                }.collect { (connected, count, keepAlive) ->
                    renderStatus(connected, count, keepAlive)
                }
            }
        }
    }

    private fun setupStyleControls() {
        val tvContainerOpacity = findViewById<TextView>(R.id.tv_container_opacity)
        val sliderContainer = findViewById<Slider>(R.id.slider_container_opacity)
        val tvCardOpacity = findViewById<TextView>(R.id.tv_card_opacity)
        val sliderCard = findViewById<Slider>(R.id.slider_card_opacity)
        val switchHeader = findViewById<MaterialSwitch>(R.id.switch_show_header)
        val switchAutoDismiss = findViewById<MaterialSwitch>(R.id.switch_auto_dismiss)
        val switchHideSystem = findViewById<MaterialSwitch>(R.id.switch_hide_system)
        val switchHideLocked = findViewById<MaterialSwitch>(R.id.switch_hide_locked)
        val switchShowHistory = findViewById<MaterialSwitch>(R.id.switch_show_history)
        val switchShowRefresh = findViewById<MaterialSwitch>(R.id.switch_show_refresh)
        val switchShowClearAll = findViewById<MaterialSwitch>(R.id.switch_show_clear_all)

        val initialContainer = WidgetPreferences.containerOpacity(this)
        val initialCard = WidgetPreferences.cardOpacity(this)

        sliderContainer.value = ((initialContainer / 5) * 5).toFloat()
        tvContainerOpacity.text = getString(R.string.style_container_opacity_format, initialContainer)

        sliderCard.value = ((initialCard / 5) * 5).coerceIn(25, 100).toFloat()
        tvCardOpacity.text = getString(R.string.style_card_opacity_format, initialCard)

        switchHeader.isChecked = WidgetPreferences.showHeader(this)
        switchAutoDismiss.isChecked = WidgetPreferences.autoDismissOnTap(this)
        switchHideSystem.isChecked = WidgetPreferences.hideSystemNotifications(this)
        switchHideLocked.isChecked = WidgetPreferences.hideContentWhenLocked(this)
        switchShowHistory.isChecked = WidgetPreferences.showHistoryButton(this)
        switchShowRefresh.isChecked = WidgetPreferences.showRefreshButton(this)
        switchShowClearAll.isChecked = WidgetPreferences.showClearAllButton(this)

        sliderContainer.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            val percent = value.roundToInt()
            WidgetPreferences.setContainerOpacity(this, percent)
            tvContainerOpacity.text = getString(R.string.style_container_opacity_format, percent)
        }
        sliderContainer.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) = Unit
            override fun onStopTrackingTouch(slider: Slider) {
                applyWidgetChanges()
            }
        })

        sliderCard.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            val percent = value.roundToInt()
            WidgetPreferences.setCardOpacity(this, percent)
            tvCardOpacity.text = getString(R.string.style_card_opacity_format, percent)
        }
        sliderCard.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) = Unit
            override fun onStopTrackingTouch(slider: Slider) {
                applyWidgetChanges()
            }
        })

        switchHeader.setOnCheckedChangeListener { _, isChecked ->
            WidgetPreferences.setShowHeader(this, isChecked)
            applyWidgetChanges()
        }

        switchAutoDismiss.setOnCheckedChangeListener { _, isChecked ->
            WidgetPreferences.setAutoDismissOnTap(this, isChecked)
        }

        switchHideSystem.setOnCheckedChangeListener { _, isChecked ->
            WidgetPreferences.setHideSystemNotifications(this, isChecked)
            applyWidgetChanges()
        }

        switchHideLocked.setOnCheckedChangeListener { _, isChecked ->
            WidgetPreferences.setHideContentWhenLocked(this, isChecked)
            LockStateKeepAliveService.sync(this)
            if (!isChecked) {
                NotificationRepository.setForceRedacted(false)
            } else if (getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == false) {
                Toast.makeText(this, R.string.battery_required_for_lock_privacy, Toast.LENGTH_LONG).show()
            }
            applyWidgetChanges()
        }

        switchShowHistory.setOnCheckedChangeListener { _, isChecked ->
            WidgetPreferences.setShowHistoryButton(this, isChecked)
            applyWidgetChanges()
        }

        switchShowRefresh.setOnCheckedChangeListener { _, isChecked ->
            WidgetPreferences.setShowRefreshButton(this, isChecked)
            applyWidgetChanges()
        }

        switchShowClearAll.setOnCheckedChangeListener { _, isChecked ->
            WidgetPreferences.setShowClearAllButton(this, isChecked)
            applyWidgetChanges()
        }
    }

    private fun setupPermissionButtons() {
        findViewById<MaterialButton>(R.id.btn_restricted_settings).setOnClickListener {
            runCatching {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                }
                startActivity(intent)
            }.onFailure { err ->
                AppErrorLogger.logError("MainActivity", "Error abriendo ajustes restringidos", err)
            }
        }

        findViewById<MaterialButton>(R.id.btn_notification_access).setOnClickListener {
            runCatching {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }.onFailure { err ->
                AppErrorLogger.logError("MainActivity", "Error abriendo acceso a notificaciones", err)
            }
        }

        findViewById<MaterialButton>(R.id.btn_battery_optimization).setOnClickListener {
            val powerManager = getSystemService(PowerManager::class.java)
            if (powerManager != null && powerManager.isIgnoringBatteryOptimizations(packageName)) {
                Toast.makeText(this, R.string.battery_already_ignored, Toast.LENGTH_SHORT).show()
            } else {
                openBatteryOptimizationSettings()
            }
        }
    }

    private fun openBatteryOptimizationSettings() {
        val candidates = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            },
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            },
        )
        for (intent in candidates) {
            val started = runCatching { startActivity(intent) }.isSuccess
            if (started) return
        }
        AppErrorLogger.logError("MainActivity", "No se pudo abrir configuración de batería")
    }

    private fun setupErrorLogControls() {
        findViewById<MaterialButton>(R.id.btn_view_logs).setOnClickListener {
            val content = AppErrorLogger.readLog().ifBlank {
                getString(R.string.error_log_dialog_empty)
            }
            val pad = (20 * resources.displayMetrics.density).toInt()
            val textView = TextView(this).apply {
                text = content
                typeface = Typeface.MONOSPACE
                textSize = 12f
                setTextIsSelectable(true)
                setPadding(pad, pad / 2, pad, pad / 2)
            }
            val scrollView = ScrollView(this).apply { addView(textView) }
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.error_log_title)
                .setView(scrollView)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }

        findViewById<MaterialButton>(R.id.btn_copy_logs).setOnClickListener {
            val content = AppErrorLogger.readLog()
            if (content.isBlank()) {
                Toast.makeText(this, R.string.error_log_dialog_empty, Toast.LENGTH_SHORT).show()
            } else {
                val clipboard = getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(ClipData.newPlainText("NotiWidgetLog", content))
                Toast.makeText(this, R.string.error_log_copied, Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<MaterialButton>(R.id.btn_clear_logs).setOnClickListener {
            AppErrorLogger.clear()
            renderErrorLogCount()
            Toast.makeText(this, R.string.error_log_cleared, Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyWidgetChanges() {
        if (!NotificationRepository.requestRefresh()) {
            NotiWidgetProvider.notifyDataChanged(this)
        }
    }

    override fun onResume() {
        super.onResume()
        LockStateKeepAliveService.sync(this)
        renderStatus(
            connected = NotificationRepository.isListenerConnected.value,
            count = NotificationRepository.snapshot().size,
            keepAliveRunning = NotificationRepository.isKeepAliveRunning.value,
        )
        renderErrorLogCount()
    }

    override fun onPause() {
        super.onPause()
        applyWidgetChanges()
    }

    private fun renderStatus(connected: Boolean, count: Int, keepAliveRunning: Boolean) {
        val hasAccess = NotificationManagerCompat.getEnabledListenerPackages(this)
            .contains(packageName)

        tvStatus.setText(
            when {
                !hasAccess -> R.string.status_permission_missing
                connected -> R.string.status_connected
                else -> R.string.status_disconnected
            },
        )
        tvCount.text = getString(R.string.status_count_format, count)
        tvKeepAliveStatus.setText(
            when {
                !WidgetPreferences.hideContentWhenLocked(this) -> R.string.status_keepalive_disabled
                keepAliveRunning -> R.string.status_keepalive_active
                else -> R.string.status_keepalive_inactive
            },
        )
    }

    private fun renderErrorLogCount() {
        val count = AppErrorLogger.entryCount()
        tvErrorLogCount.text = if (count == 0) {
            getString(R.string.error_log_empty)
        } else {
            getString(R.string.error_log_count_format, count)
        }
    }
}
