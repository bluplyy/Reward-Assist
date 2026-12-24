enum AutomationMode {
  rewardAd('reward_ad', 'Iklan Reward', 'Tutup X otomatis saat poin selesai / timer habis (Split Screen)'),
  dramaWatch('drama_watch', 'Nonton Drama', 'Tunggu kunci 5d + buffer lalu swipe iklan sela drama'),
  tiktokSearch('tiktok_search', '100 Pencarian', 'Ketik 1 huruf/angka acak, cari, tunggu jeda poin');

  const AutomationMode(this.wireName, this.label, this.subtitle);

  final String wireName;
  final String label;
  final String subtitle;

  static AutomationMode fromWire(String? value) {
    return AutomationMode.values.firstWhere(
      (m) => m.wireName == value,
      orElse: () => AutomationMode.rewardAd,
    );
  }
}

class PermissionStatus {
  const PermissionStatus({
    this.accessibility = false,
    this.overlay = false,
    this.notification = false,
    this.serviceConnected = false,
  });

  final bool accessibility;
  final bool overlay;
  final bool notification;
  final bool serviceConnected;

  bool get allReady => accessibility && overlay;

  factory PermissionStatus.fromMap(Map<Object?, Object?> map) {
    return PermissionStatus(
      accessibility: map['accessibility'] as bool? ?? false,
      overlay: map['overlay'] as bool? ?? false,
      notification: map['notification'] as bool? ?? false,
      serviceConnected: map['serviceConnected'] as bool? ?? false,
    );
  }
}

class AutomationConfig {
  const AutomationConfig({
    this.mode = AutomationMode.rewardAd,
    this.tiktokPackages = 'com.ss.android.ugc.trill,com.zhiliaoapp.musically,com.ss.android.ugc.aweme,com.zhiliaoapp.musically.go',
    this.pineDramaPackages = 'com.ss.android.ttmd.video',
    this.tiktokAdSeconds = 15,
    this.tiktokAdBufferSeconds = 4,
    this.pineDramaAdSeconds = 30,
    this.pineDramaAdBufferSeconds = 4,
    this.midAdLockSeconds = 5,
    this.midAdBufferSeconds = 2,
    this.midAdMaxRetries = 3,
    this.searchTargetCount = 100,
    this.searchWaitSeconds = 2,
    this.searchBufferSeconds = 0.0,
    this.randomJitterMs = 800,
    this.useFallbackCloseCoords = true,
    this.closeButtonRelX = 0.93,
    this.closeButtonRelY = 0.14,
    this.pauseOnCaptcha = true,
    this.fallbackTopApp = 'TIKTOK',
    this.fallbackBottomApp = 'PINE_DRAMA',
  });

  final AutomationMode mode;
  final String tiktokPackages;
  final String pineDramaPackages;
  final int tiktokAdSeconds;
  final int tiktokAdBufferSeconds;
  final int pineDramaAdSeconds;
  final int pineDramaAdBufferSeconds;
  final int midAdLockSeconds;
  final int midAdBufferSeconds;
  final int midAdMaxRetries;
  final int searchTargetCount;
  final int searchWaitSeconds;
  final double searchBufferSeconds;
  final int randomJitterMs;
  final bool useFallbackCloseCoords;
  final double closeButtonRelX;
  final double closeButtonRelY;
  final bool pauseOnCaptcha;
  final String fallbackTopApp;
  final String fallbackBottomApp;

