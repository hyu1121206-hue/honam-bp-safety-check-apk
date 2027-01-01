package com.namwon.safetycheck.data

/**
 * 가입/배포/초대 링크 문자 문구를 만드는 유틸 (v1.0.6).
 * 앱 이름(호남안전ON), 소팀명(예: 남원BP소팀), 호출부호(예: 592호 [무주]), 다운로드 링크를 자동으로 넣습니다.
 *
 * v1.0.7 부터는 안드로이드/아이폰 선택 다운로드 페이지와 아이폰·모바일키퍼 업무폰용 웹앱(PWA)을
 * 무료 Firebase Hosting 주소(https://honam-safety-on.web.app/)로 안내합니다.
 *  - 선택 페이지 : https://honam-safety-on.web.app/
 *  - 웹앱(PWA)  : https://honam-safety-on.web.app/app/
 *  - 차량 전용 웹앱 : https://honam-safety-on.web.app/app/?mode=vehicle (v1.2.1 — 관리자·마스터 로그인 탭 숨김)
 *  - APK 직다운 : https://honam-safety-on.web.app/honam-safety-on.apk
 *  - 차량(호출부)은 업무폰에 모바일키퍼 같은 보안 앱이 깔려 APK 설치가 막힐 수 있어 웹앱을 기본으로 안내합니다.
 *
 * 초대 딥링크는 개인정보(핸드폰번호·호출부호 등)를 파라미터에 넣지 않는 깨끗한 '탭 열기' 링크입니다:
 *  - 차량 가입   : honambpsafety://join?tab=vehicle
 *  - 관리자 초대 : honambpsafety://join-admin?tab=admin
 * (딥링크는 안드로이드 앱에서만 동작합니다. 웹앱은 [차량 가입/입장]·[관리자 로그인] 탭을 직접 누릅니다.)
 */
object JoinMessages {
    const val APP_NAME = "호남안전ON"
    const val DEEP_LINK_SCHEME = "honambpsafety"
    const val DEEP_LINK_HOST = "join"
    const val DEEP_LINK_ADMIN_HOST = "join-admin"

    /** 안드로이드/아이폰 선택 다운로드 페이지 (무료 Firebase Hosting · 공개 · 개인정보 없음) */
    const val SELECT_PAGE_URL = "https://honam-safety-on.web.app/"

    /** 아이폰·모바일키퍼 업무폰용 웹앱(PWA) 바로 열기 주소 */
    const val WEB_APP_URL = SELECT_PAGE_URL + "app/"

    /** v1.2.1: 차량 배포 전용 링크 — 접속하면 관리자·마스터 로그인 탭을 숨기고 차량 가입/입장 화면만 표시(기기에 저장·유지) */
    const val VEHICLE_WEB_APP_URL = WEB_APP_URL + "?mode=vehicle"

    /** 문자에 넣을 링크 종류 (SendLinkDialog 칩과 1:1 대응) */
    enum class LinkKind(val label: String) {
        ALL("선택 페이지(전체)"),
        ANDROID("안드로이드 APK"),
        IPHONE("아이폰 웹앱"),
        VEHICLE_WEB("차량용 웹앱"),
    }

    /** 관리자(소팀장·본부) 초대 문자에서 고를 수 있는 링크 종류 */
    val ADMIN_LINK_KINDS = listOf(LinkKind.ALL, LinkKind.ANDROID, LinkKind.IPHONE)

    /** honambpsafety://join?tab=vehicle (파라미터에 개인정보 없음) */
    fun vehicleJoinLink(): String = "$DEEP_LINK_SCHEME://$DEEP_LINK_HOST?tab=vehicle"

    /** honambpsafety://join-admin?tab=admin (파라미터에 개인정보 없음) */
    fun adminInviteLink(): String = "$DEEP_LINK_SCHEME://$DEEP_LINK_ADMIN_HOST?tab=admin"

    fun displayTarget(callsign: String, area: String): String {
        val base = formatCallSign(callsign)
        return if (area.isNotBlank()) "$base [$area]" else base
    }

