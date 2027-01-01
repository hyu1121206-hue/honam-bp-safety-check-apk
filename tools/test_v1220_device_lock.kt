// 호남안전ON v1.2.20 — Android(Models.kt) 1차량 = 1기기 잠금 단위 테스트
//   컴파일·실행: kotlinc(embeddable) 로 app/build/tmp/kotlin-classes/release 를 classpath 에 두고 컴파일 후 실행합니다.
//   규칙(웹 util.js isVehicleDeviceLocked · needsVehicleDeviceBind 와 동일):
//     - boundDeviceId 가 비어 있으면(isEmpty/공백) 최초 1회 이 기기로 고정 필요
//     - boundDeviceId 가 있고 현재 기기 deviceId 와 다르면 차단(로그인·세션 복원 거부)
import com.namwon.safetycheck.data.Vehicle
import com.namwon.safetycheck.data.VEHICLE_DEVICE_LOCKED_MESSAGE

fun veh(bound: String): Vehicle = Vehicle(id = "v1", branchId = "b1", callsign = "997호", boundDeviceId = bound)

fun main() {
    var fail = 0
    fun check(label: String, got: Any?, want: Any?) {
        val ok = got == want
        if (!ok) fail += 1
        println("${if (ok) "PASS" else "FAIL"} | $label | got=$got want=$want")
    }

    check(
        "안내 문구",
        VEHICLE_DEVICE_LOCKED_MESSAGE,
        "이미 다른 기기에 연결된 차량입니다. 기기를 바꾸셨다면 소팀장에게 [기기 초기화]를 요청해 주세요.",
    )

    val a = "11111111-aaaa-4bbb-8ccc-111111111111"
    val b = "22222222-dddd-4eee-8fff-222222222222"

    // 1) 다른 기기에 고정 판정
    check("bound 없음('') → 차단 아님", veh("").isDeviceLockedBy(a), false)
    check("bound 공백 → 차단 아님", veh("   ").isDeviceLockedBy(a), false)
    check("bound = 내 기기 → 차단 아님", veh(a).isDeviceLockedBy(a), false)
    check("bound = 다른 기기 → 차단", veh(a).isDeviceLockedBy(b), true)
    check("bound = 다른 기기(내 id 공백) → 차단", veh(a).isDeviceLockedBy(""), true)
    check("bound 앞뒤 공백 무시", veh("  $a  ").isDeviceLockedBy(a), false)

    // 2) 최초 1회 고정 필요 여부
    check("빈 bound → 최초 고정 필요", veh("").needsDeviceBind, true)
    check("공백 bound → 최초 고정 필요", veh("  ").needsDeviceBind, true)
    check("값 있는 bound → 고정 불필요", veh(a).needsDeviceBind, false)

    // 3) 상태 전이: 미연결 → A 고정 → B 차단 → 초기화(null→'') → B 고정 → A 차단
    var bound = ""
    check("S1 최초: A 허용", veh(bound).isDeviceLockedBy(a), false)
    if (veh(bound).needsDeviceBind) bound = a
    check("S2 A 고정 후: B 차단", veh(bound).isDeviceLockedBy(b), true)
    check("S3 A 복원 허용", veh(bound).isDeviceLockedBy(a), false)
    bound = "" // [기기 초기화] boundDeviceId=null → fromDoc 은 ""
    check("S4 초기화 후: B 최초 고정 필요", veh(bound).needsDeviceBind, true)
    check("S5 초기화 후: B 허용", veh(bound).isDeviceLockedBy(b), false)
    if (veh(bound).needsDeviceBind) bound = b
    check("S6 B 고정 후: A 차단(즉시 로그아웃)", veh(bound).isDeviceLockedBy(a), true)
    check("S7 B 고정 후: B 유지", veh(bound).isDeviceLockedBy(b), false)

    // 4) deviceId 형식(firestore.rules ^[A-Za-z0-9._-]{8,64}$)
    val pattern = Regex("^[A-Za-z0-9._-]{8,64}$")
    check("UUID deviceId 패턴 통과", pattern.matches(java.util.UUID.randomUUID().toString()), true)

    println(if (fail == 0) "ALL PASS (v1.2.20 Android device lock tests)" else "FAILED $fail")
    if (fail != 0) kotlin.system.exitProcess(1)
}