  AutomationConfig copyWith({
    AutomationMode? mode,
    String? tiktokPackages,
    String? pineDramaPackages,
    int? tiktokAdSeconds,
    int? tiktokAdBufferSeconds,
    int? pineDramaAdSeconds,
    int? pineDramaAdBufferSeconds,
    int? midAdLockSeconds,
    int? midAdBufferSeconds,
    int? midAdMaxRetries,
    int? searchTargetCount,
    int? searchWaitSeconds,
    double? searchBufferSeconds,
    int? randomJitterMs,
    bool? useFallbackCloseCoords,
    double? closeButtonRelX,
    double? closeButtonRelY,
    bool? pauseOnCaptcha,
    String? fallbackTopApp,
    String? fallbackBottomApp,
  }) {
    return AutomationConfig(
      mode: mode ?? this.mode,
      tiktokPackages: tiktokPackages ?? this.tiktokPackages,
      pineDramaPackages: pineDramaPackages ?? this.pineDramaPackages,
      tiktokAdSeconds: tiktokAdSeconds ?? this.tiktokAdSeconds,
      tiktokAdBufferSeconds: tiktokAdBufferSeconds ?? this.tiktokAdBufferSeconds,
      pineDramaAdSeconds: pineDramaAdSeconds ?? this.pineDramaAdSeconds,
      pineDramaAdBufferSeconds: pineDramaAdBufferSeconds ?? this.pineDramaAdBufferSeconds,
      midAdLockSeconds: midAdLockSeconds ?? this.midAdLockSeconds,
      midAdBufferSeconds: midAdBufferSeconds ?? this.midAdBufferSeconds,
      midAdMaxRetries: midAdMaxRetries ?? this.midAdMaxRetries,
      searchTargetCount: searchTargetCount ?? this.searchTargetCount,
      searchWaitSeconds: searchWaitSeconds ?? this.searchWaitSeconds,
      searchBufferSeconds: searchBufferSeconds ?? this.searchBufferSeconds,
      randomJitterMs: randomJitterMs ?? this.randomJitterMs,
      useFallbackCloseCoords: useFallbackCloseCoords ?? this.useFallbackCloseCoords,
      closeButtonRelX: closeButtonRelX ?? this.closeButtonRelX,
      closeButtonRelY: closeButtonRelY ?? this.closeButtonRelY,
      pauseOnCaptcha: pauseOnCaptcha ?? this.pauseOnCaptcha,
      fallbackTopApp: fallbackTopApp ?? this.fallbackTopApp,
      fallbackBottomApp: fallbackBottomApp ?? this.fallbackBottomApp,
    );
  }

  Map<String, Object?> toMap() => {
        'mode': mode.wireName,
        'tiktokPackages': tiktokPackages,
        'pineDramaPackages': pineDramaPackages,
        'tiktokAdSeconds': tiktokAdSeconds,
        'tiktokAdBufferSeconds': tiktokAdBufferSeconds,
        'pineDramaAdSeconds': pineDramaAdSeconds,
        'pineDramaAdBufferSeconds': pineDramaAdBufferSeconds,
        'midAdLockSeconds': midAdLockSeconds,
        'midAdBufferSeconds': midAdBufferSeconds,
        'midAdMaxRetries': midAdMaxRetries,
        'searchTargetCount': searchTargetCount,
        'searchWaitSeconds': searchWaitSeconds,
        'searchBufferSeconds': searchBufferSeconds,
        'randomJitterMs': randomJitterMs,
        'useFallbackCloseCoords': useFallbackCloseCoords,
        'closeButtonRelX': closeButtonRelX,
        'closeButtonRelY': closeButtonRelY,
        'pauseOnCaptcha': pauseOnCaptcha,
        'fallbackTopApp': fallbackTopApp,
        'fallbackBottomApp': fallbackBottomApp,
      };

  factory AutomationConfig.fromMap(Map<Object?, Object?> map) {
    int readInt(String key, int fallback) =>
        (map[key] as num?)?.toInt() ?? fallback;
    double readDouble(String key, double fallback) =>
        (map[key] as num?)?.toDouble() ?? fallback;
    bool readBool(String key, bool fallback) =>
        map[key] as bool? ?? fallback;

    return AutomationConfig(
      mode: AutomationMode.fromWire(map['mode'] as String?),
      tiktokPackages: map['tiktokPackages'] as String? ??
          'com.ss.android.ugc.trill,com.zhiliaoapp.musically,com.ss.android.ugc.aweme,com.zhiliaoapp.musically.go',
      pineDramaPackages:
          map['pineDramaPackages'] as String? ?? 'com.ss.android.ttmd.video',
      tiktokAdSeconds: readInt('tiktokAdSeconds', 15),
      tiktokAdBufferSeconds: readInt('tiktokAdBufferSeconds', 4),
      pineDramaAdSeconds: readInt('pineDramaAdSeconds', 30),
      pineDramaAdBufferSeconds: readInt('pineDramaAdBufferSeconds', 4),
      midAdLockSeconds: readInt('midAdLockSeconds', 5),
      midAdBufferSeconds: readInt('midAdBufferSeconds', 2),
      midAdMaxRetries: readInt('midAdMaxRetries', 3),
      searchTargetCount: readInt('searchTargetCount', 100),
      searchWaitSeconds: readInt('searchWaitSeconds', 2).clamp(2, 20),
      searchBufferSeconds: readDouble('searchBufferSeconds', 0.0).clamp(0.0, 10.0),
      randomJitterMs: readInt('randomJitterMs', 800),
      useFallbackCloseCoords: readBool('useFallbackCloseCoords', true),
      closeButtonRelX: readDouble('closeButtonRelX', 0.93),
      closeButtonRelY: readDouble('closeButtonRelY', 0.14),
      pauseOnCaptcha: readBool('pauseOnCaptcha', true),
      fallbackTopApp: map['fallbackTopApp'] as String? ?? 'TIKTOK',
      fallbackBottomApp: map['fallbackBottomApp'] as String? ?? 'PINE_DRAMA',
    );
  }
}

