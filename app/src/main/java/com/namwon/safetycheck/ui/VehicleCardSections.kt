package com.namwon.safetycheck.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.namwon.safetycheck.data.CheckSubmission
import com.namwon.safetycheck.data.DailySchedule
import com.namwon.safetycheck.data.MonthlyInspection
import com.namwon.safetycheck.data.NewsView
import com.namwon.safetycheck.data.PhoneUtils
import com.namwon.safetycheck.data.PushReceipt
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.TimeUtils
import com.namwon.safetycheck.data.Vehicle

/**
 * v1.2.8: 관리자 현황(마스터·본부) · 소팀장 오늘 현황 공용 — 차량 카드 항목별 구역 분리 (웹 vehiclecard.js 와 동일).
 *  ① 헤더(호출부호 + 가입·로그인 배지 + 우측 [로그인 기록]·[전화] 아이콘 + 상태 배지)
 *  ② 안전메시지 체크(별도 박스 · MM-DD HH:mm 칩 · 제출 시각 초까지 · 예정/발송/확인 한 줄 서브 정보)
 *  ③ 정기점검 3종(3등분 그리드 · 클릭 시 상세 모달)
 *  ④ 안전뉴스(배지 + 최근 시청 한 줄 말줄임)
 *  ⑤ 마지막 제출 정보(제출 시각 초까지 + 날씨 태그)
 */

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
) {
    val context = LocalContext.current
    val rounds = remember(schedules, submissions, date, branchId, vehicle.id) {
        vehicleRoundsOf(repo, branchId, date, vehicle.id, schedules, submissions)
    }
    val badge = vehicleStatusBadge(rounds, submissions, hasReceipt = receipt != null)
    val loginMeta = vehicleLoginMeta(vehicle)
    val sectionColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)

    Column(Modifier.fillMaxWidth()) {
        // ---- ① 헤더 줄 ----
        Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(vehicle.displayTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VehicleJoinPill(vehicle)
                    VehicleLoginPill(vehicle.isLoggedIn)
                    VehicleDevicePill(vehicle)
                }
                if (loginMeta.isNotBlank()) {
                    Text(
                        loginMeta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // v1.2.18: 통화 가능 번호(contactPhone)가 등록돼 있으면 한눈에 구분 표시 + 📞 전화 버튼은 그 번호로 연결
                if (vehicle.contactPhone.isNotBlank()) {
                    Text(
                        "통화: " + PhoneUtils.pretty(vehicle.contactPhone),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                StatusPill(badge.text, badge.bg, badge.fg)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onLoginLog) { Text("로그인 기록") }
                    if (onResetDevice != null) {
                        TextButton(onClick = onResetDevice, enabled = vehicle.boundDeviceId.isNotBlank()) { Text("기기 초기화") }
                    }
                    IconButton(onClick = { dialPhone(context, vehicle.callPhone) }) {
                        Icon(Icons.Default.Phone, contentDescription = if (vehicle.contactPhone.isNotBlank()) "전화 (통화 가능 번호)" else "전화", tint = MaterialTheme.colorScheme.primary)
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
    }
}
