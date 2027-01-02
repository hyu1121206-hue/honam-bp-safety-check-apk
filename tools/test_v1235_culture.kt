// v1.2.35 Android 오늘의 안전문화 · 접힘 카드 회차 표시 · CSV 근무구분 — 공용 규칙 단위 테스트 (SafetyCulture.kt)
import com.namwon.safetycheck.data.SafetyCulture
import com.namwon.safetycheck.data.CheckSubmission
import com.namwon.safetycheck.data.DailySchedule
import com.namwon.safetycheck.data.SafetyRound
import java.time.OffsetDateTime
import java.time.ZoneOffset

var passCount = 0
var failCount = 0
fun check(name: String, cond: Boolean, extra: String = "") {
    if (cond) { passCount++; println("[PASS] $name") }
    else { failCount++; println("[FAIL] $name ${if (extra.isNotEmpty()) "— $extra" else ""}") }
}
fun kstMs(text: String): Long = OffsetDateTime.parse(text + "+09:00").toInstant().toEpochMilli()

fun sched(time: String, status: String) = DailySchedule(
    id = "s_$time", branchId = "b1", date = "2027-01-02", time = time, mode = "manual",
    safetyMessages = listOf("문구"), status = status, sentAt = null,
)
fun sub(time: String, submittedAt: Long) = CheckSubmission(
    id = "sub_$time", branchId = "b1", vehicleId = "v1", callsign = "592호", driverName = null,
    date = "2027-01-02", checkedItemIds = emptyList(), checkedItems = emptyList(), memo = "",
    safetyMessages = listOf("문구"), checkedMessageIndices = listOf(0), safetyMessageChecked = true,
    confirmText = "확인완료", scheduledTime = time, scheduleId = "s_$time", submittedAt = submittedAt,
    weather = "", photoBase64 = null, workerName = "홍길동",
)
fun round(time: String, status: String, submitted: Boolean): SafetyRound = SafetyRound(
    schedule = sched(time, status),
    submission = if (submitted) sub(time, kstMs("2027-01-02T$time:00")) else null,
    docId = "doc_$time", messages = listOf("문구"), isLegacySlot = false,
)

