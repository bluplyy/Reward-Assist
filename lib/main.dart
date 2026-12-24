import 'dart:async';
import 'package:material_ui/material_ui.dart';
import 'models/automation_models.dart';
import 'services/automation_bridge.dart';

void main() {
  runApp(const RewardAutomatorApp());
}

class RewardAutomatorApp extends StatelessWidget {
  const RewardAutomatorApp({super.key});

  @override
  Widget build(BuildContext context) {
    final colorScheme = ColorScheme.fromSeed(
      seedColor: const Color(0xFF10B981),
      brightness: Brightness.dark,
      surface: const Color(0xFF0F172A),
    );
    return MaterialApp(
      title: 'Reward Assist',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        useMaterial3: true,
        colorScheme: colorScheme,
        scaffoldBackgroundColor: const Color(0xFF0B1120),
        cardTheme: CardThemeData(
          color: const Color(0xFF131D31),
          elevation: 0,
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(18),
            side: const BorderSide(color: Color(0xFF23324D)),
          ),
        ),
      ),
      home: const DashboardPage(),
    );
  }
}

class DashboardPage extends StatefulWidget {
  const DashboardPage({super.key});

  @override
  State<DashboardPage> createState() => _DashboardPageState();
}

class _DashboardPageState extends State<DashboardPage> with WidgetsBindingObserver {
  final _bridge = AutomationBridge();
  StreamSubscription<Map<Object?, Object?>>? _eventSub;

  PermissionStatus _permissions = const PermissionStatus();
  AutomationConfig _config = const AutomationConfig();
  AutomationState _state = const AutomationState();
  bool _loading = true;
  bool _showAdvanced = false;
  String? _inspectSummary;

