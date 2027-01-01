package com.namwon.safetycheck.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.namwon.safetycheck.data.CheckSubmission
import com.namwon.safetycheck.data.DailySchedule
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.SafetyRound
import com.namwon.safetycheck.data.TimeUtils
import com.namwon.safetycheck.data.Vehicle

/**
 * v1.2.4: 관리자(소팀장·본부·마스터) 현황 탭 — 차량 카드용 회차 요약 + 회차별 상태 배지.
 *  - 요약: "안전메시지 체크: X / N회 완료" (완료 초록 · 일부 주황/빨강 · 발송 회차 없음 회색)
 *  - 배지: ✅ MM-DD HH:mm 완료 (MM-DD HH:mm:ss) / ❌ MM-DD HH:mm 미제출 / ⚠ MM-DD HH:mm 놓침 / ⏳ MM-DD HH:mm 예정
 *  - 배지를 누르면 해당 회차 제출 상세 팝업
 * v1.2.6: 카드 하단 별도 구역(전체 폭) · 작고 컴팩트한 칩 · 항상 시간순(HH:mm 오름차순) ·
 *  삭제된 daily_schedules 문서에 남은 예전 제출 흔적은 제외(현재 존재하는 회차 기준)
 * v1.2.8: 별도 박스형 구역 · 회차 칩에 날짜+시각(MM-DD HH:mm) · 제출 시각은 초까지(MM-DD HH:mm:ss) ·
 *  예정/발송/확인(앱 열기) 시각 한 줄 서브 정보 · 실제 회차 기준 상태 배지(웹 rounds.js 와 동일 규칙)
 */

data class StatusBadge(val text: String, val bg: Color, val fg: Color)

data class RoundStatusSummary(
    val total: Int = 0,
    val done: Int = 0,
    val unsubmitted: Int = 0,
    val missed: Int = 0,
    val pending: Int = 0,
    val submittedAny: Int = 0,
)

data class BranchRoundSummary(
    val targetVehicles: Int = 0,
    val unsubmittedVehicles: Int = 0,
    val submittedVehicles: Int = 0,
    val sentSlots: Int = 0,
    val doneSlots: Int = 0,
    val pendingSlots: Int = 0,
    val missedSlots: Int = 0,
)

/** 차량의 현재 존재하는 스케줄 회차 목록(시간순) — 웹 roundsOfVehicle 과 동일 */
fun vehicleRoundsOf(
    repo: SafetyRepository,
    branchId: String,
    date: String,
    vehicleId: String,
    schedules: List<DailySchedule>,
    submissions: List<CheckSubmission>,
): List<SafetyRound> =
    repo.buildVehicleRounds(branchId, date, vehicleId, schedules, submissions)
        .filter { it.schedule != null }
        .sortedBy { TimeUtils.parseMinutes(it.time) ?: Int.MAX_VALUE }

/** 회차 날짜 라벨 "MM-DD" — 스케줄/제출 날짜, 없으면 보고 있는 날짜 */
fun roundDateLabel(round: SafetyRound, fallbackDate: String): String {
    val raw = round.schedule?.date?.takeIf { it.isNotBlank() }
        ?: round.submission?.date?.takeIf { it.isNotBlank() }
        ?: fallbackDate
    return if (raw.length >= 10) raw.substring(5, 10) else raw
}

/** v1.2.8: 회차별 상태 집계 — 발송 완료(status "sent") 회차만 total/done/unsubmitted 에 반영 */
fun roundStatusSummary(rounds: List<SafetyRound>): RoundStatusSummary {
    var total = 0; var done = 0; var unsubmitted = 0; var missed = 0; var pending = 0; var submittedAny = 0
    for (r in rounds) {
        if (r.isSubmitted) submittedAny += 1
        val sc = r.schedule ?: continue
        when {
            sc.status == "sent" -> {
                total += 1
                if (r.isSubmitted) done += 1 else unsubmitted += 1
            }
            sc.isMissed -> missed += 1
            else -> pending += 1
        }
    }
    return RoundStatusSummary(total, done, unsubmitted, missed, pending, submittedAny)
}

/** v1.2.8: 차량 상태 배지 — 실제 회차별 미제출이 있으면 '제출 완료'가 아니라 '미제출 N회'
 *  v1.2.10: 그날 이 차량 대상 스케줄이 0건이면 '발송 알림 없음'(회색) */
