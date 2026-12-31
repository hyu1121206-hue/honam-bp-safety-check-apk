package com.namwon.safetycheck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
 *  - 배지: ✅ HH:mm 완료 (제출시각) / ❌ HH:mm 미제출 / ⚠ HH:mm 놓침 / ⏳ HH:mm 예정
 *  - 배지를 누르면 해당 회차 제출 상세 팝업
 * v1.2.6: 카드 하단 별도 구역(전체 폭) · 작고 컴팩트한 칩 · 항상 시간순(HH:mm 오름차순) ·
 *  삭제된 daily_schedules 문서에 남은 예전 제출 흔적은 제외(현재 존재하는 회차 기준)
 */
@Composable
fun VehicleRoundBadges(
    repo: SafetyRepository,
    branchId: String,
    date: String,
    vehicle: Vehicle,
    schedules: List<DailySchedule>,
    submissions: List<CheckSubmission>,
    branchName: String = "",
) {
    val rounds = remember(schedules, submissions, date, branchId, vehicle.id) {
        repo.buildVehicleRounds(branchId, date, vehicle.id, schedules, submissions)
            .filter { it.schedule != null }
            .sortedBy { TimeUtils.parseMinutes(it.time) ?: Int.MAX_VALUE }
    }
    var detailRound by remember { mutableStateOf<SafetyRound?>(null) }

    var total = 0
    var done = 0
    for (r in rounds) {
        if (r.schedule?.status != "sent") continue
        total += 1
        if (r.isSubmitted) done += 1
    }
    val summaryText = if (total == 0) "안전메시지 체크: 발송 회차 없음" else "안전메시지 체크: $done / ${total}회 완료"
    val (sumBg, sumFg) = when {
        total == 0 -> PillGrayBg to PillGrayFg
        done == total -> PillGreenBg to PillGreenFg
        done == 0 -> PillRedBg to PillRedFg
        else -> PillAmberBg to PillAmberFg
    }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        )
        Spacer(Modifier.height(6.dp))
        Surface(color = sumBg, contentColor = sumFg, shape = RoundedCornerShape(50)) {
            Text(
                summaryText,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
            )
        }
        Spacer(Modifier.height(4.dp))
        if (rounds.isEmpty()) {
            Text(
                "이 날짜에는 알림 회차가 없습니다.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // 회차 칩 — 작고 컴팩트하게 한 줄에 2개씩, 항상 시간순
        rounds.chunked(2).forEach { pair ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                pair.forEach { r ->
                    val sub = r.submission
                    val timeTxt = r.time.ifBlank { sub?.scheduledTime?.takeIf { it.isNotBlank() } ?: "-" }
                    val text: String
                    val bg: Color
                    val fg: Color
                    if (sub != null) {
                        text = "✅ $timeTxt 완료 (${TimeUtils.formatClock(sub.submittedAt)})"
                        bg = PillGreenBg; fg = PillGreenFg
                    } else if (r.schedule?.status == "sent") {
                        text = "❌ $timeTxt 미제출"
                        bg = PillRedBg; fg = PillRedFg
                    } else if (r.schedule?.isMissed == true) {
                        text = "⚠ $timeTxt 놓침"
                        bg = PillRedBg; fg = PillRedFg
                    } else {
                        text = "⏳ $timeTxt 예정"
                        bg = PillGrayBg; fg = PillGrayFg
                    }
                    Surface(
                        color = bg, contentColor = fg, shape = RoundedCornerShape(50),
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { detailRound = r },
                    ) {
                        Text(
                            text,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.height(3.dp))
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

/** 회차 제출 상세 팝업 — BP근무자 · 문구 체크 N/M · 체크리스트 · 날씨·사진·메모 (웹 rounds.js 와 동일) */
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
    val title = (if (timeTxt.isNotBlank()) "$timeTxt " else "") + "회차 제출 상세"
    var zoomPhoto by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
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
                        "${timeTxt.ifBlank { "-" }} ${if (isSent) "미제출" else if (isMissed) "놓침" else "예정"}",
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusPill("✅ 제출 완료", PillGreenBg, PillGreenFg)
                        StatusPill("제출 ${TimeUtils.formatStamp(sub.submittedAt)}", PillBlueBg, PillBlueFg)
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } },
    )

    zoomPhoto?.let { b64 -> PhotoZoomDialog(photoBase64 = b64, onDismiss = { zoomPhoto = null }) }
}
