package com.namwon.safetycheck.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namwon.safetycheck.BuildConfig
import com.namwon.safetycheck.data.CheckSubmission
import com.namwon.safetycheck.data.DailySchedule
import com.namwon.safetycheck.data.INSPECTION_TYPES
import com.namwon.safetycheck.data.MonthlyInspection
import com.namwon.safetycheck.data.NewsView
import com.namwon.safetycheck.data.PhoneUtils
import com.namwon.safetycheck.data.PledgeDayPair
import com.namwon.safetycheck.data.PushReceipt
import com.namwon.safetycheck.data.SafetyPledgeRules
import com.namwon.safetycheck.data.Session
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.TimeUtils
import com.namwon.safetycheck.data.Vehicle
import com.namwon.safetycheck.data.inCurrentPeriod
import com.namwon.safetycheck.data.inspectionStatusOf
import kotlinx.coroutines.launch

/**
 * v1.2.8: 관리자 현황(마스터·본부) · 소팀장 오늘 현황 공용 — 차량 카드 항목별 구역 분리 (웹 vehiclecard.js 와 동일).
 *  ① 헤더(호출부호 + 가입·로그인 배지 + 우측 [로그인 기록]·[전화] 아이콘 + 상태 배지)
 *  ② 안전메시지 체크(별도 박스 · MM-DD HH:mm 칩 · 제출 시각 초까지 · 예정/발송/확인 한 줄 서브 정보)
 *  ③ 정기점검 3종(3등분 그리드 · 클릭 시 상세 모달)
 *  ④ 안전뉴스(배지 + 최근 시청 한 줄 말줄임)
 *  ⑤ 마지막 제출 정보(제출 시각 초까지 + 날씨 태그)
 *
 * v1.2.21: 컴팩트 아코디언 — 기본은 접힘(요약 2줄, 차량당 약 72~90dp)이라 1화면에 차량 여러 대가 한눈에 들어옵니다.
 *  · 1줄: 호출부호(굵게) + 핵심 상태 배지 + [🔔 재로그인](로그아웃·토큰 보유 차량만) + 📞 + ▼/▲
 *  · 2줄: 정기점검 X/3(불량이면 강조) · 뉴스 X/4(미시청이면 '뉴스 미시청') + 권한 경고 칩(알림 꺼짐 / GPS 꺼짐 — 문제일 때만)
 *  · expanded=true 이면 기존 상세 전부 + 권한 상태 줄 + [재로그인 알림] 버튼 표시.
 *  · 펼침 상태는 호출 화면(BranchTodayTab · HqOverviewTab)이 expandedVehicleIds 로 들고 있습니다.
 */

/** v1.2.21: 권한 켜기 안내 복사 문구 (웹 PERMISSION_GUIDE_TEXT 와 동일) */
const val PERMISSION_GUIDE_TEXT = "[호남안전ON] 알림·위치 허용 방법\n" +
    "· 알림: 설정 앱 → 애플리케이션 → 호남안전ON → 알림 → 알림 허용\n" +
    "· 위치(GPS): 설정 앱 → 애플리케이션 → 호남안전ON → 권한 → 위치 → 허용\n" +
    "두 항목을 모두 허용해야 안전 알림과 현재 위치 날씨를 받을 수 있습니다."

/** v1.2.21: 펼침 상태 '권한 상태' 줄 — 알림: 허용 ✅ / 꺼짐 ❌ / 미설정 · GPS: 허용 ✅ / 꺼짐 ❌ / 미설정
 *  v1.2.22: 아직 권한 정보를 한 번도 보내지 않은 차량(permissionsUpdatedAt 없음)은 '미설정' 대신 '구버전(미갱신)'으로 통일 */
fun permissionStateText(vehicle: Vehicle): String {
    val unset = if (vehicle.isLegacyPermissionUnreported) "구버전(미갱신)" else "미설정"
    val n = when (vehicle.notificationPermission) {
        "granted" -> "허용 ✅"
        "denied", "default" -> "꺼짐 ❌"
        else -> unset
    }
    val l = when (vehicle.locationPermission) {
        "granted" -> "허용 ✅"
        "denied", "prompt" -> "꺼짐 ❌"
        else -> unset
    }
    return "알림: $n · GPS: $l"
}

