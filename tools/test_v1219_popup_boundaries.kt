// 호남안전ON v1.2.19 — Android(Models.kt) 정기점검 미제출 자동 팝업 날짜 경계 단위 테스트
//   컴파일·실행 방법은 도구 스크립트(아래 주석) 참고:
//   kotlinc(embeddable) 로 app/build/tmp/kotlin-classes/release 를 classpath 에 두고 컴파일 후 실행합니다.
//   규칙(웹 pendingMonthlyInspectionTypes 와 동일):
//     - 매월 1~2일: 사다리(매월) + 차량용 소화기(1·4·7·10월 · 해당 분기)
//     - 매월 15일~말일: 블랙박스(해당 월) · 안내 문구 BLACKBOX_POPUP_NOTICE
//     - 3~14일: 팝업 없음 · 이미 제출한 항목 제외
import com.namwon.safetycheck.data.InspectionPeriod
import com.namwon.safetycheck.data.MonthlyInspection
import com.namwon.safetycheck.data.BLACKBOX_POPUP_NOTICE
import com.namwon.safetycheck.data.pendingMonthlyInspectionTypes
import java.time.LocalDate

fun insp(type: String, month: String = "", quarter: String = ""): MonthlyInspection =
    MonthlyInspection(id = "t", type = type, branchId = "b", vehicleId = "v", month = month, quarter = quarter)

fun main() {
    var fail = 0
    data class Case(
        val label: String, val date: LocalDate,
        val popupDay: Boolean, val bbDay: Boolean,
        val list: List<MonthlyInspection>, val want: List<String>,
    )

    val cases = listOf(
        Case("2027-01-01 (미제출)", LocalDate.of(2027, 1, 1), true, false, emptyList(), listOf("ladder", "extinguisher")),
        Case("2027-01-01 (블랙박스 미리 제출)", LocalDate.of(2027, 1, 1), true, false, listOf(insp("blackbox", month = "2027-01")), listOf("ladder", "extinguisher")),
        Case("2027-01-02", LocalDate.of(2027, 1, 2), true, false, emptyList(), listOf("ladder", "extinguisher")),
        Case("2027-01-03", LocalDate.of(2027, 1, 3), false, false, emptyList(), emptyList()),
        Case("2027-01-14", LocalDate.of(2027, 1, 14), false, false, emptyList(), emptyList()),
        Case("2027-01-15", LocalDate.of(2027, 1, 15), true, true, emptyList(), listOf("blackbox")),
        Case("2027-01-20", LocalDate.of(2027, 1, 20), true, true, emptyList(), listOf("blackbox")),
        Case("2027-01-31", LocalDate.of(2027, 1, 31), true, true, emptyList(), listOf("blackbox")),
        Case("2027-01-15 (블랙박스 제출 완료)", LocalDate.of(2027, 1, 15), true, true, listOf(insp("blackbox", month = "2027-01")), emptyList()),
        Case("2027-01-15 (사다리·소화기만 제출)", LocalDate.of(2027, 1, 15), true, true, listOf(insp("ladder", month = "2027-01"), insp("extinguisher", quarter = "2027-Q1")), listOf("blackbox")),
        Case("2027-02-01 (비분기월)", LocalDate.of(2027, 2, 1), true, false, emptyList(), listOf("ladder")),
        Case("2027-02-15 (비분기월)", LocalDate.of(2027, 2, 15), true, true, emptyList(), listOf("blackbox")),
        Case("2027-02-28", LocalDate.of(2027, 2, 28), true, true, emptyList(), listOf("blackbox")),
        Case("2027-04-01 (분기월)", LocalDate.of(2027, 4, 1), true, false, emptyList(), listOf("ladder", "extinguisher")),
        Case("2027-04-15 (분기월)", LocalDate.of(2027, 4, 15), true, true, emptyList(), listOf("blackbox")),
        Case("2027-10-02 (분기월)", LocalDate.of(2027, 10, 2), true, false, emptyList(), listOf("ladder", "extinguisher")),
        Case("2027-12-31 (블랙박스 제출 완료)", LocalDate.of(2027, 12, 31), true, true, listOf(insp("blackbox", month = "2027-12")), emptyList()),
        Case("2027-01-01 (전달 블랙박스는 이번 달 아님)", LocalDate.of(2027, 1, 1), true, false, listOf(insp("blackbox", month = "2026-12")), listOf("ladder", "extinguisher")),
        Case("2027-01-15 (전달 블랙박스는 이번 달 아님)", LocalDate.of(2027, 1, 15), true, true, listOf(insp("blackbox", month = "2026-12")), listOf("blackbox")),
    )

    for (c in cases) {
        val popupDay = InspectionPeriod.isMonthlyInspectionPopupDay(c.date)
        val bbDay = InspectionPeriod.isBlackboxPopupDay(c.date)
        val got = c.list.pendingMonthlyInspectionTypes(c.date)
        val ok = popupDay == c.popupDay && bbDay == c.bbDay && got == c.want
        if (!ok) fail += 1
        println("${if (ok) "PASS" else "FAIL"} | ${c.label} | popupDay=$popupDay bbDay=$bbDay pending=${got} (want ${c.want})")
    }

    val noticeOk = BLACKBOX_POPUP_NOTICE == "펌웨어 업데이트 확인 후 등록해 주세요 (이상 시 언제든 미리 등록 가능)"
    if (!noticeOk) fail += 1
    println("${if (noticeOk) "PASS" else "FAIL"} | BLACKBOX_POPUP_NOTICE = \"$BLACKBOX_POPUP_NOTICE\"")

    println(if (fail == 0) "ALL PASS (v1.2.19 Android popup boundary tests)" else "FAILED $fail")
    if (fail != 0) kotlin.system.exitProcess(1)
}
