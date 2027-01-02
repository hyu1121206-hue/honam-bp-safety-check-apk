// v1.2.36 Android 공용 규칙 단위 테스트 — 교대 기준 배지 리셋(07/19시) · 소화기 1~10일 팝업/배지 ·
// 정기점검 순서(사다리→블랙박스→소화기) · 확정 기준 문구 · 안전의식 문구 · QueryCache TTL

import java.time.OffsetDateTime
import com.namwon.safetycheck.data.*
import kotlinx.coroutines.runBlocking

var passCount = 0
var failCount = 0
fun check(name: String, cond: Boolean, extra: String = "") {
    if (cond) { passCount++; println("[PASS] $name") }
    else { failCount++; println("[FAIL] $name ${if (extra.isNotEmpty()) "— $extra" else ""}") }
}
fun kstMs(text: String): Long = OffsetDateTime.parse(text + "+09:00").toInstant().toEpochMilli()
fun sched(date: String, time: String, status: String) = DailySchedule(
    id = "s_$time", branchId = "b1", date = date, time = time, mode = "manual",
    safetyMessages = listOf("문구"), status = status, sentAt = null,
)
fun fakeSub() = CheckSubmission(
    id = "sub", branchId = "b1", vehicleId = "v1", callsign = "590호", driverName = null,
    date = "2027-01-02", checkedItemIds = emptyList(), checkedItems = emptyList(), memo = "",
    safetyMessages = listOf("문구"), checkedMessageIndices = listOf(0), safetyMessageChecked = true,
    confirmText = "확인완료", scheduledTime = "08:00", scheduleId = "s_08:00", submittedAt = 1L,
    weather = "", photoBase64 = null, workerName = "홍길동",
)
fun round(date: String, time: String, status: String, submitted: Boolean = false) = SafetyRound(
    schedule = sched(date, time, status),
    submission = if (submitted) fakeSub() else null,
    docId = "doc_$time", messages = listOf("문구"), isLegacySlot = false,
)
fun daily(date: String, time: String, status: String) = sched(date, time, status)
fun insp(type: String, vehicleId: String) = MonthlyInspection(
    id = "i_${type}_$vehicleId", type = type, branchId = "b1", vehicleId = vehicleId, month = "2027-01", quarter = "2027-Q1",
)