    private fun installSection(kind: LinkKind, apkDownloadUrl: String): String {
        val apkUrl = apkDownloadUrl.trim().ifEmpty {
            SELECT_PAGE_URL + "honam-safety-on.apk"
        }
        return when (kind) {
            LinkKind.ANDROID ->
                "① 앱 설치 (안드로이드 APK 다운로드 · 개인폰 권장):\n$apkUrl"
            LinkKind.IPHONE ->
                "① 아이폰 웹앱 접속 (앱 설치 없이 바로 사용):\n$WEB_APP_URL\n" +
                    "· Safari에서 열고 공유 버튼(□↑) → [홈 화면에 추가]를 누르면 앱처럼 사용할 수 있습니다.\n" +
                    "· 안드로이드 앱을 쓰는 분은 $SELECT_PAGE_URL 에서 받으세요."
            LinkKind.VEHICLE_WEB ->
                "① 웹앱 바로 열기 (설치 없음 · 모바일키퍼 업무폰 OK):\n$VEHICLE_WEB_APP_URL\n" +
                    "· Safari·브라우저에서 열고 공유 → [홈 화면에 추가]하면 앱처럼 사용할 수 있습니다.\n" +
                    "· 안드로이드 개인폰은 선택 페이지에서 APK를 받을 수 있습니다: $SELECT_PAGE_URL"
            else ->
                "① 설치·접속 (안드로이드·아이폰·업무폰 선택):\n$SELECT_PAGE_URL\n" +
                    "· 안드로이드(관리자·개인폰 권장): [안드로이드 앱 다운로드] 버튼 → APK 설치\n" +
                    "· 아이폰·모바일키퍼 업무폰(차량): [차량 BP용 웹앱 열기] 버튼 → 홈 화면에 추가\n" +
                    "(안드로이드 APK 직다운: $apkUrl)"
        }
    }

    private fun joinStepSection(kind: LinkKind, deepLink: String, tabLabel: String): String = when (kind) {
        LinkKind.ANDROID ->
            "② 앱 설치 후 아래 링크를 누르면 [$tabLabel] 탭이 바로 열립니다.\n$deepLink"
        LinkKind.IPHONE, LinkKind.VEHICLE_WEB ->
            "② 홈 화면에 추가한 호남안전ON을 열고 [$tabLabel] 탭을 눌러 주세요."
        else ->
            "② 가입·로그인 방법\n" +
                "· 안드로이드 앱: 설치 후 아래 링크를 누르면 [$tabLabel] 탭이 바로 열립니다.\n  $deepLink\n" +
                "· 아이폰·업무폰 웹앱: 홈 화면의 호남안전ON을 열고 [$tabLabel] 탭을 눌러 주세요."
    }

    /**
     * v1.2.14: 차량 대상자에게 보내는 가입 안내 문자 (소팀명 예: 남원BP소팀)
     *  - 웹앱 전용 링크(?mode=vehicle) 하나만 안내합니다. (안드로이드 APK·선택 페이지 줄 제거)
     *  - pin: 소팀장이 차량 등록/수정에서 **방금 지정한** PIN 4자리(메모리의 평문).
     *    Firestore 에는 pinHash(SHA-256)만 저장되어 나중에 복원할 수 없으므로,
     *    지정된 직후에만 pin 을 넘겨 `· PIN 번호: {pin}` 줄을 포함하고,
     *    저장된 차량에서 나중에 다시 보낼 때(pin = null)는 그 줄을 생략합니다. (임의 값 넣지 않음)
     */
    fun forVehicle(
        teamNameInput: String,
        callsign: String,
        area: String,
        phone: String,
        pin: String? = null,
    ): String {
        val teamName = toTeamName(teamNameInput)
        val target = displayTarget(callsign, area)
        val plainCallSign = formatCallSign(callsign)
        val pinText = pin?.trim().orEmpty()
        return buildString {
            appendLine("[$APP_NAME] $teamName 차량 안전체크 가입 안내")
            appendLine()
            appendLine("① 웹앱 바로 열기 (설치 없음 · 업무폰 OK):")
            appendLine(VEHICLE_WEB_APP_URL)
            appendLine("· 브라우저(크롬·사파리)에서 열고 메뉴/공유 → [홈 화면에 추가]하면 앱처럼 바로 열립니다.")
            appendLine()
            appendLine("② 홈 화면에 추가한 호남안전ON을 열면 차량 전용 화면이 바로 열립니다.")
            appendLine()
            appendLine("③ 가입 화면에서 아래 정보를 직접 입력해 주세요. (소팀장이 미리 등록한 정보와 일치해야 가입)")
            appendLine("· 소팀명: $teamName")
            appendLine("· 호출부호: $plainCallSign")
            if (area.isNotBlank()) appendLine("· 담당지역: $area")
            appendLine("· 핸드폰번호: ${PhoneUtils.pretty(phone)}")
            if (pinText.isNotEmpty()) appendLine("· PIN 번호: $pinText")
            appendLine()
            appendLine("[주요 메뉴 안내]")
            appendLine("· 홈: 오늘 날씨(GPS·최저/최고)와 안전 소식 한눈에 보기")
            appendLine("· 안전체크: 알림 온 안전 문구 확인·체크 후 제출 (최근 24시간·날짜별 조회)")
            appendLine("· 안전뉴스: 오늘의 안전 영상 4개 + 날씨·기상 안전뉴스 (정차 중에만 시청)")
            appendLine("· 정기점검: 블랙박스·사다리(매월), 차량용 소화기(1·4·7·10월) 점검 등록")
            appendLine("  ※ 장비 이상 시 추가 등록할 수 있으며, 이상 유무를 바로 확인·조치하기 위함입니다.")
            appendLine("· 제출기록: 내가 올린 안전체크·점검 내역 확인 및 수정")
            appendLine()
            // v1.2.21: 최초 로그인 시 알림·위치 권한 허용 필수 안내 (웹 messages.js 와 동일 문구)
            appendLine("※ 최초 로그인 시 뜨는 [알림 허용]과 [위치(GPS) 허용]을 반드시 눌러 주세요!")
            appendLine("(거부 시 안전 알림·현재 위치 날씨를 받을 수 없습니다)")
            appendLine()
            appendLine("가입 후 알림 허용까지 눌러 주시면 정해진 시간에 $target 안전 문구 알림이 울립니다.")
        }.trim()
    }

