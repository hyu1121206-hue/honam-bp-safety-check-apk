// v1.2.34 홈 화면 아이콘 미확인 알림 배지 — Android 공용 규칙 단위 테스트 (BadgeRules.kt)
//
// 컴파일·실행 예(저장소 루트):
//   KC=/workspace/.gradle-home/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-compiler-embeddable/2.0.21/.../kotlin-compiler-embeddable-2.0.21.jar
//   STD=/workspace/.gradle-home/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.0.21/.../kotlin-stdlib-2.0.21.jar
//   java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -cp "$STD" -d /tmp/k1234 \
//        app/src/main/java/com/namwon/safetycheck/data/BadgeRules.kt tools/test_v1234_badge.kt
//   java -cp "/tmp/k1234:$STD" Test_v1234_badgeKt
import com.namwon.safetycheck.data.BadgeRules

var passCount = 0
var failCount = 0
fun check(name: String, cond: Boolean, extra: String = "") {
    if (cond) { passCount++; println("[PASS] $name") }
    else { failCount++; println("[FAIL] $name ${if (extra.isNotEmpty()) "— $extra" else ""}") }
}

fun main() {
    // ---- 1) normalize ----
    check("normalize 음수 → 0", BadgeRules.normalize(-1) == 0 && BadgeRules.normalize(-999) == 0)
    check("normalize 0 → 0", BadgeRules.normalize(0) == 0)
    check("normalize 1..999 유지", BadgeRules.normalize(1) == 1 && BadgeRules.normalize(7) == 7 && BadgeRules.normalize(999) == 999)
    check("normalize 999 상한", BadgeRules.normalize(1000) == 999 && BadgeRules.normalize(Int.MAX_VALUE) == 999)

    // ---- 2) nextUnread: 알림 1건 발행 시 +1 ----
    check("nextUnread 0 → 1", BadgeRules.nextUnread(0) == 1)
    check("nextUnread 1 → 2", BadgeRules.nextUnread(1) == 2)
    check("nextUnread 7 → 8", BadgeRules.nextUnread(7) == 8)
    check("nextUnread 998 → 999", BadgeRules.nextUnread(998) == 999)
    check("nextUnread 999 상한 유지", BadgeRules.nextUnread(999) == 999)
    check("nextUnread 음수 → 1", BadgeRules.nextUnread(-5) == 1)

    // ---- 3) reconcileStored: 앱 복귀 시 활성 알림 기준 재동기화 ----
    check("reconcile 활성 0건 → 0 (배지 해제)", BadgeRules.reconcileStored(5, 0) == 0)
    check("reconcile 활성 0 · 저장 0 → 0", BadgeRules.reconcileStored(0, 0) == 0)
    check("reconcile 저장 0 · 활성 3건 → 3 보정", BadgeRules.reconcileStored(0, 3) == 3)
    check("reconcile 저장 4 · 활성 2건 → 2 (v1.2.35 활성 수 동기화)", BadgeRules.reconcileStored(4, 2) == 2)
    check("reconcile 저장 2 · 활성 5건 → 5 (v1.2.35 활성 수 동기화)", BadgeRules.reconcileStored(2, 5) == 5)
    check("reconcile 음수 저장 · 활성 2 → 2", BadgeRules.reconcileStored(-1, 2) == 2)
    check("reconcile 활성 1500 상한 → 999", BadgeRules.reconcileStored(0, 1500) == 999)

    // ---- 4) vehicleUnreadCount: 차량 배지 산정 ----
    check("차량: 긴급0 미제출0 다짐없음 → 0", BadgeRules.vehicleUnreadCount(0, 0, false) == 0)
    check("차량: 다짐 미제출만 → 1", BadgeRules.vehicleUnreadCount(0, 0, true) == 1)
    check("차량: 긴급 1 + 미제출 1 + 다짐 → 3", BadgeRules.vehicleUnreadCount(1, 1, true) == 3)
    check("차량: 긴급 2 + 미제출 3 → 5", BadgeRules.vehicleUnreadCount(2, 3, false) == 5)
    check("차량: 상한 999", BadgeRules.vehicleUnreadCount(2000, 5, true) == 999)

    // ---- 5) 상수 ----
    check("MAX_COUNT = 999", BadgeRules.MAX_COUNT == 999)

    println("\n${passCount}/${passCount + failCount} PASS")
    if (failCount > 0) kotlin.system.exitProcess(1)
}