/** 예정/발송/확인(앱 열기) 시각 — 안전메시지 체크 구역 한 줄 서브 정보 */
fun scheduleSubInfo(schedules: List<DailySchedule>, vehicle: Vehicle, receipt: PushReceipt?): String {
    val vScheds = schedules.filter { it.targetsVehicle(vehicle.id) }
    val sc = pickScheduleForSubInfo(vScheds)
    // v1.2.11: 살아 있는 스케줄이 없으면 수신 기록만 남아 있어도 서브 정보를 표시하지 않습니다(삭제된 회차 흔적 숨김).
    if (sc == null) return ""
    val parts = mutableListOf<String>()
    when {
        sc.isMissed -> parts += "예정 ${sc.time} · 발송 놓침"
        sc.isSent -> parts += "예정 ${sc.time} · 발송 " + (sc.sentAt?.let { TimeUtils.formatClock(it) } ?: "완료")
        else -> parts += "예정 ${sc.time} · 발송 전"
    }
    if (receipt != null && receipt.receivedAtMs > 0L) {
        val how = if (receipt.source == "app_open") "확인(앱 열기)" else receipt.sourceLabel
        val opened = receipt.openedAtMs?.takeIf { it > 0L && it != receipt.receivedAtMs }
            ?.let { " · 열람 ${TimeUtils.formatClock(it)}" } ?: ""
        parts += "$how ${TimeUtils.formatClock(receipt.receivedAtMs)}$opened"
    } else if (sc.isSent) {
        parts += "수신 기록 없음(대기)"
    }
    return parts.joinToString(" · ")
}

/** 하루에 예약이 여러 건일 때 대표 예약 하나 — 발송분(최근) 우선, 없으면 가장 가까운 예정, 없으면 첫 예약 */
private fun pickScheduleForSubInfo(list: List<DailySchedule>): DailySchedule? {
    if (list.isEmpty()) return null
    val sent = list.filter { it.status == "sent" }.maxByOrNull { it.sentAt ?: 0L }
    if (sent != null) return sent
    val now = TimeUtils.nowMinutes()
    val upcoming = list.filter { it.status == "scheduled" && (TimeUtils.parseMinutes(it.time) ?: 0) >= now }
        .minByOrNull { TimeUtils.parseMinutes(it.time) ?: 0 }
    return upcoming ?: list.minByOrNull { it.time }
}

/** v1.2.21: 접힘(요약) 2줄용 값 — 상태 배지 · 정기점검 X/3 · 뉴스 X/4 */
data class VehicleCompactSummary(
    val badge: StatusBadge,
    val inspDone: Int,
    val inspIssue: Boolean,
    val inspTotal: Int,
    val newsCount: Int,
    val newsDistinct: Int,
    val newsTarget: Int,
    val permWarnings: List<String>,
)

fun vehicleCompactSummary(
    rounds: List<com.namwon.safetycheck.data.SafetyRound>,
    submissions: List<CheckSubmission>,
    hasReceipt: Boolean,
    newsView: NewsView?,
    inspections: List<MonthlyInspection>,
    vehicle: Vehicle,
): VehicleCompactSummary {
    val badge = vehicleStatusBadge(rounds, submissions, hasReceipt = hasReceipt)
    val statuses = INSPECTION_TYPES.map { inspectionStatusOf(inspections.inCurrentPeriod(it.key)) }
    val inspDone = statuses.count { it == "done" }
    val inspIssue = statuses.any { it == "issue" }
    val newsCount = newsView?.viewCount ?: 0
    val newsDistinct = if (newsCount > 0) (newsView?.distinctCount ?: 0) else 0
    return VehicleCompactSummary(
        badge = badge,
        inspDone = inspDone,
        inspIssue = inspIssue,
        inspTotal = INSPECTION_TYPES.size,
        newsCount = newsCount,
        newsDistinct = newsDistinct,
        newsTarget = NewsView.TARGET_COUNT,
        permWarnings = vehicle.permissionWarnings,
    )
}

