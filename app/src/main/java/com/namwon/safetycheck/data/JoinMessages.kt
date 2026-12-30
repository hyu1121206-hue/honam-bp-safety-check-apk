package com.namwon.safetycheck.data

import android.net.Uri

/**
 * 가입/배포/초대 링크 문자 문구를 만드는 유틸.
 * 앱 이름(호남BP안전체크), 소팀명(예: 남원BP소팀), 호출부호(예: 592호 [무주]), 다운로드 링크를 자동으로 넣습니다.
 *
 * 초대 딥링크는 개인정보(핸드폰번호·호출부호 등)를 파라미터에 넣지 않는 깨끗한 '탭 열기' 링크입니다:
 *  - 차량 가입   : honambpsafety://join?tab=vehicle
 *  - 관리자 초대 : honambpsafety://join-admin?tab=admin
 * 링크를 탭하면 앱의 해당 가입 탭만 열리고, 입력칸은 모두 빈칸입니다.
 * 가입하는 사람이 소팀명·호출부호/이름·핸드폰번호를 직접 입력해 사전 등록 데이터와 일치할 때만 가입됩니다.
 */
object JoinMessages {
    const val APP_NAME = "호남BP안전체크"
    const val DEEP_LINK_SCHEME = "honambpsafety"
    const val DEEP_LINK_HOST = "join"
    const val DEEP_LINK_ADMIN_HOST = "join-admin"

    /** honambpsafety://join?tab=vehicle (파라미터에 개인정보 없음) */
    fun vehicleJoinLink(): String = "$DEEP_LINK_SCHEME://$DEEP_LINK_HOST?tab=vehicle"

    /** honambpsafety://join-admin?tab=admin (파라미터에 개인정보 없음) */
    fun adminInviteLink(): String = "$DEEP_LINK_SCHEME://$DEEP_LINK_ADMIN_HOST?tab=admin"

    fun displayTarget(callsign: String, area: String): String {
        val base = formatCallSign(callsign)
        return if (area.isNotBlank()) "$base [$area]" else base
    }

    /** 차량 대상자에게 보내는 가입 안내 문자 (소팀명 예: 남원BP소팀) */
    fun forVehicle(
        teamNameInput: String,
        branchId: String,
        callsign: String,
        area: String,
        phone: String,
        apkDownloadUrl: String,
    ): String {
        val url = apkDownloadUrl.trim().ifEmpty { "(APK 다운로드 링크는 소팀장에게 문의하세요)" }
        val teamName = toTeamName(teamNameInput)
        val target = displayTarget(callsign, area)
        val plainCallSign = formatCallSign(callsign)
        val link = vehicleJoinLink()
        return buildString {
            appendLine("[$APP_NAME] $teamName 차량 안전체크 가입 안내")
            appendLine()
            appendLine("① 앱 설치 (APK 다운로드):")
            appendLine(url)
            appendLine()
            appendLine("② 앱 설치 후 아래 링크를 누르면 [차량 가입/입장] 탭이 바로 열립니다.")
            appendLine(link)
            appendLine()
            appendLine("③ 가입 화면에서 아래 정보를 직접 입력해 주세요. (지사팀장이 미리 등록한 정보와 일치해야 가입)")
            appendLine("· 소팀명: $teamName")
            appendLine("· 호출부호: $plainCallSign")
            if (area.isNotBlank()) appendLine("· 담당지역: $area")
            appendLine("· 핸드폰번호: ${PhoneUtils.pretty(phone)}")
            appendLine()
            appendLine("가입하면 매일 정해진 시간에 $target 안전 문구와 체크리스트 알림이 울립니다.")
        }.trim()
    }

    /** 지사팀장(소팀장)에게 보내는 앱 배포 + 가입 초대 문자 */
    fun forManager(
        teamNameInput: String,
        managerTitle: String,
        managerPhone: String,
        apkDownloadUrl: String,
    ): String {
        val url = apkDownloadUrl.trim().ifEmpty { "(APK 다운로드 링크는 마스터에게 문의하세요)" }
        val teamDisplay = toTeamName(teamNameInput)
        val link = adminInviteLink()
        return buildString {
            appendLine("[$APP_NAME] $teamDisplay 소팀장 앱 초대 안내")
            appendLine()
            appendLine("① 앱 설치 (APK 다운로드):")
            appendLine(url)
            appendLine()
            appendLine("② 앱 설치 후 아래 링크를 누르면 [관리자 로그인] 탭이 바로 열립니다.")
            appendLine(link)
            appendLine()
            appendLine("③ 가입 화면에서 아래 정보를 직접 입력해 주세요.")
            appendLine("· 소팀명: $teamDisplay")
            appendLine("· 이름(소팀장 명칭): $managerTitle")
            appendLine("· 핸드폰번호: ${PhoneUtils.pretty(managerPhone)}")
            appendLine()
            appendLine("로그인하면 마스터 승인 대기로 접수됩니다. 마스터가 승인하면 차량 등록과 매일 다른 알림 시각·안전 문구 설정을 할 수 있습니다.")
        }.trim()
    }

    /** 본부 관리자(HQ) 후보에게 보내는 앱 배포 + 가입 초대 문자 */
    fun forHqInvite(
        name: String,
        phone: String,
        apkDownloadUrl: String,
    ): String {
        val url = apkDownloadUrl.trim().ifEmpty { "(APK 다운로드 링크는 마스터에게 문의하세요)" }
        val link = adminInviteLink()
        return buildString {
            appendLine("[$APP_NAME] 본부 관리자 초대 안내")
            appendLine()
            appendLine("① 앱 설치 (APK 다운로드):")
            appendLine(url)
            appendLine()
            appendLine("② 앱 설치 후 아래 링크를 누르면 [관리자 로그인] 탭이 바로 열립니다.")
            appendLine(link)
            appendLine()
            appendLine("③ 가입 화면에서 아래 정보를 직접 입력해 주세요. (소팀명은 비워두세요)")
            appendLine("· 이름: $name")
            appendLine("· 핸드폰번호: ${PhoneUtils.pretty(phone)}")
            appendLine()
            appendLine("로그인하면 마스터 승인 대기로 접수됩니다. 마스터가 승인하면 본부 관리자로 입장됩니다.")
        }.trim()
    }
}