  late final TextEditingController _tiktokPkgCtrl;
  late final TextEditingController _pinePkgCtrl;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _tiktokPkgCtrl = TextEditingController(text: _config.tiktokPackages);
    _pinePkgCtrl = TextEditingController(text: _config.pineDramaPackages);
    _init();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _eventSub?.cancel();
    _tiktokPkgCtrl.dispose();
    _pinePkgCtrl.dispose();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _refreshPermissions();
    }
  }

  Future<void> _init() async {
    try {
      final perms = await _bridge.getPermissionsStatus();
      final cfg = await _bridge.getConfig();
      final st = await _bridge.getState();
      if (!mounted) return;
      setState(() {
        _permissions = perms;
        _config = cfg;
        _state = st;
        _tiktokPkgCtrl.text = cfg.tiktokPackages;
        _pinePkgCtrl.text = cfg.pineDramaPackages;
        _loading = false;
      });
      _eventSub = _bridge.events.listen(_onNativeEvent);
    } catch (_) {
      if (!mounted) return;
      setState(() => _loading = false);
    }
  }

  void _onNativeEvent(Map<Object?, Object?> event) {
    if (!mounted) return;
    final type = event['type'] as String?;
    final data = event['data'];
    if (type == 'state' && data is Map<Object?, Object?>) {
      final nextState = AutomationState.fromMap(data);
      setState(() => _state = nextState);
    } else if (type == 'log' && data is Map<Object?, Object?>) {
      final entry = AutomationLogEntry.fromMap(data);
      final updated = [entry, ..._state.logs].take(80).toList();
      setState(() => _state = _state.copyWith(logs: updated));
    }
  }

  Future<void> _refreshPermissions() async {
    try {
      final perms = await _bridge.getPermissionsStatus();
      if (mounted) setState(() => _permissions = perms);
    } catch (_) {}
  }

  Future<void> _updateConfig(AutomationConfig next) async {
    setState(() => _config = next);
    try {
      final saved = await _bridge.saveConfig(next);
      if (mounted) setState(() => _config = saved);
    } catch (_) {}
  }

  Future<void> _handleStartOrToggle() async {
    if (!_permissions.accessibility) {
      _showSnack('Aktifkan izin Aksesibilitas terlebih dahulu.');
      await _bridge.openAccessibilitySettings();
      return;
    }
    if (!_state.isRunning) {
      await _bridge.saveConfig(_config);
      await _bridge.startAutomation(_config.mode);
    } else if (_state.isPaused) {
      await _bridge.resumeAutomation();
    } else {
      await _bridge.pauseAutomation();
    }
  }

  Future<void> _handleToggleOverlay() async {
    if (_state.overlayVisible) {
      await _bridge.hideOverlay();
      return;
    }
    if (!_permissions.overlay) {
      _showSnack('Izinkan "Tampilkan di atas aplikasi lain" terlebih dahulu.');
      await _bridge.openOverlaySettings();
      return;
    }
    final ok = await _bridge.showOverlay();
    if (!ok) {
      _showSnack('Overlay gagal ditampilkan.');
    }
  }

  Future<void> _handleInspectScreen() async {
    try {
      final res = await _bridge.inspectScreen();
      final err = res['error'] as String?;
      if (err != null) {
        setState(() => _inspectSummary = err);
        return;
      }
      final raw = (res['rawWindows'] as List<Object?>? ?? const []);
      final detected = (res['detected'] as List<Object?>? ?? const []);
      final buf = StringBuffer();
      buf.writeln('Jendela terbaca: ${raw.length} | Target terdeteksi: ${detected.length}');
      for (final d in detected.whereType<Map<Object?, Object?>>()) {
        buf.writeln(
          '- ${d['app']} (${d['package']})\n'
          '  bounds: ${d['bounds']}\n'
          '  taskPage=${d['taskPage']}, quota=${d['quota']}, startBtn=${d['startBtnFound']}\n'
          '  rewardActive=${d['rewardActive']}, rewardDone=${d['rewardCompleted']}, '
          'midAd=${d['midEpisodeAd']}, closeNode=${d['closeNodeFound']}, searchInput=${d['searchInputFound']}',
        );
      }
      if (detected.isEmpty) {
        buf.writeln('Tips: Buka TikTok & Pine Drama dulu (split screen), lalu klik tes lewat tombol floating / kembali.');
        for (final w in raw.whereType<Map<Object?, Object?>>().take(4)) {
          buf.writeln('• ${w['package']} [${w['bounds']}]');
        }
      }
      setState(() => _inspectSummary = buf.toString().trim());
    } catch (e) {
      setState(() => _inspectSummary = 'Gagal inspeksi: $e');
    }
  }

  void _showSnack(String msg) {
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(msg), behavior: SnackBarBehavior.floating),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        backgroundColor: const Color(0xFF0B1120),
        title: const Row(
          children: [
            Icon(Icons.bolt_rounded, color: Color(0xFF10B981)),
            SizedBox(width: 8),
            Text(
              'Reward Assist',
              style: TextStyle(fontWeight: FontWeight.w700, fontSize: 18),
            ),
          ],
        ),
        actions: [
          IconButton(
            tooltip: 'Tampilkan/Sembunyikan Tombol Floating',
            onPressed: _handleToggleOverlay,
            icon: Icon(
              _state.overlayVisible ? Icons.picture_in_picture_alt : Icons.open_in_new_rounded,
              color: _state.overlayVisible ? const Color(0xFF10B981) : Colors.white70,
            ),
          ),
          IconButton(
            tooltip: 'Reset Counter',
            onPressed: _bridge.resetCounters,
            icon: const Icon(Icons.restart_alt_rounded, color: Colors.white70),
          ),
        ],
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : ListView(
              padding: const EdgeInsets.fromLTRB(16, 8, 16, 36),
              children: [
                _buildStatusHeroCard(),
                const SizedBox(height: 14),
                _buildPermissionsCard(),
                const SizedBox(height: 14),
                _buildModeSelector(),
                const SizedBox(height: 14),
                _buildLiveMonitorCard(),
                const SizedBox(height: 14),
                _buildTimingSettingsCard(),
                const SizedBox(height: 14),
                _buildAdvancedCard(),
                const SizedBox(height: 14),
                _buildLogCard(),
              ],
            ),
    );
  }

  Widget _buildStatusHeroCard() {
    final running = _state.isRunning && !_state.isPaused;
    final paused = _state.isRunning && _state.isPaused;
    final badgeColor = running
        ? const Color(0xFF10B981)
        : paused
            ? const Color(0xFFF59E0B)
            : const Color(0xFF64748B);
    final statusLabel = running
        ? 'BERJALAN • ${_state.mode.label}'
        : paused
            ? 'DIJEDA${_state.pauseReason.isNotEmpty ? ' • ${_state.pauseReason}' : ''}'
            : 'SIAP • ${_config.mode.label}';

    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Container(
                  width: 10,
                  height: 10,
                  decoration: BoxDecoration(color: badgeColor, shape: BoxShape.circle),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    statusLabel,
                    style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 13.5),
                    overflow: TextOverflow.ellipsis,
                  ),
                ),
              ],
            ),
            const SizedBox(height: 14),
            Row(
              children: [
                Expanded(
                  child: FilledButton.icon(
                    style: FilledButton.styleFrom(
                      backgroundColor: running ? const Color(0xFFF59E0B) : const Color(0xFF10B981),
                      foregroundColor: const Color(0xFF062016),
                      padding: const EdgeInsets.symmetric(vertical: 13),
                    ),
                    onPressed: _handleStartOrToggle,
                    icon: Icon(running ? Icons.pause_rounded : Icons.play_arrow_rounded),
                    label: Text(
                      !_state.isRunning
                          ? 'Mulai Otomasi'
                          : paused
                              ? 'Lanjutkan'
                              : 'Jeda',
                      style: const TextStyle(fontWeight: FontWeight.w700),
                    ),
                  ),
                ),
                if (_state.isRunning) ...[
                  const SizedBox(width: 10),
                  FilledButton.tonalIcon(
                    style: FilledButton.styleFrom(
                      backgroundColor: const Color(0x33EF4444),
                      foregroundColor: const Color(0xFFFCA5A5),
                      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 13),
                    ),
                    onPressed: _bridge.stopAutomation,
                    icon: const Icon(Icons.stop_rounded),
                    label: const Text('Stop'),
                  ),
                ],
              ],
            ),
            const SizedBox(height: 10),
            OutlinedButton.icon(
              onPressed: _handleToggleOverlay,
              style: OutlinedButton.styleFrom(
                minimumSize: const Size.fromHeight(42),
                side: const BorderSide(color: Color(0xFF334155)),
              ),
              icon: Icon(
                _state.overlayVisible ? Icons.visibility_off_rounded : Icons.layers_rounded,
                size: 18,
              ),
              label: Text(
                _state.overlayVisible ? 'Sembunyikan Tombol Floating' : 'Tampilkan Tombol Floating',
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildPermissionsCard() {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Text(
              'Izin Perangkat',
              style: TextStyle(fontWeight: FontWeight.w700, fontSize: 14),
            ),
            const SizedBox(height: 8),
            _permissionRow(
              title: 'Accessibility Service',
              subtitle: _permissions.serviceConnected ? 'Layanan aktif & terhubung' : 'Wajib untuk baca layar & tap/swipe',
              granted: _permissions.accessibility,
              onTap: _bridge.openAccessibilitySettings,
            ),
            const Divider(color: Color(0xFF23324D), height: 14),
            _permissionRow(
              title: 'Tampilkan di Atas Aplikasi',
              subtitle: 'Wajib untuk tombol kontrol floating',
              granted: _permissions.overlay,
              onTap: _bridge.openOverlaySettings,
            ),
            const Divider(color: Color(0xFF23324D), height: 14),
            _permissionRow(
              title: 'Notifikasi Layanan',
              subtitle: 'Menjaga layanan tetap berjalan di background',
              granted: _permissions.notification,
              onTap: _bridge.requestNotificationPermission,
            ),
          ],
        ),
      ),
    );
  }

  Widget _permissionRow({
    required String title,
    required String subtitle,
    required bool granted,
    required VoidCallback onTap,
  }) {
    return InkWell(
      onTap: granted ? null : onTap,
      borderRadius: BorderRadius.circular(10),
      child: Row(
        children: [
          Icon(
            granted ? Icons.check_circle_rounded : Icons.error_outline_rounded,
            color: granted ? const Color(0xFF10B981) : const Color(0xFFF59E0B),
            size: 22,
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(title, style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 13)),
                Text(subtitle, style: const TextStyle(color: Colors.white60, fontSize: 11.5)),
              ],
            ),
          ),
          if (!granted)
            TextButton(
              onPressed: onTap,
              child: const Text('Aktifkan'),
            ),
        ],
      ),
    );
  }

  Widget _buildModeSelector() {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const Padding(
          padding: EdgeInsets.only(left: 4, bottom: 8),
          child: Text(
            'Pilih Mode Otomasi',
            style: TextStyle(fontWeight: FontWeight.w700, fontSize: 14),
          ),
        ),
        for (final mode in AutomationMode.values)
          Padding(
            padding: const EdgeInsets.only(bottom: 8),
            child: _modeCard(mode),
          ),
      ],
    );
  }

  Widget _modeCard(AutomationMode mode) {
    final selected = _config.mode == mode;
    final icon = switch (mode) {
      AutomationMode.rewardAd => Icons.monetization_on_outlined,
      AutomationMode.dramaWatch => Icons.movie_filter_outlined,
      AutomationMode.tiktokSearch => Icons.search_rounded,
    };

    return InkWell(
      borderRadius: BorderRadius.circular(16),
      onTap: () => _updateConfig(_config.copyWith(mode: mode)),
      child: Container(
        padding: const EdgeInsets.all(14),
        decoration: BoxDecoration(
          color: selected ? const Color(0x1F10B981) : const Color(0xFF131D31),
          borderRadius: BorderRadius.circular(16),
          border: Border.all(
            color: selected ? const Color(0xFF10B981) : const Color(0xFF23324D),
            width: selected ? 1.5 : 1,
          ),
        ),
        child: Row(
          children: [
            Container(
              padding: const EdgeInsets.all(10),
              decoration: BoxDecoration(
                color: selected ? const Color(0xFF10B981) : const Color(0xFF1E293B),
                borderRadius: BorderRadius.circular(12),
              ),
              child: Icon(
                icon,
                color: selected ? const Color(0xFF062016) : Colors.white70,
                size: 20,
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    mode.label,
                    style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 14),
                  ),
                  const SizedBox(height: 2),
                  Text(
                    mode.subtitle,
                    style: const TextStyle(color: Colors.white60, fontSize: 12),
                  ),
                ],
              ),
            ),
            Icon(
              selected ? Icons.radio_button_checked_rounded : Icons.radio_button_off_rounded,
              color: selected ? const Color(0xFF10B981) : Colors.white38,
              size: 22,
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildLiveMonitorCard() {
    final progress = _state.searchTarget > 0
        ? (_state.searchCount / _state.searchTarget).clamp(0.0, 1.0)
        : 0.0;

    return Card(
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Text(
              'Status Live (Split Screen)',
              style: TextStyle(fontWeight: FontWeight.w700, fontSize: 14),
            ),
            const SizedBox(height: 10),
            Row(
              children: [
                Expanded(
                  child: _paneStat(
                    title: 'TikTok (Atas)',
                    status: _state.tiktokStatus,
                    metric: '${_state.tiktokAdsClosed} iklan',
                    accent: const Color(0xFF38BDF8),
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: _paneStat(
                    title: 'Pine Drama (Bawah)',
                    status: _state.pineStatus,
                    metric: '${_state.pineAdsClosed} iklan',
                    accent: const Color(0xFFA78BFA),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 10),
            Container(
              padding: const EdgeInsets.all(12),
              decoration: BoxDecoration(
                color: const Color(0xFF0F172A),
                borderRadius: BorderRadius.circular(12),
                border: Border.all(color: const Color(0xFF1E293B)),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      Text(
                        'Pencarian TikTok: ${_state.searchCount}/${_state.searchTarget}',
                        style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 12.5),
                      ),
                      Text(
                        'Skip sela: ${_state.midAdsSkipped}',
                        style: const TextStyle(color: Colors.white60, fontSize: 11.5),
                      ),
                    ],
                  ),
                  const SizedBox(height: 6),
                  LinearProgressIndicator(
                    value: progress,
                    minHeight: 7,
                    borderRadius: BorderRadius.circular(99),
                    backgroundColor: const Color(0xFF1E293B),
                    valueColor: const AlwaysStoppedAnimation(Color(0xFF10B981)),
                  ),
                  const SizedBox(height: 6),
                  Text(
                    _state.searchStatus,
                    style: const TextStyle(color: Colors.white60, fontSize: 11.5),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _paneStat({
    required String title,
    required String status,
    required String metric,
    required Color accent,
  }) {
    return Container(
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: const Color(0xFF0F172A),
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: const Color(0xFF1E293B)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Container(
                width: 8,
                height: 8,
                decoration: BoxDecoration(color: accent, shape: BoxShape.circle),
              ),
              const SizedBox(width: 6),
              Expanded(
                child: Text(
                  title,
                  style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 12),
                  overflow: TextOverflow.ellipsis,
                ),
              ),
            ],
          ),
          const SizedBox(height: 6),
          Text(
            status,
            style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 13),
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
          ),
          const SizedBox(height: 2),
          Text(metric, style: const TextStyle(color: Colors.white60, fontSize: 11.5)),
        ],
      ),
    );
  }

  Widget _buildTimingSettingsCard() {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Text(
              'Pengaturan Durasi & Buffer Jaringan',
              style: TextStyle(fontWeight: FontWeight.w700, fontSize: 14),
            ),
            const SizedBox(height: 4),
            const Text(
              'Deteksi teks poin tetap prioritas utama. Slider buffer dipakai sebagai pengaman saat loading.',
              style: TextStyle(color: Colors.white60, fontSize: 11.5),
            ),
            const SizedBox(height: 12),
            _sliderRow(
              label: 'Durasi iklan TikTok',
              valueLabel: '${_config.tiktokAdSeconds}d (+${_config.tiktokAdBufferSeconds}d buffer)',
              value: _config.tiktokAdSeconds.toDouble(),
              min: 10,
              max: 60,
              divisions: 50,
              onChanged: (v) => _updateConfig(_config.copyWith(tiktokAdSeconds: v.round())),
            ),
            _sliderRow(
              label: 'Buffer iklan TikTok',
              valueLabel: '+${_config.tiktokAdBufferSeconds}d',
              value: _config.tiktokAdBufferSeconds.toDouble(),
              min: 0,
              max: 15,
              divisions: 15,
              onChanged: (v) => _updateConfig(_config.copyWith(tiktokAdBufferSeconds: v.round())),
            ),
            _sliderRow(
              label: 'Durasi iklan Pine Drama',
              valueLabel: '${_config.pineDramaAdSeconds}d (+${_config.pineDramaAdBufferSeconds}d buffer)',
              value: _config.pineDramaAdSeconds.toDouble(),
              min: 15,
              max: 60,
              divisions: 45,
              onChanged: (v) => _updateConfig(_config.copyWith(pineDramaAdSeconds: v.round())),
            ),
            _sliderRow(
              label: 'Buffer iklan Pine Drama',
              valueLabel: '+${_config.pineDramaAdBufferSeconds}d',
              value: _config.pineDramaAdBufferSeconds.toDouble(),
              min: 0,
              max: 15,
              divisions: 15,
              onChanged: (v) => _updateConfig(_config.copyWith(pineDramaAdBufferSeconds: v.round())),
            ),
            const Divider(color: Color(0xFF23324D), height: 20),
            _sliderRow(
              label: 'Tunggu iklan sela drama',
              valueLabel: '${_config.midAdLockSeconds}d + ${_config.midAdBufferSeconds}d buffer',
              value: _config.midAdBufferSeconds.toDouble(),
              min: 0,
              max: 10,
              divisions: 10,
              onChanged: (v) => _updateConfig(_config.copyWith(midAdBufferSeconds: v.round())),
            ),
            const Divider(color: Color(0xFF23324D), height: 20),
            _sliderRow(
              label: 'Target pencarian TikTok',
              valueLabel: '${_config.searchTargetCount}x',
              value: _config.searchTargetCount.toDouble(),
              min: 10,
              max: 200,
              divisions: 19,
              onChanged: (v) => _updateConfig(_config.copyWith(searchTargetCount: v.round())),
            ),
            _sliderRow(
              label: 'Jeda tunggu setelah cari (min 2d)',
              valueLabel: '${(_config.searchWaitSeconds + _config.searchBufferSeconds).clamp(2.0, 10.0).toStringAsFixed(1)}d total',
              value: (_config.searchWaitSeconds + _config.searchBufferSeconds).clamp(2.0, 10.0),
              min: 2,
              max: 10,
              divisions: 16,
              onChanged: (v) => _updateConfig(
                _config.copyWith(
                  searchWaitSeconds: 2,
                  searchBufferSeconds: (v - 2.0).clamp(0.0, 8.0),
                ),
              ),
            ),
            _sliderRow(
              label: 'Random jitter anti-kaku',
              valueLabel: '0–${_config.randomJitterMs}ms',
              value: _config.randomJitterMs.toDouble(),
              min: 0,
              max: 2500,
              divisions: 25,
              onChanged: (v) => _updateConfig(_config.copyWith(randomJitterMs: v.round())),
            ),
          ],
        ),
      ),
    );
  }

  Widget _sliderRow({
    required String label,
    required String valueLabel,
    required double value,
    required double min,
    required double max,
    required int divisions,
    required ValueChanged<double> onChanged,
  }) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Flexible(
              child: Text(label, style: const TextStyle(fontSize: 12.5)),
            ),
            Text(
              valueLabel,
              style: const TextStyle(
                color: Color(0xFF10B981),
                fontWeight: FontWeight.w700,
                fontSize: 12.5,
              ),
            ),
          ],
        ),
        Slider(
          value: value.clamp(min, max),
          min: min,
          max: max,
          divisions: divisions,
          onChanged: onChanged,
        ),
      ],
    );
  }

  Widget _buildAdvancedCard() {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            InkWell(
              onTap: () => setState(() => _showAdvanced = !_showAdvanced),
              child: Row(
                children: [
                  const Expanded(
                    child: Text(
                      'Kalibrasi & Lanjutan',
                      style: TextStyle(fontWeight: FontWeight.w700, fontSize: 14),
                    ),
                  ),
                  Icon(
                    _showAdvanced ? Icons.expand_less_rounded : Icons.expand_more_rounded,
                  ),
                ],
              ),
            ),
            if (_showAdvanced) ...[
              const SizedBox(height: 10),
              SwitchListTile(
                contentPadding: EdgeInsets.zero,
                title: const Text('Pause otomatis jika muncul CAPTCHA', style: TextStyle(fontSize: 13)),
                value: _config.pauseOnCaptcha,
                onChanged: (v) => _updateConfig(_config.copyWith(pauseOnCaptcha: v)),
              ),
              SwitchListTile(
                contentPadding: EdgeInsets.zero,
                title: const Text('Fallback koordinat tombol X', style: TextStyle(fontSize: 13)),
                subtitle: const Text('Dipakai jika tombol X tidak terbaca sebagai node', style: TextStyle(fontSize: 11)),
                value: _config.useFallbackCloseCoords,
                onChanged: (v) => _updateConfig(_config.copyWith(useFallbackCloseCoords: v)),
              ),
              if (_config.useFallbackCloseCoords) ...[
                _sliderRow(
                  label: 'Posisi X tombol tutup (relatif panel)',
                  valueLabel: '${(_config.closeButtonRelX * 100).round()}%',
                  value: _config.closeButtonRelX,
                  min: 0.75,
                  max: 0.98,
                  divisions: 23,
                  onChanged: (v) => _updateConfig(_config.copyWith(closeButtonRelX: v)),
                ),
                _sliderRow(
                  label: 'Posisi Y tombol tutup (relatif panel)',
                  valueLabel: '${(_config.closeButtonRelY * 100).round()}%',
                  value: _config.closeButtonRelY,
                  min: 0.04,
                  max: 0.30,
                  divisions: 26,
                  onChanged: (v) => _updateConfig(_config.copyWith(closeButtonRelY: v)),
                ),
              ],
              const SizedBox(height: 8),
              TextField(
                controller: _tiktokPkgCtrl,
                decoration: const InputDecoration(
                  labelText: 'Package Name TikTok (pisah koma)',
                  border: OutlineInputBorder(),
                  isDense: true,
                ),
                style: const TextStyle(fontSize: 12),
                onSubmitted: (v) => _updateConfig(_config.copyWith(tiktokPackages: v)),
              ),
              const SizedBox(height: 10),
              TextField(
                controller: _pinePkgCtrl,
                decoration: const InputDecoration(
                  labelText: 'Package Name Pine Drama (pisah koma)',
                  border: OutlineInputBorder(),
                  isDense: true,
                ),
                style: const TextStyle(fontSize: 12),
                onSubmitted: (v) => _updateConfig(_config.copyWith(pineDramaPackages: v)),
              ),
              const SizedBox(height: 10),
              Row(
                children: [
                  Expanded(
                    child: OutlinedButton(
                      onPressed: () {
                        _updateConfig(
                          _config.copyWith(
                            tiktokPackages: _tiktokPkgCtrl.text,
                            pineDramaPackages: _pinePkgCtrl.text,
                          ),
                        );
                        _showSnack('Package name disimpan.');
                      },
                      child: const Text('Simpan Package'),
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: OutlinedButton.icon(
                      onPressed: _handleInspectScreen,
                      icon: const Icon(Icons.radar_rounded, size: 18),
                      label: const Text('Tes Deteksi'),
                    ),
                  ),
                ],
              ),
              if (_inspectSummary != null) ...[
                const SizedBox(height: 10),
                Container(
                  width: double.infinity,
                  padding: const EdgeInsets.all(10),
                  decoration: BoxDecoration(
                    color: const Color(0xFF0F172A),
                    borderRadius: BorderRadius.circular(10),
                  ),
                  child: Text(
                    _inspectSummary!,
                    style: const TextStyle(fontFamily: 'monospace', fontSize: 11, color: Colors.white70),
                  ),
                ),
              ],
            ],
          ],
        ),
      ),
    );
  }

  Widget _buildLogCard() {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Text(
              'Log Aktivitas',
              style: TextStyle(fontWeight: FontWeight.w700, fontSize: 14),
            ),
            const SizedBox(height: 8),
            if (_state.logs.isEmpty)
              const Text(
                'Belum ada aktivitas.',
                style: TextStyle(color: Colors.white54, fontSize: 12),
              )
            else
              Column(
                children: _state.logs.take(15).map((entry) {
                  final color = switch (entry.level) {
                    'error' => const Color(0xFFFCA5A5),
                    'warn' => const Color(0xFFFCD34D),
                    _ => Colors.white70,
                  };
                  return Padding(
                    padding: const EdgeInsets.symmetric(vertical: 2.5),
                    child: Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          entry.timestamp,
                          style: const TextStyle(
                            fontFamily: 'monospace',
                            fontSize: 11,
                            color: Colors.white38,
                          ),
                        ),
                        const SizedBox(width: 8),
                        Expanded(
                          child: Text(
                            entry.message,
                            style: TextStyle(fontSize: 12, color: color),
                          ),
                        ),
                      ],
                    ),
                  );
                }).toList(),
              ),
          ],
        ),
      ),
    );
  }
}
