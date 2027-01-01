package com.namwon.safetycheck.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.namwon.safetycheck.data.MajorDisasterAlert
import com.namwon.safetycheck.data.MajorDisasterFeed
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.TimeUtils

/**
 * v1.2.25: ⚠️ 중대재해 알림 — 차량(대원) · 소팀장(지사팀장) · 본부 · 마스터 [중대재해] 탭 공용 화면.
 *
 *  · 데이터: Firestore system_config/major_disaster_alerts (GitHub Actions 2시간마다 자동 수집·갱신)
 *  · 카드: 발생일 + 사고 유형 배지(추락/끼임/감전/질식/화재·폭발/기타 색상 구분) + 지역/업종
 *          + 제목 + 1~2줄 요약 + 재발 방지 수칙 강조 박스 + [공식 원문 보기 ↗]
 *  · 맨 위: 최근 자동 갱신 시각 · 빈 상태 안내 · 새로고침
 */
private data class DisasterTypeStyle(val emoji: String, val bg: Color, val fg: Color, val bar: Color)

private fun disasterStyle(type: String): DisasterTypeStyle = when (type) {
    "추락" -> DisasterTypeStyle("⬇️", Color(0xFFFDE7E7), Color(0xFFB42318), Color(0xFFB42318))
    "끼임" -> DisasterTypeStyle("⚙️", Color(0xFFFFF1D6), Color(0xFF8A5A00), Color(0xFFD97706))
    "감전" -> DisasterTypeStyle("⚡", Color(0xFFEDE9FE), Color(0xFF5B21B6), Color(0xFF5B21B6))
    "질식" -> DisasterTypeStyle("🌫️", Color(0xFFE1ECFF), Color(0xFF003594), Color(0xFF003594))
    "화재·폭발" -> DisasterTypeStyle("🔥", Color(0xFFFFE4D6), Color(0xFFC2410C), Color(0xFFC2410C))
    else -> DisasterTypeStyle("⚠️", Color(0xFFE9EDF3), Color(0xFF475467), Color(0xFF667085))
}

@Composable
fun MajorDisasterTab(repo: SafetyRepository, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var feed by remember { mutableStateOf<MajorDisasterFeed?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(reloadKey) {
        busy = true
        message = null
        val res = runCatchingCancellable { repo.getMajorDisasterAlerts() }.getOrNull()
        if (res != null) {
            feed = res
        } else if (feed == null) {
            message = "중대재해 알림을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요."
        }
        loading = false
        busy = false
    }

    val alerts = feed?.alerts ?: emptyList()
    val updatedText = feed?.updatedAt?.takeIf { it > 0L }?.let { TimeUtils.formatFullDateTime(it) }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        // ---- 맨 위: 최근 자동 갱신 시각 · 건수 ----
        SectionCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "⚠️ 중대재해 알림",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (alerts.isNotEmpty()) StatusPill("중대재해 ${alerts.size}건", PillRedBg, PillRedFg)
                else StatusPill("준비 중", PillGrayBg, PillGrayFg)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "최근 산업현장 중대재해 사례와 재발 방지 수칙을 자동으로 모아 보여 줍니다. 2시간마다 자동 갱신되며, 새 소식이 올라오면 앱 알림으로 알려드립니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .background(PillBlueBg, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        if (updatedText != null) "🔄 최근 자동 갱신 시각 · $updatedText" else "🔄 최근 자동 갱신 시각 · 아직 없음",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = PillBlueFg,
                    )
                }
                OutlinedButton(onClick = { reloadKey++ }, enabled = !busy) {
                    Text(if (busy) "불러오는 중…" else "새로고침", fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "※ 보도·공식 발표 내용을 요약한 참고 자료이며, 사고 조사 결과는 공식 원문에서 확인하세요.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (message != null) {
            Spacer(Modifier.height(8.dp))
            MessageBanner(message)
        }

        if (loading) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("중대재해 알림을 불러오는 중…", style = MaterialTheme.typography.bodySmall)
            }
        } else if (alerts.isEmpty()) {
            Spacer(Modifier.height(16.dp))
            EmptyHint("아직 등록된 중대재해 알림이 없습니다.\n자동 수집이 완료되면 최신 중대재해 사례가 여기에 표시됩니다.")
        } else {
            Spacer(Modifier.height(4.dp))
            alerts.forEach { alert ->
                Spacer(Modifier.height(10.dp))
                MajorDisasterCard(alert = alert, onOpenUrl = { url ->
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    }
                })
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun MajorDisasterCard(alert: MajorDisasterAlert, onOpenUrl: (String) -> Unit) {
    val style = disasterStyle(alert.type)
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))
    ) {
        // 왼쪽 사고 유형 색상 바
        Box(
            Modifier
                .background(style.bar, RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp))
                .width(5.dp)
                .heightIn(min = 120.dp)
        ) {}
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            // ① 발생일 + 사고 유형 배지 + 지역/업종
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill("${style.emoji} ${alert.type}", style.bg, style.fg)
                if (alert.date.isNotBlank()) {
                    Text(
                        alert.date,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            if (alert.locationLine.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    alert.locationLine,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            // ② 제목 · 요약
            Text(alert.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (alert.summary.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    alert.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // ③ 재발 방지 수칙 강조 박스
            if (alert.prevention.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFFFF7E6), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text("🦺 재발 방지 수칙", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold, color = Color(0xFF8A5A00))
                    Spacer(Modifier.height(2.dp))
                    Text(alert.prevention, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = Color(0xFF5C3D00))
                }
            }
            Spacer(Modifier.height(8.dp))
            // ④ 출처 · 공식 원문 보기 ↗
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (alert.source.isNotBlank()) "출처 · ${alert.source}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (alert.url.isNotBlank()) {
                    OutlinedButton(onClick = { onOpenUrl(alert.url) }) {
                        Text("공식 원문 보기 ↗", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
