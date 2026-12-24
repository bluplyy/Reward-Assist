import 'package:flutter/services.dart';
import '../models/automation_models.dart';

class AutomationBridge {
  static const _control = MethodChannel('com.rewardautomator/control');
  static const _events = EventChannel('com.rewardautomator/events');

  Stream<Map<Object?, Object?>> get events {
    return _events.receiveBroadcastStream().map((event) {
      if (event is Map<Object?, Object?>) return event;
      return const <Object?, Object?>{};
    });
  }

  Future<PermissionStatus> getPermissionsStatus() async {
    final result = await _control.invokeMethod<Map<Object?, Object?>>('getPermissionsStatus');
    return PermissionStatus.fromMap(result ?? const {});
  }

  Future<void> openAccessibilitySettings() async {
    await _control.invokeMethod<void>('openAccessibilitySettings');
  }

  Future<void> openOverlaySettings() async {
    await _control.invokeMethod<void>('openOverlaySettings');
  }

  Future<void> requestNotificationPermission() async {
    await _control.invokeMethod<void>('requestNotificationPermission');
  }

  Future<AutomationConfig> getConfig() async {
    final result = await _control.invokeMethod<Map<Object?, Object?>>('getConfig');
    return AutomationConfig.fromMap(result ?? const {});
  }

  Future<AutomationConfig> saveConfig(AutomationConfig config) async {
    final result = await _control.invokeMethod<Map<Object?, Object?>>(
      'saveConfig',
      config.toMap(),
    );
    return AutomationConfig.fromMap(result ?? config.toMap());
  }

  Future<AutomationState> getState() async {
    final result = await _control.invokeMethod<Map<Object?, Object?>>('getState');
    return AutomationState.fromMap(result ?? const {});
  }

  Future<void> startAutomation(AutomationMode mode) async {
    await _control.invokeMethod<void>('startAutomation', {'mode': mode.wireName});
  }

  Future<void> pauseAutomation() async {
    await _control.invokeMethod<void>('pauseAutomation');
  }

  Future<void> resumeAutomation() async {
    await _control.invokeMethod<void>('resumeAutomation');
  }

  Future<void> stopAutomation() async {
    await _control.invokeMethod<void>('stopAutomation');
  }

  Future<void> resetCounters() async {
    await _control.invokeMethod<void>('resetCounters');
  }

  Future<bool> showOverlay() async {
    return await _control.invokeMethod<bool>('showOverlay') ?? false;
  }

  Future<void> hideOverlay() async {
    await _control.invokeMethod<void>('hideOverlay');
  }

  Future<Map<Object?, Object?>> inspectScreen() async {
    final result = await _control.invokeMethod<Map<Object?, Object?>>('inspectScreen');
    return result ?? const {};
  }
}