class AutomationLogEntry {
  const AutomationLogEntry({
    required this.timestamp,
    required this.level,
    required this.message,
  });

  final String timestamp;
  final String level;
  final String message;

  factory AutomationLogEntry.fromMap(Map<Object?, Object?> map) {
    return AutomationLogEntry(
      timestamp: map['timestamp'] as String? ?? '--:--:--',
      level: map['level'] as String? ?? 'info',
      message: map['message'] as String? ?? '',
    );
  }
}

class AutomationState {
  const AutomationState({
    this.isRunning = false,
    this.isPaused = false,
    this.pauseReason = '',
    this.serviceConnected = false,
    this.overlayVisible = false,
    this.mode = AutomationMode.rewardAd,
    this.searchCount = 0,
    this.searchTarget = 100,
    this.tiktokAdsClosed = 0,
    this.pineAdsClosed = 0,
    this.midAdsSkipped = 0,
    this.tiktokStatus = 'Menunggu...',
    this.pineStatus = 'Menunggu...',
    this.searchStatus = 'Siap',
    this.logs = const [],
  });

  final bool isRunning;
  final bool isPaused;
  final String pauseReason;
  final bool serviceConnected;
  final bool overlayVisible;
  final AutomationMode mode;
  final int searchCount;
  final int searchTarget;
  final int tiktokAdsClosed;
  final int pineAdsClosed;
  final int midAdsSkipped;
  final String tiktokStatus;
  final String pineStatus;
  final String searchStatus;
  final List<AutomationLogEntry> logs;

  AutomationState copyWith({List<AutomationLogEntry>? logs}) {
    return AutomationState(
      isRunning: isRunning,
      isPaused: isPaused,
      pauseReason: pauseReason,
      serviceConnected: serviceConnected,
      overlayVisible: overlayVisible,
      mode: mode,
      searchCount: searchCount,
      searchTarget: searchTarget,
      tiktokAdsClosed: tiktokAdsClosed,
      pineAdsClosed: pineAdsClosed,
      midAdsSkipped: midAdsSkipped,
      tiktokStatus: tiktokStatus,
      pineStatus: pineStatus,
      searchStatus: searchStatus,
      logs: logs ?? this.logs,
    );
  }

  factory AutomationState.fromMap(Map<Object?, Object?> map) {
    final rawLogs = map['logs'] as List<Object?>? ?? const [];
    return AutomationState(
      isRunning: map['isRunning'] as bool? ?? false,
      isPaused: map['isPaused'] as bool? ?? false,
      pauseReason: map['pauseReason'] as String? ?? '',
      serviceConnected: map['serviceConnected'] as bool? ?? false,
      overlayVisible: map['overlayVisible'] as bool? ?? false,
      mode: AutomationMode.fromWire(map['mode'] as String?),
      searchCount: (map['searchCount'] as num?)?.toInt() ?? 0,
      searchTarget: (map['searchTarget'] as num?)?.toInt() ?? 100,
      tiktokAdsClosed: (map['tiktokAdsClosed'] as num?)?.toInt() ?? 0,
      pineAdsClosed: (map['pineAdsClosed'] as num?)?.toInt() ?? 0,
      midAdsSkipped: (map['midAdsSkipped'] as num?)?.toInt() ?? 0,
      tiktokStatus: map['tiktokStatus'] as String? ?? 'Menunggu...',
      pineStatus: map['pineStatus'] as String? ?? 'Menunggu...',
      searchStatus: map['searchStatus'] as String? ?? 'Siap',
      logs: rawLogs
          .whereType<Map<Object?, Object?>>()
          .map(AutomationLogEntry.fromMap)
          .toList(),
    );
  }
}
