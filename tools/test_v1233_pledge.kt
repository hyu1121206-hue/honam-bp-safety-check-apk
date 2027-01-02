// v1.2.33 오늘안전다짐 Android 공용 규칙 단위 테스트 (SafetyPledgeRules.kt)
//  - 웹앱 v1.2.32 tools/test_v1232_pledge.mjs 와 같은 경계값을 Kotlin 규칙으로 검증
//  - 교대 판정(KST) 경계: 06:59 · 07:00 · 10:00 · 10:01 · 18:59 · 19:00 · 21:00 · 21:01 · 00:00
//  - 검증 규칙: 11자/12자/특수문자/반복/1자 이름 · 결정적 문서 ID · CSV(UTF-8 BOM·헤더·미작성) · 파싱·요약
//
// 컴파일·실행 예(저장소 루트):
//   KC=/workspace/.gradle-home/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-compiler-embeddable/2.0.21/79346ed53db48b18312a472602eb5c057070c54d/kotlin-compiler-embeddable-2.0.21.jar
//   STD=/workspace/.gradle-home/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.0.21/618b539767b4899b4660a83006e052b63f1db551/kotlin-stdlib-2.0.21.jar
//   java -cp "$KC" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -cp "$STD" -d /tmp/k1233 \
//        app/src/main/java/com/namwon/safetycheck/data/SafetyPledgeRules.kt tools/test_v1233_pledge.kt
//   java -cp "/tmp/k1233:$STD" Test_v1233_pledgeKt
import com.namwon.safetycheck.data.PledgeBranchRef
import com.namwon.safetycheck.data.PledgeVehicleRef
import com.namwon.safetycheck.data.SafetyPledge
import com.namwon.safetycheck.data.SafetyPledgeRules
import java.time.OffsetDateTime

var passCount = 0
var failCount = 0
fun check(name: String, cond: Boolean, extra: String = "") {
    if (cond) { passCount++; println("[PASS] $name") }
    else { failCount++; println("[FAIL] $name ${if (extra.isNotEmpty()) "— $extra" else ""}") }
}
fun kst(iso: String): Long = OffsetDateTime.parse(iso).toInstant().toEpochMilli()