    /**
     * v1.2.16: 지사팀장(소팀장) 앱 초대 문자 — 웹 messages.js buildManagerMessage 와 같은 문구.
     *  - 안드로이드(앱 설치 + honambpsafety://join-admin?tab=admin 딥링크)와
     *    아이폰(앱 설치 불가 · 웹앱 전용 ?mode=admin) 방법을 한 번에 안내합니다. (링크 종류 칩 없음)
     *  - pin: 마스터/본부가 소팀장 PIN 4자리를 **방금 지정한** 직후 넘기는 평문 PIN.
     *    Firestore branches 에는 managerPinHash(SHA-256)만 저장되어 복원할 수 없으므로,
     *    지정된 직후에만 `· PIN 번호: ...` 줄을 포함하고 나중에 다시 보낼 때(pin = null)는 생략합니다.
     */
    fun forManager(
        teamNameInput: String,
        managerTitle: String,
        managerPhone: String,
        pin: String? = null,
    ): String {
        val teamDisplay = toTeamName(teamNameInput)
        val pinText = pin?.trim().orEmpty()
        return buildString {
            appendLine("[$APP_NAME] $teamDisplay 소팀장 앱 초대 안내")
            appendLine()
            appendLine("① 기기별 설치·접속 방법")
            appendLine("· 안드로이드 (앱 설치):")
            appendLine("  ${SELECT_PAGE_URL}honam-safety-on.apk")
            appendLine("  (설치 후 아래 링크를 누르면 [관리자 로그인] 탭이 바로 열립니다)")
            appendLine("  ${adminInviteLink()}")
            appendLine()
            appendLine("· 아이폰 (앱 설치 불가 · 웹앱 전용):")
            appendLine("  $WEB_APP_URL?mode=admin")
            appendLine("  (Safari에서 열고 공유 → [홈 화면에 추가]하면 앱처럼 쓸 수 있습니다.")
            appendLine("   위 링크는 차량용과 달리 [관리자·소팀장 로그인] 화면이 바로 열립니다.)")
            appendLine()
            appendLine("② 가입 화면에서 아래 정보를 직접 입력해 주세요.")
            appendLine("· 소팀명: $teamDisplay")
            appendLine("· 소팀장 이름: $managerTitle")
            appendLine("· 핸드폰번호: ${PhoneUtils.pretty(managerPhone)}")
            if (pinText.isNotEmpty()) appendLine("· PIN 번호: $pinText")
            appendLine()
            appendLine("로그인 후 [재승인 요청하기]를 눌러 주시면 마스터 승인 대기로 접수됩니다.")
            appendLine("승인되면 차량 등록과 매일 다른 알림 시각·안전 문구 설정을 바로 사용하실 수 있습니다.")
        }.trim()
    }

    /** 본부 관리자(HQ) 후보에게 보내는 앱 배포 + 가입 초대 문자 */
    fun forHqInvite(
        name: String,
        phone: String,
        apkDownloadUrl: String,
        kind: LinkKind = LinkKind.ALL,
    ): String {
        val link = adminInviteLink()
        return buildString {
            appendLine("[$APP_NAME] 본부 관리자 초대 안내")
            appendLine()
            appendLine(installSection(kind, apkDownloadUrl))
            appendLine()
            appendLine(joinStepSection(kind, link, "관리자 로그인"))
            appendLine()
            appendLine("③ 가입 화면에서 아래 정보를 직접 입력해 주세요. (소팀명은 비워두세요)")
            appendLine("· 이름: $name")
            appendLine("· 핸드폰번호: ${PhoneUtils.pretty(phone)}")
            appendLine()
            appendLine("로그인하면 마스터 승인 대기로 접수됩니다. 마스터가 승인하면 본부 관리자로 입장됩니다.")
        }.trim()
    }
}