fun vehicleStatusBadge(
    rounds: List<SafetyRound>,
    submissions: List<CheckSubmission>,
    hasReceipt: Boolean = false,
): StatusBadge {
    if (rounds.isEmpty()) return StatusBadge("발송 알림 없음", PillGrayBg, PillGrayFg)
    val st = roundStatusSummary(rounds)
    // v1.2.23(추가): 하루 2~4건 이상 다중 체크리스트 — 완료 N/M · 미제출 K (N/M) · 예정 M건 으로 집계 표시
    if (rounds.size >= 2) {
        if (st.unsubmitted > 0) return StatusBadge("미제출 ${st.unsubmitted} (${st.done}/${st.total})", if (st.done > 0) PillAmberBg else PillRedBg, if (st.done > 0) PillAmberFg else PillRedFg)
        if (st.total > 0 && st.done == st.total) return StatusBadge("완료 ${st.done}/${st.total}", PillGreenBg, PillGreenFg)
        if (st.total == 0 && st.missed == 0 && st.pending > 0) return StatusBadge("예정 ${st.pending}건", PillGrayBg, PillGrayFg)
    }
    return when {
        st.unsubmitted > 0 -> StatusBadge("미제출 ${st.unsubmitted}회", PillRedBg, PillRedFg)
        st.total > 0 && st.done == st.total -> StatusBadge("제출 완료", PillGreenBg, PillGreenFg)
        // v1.2.11: 삭제된 스케줄에 남은 제출 흔적이 아니라 현재 살아 있는 회차에 짝지어진 제출만 인정
        st.total == 0 && rounds.any { it.submission != null } -> StatusBadge("제출 완료", PillGreenBg, PillGreenFg)
        st.missed > 0 -> StatusBadge("발송 놓침", PillRedBg, PillRedFg)
        hasReceipt -> StatusBadge("수신됨(미제출)", PillBlueBg, PillBlueFg)
        st.pending > 0 -> StatusBadge("발송 전", PillGrayBg, PillGrayFg)
        else -> StatusBadge("미발송", PillGrayBg, PillGrayFg)
    }
}

/** v1.2.8: 소팀 전체의 회차 기준 집계 (대상 차량 = 그날 발송 대상 스케줄이 있는 차량) */
fun branchRoundSummary(
    repo: SafetyRepository,
    branchId: String,
    date: String,
    vehicles: List<Vehicle>,
    schedules: List<DailySchedule>,
    submissionsByVehicle: Map<String, List<CheckSubmission>>,
): BranchRoundSummary {
    var targetVehicles = 0; var unsubmittedVehicles = 0; var submittedVehicles = 0
    var sentSlots = 0; var doneSlots = 0; var pendingSlots = 0; var missedSlots = 0
    for (v in vehicles) {
        val rounds = vehicleRoundsOf(repo, branchId, date, v.id, schedules, submissionsByVehicle[v.id] ?: emptyList())
        val st = roundStatusSummary(rounds)
        if (rounds.isNotEmpty()) targetVehicles += 1
        sentSlots += st.total; doneSlots += st.done; pendingSlots += st.pending; missedSlots += st.missed
        if (st.unsubmitted > 0) unsubmittedVehicles += 1
        else if (st.submittedAny > 0) submittedVehicles += 1
    }
    return BranchRoundSummary(targetVehicles, unsubmittedVehicles, submittedVehicles, sentSlots, doneSlots, pendingSlots, missedSlots)
}

/** v1.2.8: 소팀 헤더 우측 상태 배지 — 실제 회차별 미제출이 있으면 '전원 제출' 대신 '미제출 N대' / '진행중' */
fun branchStatusBadge(sum: BranchRoundSummary, hasSchedule: Boolean): StatusBadge = when {
    sum.unsubmittedVehicles > 0 -> StatusBadge("미제출 ${sum.unsubmittedVehicles}대", PillRedBg, PillRedFg)
    sum.sentSlots == 0 -> if (hasSchedule) StatusBadge("발송 전", PillBlueBg, PillBlueFg) else StatusBadge("일정 없음", PillGrayBg, PillGrayFg)
    sum.pendingSlots > 0 || sum.missedSlots > 0 -> StatusBadge("진행중", PillAmberBg, PillAmberFg)
    sum.targetVehicles > 0 && sum.submittedVehicles >= sum.targetVehicles -> StatusBadge("전원 제출", PillGreenBg, PillGreenFg)
    else -> StatusBadge("진행중", PillAmberBg, PillAmberFg)
}