fun main() {
    // ---- 1) 교대 시간/상태 (KST · 기기 시간대 무관) ----
    val cases = listOf(
        // [입력(KST ISO), 기대 shiftDate, 기대 shift, 기대 status]
        Triple("2027-01-02T06:59:00+09:00", Triple("2027-01-01", "night", "late"), ""),
        Triple("2027-01-02T00:00:00+09:00", Triple("2027-01-01", "night", "late"), ""),
        Triple("2027-01-02T03:30:00+09:00", Triple("2027-01-01", "night", "late"), ""),
        Triple("2027-01-02T07:00:00+09:00", Triple("2027-01-02", "day", "on_time"), ""),
        Triple("2027-01-02T08:15:00+09:00", Triple("2027-01-02", "day", "on_time"), ""),
        Triple("2027-01-02T10:00:00+09:00", Triple("2027-01-02", "day", "on_time"), ""),
        Triple("2027-01-02T10:00:59+09:00", Triple("2027-01-02", "day", "on_time"), ""),
        Triple("2027-01-02T10:01:00+09:00", Triple("2027-01-02", "day", "late"), ""),
        Triple("2027-01-02T12:00:00+09:00", Triple("2027-01-02", "day", "late"), ""),
        Triple("2027-01-02T18:59:00+09:00", Triple("2027-01-02", "day", "late"), ""),
        Triple("2027-01-02T19:00:00+09:00", Triple("2027-01-02", "night", "on_time"), ""),
        Triple("2027-01-02T19:00:01+09:00", Triple("2027-01-02", "night", "on_time"), ""),
        Triple("2027-01-02T21:00:00+09:00", Triple("2027-01-02", "night", "on_time"), ""),
        Triple("2027-01-02T21:01:00+09:00", Triple("2027-01-02", "night", "late"), ""),
        Triple("2027-01-02T23:59:00+09:00", Triple("2027-01-02", "night", "late"), ""),
    )
    for ((iso, exp, _) in cases) {
        val r = SafetyPledgeRules.roundAt(kst(iso))
        val (expDate, expShift, expStatus) = exp
        check(
            "$iso → ${r.shiftDate} ${r.shift} ${r.status}",
            r.shiftDate == expDate && r.shift == expShift && r.status == expStatus,
            "expected $expDate $expShift $expStatus",
        )
    }
    // 같은 순간을 UTC ISO 로도 확인 (KST 고정)
    run {
        val r1 = SafetyPledgeRules.roundAt(kst("2027-01-02T01:00:00Z")) // = KST 10:00 on_time
        check("UTC 01:00Z = KST 10:00 on_time", r1.shiftDate == "2027-01-02" && r1.shift == "day" && r1.status == "on_time")
        val r2 = SafetyPledgeRules.roundAt(kst("2027-01-02T01:01:00Z")) // = KST 10:01 late
        check("UTC 01:01Z = KST 10:01 late", r2.status == "late")
        val r3 = SafetyPledgeRules.roundAt(kst("2026-12-31T15:00:00Z")) // = 2027-01-01 00:00 KST → 2026-12-31 night late
        check("월 경계 자정: UTC 2026-12-31T15:00Z → 2026-12-31 night late", r3.shiftDate == "2026-12-31" && r3.shift == "night" && r3.status == "late")
        val r4 = SafetyPledgeRules.roundAt(kst("2027-01-01T00:00:00+09:00"))
        check("연초 자정: 2027-01-01 00:00 → 2026-12-31 night late", r4.shiftDate == "2026-12-31" && r4.shift == "night" && r4.status == "late")
    }
    val rr = SafetyPledgeRules.roundAt(kst("2027-01-02T20:00:00+09:00"))
    check("round 메타: 주간/야간 라벨·시간 범위·roundKey", rr.shiftLabel == "야간" && rr.shiftRange == "19:00~익일 06:59" && rr.onTimeRange == "19:00~21:00" && rr.roundKey == "2027-01-02_night" && !rr.late)
    check("prevDateStr 월초/연초", SafetyPledgeRules.prevDateStr("2027-01-01") == "2026-12-31" && SafetyPledgeRules.prevDateStr("2027-03-01") == "2027-02-28")
    check("prevDateStr 잘못된 입력은 빈 문자열", SafetyPledgeRules.prevDateStr("2027-1-1") == "" && SafetyPledgeRules.prevDateStr("") == "")
    check("kstClock HH:MM (KST)", SafetyPledgeRules.kstClock(kst("2027-01-02T08:05:00+09:00")) == "08:05" && SafetyPledgeRules.kstClock(0) == "")
    check("kstDateStr/kstMinutes (KST)", SafetyPledgeRules.kstDateStr(kst("2027-01-02T00:30:00+09:00")) == "2027-01-02" && SafetyPledgeRules.kstMinutes(kst("2027-01-02T00:30:00+09:00")) == 30)

    // ---- 2) 결정적 문서 ID ----
    check("docId = {branchId}_{vehicleId}_{shiftDate}_{shift}",
        SafetyPledgeRules.docId("zz_p1232_branch", "zz_p1232_v1", "2027-01-02", "night") == "zz_p1232_branch_zz_p1232_v1_2027-01-02_night")
    check("roundDocId", SafetyPledgeRules.roundDocId("b", "v", rr) == "b_v_2027-01-02_night")

    // ---- 3) 근무자 이름 검증 ----
    for (v in listOf("", "   ", "김", " 김 ", "12", "!", "가".repeat(21))) {
        check("이름 차단: ${"\"" + v.take(8) + "\""}", !SafetyPledgeRules.validateName(v).ok)
    }
    for (v in listOf("김민", " 홍길동 ", "김 민수", "홍길동", "Kim Min")) {
        check("이름 통과: ${"\"" + v + "\""}", SafetyPledgeRules.validateName(v).ok)
    }
    check("이름 앞뒤 공백 제거 저장", SafetyPledgeRules.validateName("  홍길동  ").value == "홍길동")
    check("이름 연속 공백 1칸 정리", SafetyPledgeRules.validateName("김  민수").value == "김 민수")

    // ---- 4) 다짐 문구 검증 (공백 제외 12자 이상 · 직접 타이핑) ----
    val textFail = listOf(
        "" to "빈 값",
        "안전운전 하겠습니다" to "짧은 문구(공백 제외 9자)",
        "가나다라마바사아자차카" to "11자",
        "가 나 다 라 마 바 사 아 자 차 카" to "공백 포함 11자(공백 제외)",
        "!!!!!!!!!!!!!!!!" to "특수문자만",
        "가가가가가가가가가가가가가" to "동일문자 반복",
        "가나가나가나가나가나가나가나" to "2글자 반복",
    )
    for ((v, why) in textFail) {
        val r = SafetyPledgeRules.validateText(v)
        check("문구 차단: $why (${"\"" + v + "\""})", !r.ok, r.message)
    }
    val textOk = listOf(
        "가나다라마바사아자차카타", // 정확히 12자
        "오늘도 안전하게 근무하겠습니다",
    ) + SafetyPledgeRules.EXAMPLES
    for (v in textOk) {
        val r = SafetyPledgeRules.validateText(v)
        check("문구 통과: ${"\"" + v + "\""}", r.ok, r.message)
    }
    check("두 글자 이름+12자 문구 조합", SafetyPledgeRules.validateName("김민").ok && SafetyPledgeRules.validateText("안전운전 조심하겠습니다 매일").ok)
    check("문구 앞뒤 공백 제거 저장", SafetyPledgeRules.validateText("  오늘도 안전하게 근무하겠습니다  ").value == "오늘도 안전하게 근무하겠습니다")
    check("공백 제외 길이 계산", SafetyPledgeRules.validateText("가 나 다 라 마 바 사 아 자 차 카 타").length == 12)
    check("예시 5개 고정 문구 확인", SafetyPledgeRules.EXAMPLES.size == 5 && SafetyPledgeRules.EXAMPLES[0] == "오늘도 서두르지 않고 안전하게 출동하겠습니다." && SafetyPledgeRules.EXAMPLES[4] == "현장 작업 전 주변 위험요소부터 먼저 확인하겠습니다.")
    check("취지 안내 문구", SafetyPledgeRules.INTRO == "규칙적인 안전다짐은 사고 예방의 첫걸음입니다. 근무 시작 전 직접 작성해 주세요.")
    check("관리자 안내 박스 문구", SafetyPledgeRules.ADMIN_NOTICE == "📋 오늘안전다짐: 주간 07~10시 · 야간 19~21시 (근무자 이름 + 12자 이상 직접 작성 / 시간 경과 시 지각 제출)")

    // ---- 5) 파싱 · 맵 · 요약 ----
    val docId = "b1_v1_2027-01-02_day"
    val parsed = SafetyPledge.fromMap(
        docId,
        mapOf(
            "branchId" to "b1", "vehicleId" to "v1", "callsign" to "592호", "shiftDate" to "2027-01-02", "shift" to "day",
            "workerName" to "홍길동", "text" to "오늘도 안전하게 근무하겠습니다", "status" to "on_time",
            "createdAtMs" to kst("2027-01-02T08:05:00+09:00"), "appVersion" to "1.2.33",
        ),
    )
    check("parsePledge", parsed != null && parsed.id == docId && parsed.workerName == "홍길동" && parsed.status == "on_time" && parsed.appVersion == "1.2.33")
    check("parsePledge 잘못된 shift 무시", SafetyPledge.fromMap("x", mapOf("branchId" to "b", "vehicleId" to "v", "shiftDate" to "2027-01-02", "shift" to "noon")) == null)
    val parsedNight = SafetyPledge.fromMap(
        "b1_v2_2027-01-02_night",
        mapOf(
            "branchId" to "b1", "vehicleId" to "v2", "callsign" to "593호", "shiftDate" to "2027-01-02", "shift" to "night",
            "workerName" to "김민", "text" to "야간에도 안전하게 근무하겠습니다", "status" to "late",
            "createdAtMs" to kst("2027-01-02T21:15:00+09:00"), "appVersion" to "1.2.33",
        ),
    )!!
    val map = SafetyPledgeRules.mapPledges(listOf(parsed!!, parsedNight))
    val fv = SafetyPledgeRules.pledgesForVehicleDay(map, "b1", "v2", "2027-01-02")
    check("pledgesForVehicleDay", fv.day == null && fv.night != null && fv.night!!.status == "late")
    val vehicleKeys = listOf("v1" to "b1", "v2" to "b1", "v3" to "b1").map { (vid, bid) -> bid to vid }
    val sum = SafetyPledgeRules.summarizePledges(vehicleKeys, map, "2027-01-02")
    check("summarizePledges 정시1/지각1/미작성4", sum.onTime == 1 && sum.late == 1 && sum.missing == 4 && sum.total == 6, sum.toString())

    // ---- 6) CSV (UTF-8 BOM · 헤더 · 미작성 포함) ----
    val branches = listOf(PledgeBranchRef("b1", "검증소팀"))
    val vehicles = listOf(
        PledgeVehicleRef("v1", "b1", "592호", "592호 [남원]", true),
        PledgeVehicleRef("v2", "b1", "593호", "593호 [무주]", true),
        PledgeVehicleRef("v3", "b1", "594호", "594호 [순창]", true),
    )
    val csv = SafetyPledgeRules.buildPledgeCsv(listOf("2027-01-02"), branches, vehicles, listOf(parsed, parsedNight))
    val lines = csv.trim().split("\r\n")
    check("CSV 헤더 컬럼", lines[0] == "\"날짜\",\"교대\",\"지사\",\"차량\",\"상태\",\"근무자명\",\"작성시각\",\"다짐문구\"", lines[0])
    check("CSV 행 수 = 헤더 + 3대×2회차 = 7", lines.size == 7, lines.size.toString())
    check("CSV 미작성 차량 포함", csv.contains("\"미작성\"") && lines.count { it.contains("\"미작성\"") } == 4)
    check("CSV 정상/지각 상태", csv.contains("\"정상\"") && csv.contains("\"지각\""))
    check("CSV 작성시각 HH:MM (KST)", csv.contains("\"08:05\"") && csv.contains("\"21:15\""), csv)
    check("CSV 지사·차량 표기", csv.contains("\"검증소팀\"") && csv.contains("\"592호 [남원]\""))
    check("CSV 다짐문구 포함", csv.contains("오늘도 안전하게 근무하겠습니다"))
    val csvFile = SafetyPledgeRules.buildPledgeCsvFile(listOf("2027-01-02"), branches, vehicles, listOf(parsed, parsedNight))
    check("CSV 파일 내용 UTF-8 BOM(\\uFEFF)으로 시작", csvFile.startsWith("\uFEFF") && csvFile.removePrefix("\uFEFF") == csv)
    val csvQuote = SafetyPledgeRules.buildPledgeCsv(
        listOf("2027-01-02"),
        listOf(PledgeBranchRef("b1", "팀")),
        listOf(vehicles[0]),
        listOf(
            SafetyPledge("b1_v1_2027-01-02_day", "b1", "v1", "592호", "2027-01-02", "day", "홍길동", "안전 \"최우선\" 으로 운전하겠습니다", "on_time", 0L, "1.2.33"),
        ),
    )
    check("CSV 따옴표 이스케이프", csvQuote.contains("\"안전 \"\"최우선\"\" 으로 운전하겠습니다\""))
    check(
        "CSV 파일명",
        SafetyPledgeRules.pledgeCsvFileName("검증소팀", "2027-01-02") == "호남안전ON_오늘안전다짐_검증소팀_2027-01-02.csv" &&
            SafetyPledgeRules.pledgeCsvFileName(null, "2027-01") == "호남안전ON_오늘안전다짐_2027-01.csv",
    )
    // 월별 CSV: 날짜 2일 × 2대 × 2회차 = 8행 + 헤더
    val csvMonth = SafetyPledgeRules.buildPledgeCsv(listOf("2027-01-01", "2027-01-02"), branches, vehicles.take(2), listOf(parsed, parsedNight))
    check("월별 CSV 행 수 = 헤더 + 2일×2대×2회차 = 9", csvMonth.trim().split("\r\n").size == 9)
    // 비활성 차량은 CSV 에서 제외
    val csvInactive = SafetyPledgeRules.buildPledgeCsv(listOf("2027-01-02"), branches, vehicles + PledgeVehicleRef("v9", "b1", "599호", "599호", false), emptyList())
    check("CSV 비활성 차량 제외", csvInactive.trim().split("\r\n").size == 7)

    println("\n${passCount}/${passCount + failCount} PASS" + if (failCount > 0) " · $failCount FAIL" else "")
    if (failCount > 0) kotlin.system.exitProcess(1)
}
