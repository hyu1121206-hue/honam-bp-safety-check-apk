// v1.2.35 Android 배지 카운트 과대 누적 보정 · 날짜 파싱 방어 — 공용 규칙 단위 테스트
import com.namwon.safetycheck.data.BadgeRules
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

var passCount = 0
var failCount = 0
fun check(name: String, cond: Boolean, extra: String = "") {
    if (cond) { passCount++; println("[PASS] $name") }
    else { failCount++; println("[FAIL] $name ${if (extra.isNotEmpty()) "— $extra" else ""}") }
}

fun safeDateToUtcMillis(date: String): Long =
    runCatching { LocalDate.parse(date) }.getOrElse { LocalDate.now(ZoneId.of("Asia/Seoul")) }
        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun main() {
    // 1) reconcileStored: 실제 활성 알림 수와 정확히 동기화
    check("reconcile 활성 0 → 0", BadgeRules.reconcileStored(7, 0) == 0)
    check("reconcile 저장 4 · 활성 2 → 2", BadgeRules.reconcileStored(4, 2) == 2)
    check("reconcile 저장 2 · 활성 5 → 5", BadgeRules.reconcileStored(2, 5) == 5)
    check("reconcile 저장 0 · 활성 3 → 3", BadgeRules.reconcileStored(0, 3) == 3)
    check("reconcile 상한 999", BadgeRules.reconcileStored(999, 1500) == 999)
    check("reconcile 음수 활성 → 0", BadgeRules.reconcileStored(2, -1) == 0)

    // 2) nextUnreadForPost: 교체(replace)에는 누적 +1 하지 않음
    check("새 알림 0 → 1", BadgeRules.nextUnreadForPost(0, false) == 1)
    check("새 알림 2 → 3", BadgeRules.nextUnreadForPost(2, false) == 3)
    check("교체 1 → 1 유지", BadgeRules.nextUnreadForPost(1, true) == 1)
    check("교체 4 → 4 유지", BadgeRules.nextUnreadForPost(4, true) == 4)
    check("교체 & 저장 0 → 최소 1", BadgeRules.nextUnreadForPost(0, true) == 1)
    check("교체 999 유지", BadgeRules.nextUnreadForPost(999, true) == 999)
    check("새 알림 999 상한", BadgeRules.nextUnreadForPost(999, false) == 999)

    // 3) 재알림 시나리오: 같은 ID 교체 6회 → 카운트 1 유지, 복귀 시 활성 1건 → 1
    var count = 0
    repeat(6) { count = BadgeRules.nextUnreadForPost(count, it > 0) }
    check("같은 알림 6회 교체 → 1 (과대 누적 0)", count == 1)
    check("복귀 시 활성 1건 → 1", BadgeRules.reconcileStored(count, 1) == 1)
    check("사용자가 알림 지움 → 활성 0 → 0", BadgeRules.reconcileStored(count, 0) == 0)

    // 4) 서로 다른 알림 3건 → 3, 그중 1건만 남음 → 1
    var c2 = 0
    c2 = BadgeRules.nextUnreadForPost(c2, false)
    c2 = BadgeRules.nextUnreadForPost(c2, false)
    c2 = BadgeRules.nextUnreadForPost(c2, false)
    check("새 알림 3건 → 3", c2 == 3)
    check("복귀 시 활성 1건 → 1", BadgeRules.reconcileStored(c2, 1) == 1)

    // 5) 날짜 파싱 방어: 잘못된 날짜도 크래시 없이 오늘(KST)로 대체
    val bad = runCatching { safeDateToUtcMillis("2027-13-99") }.getOrNull()
    val empty = runCatching { safeDateToUtcMillis("") }.getOrNull()
    val garbage = runCatching { safeDateToUtcMillis("not-a-date") }.getOrNull()
    val todayUtc = LocalDate.now(ZoneId.of("Asia/Seoul")).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    check("잘못된 날짜 → 크래시 없음", bad != null && empty != null && garbage != null)
    check("잘못된 날짜 → 오늘(KST) UTC 자정", bad == todayUtc && empty == todayUtc && garbage == todayUtc)
    val good = safeDateToUtcMillis("2027-01-02")
    check("정상 날짜 파싱 유지", good == LocalDate.parse("2027-01-02").atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())

    println("\n${passCount}/${passCount + failCount} PASS")
    if (failCount > 0) kotlin.system.exitProcess(1)
}