@Composable
fun VehicleRoundBadges(
    repo: SafetyRepository,
    branchId: String,
    date: String,
    vehicle: Vehicle,
    schedules: List<DailySchedule>,
    submissions: List<CheckSubmission>,
    branchName: String = "",
    subInfo: String = "",
) {
    val rounds = remember(schedules, submissions, date, branchId, vehicle.id) {
        vehicleRoundsOf(repo, branchId, date, vehicle.id, schedules, submissions)
    }
    var detailRound by remember { mutableStateOf<SafetyRound?>(null) }
    val summary = roundStatusSummary(rounds)
    val total = summary.total
    val done = summary.done
    // v1.2.8: 발송 전(예정)만 있거나 놓침만 있는 경우도 모순 없이 안내
    val summaryText = when {
        total > 0 -> "안전메시지 체크: $done / ${total}회 완료"
        summary.pending > 0 -> "안전메시지 체크: 발송 전 (예정 ${summary.pending}회)"
        summary.missed > 0 -> "안전메시지 체크: 발송 놓침 ${summary.missed}회"
        else -> "안전메시지 체크: 발송 알림 없음"
    }
    val (sumBg, sumFg) = when {
        total > 0 -> when {
            done == total -> PillGreenBg to PillGreenFg
            done == 0 -> PillRedBg to PillRedFg
            else -> PillAmberBg to PillAmberFg
        }
        summary.missed > 0 && summary.pending == 0 -> PillRedBg to PillRedFg
        else -> PillGrayBg to PillGrayFg
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(11.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp)) {
            Surface(color = sumBg, contentColor = sumFg, shape = RoundedCornerShape(50)) {
                Text(
                    summaryText,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            Spacer(Modifier.height(5.dp))
            if (rounds.isEmpty()) {
                Text(
                    "이 날짜에는 발송된 안전 알림이 없습니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // v1.2.23(추가): 회차별 항목을 시각순 1줄 컴팩트 행으로 정리 — 06:00 · ✅ 완료 / 14:00 · ❌ 미제출 / 18:00 · ⏰ 예정
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                rounds.forEach { r ->
                    val sub = r.submission
                    val timeTxt = r.time.ifBlank { sub?.scheduledTime?.takeIf { it.isNotBlank() } ?: "-" }
                    val whenTxt = "${roundDateLabel(r, date)} $timeTxt".trim()
                    val statusTxt: String
                    val bg: Color
                    val fg: Color
                    val subTxt: String
                    if (sub != null) {
                        statusTxt = "✅ 완료"; bg = PillGreenBg; fg = PillGreenFg
                        subTxt = "제출 ${TimeUtils.formatStampSec(sub.submittedAt)}"
                    } else if (r.schedule?.status == "sent") {
                        statusTxt = "❌ 미제출"; bg = PillRedBg; fg = PillRedFg; subTxt = whenTxt
                    } else if (r.schedule?.isMissed == true) {
                        statusTxt = "⚠ 놓침"; bg = PillRedBg; fg = PillRedFg; subTxt = whenTxt
                    } else {
                        statusTxt = "⏰ 예정"; bg = PillGrayBg; fg = PillGrayFg; subTxt = whenTxt
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { detailRound = r }.padding(vertical = 5.dp),
                    ) {
                        Text(
                            timeTxt,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(46.dp),
                        )
                        Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(50)) {
                            Text(
                                statusTxt,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1, softWrap = false,
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            subTxt,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
            if (subInfo.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    subInfo,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    detailRound?.let { r ->
        RoundSubmissionDetailDialog(
            round = r,
            vehicle = vehicle,
            date = date,
            branchName = branchName,
            onDismiss = { detailRound = null },
        )
    }
}

/** 회차 제출 상세 팝업 — BP근무자 · 문구 체크 N/M · 체크리스트 · 날씨·사진·메모 (웹 rounds.js 와 동일)
 *  v1.2.11: 배지 줄을 FlowRow 로 감싸 폭이 부족하면 배지 단위로 줄바꿈(글자 세로 찌그러짐 방지) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoundSubmissionDetailDialog(
    round: SafetyRound,
    vehicle: Vehicle,
    date: String,
    branchName: String,
    onDismiss: () -> Unit,
) {
    val sub = round.submission
    val timeTxt = round.time.ifBlank { sub?.scheduledTime?.takeIf { it.isNotBlank() } ?: "" }
    val whenTxt = "${roundDateLabel(round, date)} $timeTxt".trim()
    val title = (if (whenTxt.isNotBlank()) "$whenTxt " else "") + "회차 제출 상세"
    var zoomPhoto by remember { mutableStateOf<String?>(null) }

    // v1.2.18: SafeDialog — 제목·닫기 버튼 고정, 가운데 본문만 스크롤(상태바·내비게이션 바에 가려지지 않음)
    SafeDialog(
        onDismissRequest = onDismiss,
        title = title,
        buttons = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("닫기") }
        },
    ) {
        Column {
                Text(
                    listOf(branchName, vehicle.displayTitle, "${TimeUtils.dayLabel(date)} ($date)")
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                if (sub == null) {
                    val isSent = round.schedule?.status == "sent"
                    val isMissed = round.schedule?.isMissed == true
                    val stText = when {
                        isSent -> "아직 제출하지 않았습니다 (미제출)."
                        isMissed -> "발송 시각이 지나 알림이 발송되지 못했습니다 (놓침)."
                        else -> "아직 알림 발송 전입니다 (예정)."
                    }
                    StatusPill(
                        "${whenTxt.ifBlank { "-" }} ${if (isSent) "미제출" else if (isMissed) "놓침" else "예정"}",
                        if (isSent || isMissed) PillRedBg else PillGrayBg,
                        if (isSent || isMissed) PillRedFg else PillGrayFg,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(stText, style = MaterialTheme.typography.bodySmall)
                    if (round.messages.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("안전 문구 (${round.messages.size}개)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        round.messages.forEachIndexed { i, m ->
                            Text("${i + 1}. $m", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        StatusPill("✅ 제출 완료", PillGreenBg, PillGreenFg)
                        StatusPill("제출 ${TimeUtils.formatStampSec(sub.submittedAt)}", PillBlueBg, PillBlueFg)
                        StatusPill("BP근무자 ${sub.workerName.ifBlank { "-" }}", PillGrayBg, PillGrayFg)
                    }
                    val msgs = sub.safetyMessages
                    val totalMsgs = msgs.size
                    val checked = sub.checkedMessageIndices.count { it in 0 until totalMsgs }
                    Spacer(Modifier.height(8.dp))
                    Text("① 안전 문구 확인 체크 ($checked/$totalMsgs)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    msgs.forEachIndexed { i, m ->
                        val ok = i in sub.checkedMessageIndices
                        Text(
                            (if (ok) "✓ " else "○ ") + m,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (ok) PillGreenFg else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("② 체크리스트 (${sub.checkedItems.size}개)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    if (sub.checkedItems.isEmpty()) {
                        Text("체크리스트 기록이 없습니다.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    sub.checkedItems.forEach { t -> Text("✓ $t", style = MaterialTheme.typography.bodySmall) }
                    Spacer(Modifier.height(8.dp))
                    Text("③ 날씨·환경 / 사진 / 메모", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (sub.weather.isNotBlank()) StatusPill(sub.weather, PillBlueBg, PillBlueFg)
                        Text("확인완료 '${sub.confirmText}'", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (sub.hasPhoto && sub.photoBase64 != null) {
                        Spacer(Modifier.height(4.dp))
                        PhotoThumbnail(photoBase64 = sub.photoBase64, size = 72, onClick = { zoomPhoto = sub.photoBase64 })
                    }
                    if (sub.memo.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text("특이사항 메모: ${sub.memo}", style = MaterialTheme.typography.bodySmall)
                    }
                }
        }
    }

    zoomPhoto?.let { b64 -> PhotoZoomDialog(photoBase64 = b64, onDismiss = { zoomPhoto = null }) }
}