fun main() = runBlocking {
    /* ---------- 1) 교대 시간 기준 배지 ---------- */
    val dayW = BadgeRules.shiftWindowFor("2027-01-02", "08:00")
    check("주간(08:00) 창 = 07:00~19:00", dayW != null && dayW.shift == "day" && dayW.startMs == kstMs("2027-01-02T07:00:00") && dayW.endMs == kstMs("2027-01-02T19:00:00"))
    check("18:59 주간", BadgeRules.shiftWindowFor("2027-01-02", "18:59")?.shift == "day")
    check("19:00 야간(19:00~익일 07:00)", BadgeRules.shiftWindowFor("2027-01-02", "19:00")?.endMs == kstMs("2027-01-03T07:00:00"))
    val nightW = BadgeRules.shiftWindowFor("2027-01-02", "05:00")
    check("05:00 새벽 → 전날 19:00~당일 07:00 야간", nightW != null && nightW.shift == "night" && nightW.startMs == kstMs("2027-01-01T19:00:00") && nightW.endMs == kstMs("2027-01-02T07:00:00"))
    val dayRound = round("2027-01-02", "08:00", "sent")
    val nightRound = round("2027-01-02", "05:00", "sent")
    val doneRound = round("2027-01-02", "08:00", "sent", submitted = true)
    check("주간 근무 중(10:00) → 주간 미제출만 카운트(야간 05:00은 07:00 리셋)", BadgeRules.countBadgeUnsubmittedRounds(listOf(dayRound, nightRound, doneRound), kstMs("2027-01-02T10:00:00"), "2027-01-02") == 1)
    check("주간 미제출도 19:00 교대 후 배지 리셋", BadgeRules.countBadgeUnsubmittedRounds(listOf(dayRound), kstMs("2027-01-02T19:00:00"), "2027-01-02") == 0)
    check("야간 05:00 회차는 06:59까지 포함·07:00 리셋", BadgeRules.isRoundBadgeActive(kstMs("2027-01-02T06:59:00"), "2027-01-02", "05:00") && !BadgeRules.isRoundBadgeActive(kstMs("2027-01-02T07:00:00"), "2027-01-02", "05:00"))
    check("야간 20:00 알림은 19:00~익일 07:00 포함", BadgeRules.isRoundBadgeActive(kstMs("2027-01-02T23:00:00"), "2027-01-02", "20:00") && BadgeRules.isRoundBadgeActive(kstMs("2027-01-03T06:59:00"), "2027-01-02", "20:00") && !BadgeRules.isRoundBadgeActive(kstMs("2027-01-03T07:00:00"), "2027-01-02", "20:00"))
    check("예정 회차(22:00)는 12:00엔 카운트 0", BadgeRules.countBadgeUnsubmittedRounds(listOf(round("2027-01-02", "22:00", "scheduled")), kstMs("2027-01-02T12:00:00"), "2027-01-02") == 0)

    /* ---------- 2) 정기점검 순서 · 팝업 1~10일 · 배지 ---------- */
    check("INSPECTION_TYPES 순서 = 사다리→블랙박스→소화기", INSPECTION_TYPES.map { it.key }.joinToString(",") == "ladder,blackbox,extinguisher")
    val jan1 = java.time.LocalDate.of(2027, 1, 1)
    val jan5 = java.time.LocalDate.of(2027, 1, 5)
    val jan10 = java.time.LocalDate.of(2027, 1, 10)
    val jan11 = java.time.LocalDate.of(2027, 1, 11)
    val feb5 = java.time.LocalDate.of(2027, 2, 5)
    check("소화기 팝업 = 1·4·7·10월 1~10일", InspectionPeriod.isExtinguisherPopupDay(jan1) && InspectionPeriod.isExtinguisherPopupDay(jan10) && !InspectionPeriod.isExtinguisherPopupDay(jan11) && !InspectionPeriod.isExtinguisherPopupDay(feb5))
    check("통합 팝업 = 1~2일 · 15일~말일 · 분기월 1~10일", InspectionPeriod.isMonthlyInspectionPopupDay(java.time.LocalDate.of(2027, 1, 2)) && InspectionPeriod.isMonthlyInspectionPopupDay(jan5) && InspectionPeriod.isMonthlyInspectionPopupDay(java.time.LocalDate.of(2027, 1, 15)) && !InspectionPeriod.isMonthlyInspectionPopupDay(jan11) && !InspectionPeriod.isMonthlyInspectionPopupDay(feb5))
    val pp1 = emptyList<MonthlyInspection>().pendingMonthlyInspectionTypes(jan5)
    check("1월 5일 미제출 팝업 → 소화기만", pp1.joinToString(",") == "extinguisher")
    val pp2 = emptyList<MonthlyInspection>().pendingMonthlyInspectionTypes(java.time.LocalDate.of(2027, 1, 20))
    check("1월 20일 미제출 팝업 → 블랙박스만", pp2.joinToString(",") == "blackbox")
    val pp3 = emptyList<MonthlyInspection>().pendingMonthlyInspectionTypes(java.time.LocalDate.of(2027, 1, 2))
    check("1월 2일 미제출 팝업 순서 → 사다리→소화기", pp3.joinToString(",") == "ladder,extinguisher")
    check("소화기 기준 문구 확정", SafetyCulture.INSPECTION_RULE_TEXT["ladder"] == "월 1회" && SafetyCulture.INSPECTION_RULE_TEXT["blackbox"]!!.startsWith("월 1회") && SafetyCulture.INSPECTION_RULE_TEXT["extinguisher"]!!.startsWith("분기 점검 (1·4·7·10월)"))
    check("안전의식 문구 정확", SafetyCulture.AWARENESS_TEXT == "오늘의 안전확인은 꼼꼼히! 규칙적으로 수시로 안전앱을 확인하고 안전의식을 기억해 주세요.")

    val jan5Ms = kstMs("2027-01-05T10:00:00")
    val jan20Ms = kstMs("2027-01-20T10:00:00")
    check("배지 대상 종류 — 1월 5일 소화기", BadgeRules.dueInspectionBadgeKinds(jan5Ms).joinToString(",") == "extinguisher")
    check("배지 대상 종류 — 1월 20일 블랙박스", BadgeRules.dueInspectionBadgeKinds(jan20Ms).joinToString(",") == "blackbox")
    check("소화기 미제출 +1 · 업로드 즉시 0", BadgeRules.countPendingInspectionBadges(emptyList(), jan5Ms) == 1 && BadgeRules.countPendingInspectionBadges(listOf(insp("extinguisher", "v1")), jan5Ms) == 0)
    check("관리자 범위 — 미제출 차량 1대라도 있으면 종류당 +1", BadgeRules.countPendingInspectionBadgesForVehicles(listOf(insp("extinguisher", "v1")), listOf(Vehicle(id = "v1", branchId = "b1", callsign = "590호"), Vehicle(id = "v2", branchId = "b1", callsign = "591호")), jan5Ms) == 1 && BadgeRules.countPendingInspectionBadgesForVehicles(listOf(insp("extinguisher", "v1"), insp("extinguisher", "v2")), listOf(Vehicle(id = "v1", branchId = "b1", callsign = "590호"), Vehicle(id = "v2", branchId = "b1", callsign = "591호")), jan5Ms) == 0)
    check("vehicleUnreadCount 에 정기점검 배지 반영", BadgeRules.vehicleUnreadCount(1, 1, true, 2) == 5)

    /* ---------- 3) QueryCache TTL ---------- */
    QueryCache.resetForTest()
    var now = 1_000_000L
    QueryCache.nowProvider = { now }
    var loads = 0
    val loader: suspend () -> List<String> = { loads += 1; listOf("a") }
    val r1 = QueryCache.getOrLoad("k1") { loader() }
    val r2 = QueryCache.getOrLoad("k1") { loader() }
    check("QueryCache 같은 키 2회 → loader 1회(추가 읽기 0)", loads == 1 && r1 == r2)
    check("QueryCache 기본 TTL 3분", QueryCache.DEFAULT_TTL_MS == 180_000L)
    now += 179_000
    QueryCache.getOrLoad("k1") { loader() }
    check("QueryCache TTL 직전(179초) 재사용", loads == 1)
    now += 2_000
    QueryCache.getOrLoad("k1") { loader() }
    check("QueryCache TTL 경과(181초) 재조회", loads == 2)
    QueryCache.put("subs:branch:b1:2027-01-02", emptyList<String>())
    QueryCache.put("subs:branch:b1:2027-01-03", emptyList<String>())
    QueryCache.invalidate("subs:branch:b1:2027-01-02")
    check("QueryCache prefix 무효화", QueryCache.keys().contains("subs:branch:b1:2027-01-03") && !QueryCache.keys().contains("subs:branch:b1:2027-01-02"))
    QueryCache.clear()
    check("QueryCache clear 전체 비움", QueryCache.size() == 0)
    QueryCache.resetForTest()

    /* ---------- 4) 관리자 답변 모델 기본값 ---------- */
    val inspBase = insp("ladder", "v1")
    check("MonthlyInspection adminReply 기본값 빈 문자열·0", inspBase.adminReply == "" && inspBase.adminReplyBy == "" && inspBase.adminReplyAtMs == 0L)

    println("\n${passCount}/${passCount + failCount} PASS")
    if (failCount > 0) kotlin.system.exitProcess(1)
}