/** v1.2.21: 요약 칩 (작은 배지) */
@Composable
private fun CompactChip(text: String, bg: Color, fg: Color) {
    Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(50)) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VehicleCardSections(
    repo: SafetyRepository,
    branchId: String,
    date: String,
    branchName: String,
    vehicle: Vehicle,
    schedules: List<DailySchedule>,
    submissions: List<CheckSubmission>,
    receipt: PushReceipt?,
    newsView: NewsView?,
    inspections: List<MonthlyInspection>,
    onLoginLog: () -> Unit,
    onPhotoZoom: (String) -> Unit,
    // v1.2.20: 본부/마스터 [기기 초기화] — 함수를 넘길 때만 버튼 표시(소팀장 오늘 현황은 기본 null)
    onResetDevice: (() -> Unit)? = null,
    // v1.2.21: 컴팩트 아코디언 — 펼침 여부는 호출 화면이 들고 있음(기본 접힘)
    expanded: Boolean = false,
    onToggle: () -> Unit = {},
    // v1.2.21: [재로그인 알림] 결과 안내 — (예약 성공 여부, 안내 문구). 없으면 토스트로 표시
    onReloginNotice: ((Boolean, String) -> Unit)? = null,
    // v1.2.31: 수동 [🔄 업데이트 알림 보내기] 요청자 표시(예: "남원BP소팀장 홍길동" · "본부 관리자 홍길동" · "마스터") — 넘길 때만 개별 버튼 표시
    requestedBy: String? = null,
    // v1.2.33: 오늘안전다짐(주간/야간) — 접힘 요약에 작은 칩 표시(주간 ✓ / 주간 지각 / 주간 미작성 · 야간 …)
    pledges: PledgeDayPair? = null,
    // v1.2.36: 정기점검 상세 모달의 관리자 답변 작성/수정에 쓸 로그인 세션
    session: Session? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rounds = remember(schedules, submissions, date, branchId, vehicle.id) {
        vehicleRoundsOf(repo, branchId, date, vehicle.id, schedules, submissions)
    }
    val loginMeta = vehicleLoginMeta(vehicle)
    val sectionColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    val summary = remember(rounds, submissions, receipt, newsView, inspections, vehicle) {
        vehicleCompactSummary(rounds, submissions, receipt != null, newsView, inspections, vehicle)
    }
    // v1.2.23: 차량 앱 버전 — 최신 버전(app_release.latestVersionName)과 비교해 구버전이면 주황 배지
    var latestVersionName by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        latestVersionName = runCatching { repo.getAppRelease()?.latestVersionName }.getOrNull().orEmpty()
    }
    val latestVer = latestVersionName.ifBlank { BuildConfig.VERSION_NAME }
    val versionOutdated = vehicle.isAppVersionOutdated(latestVer)
    val versionLabel = vehicle.appVersionLabel(latestVer)
    val versionNoticeCount = vehicle.updateNoticeCountFor(latestVer)

    fun notifyRelogin(ok: Boolean, text: String) {
        if (onReloginNotice != null) onReloginNotice(ok, text)
        else Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    fun sendReloginNotice() {
        if (!vehicle.hasPushChannel) {
            notifyRelogin(false, "푸시 수신 수단(앱 토큰·웹 푸시)이 없어 직접 전화(📞) 또는 안내 문자로 요청해 주세요.")
            return
        }
        scope.launch {
            repo.requestReloginNotice(vehicle.id)
                .onSuccess { queued ->
                    if (queued) notifyRelogin(true, "재로그인 푸시 알림을 예약했습니다. 다음 발송 때(5분 이내) 1회 발송됩니다.")
                    else notifyRelogin(false, "푸시 수신 수단(앱 토큰·웹 푸시)이 없어 직접 전화(📞) 또는 안내 문자로 요청해 주세요.")
                }
                .onFailure { notifyRelogin(false, it.message ?: "재로그인 알림을 예약하지 못했습니다.") }
        }
    }

    /* ---- v1.2.22: [📍 GPS 켜기 알림] — GPS 꺼진 차량에 위치(GPS) 허용 요청 푸시 1회 예약 (v1.2.31 웹 푸시 지원) ---- */
    fun sendGpsNotice() {
        if (!vehicle.hasPushChannel) {
            Toast.makeText(context, "푸시 수신 수단(앱 토큰·웹 푸시)이 없어 GPS 켜기 알림을 보낼 수 없습니다. 📞 전화로 요청해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            repo.requestGpsNotice(vehicle.id)
                .onSuccess { queued ->
                    if (queued) Toast.makeText(context, "위치(GPS) 켜기 알림을 예약했습니다. 다음 발송 때(5분 이내) 1회 발송됩니다.", Toast.LENGTH_SHORT).show()
                    else Toast.makeText(context, "푸시 수신 수단(앱 토큰·웹 푸시)이 없어 GPS 켜기 알림을 보낼 수 없습니다. 📞 전화로 요청해 주세요.", Toast.LENGTH_SHORT).show()
                }
                .onFailure { Toast.makeText(context, it.message ?: "GPS 켜기 알림을 예약하지 못했습니다.", Toast.LENGTH_SHORT).show() }
        }
    }

    /* ---- v1.2.31: [🔄 업데이트 알림 보내기] — 구버전 차량에 최신 버전 업데이트 요청 1회 예약 ---- */
    fun sendUpdateNotice() {
        val by = requestedBy ?: return
        if (!versionOutdated) {
            Toast.makeText(context, "이미 최신 버전입니다.", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            repo.requestManualUpdateNotice(listOf(vehicle.id), by)
                .onSuccess { Toast.makeText(context, "업데이트 알림을 요청했습니다. 다음 스케줄러 실행(1분 이내)에 1회 발송됩니다.", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(context, it.message ?: "업데이트 알림을 요청하지 못했습니다.", Toast.LENGTH_SHORT).show() }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        /* ---- v1.2.21: 컴팩트 1줄 — 호출부호 + 상태 배지 + [🔔 재로그인] + 📞 + ▼/▲ ---- */
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            // v1.2.35: 색깔 점 — 초록 완료 · 주황 예정/지각 · 빨강 미제출 · 회색 알림 없음
            val dotColor = when (com.namwon.safetycheck.data.SafetyCulture.dotToneOf(summary.badge.text)) {
                "green" -> Color(0xFF12B76A)
                "red" -> Color(0xFFF04438)
                "gray" -> Color(0xFFCBD5E1)
                else -> Color(0xFFF79009)
            }
            Box(Modifier.width(9.dp).height(9.dp).clip(RoundedCornerShape(999.dp)).background(dotColor))
            Spacer(Modifier.width(6.dp))
            Text(
                vehicle.displayTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(4.dp))
            StatusPill(summary.badge.text, summary.badge.bg, summary.badge.fg)
            // 로그아웃된 차량 + 푸시 수신 채널(토큰·웹 푸시) 보유 시에만 [🔔 재로그인]
            if (vehicle.canSendReloginNotice) {
                Spacer(Modifier.width(3.dp))
                Surface(
                    color = PillBlueBg, contentColor = PillBlueFg, shape = RoundedCornerShape(9.dp),
                    modifier = Modifier.clip(RoundedCornerShape(9.dp)).clickable { sendReloginNotice() },
                ) {
                    Text(
                        "🔔 재로그인",
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Spacer(Modifier.width(2.dp))
            IconButton(onClick = { dialPhone(context, vehicle.callPhone) }, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Default.Phone,
                    contentDescription = if (vehicle.contactPhone.isNotBlank()) "전화 (통화 가능 번호)" else "전화",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(9.dp),
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).clickable { onToggle() },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        if (expanded) "▲" else "▼",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        /* ---- v1.2.21: 컴팩트 2줄 — 요약 칩 (정기점검 X/3 · 로그인 상태 · 뉴스 X/4(시청 시에만) · 권한 경고) ---- */
        /* v1.2.36: 접힘 상태엔 차량명+상태 점+회차 표시만 간결하게 — 보조 칩은 카드를 펼쳤을 때만 표시 */
        if (expanded) FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
        ) {
            val (inspBg, inspFg) = when {
                summary.inspIssue -> PillRedBg to PillRedFg
                summary.inspTotal > 0 && summary.inspDone >= summary.inspTotal -> PillGreenBg to PillGreenFg
                else -> PillGrayBg to PillGrayFg
            }
            CompactChip(
                if (summary.inspIssue) "정기점검 불량 ⚠ (${summary.inspDone}/${summary.inspTotal})" else "정기점검 ${summary.inspDone}/${summary.inspTotal}",
                inspBg, inspFg,
            )
            // v1.2.22: 로그인 상태 배지 — 접힘 상태에서 바로 확인 (● 로그인됨 / 로그아웃됨)
            if (vehicle.isLoggedIn) CompactChip("● 로그인됨", Color(0xFFDCFCE7), Color(0xFF16A34A))
            else CompactChip("로그아웃됨", Color(0xFFFEE2E2), Color(0xFFDC2626))
            // v1.2.33: 오늘안전다짐 요약 칩 — 주간 ✓ / 주간 지각 / 주간 미작성 · 야간 … (작게 · 카드 높이 유지)
            if (pledges != null) {
                listOf("주간" to pledges.day, "야간" to pledges.night).forEach { (shiftLabel, p) ->
                    val (pBg, pFg) = when {
                        p == null -> PillGrayBg to PillGrayFg
                        p.status == SafetyPledgeRules.STATUS_LATE -> PillOrangeBg to PillOrangeFg
                        else -> PillGreenBg to PillGreenFg
                    }
                    val pText = when {
                        p == null -> "$shiftLabel 미작성"
                        p.status == SafetyPledgeRules.STATUS_LATE -> "$shiftLabel 지각"
                        else -> "$shiftLabel ✓"
                    }
                    CompactChip(pText, pBg, pFg)
                }
            }
            // v1.2.24: 알림 허용 상태 — granted 면 ● 로그인됨과 같은 초록 톤의 '● 알림 켜짐' 칩 표시
            //  · denied/default → 아래 빨강 '⚠ 알림 꺼짐' 유지 · 권한 미보고(구버전) → 표시 안 함
            if (vehicle.notificationPermission == "granted") {
                CompactChip("● 알림 켜짐", Color(0xFFDCFCE7), Color(0xFF16A34A))
            }
            // v1.2.22: 안전뉴스는 시청 기록이 있을 때만(뉴스 X/4) — '뉴스 미시청' 칩은 숨김
            if (summary.newsCount > 0) {
                val (newsBg, newsFg) = if (summary.newsDistinct >= summary.newsTarget) PillGreenBg to PillGreenFg else PillBlueBg to PillBlueFg
                CompactChip("뉴스 ${summary.newsDistinct}/${summary.newsTarget}", newsBg, newsFg)
            }
            // 접힘 카드에도 ⚠ 알림 꺼짐 / ⚠ GPS 꺼짐 경고 칩을 그대로 표시 (둘 다 granted 일 때만 숨김)
            summary.permWarnings.forEach { w ->
                CompactChip("⚠ $w", PillRedBg, PillRedFg)
            }
            // v1.2.23: 구버전일 때만 접힘에 작은 버전 배지(최신이면 숨김 — 2줄 높이 유지)
            if (versionOutdated) {
                CompactChip(
                    if (vehicle.isAppVersionUnknown) "버전 미확인" else "구버전 v${vehicle.appVersion.trim()}",
                    PillAmberBg, PillAmberFg,
                )
            }
        }

        // (위 요약 칩 FlowRow 끝)
        // ---- v1.2.35: 오늘 회차별 제출/미제출 · 예약 예정 한 줄 (접힘 카드 · 추가 읽기 0) ----
        val roundMarks = remember(rounds) { com.namwon.safetycheck.data.SafetyCulture.collapsedRoundMarks(rounds) }
        if (roundMarks.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
            ) {
                roundMarks.forEach { mk ->
                    val (bg, fg) = when (mk.tone) {
                        "ok", "summary-ok" -> Color(0xFFE9F9F0) to Color(0xFF047857)
                        "miss", "summary-miss" -> Color(0xFFFEF0EF) to Color(0xFFB42318)
                        "sched" -> Color(0xFFFFF4E0) to Color(0xFFB54708)
                        else -> PillGrayBg to Color(0xFF334155)
                    }
                    Surface(color = bg, shape = RoundedCornerShape(7.dp)) {
                        Text(mk.text, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = fg)
                    }
                }
            }
        }

        /* ---- 펼침(상세) ---- */
        if (expanded) {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Spacer(Modifier.height(8.dp))
                // ---- ① 가입·로그인·기기 배지 + 최근 접속 + 통화번호 ----
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    VehicleJoinPill(vehicle)
                    VehicleLoginPill(vehicle.isLoggedIn)
                    VehicleDevicePill(vehicle)
                }
                if (loginMeta.isNotBlank()) {
                    Text(
                        loginMeta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                // v1.2.18: 통화 가능 번호(contactPhone)가 등록돼 있으면 한눈에 구분 표시 + 📞 전화 버튼은 그 번호로 연결
                if (vehicle.contactPhone.isNotBlank()) {
                    Text(
                        "통화: " + PhoneUtils.pretty(vehicle.contactPhone),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                // v1.2.23: 차량 앱 버전 — 최신이면 초록 칩, 구버전이면 주황 배지 + (업데이트 알람 N/5회)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    CompactChip(
                        versionLabel,
                        if (versionOutdated) PillAmberBg else PillGreenBg,
                        if (versionOutdated) PillAmberFg else PillGreenFg,
                    )
                    if (versionNoticeCount > 0) {
                        Text(
                            " (업데이트 알림 ${versionNoticeCount}/5회)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
                // v1.2.31: 수동 [🔄 업데이트 알림 보내기] — 구버전 차량만 · 이미 최신이면 비활성 · 요청 중이면 (요청됨)
                if (requestedBy != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        val canTap = versionOutdated && !vehicle.manualUpdateNoticePending
                        Surface(
                            color = if (canTap) PillBlueBg else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (canTap) PillBlueFg else MaterialTheme.colorScheme.onSurfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = canTap) { sendUpdateNotice() },
                        ) {
                            Text(
                                if (vehicle.manualUpdateNoticePending) "🔄 업데이트 알림 (요청됨)" else "🔄 업데이트 알림 보내기",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        val statusText = when {
                            !versionOutdated -> "최신 버전이라 보낼 업데이트 알림이 없습니다."
                            vehicle.manualUpdateNoticePending -> "요청됨 · 다음 스케줄러 실행(1분 이내)에 1회 발송"
                            (vehicle.manualUpdateNoticeSentAtMs ?: 0L) > 0L -> "마지막 수동 요청 " + TimeUtils.formatStampSec(vehicle.manualUpdateNoticeSentAtMs ?: 0L) + (if (vehicle.manualUpdateNoticeTargetVersion.isNotBlank()) " · v${vehicle.manualUpdateNoticeTargetVersion}" else "")
                            else -> ""
                        }
                        if (statusText.isNotBlank()) {
                            Text(
                                statusText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (vehicle.manualUpdateNoticePending) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (vehicle.manualUpdateNoticePending) FontWeight.ExtraBold else FontWeight.Normal,
                                maxLines = 2,
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onLoginLog) { Text("로그인 기록") }
                    if (onResetDevice != null) {
                        TextButton(onClick = onResetDevice, enabled = vehicle.boundDeviceId.isNotBlank()) { Text("기기 초기화") }
                    }
                }

                // ---- v1.2.21: 권한 상태 줄 (알림 · GPS) ----
                Surface(color = sectionColor, shape = RoundedCornerShape(11.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "권한 상태",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                permissionStateText(vehicle),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (summary.permWarnings.isNotEmpty()) FontWeight.ExtraBold else FontWeight.Normal,
                                color = if (summary.permWarnings.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val updated = vehicle.permissionsUpdatedAt
                        Text(
                            if (updated != null && updated > 0L) "차량 기기 확인 " + TimeUtils.formatStampSec(updated)
                            else "구버전(미갱신) 차량입니다. 차량이 최신 앱(v1.2.23 이상)을 열면 권한 상태가 자동으로 갱신됩니다.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        if (summary.permWarnings.isNotEmpty()) {
                            val notiOff = summary.permWarnings.any { it.contains("알림") }
                            val gpsOff = summary.permWarnings.any { it.contains("GPS") }
                            val warnText = if (notiOff) {
                                "알림 권한이 꺼져 푸시를 보낼 수 없습니다. 아래 안내를 복사해 보내거나 📞 전화로 켜 달라고 요청하세요." +
                                    if (gpsOff) " 위치(GPS)도 함께 꺼져 있습니다." else ""
                            } else {
                                "위치(GPS)가 꺼져 있으면 현재 위치 날씨를 받을 수 없습니다. [📍 GPS 켜기 알림]으로 차량에 알림을 보내거나 안내를 복사해 보내 주세요."
                            }
                            Text(
                                warnText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            if (gpsOff && !notiOff && !vehicle.hasPushChannel) {
                                Text(
                                    "푸시 수신 수단(앱 토큰·웹 푸시)이 없어 GPS 켜기 알림을 보낼 수 없습니다. 📞 전화로 요청해 주세요.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            if (vehicle.gpsNoticePending) {
                                Text(
                                    "📍 GPS 켜기 알림 전송 대기 중 (5분 이내 1회 발송)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                // v1.2.22: GPS 꺼짐 + 알림 허용 + fcmToken 보유 차량만 [📍 GPS 켜기 알림] 푸시 가능
                                if (vehicle.canSendGpsNotice) {
                                    Surface(
                                        color = PillBlueBg, contentColor = PillBlueFg, shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = !vehicle.gpsNoticePending) { sendGpsNotice() },
                                    ) {
                                        Text(
                                            if (vehicle.gpsNoticePending) "📍 GPS 켜기 알림 (요청됨)" else "📍 GPS 켜기 알림",
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                        )
                                    }
                                }
                                OutlinedButton(onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("권한 켜기 안내", PERMISSION_GUIDE_TEXT))
                                    Toast.makeText(context, "권한 켜기 안내를 복사했습니다. 문자로 보내 주세요.", Toast.LENGTH_SHORT).show()
                                }) { Text("권한 켜기 안내 복사", style = MaterialTheme.typography.labelSmall) }
                                OutlinedButton(onClick = { dialPhone(context, vehicle.callPhone) }) { Text("📞 전화", style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                    }
                }

                // ---- ② 안전메시지 체크 구역 ----
                VehicleRoundBadges(
                    repo = repo, branchId = branchId, date = date, vehicle = vehicle,
                    schedules = schedules, submissions = submissions, branchName = branchName,
                    subInfo = scheduleSubInfo(schedules, vehicle, receipt),
                )

                // ---- ③ 정기점검 3종 구역 ----
                Surface(color = sectionColor, shape = RoundedCornerShape(11.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp)) {
                        Text(
                            "정기점검",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        VehicleInspectionBadges(
                            vehicle = vehicle,
                            vehicleInspections = inspections,
                            branchName = branchName,
                            fillWidth = true,
                            session = session,
                            repo = repo,
                        )
                    }
                }

                // ---- ④ 안전뉴스 구역 ----
                Surface(color = sectionColor, shape = RoundedCornerShape(11.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "안전뉴스",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            NewsViewBadge(newsView)
                        }
                        newsViewRecentText(newsView)?.let { recent ->
                            Text(
                                recent,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // ---- ⑤ 마지막 제출 정보 ----
                Surface(color = sectionColor, shape = RoundedCornerShape(11.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp)) {
                        Text(
                            "마지막 제출",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // v1.2.11: 삭제된 스케줄에 연결된 제출 흔적은 '마지막 제출'에도 표시하지 않습니다 — 현재 살아 있는 회차의 제출만 사용.
                        val latest = rounds.mapNotNull { it.submission }.maxByOrNull { it.submittedAt }
                        if (latest != null) {
                            val totalMsgs = latest.safetyMessages.size
                            val checked = latest.checkedMessageIndices.count { it in 0 until totalMsgs }
                            Text(
                                "제출 ${TimeUtils.formatStampSec(latest.submittedAt)} · BP근무자 ${latest.workerName.ifBlank { "-" }} · 문구 $checked/$totalMsgs 체크 · ${latest.confirmText}",
                                style = MaterialTheme.typography.bodySmall,
                                color = PillGreenFg,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                            if (latest.weather.isNotBlank() || latest.hasPhoto) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 5.dp),
                                ) {
                                    if (latest.weather.isNotBlank()) StatusPill(latest.weather, PillBlueBg, PillBlueFg)
                                    if (latest.hasPhoto && latest.photoBase64 != null) {
                                        PhotoThumbnail(photoBase64 = latest.photoBase64, size = 56, onClick = { onPhotoZoom(latest.photoBase64) })
                                    }
                                }
                            }
                            if (latest.memo.isNotBlank()) {
                                Text("메모: ${latest.memo}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 3.dp))
                            }
                        } else {
                            // v1.2.10: 그날 대상 스케줄이 0건인 차량은 '미제출' 대신 '발송 알림 없음'(회색)
                            val noAlarm = rounds.isEmpty()
                            Text(
                                (if (noAlarm) "발송 알림 없음" else "미제출") + " · ${PhoneUtils.pretty(vehicle.phone)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (noAlarm) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                }

                // ---- ⑥ v1.2.21: [재로그인 알림] — 로그아웃된 차량만 · v1.2.31: FCM 토큰 또는 웹 푸시 보유 기준 ----
                if (!vehicle.isLoggedIn) {
                    Spacer(Modifier.height(8.dp))
                    if (vehicle.hasPushChannel) {
                        OutlinedButton(onClick = { sendReloginNotice() }, modifier = Modifier.fillMaxWidth()) {
                            Text("🔔 재로그인 알림 보내기", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Text(
                            "푸시 수신 수단(앱 토큰·웹 푸시)이 없어 직접 전화(📞) 또는 안내 문자로 요청해 주세요.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
