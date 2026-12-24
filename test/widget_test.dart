import 'package:flutter_test/flutter_test.dart';
import 'package:reward_automator/main.dart';
import 'package:reward_automator/models/automation_models.dart';

void main() {
  test('AutomationConfig round-trips through map with defaults', () {
    const cfg = AutomationConfig();
    final map = cfg.toMap();
    final restored = AutomationConfig.fromMap(map);

    expect(restored.tiktokAdSeconds, 15);
    expect(restored.pineDramaAdSeconds, 30);
    expect(restored.midAdLockSeconds, 5);
    expect(restored.searchTargetCount, 100);
    expect(restored.searchWaitSeconds, 2);
    expect(restored.searchBufferSeconds, 0.0);
    expect(restored.pineDramaPackages, contains('com.ss.android.ttmd.video'));
  });

  testWidgets('RewardAutomatorApp renders dashboard shell', (tester) async {
    await tester.pumpWidget(const RewardAutomatorApp());
    expect(find.text('Reward Assist'), findsOneWidget);
  });
}
