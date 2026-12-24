package com.rewardautomator.reward_automator

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    private val controlChannelName = "com.rewardautomator/control"
    private val eventChannelName = "com.rewardautomator/events"
    private var eventSink: EventChannel.EventSink? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        AutomationBus.config = AutomationConfig.load(this)

        EventChannel(flutterEngine.dartExecutor.binaryMessenger, eventChannelName).setStreamHandler(
            object : EventChannel.StreamHandler {
                override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
                    eventSink = events
                    AutomationBus.eventEmitter = { payload ->
                        eventSink?.success(payload)
                    }
                    AutomationBus.emitState()
                }

                override fun onCancel(arguments: Any?) {
                    eventSink = null
                    AutomationBus.eventEmitter = null
                }
            }
        )

        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, controlChannelName)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "getPermissionsStatus" -> {
                        result.success(
                            mapOf(
                                "accessibility" to isAccessibilityEnabled(),
                                "overlay" to Settings.canDrawOverlays(this),
                                "notification" to isNotificationGranted(),
                                "serviceConnected" to AutomationBus.serviceConnected,
                            )
                        )
                    }
                    "openAccessibilitySettings" -> {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        result.success(true)
                    }
                    "openOverlaySettings" -> {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName"),
                        )
                        startActivity(intent)
                        result.success(true)
                    }
                    "requestNotificationPermission" -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !isNotificationGranted()) {
                            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
                        }
                        result.success(true)
                    }
                    "getConfig" -> {
                        result.success(AutomationBus.config.toMap())
                    }
                    "saveConfig" -> {
                        @Suppress("UNCHECKED_CAST")
                        val map = call.arguments as? Map<String, Any?> ?: emptyMap()
                        val updated = AutomationConfig.fromMap(map, AutomationBus.config)
                        AutomationBus.config = updated
                        updated.save(this)
                        AutomationBus.emitState()
                        result.success(updated.toMap())
                    }
                    "getState" -> {
                        result.success(AutomationBus.snapshot())
                    }
                    "startAutomation" -> {
                        val modeStr = call.argument<String>("mode")
                        val mode = if (modeStr != null) AutomationMode.fromWire(modeStr) else AutomationBus.config.mode
                        AutomationBus.config = AutomationBus.config.copy(mode = mode)
                        AutomationBus.config.save(this)
                        if (Settings.canDrawOverlays(this) && !AutomationBus.overlayVisible) {
                            FloatingOverlayService.show(this)
                        }
                        AutomationBus.start(mode)
                        result.success(true)
                    }
                    "pauseAutomation" -> {
                        AutomationBus.pause()
                        result.success(true)
                    }
                    "resumeAutomation" -> {
                        AutomationBus.resume()
                        result.success(true)
                    }
                    "stopAutomation" -> {
                        AutomationBus.stop()
                        result.success(true)
                    }
                    "resetCounters" -> {
                        AutomationBus.resetCounters()
                        result.success(true)
                    }
                    "showOverlay" -> {
                        if (Settings.canDrawOverlays(this)) {
                            FloatingOverlayService.show(this)
                            result.success(true)
                        } else {
                            result.success(false)
                        }
                    }
                    "hideOverlay" -> {
                        FloatingOverlayService.hide(this)
                        result.success(true)
                    }
                    "inspectScreen" -> {
                        val svc = RewardAccessibilityService.instance
                        if (svc == null) {
                            result.success(
                                mapOf(
                                    "error" to "AccessibilityService belum aktif.",
                                    "rawWindows" to emptyList<Any>(),
                                    "detected" to emptyList<Any>(),
                                )
                            )
                        } else {
                            result.success(svc.inspectCurrentScreen())
                        }
                    }
                    else -> result.notImplemented()
                }
            }
    }

    private fun isAccessibilityEnabled(): Boolean {
        if (AutomationBus.serviceConnected) return true
        val expected = "$packageName/${RewardAccessibilityService::class.java.canonicalName}"
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val component = splitter.next()
            if (component.equals(expected, ignoreCase = true) ||
                component.equals("$packageName/.RewardAccessibilityService", ignoreCase = true)
            ) {
                return true
            }
        }
        return false
    }

    private fun isNotificationGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