fun main() {
    // 1) 작성 시간 안내
    check("주간 작성 시간 07:00 ~ 10:00", SafetyCulture.PLEDGE_WINDOW_DAY == "07:00 ~ 10:00")
    check("야간 작성 시간 19:00 ~ 21:00", SafetyCulture.PLEDGE_WINDOW_NIGHT == "19:00 ~ 21:00")

    // 2) 이달 정기점검 (KST)
    val jan2 = kstMs("2027-01-02T08:00:00")
    val jan20 = kstMs("2027-01-20T08:00:00")
    val feb10 = kstMs("2027-02-10T08:00:00")
    val apr3 = kstMs("2027-04-03T08:00:00")
    check("1월 2일 → 소화기·사다리", SafetyCulture.monthlyInspectionItems(jan2).map { it.key } == listOf("extinguisher", "ladder"))
    check("1월 20일 → 소화기·블랙박스", SafetyCulture.monthlyInspectionItems(jan20).map { it.key } == listOf("extinguisher", "blackbox"))
    check("2월 10일 → 사다리 상시", SafetyCulture.monthlyInspectionItems(feb10).map { it.key } == listOf("ladder"))
    check("4월 3일 → 소화기", SafetyCulture.monthlyInspectionItems(apr3).map { it.key } == listOf("extinguisher"))
    check("이달 정기점검 라벨", SafetyCulture.monthlyInspectionLabel(jan2).contains("소화기 점검") && SafetyCulture.monthlyInspectionLabel(jan20).contains("블랙박스 점검"))

    // 3) 슬로건 — 하루 고정
    check("슬로건 하루 고정", SafetyCulture.sloganFor(jan2) == SafetyCulture.sloganFor(kstMs("2027-01-02T23:50:00")))
    check("슬로건 다음 날 바뀜", SafetyCulture.sloganFor(jan2) != SafetyCulture.sloganFor(kstMs("2027-01-03T08:00:00")))
    check("슬로건 배열 포함", SafetyCulture.SLOGANS.contains(SafetyCulture.sloganFor(jan2)) && SafetyCulture.SLOGANS.size >= 10)

    // 4) CSV 근무구분
    check("shift=day → 주간", SafetyCulture.dutyShiftLabel(shift = "day") == "주간")
    check("shift=night → 야간", SafetyCulture.dutyShiftLabel(shift = "night") == "야간")
    check("shift 한글 그대로", SafetyCulture.dutyShiftLabel(shift = "주간") == "주간" && SafetyCulture.dutyShiftLabel(shift = "야간") == "야간")
    check("07:00 → 주간", SafetyCulture.dutyShiftLabel(time = "07:00") == "주간")
    check("18:59 → 주간", SafetyCulture.dutyShiftLabel(time = "18:59") == "주간")
    check("19:00 → 야간", SafetyCulture.dutyShiftLabel(time = "19:00") == "야간")
    check("06:59 → 야간", SafetyCulture.dutyShiftLabel(time = "06:59") == "야간")
    check("시각 없으면 제출 시각 기준", SafetyCulture.dutyShiftLabel(submittedAtMs = kstMs("2027-01-02T20:10:00")) == "야간" && SafetyCulture.dutyShiftLabel(submittedAtMs = kstMs("2027-01-02T08:10:00")) == "주간")
    check("shift가 시각보다 우선", SafetyCulture.dutyShiftLabel(shift = "night", time = "09:00") == "야간")
    check("정보 없음 → 빈 문자열", SafetyCulture.dutyShiftLabel() == "")

    // 5) 접힘 카드 회차 표시
    check("발송 1개 제출 → 01:00 ✓", SafetyCulture.collapsedRoundMarks(listOf(round("01:00", "sent", true))).map { it.text } == listOf("01:00 ✓"))
    check("발송 2개 → 01:00 ✓ · 06:00 ✕", SafetyCulture.collapsedRoundMarks(listOf(round("01:00", "sent", true), round("06:00", "sent", false))).map { it.text } == listOf("01:00 ✓", "06:00 ✕"))
    check("미제출 tone=miss", SafetyCulture.collapsedRoundMarks(listOf(round("06:00", "sent", false))).first().tone == "miss")
    check("발송 3개 전부 완료 → 3/3 ✓", SafetyCulture.collapsedRoundMarks(listOf(round("01:00", "sent", true), round("06:00", "sent", true), round("14:00", "sent", true))).map { it.text } == listOf("3/3 ✓"))
    check("발송 3개 1개 미제출 → 2/3 (06:00 미)", SafetyCulture.collapsedRoundMarks(listOf(round("01:00", "sent", true), round("06:00", "sent", false), round("14:00", "sent", true))).map { it.text } == listOf("2/3 (06:00 미)"))
    check("발송 4개 3개 미제출 → 최대 2개 + 외 1건", SafetyCulture.collapsedRoundMarks(listOf(round("01:00", "sent", false), round("06:00", "sent", false), round("14:00", "sent", false), round("18:00", "sent", true))).map { it.text } == listOf("1/4 (01:00, 06:00 미 외 1건)"))
    check("예약 예정 → 22:00 예정 (sched)", SafetyCulture.collapsedRoundMarks(listOf(round("22:00", "scheduled", false))).map { it.text to it.tone } == listOf("22:00 예정" to "sched"))
    check("발송 + 예약 함께", SafetyCulture.collapsedRoundMarks(listOf(round("01:00", "sent", true), round("06:00", "sent", false), round("22:00", "scheduled", false))).joinToString(" · ") { it.text } == "01:00 ✓ · 06:00 ✕ · 22:00 예정")
    check("회차 없음 → 빈 목록", SafetyCulture.collapsedRoundMarks(emptyList()).isEmpty())

    // 6) 색깔 점
    check("점 초록(완료)", SafetyCulture.dotToneOf("제출 완료") == "green")
    check("점 빨강(미제출)", SafetyCulture.dotToneOf("미제출 1회") == "red" && SafetyCulture.dotToneOf("발송 놓침") == "red")
    check("점 주황(예정)", SafetyCulture.dotToneOf("발송 전") == "gray" && SafetyCulture.dotToneOf("알림 예정") == "orange" && SafetyCulture.dotToneOf("완료 1/2") == "orange")

    println("\n${passCount}/${passCount + failCount} PASS")
    if (failCount > 0) kotlin.system.exitProcess(1)
}
