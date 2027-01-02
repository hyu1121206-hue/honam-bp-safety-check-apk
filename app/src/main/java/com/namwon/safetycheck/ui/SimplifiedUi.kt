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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namwon.safetycheck.data.SafetyCulture
import com.namwon.safetycheck.data.WeatherRepo

/**
 * v1.2.35: 심플 리디자인 공용 컴포저블 (웹앱 1:1 대응)
 *  - TodoHeroCard: 대원 홈 '지금 할 일' 1장 크게
 *  - ReservedRoundCard: 예약 예정 카드(주황 테두리 · 예약 시각 도달 시 자동 활성화)
 *  - WeatherOneLineCard: 오늘 날씨 1줄(기존 GPS 날씨 모듈 재사용)
 *  - SafetyCultureCard: 오늘의 안전문화(주간/야간 작성 시간 · 이달 정기점검 · 슬로건 · 뉴스 확인하기→)
 *  - ManagerKpiRow: 관리자 오늘 현황 핵심 숫자 KPI 3칸
 */

@Composable
fun TodoHeroCard(
    title: String,
    subtitle: String,
    buttonLabel: String? = null,
    tone: String = "todo",
    onButton: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = when (tone) {
        "done" -> listOf(Color(0xFF0E9F6E), Color(0xFF047857))
        "wait" -> listOf(Color(0xFF475569), Color(0xFF334155))
        else -> listOf(Color(0xFF1D4ED8), Color(0xFF092E86))
    }
    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(colors), RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 15.dp),
        ) {
            Text("지금 할 일", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(subtitle, color = Color.White.copy(alpha = 0.92f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            if (buttonLabel != null && onButton != null) {
                Spacer(Modifier.height(11.dp))
                Button(
                    onClick = onButton,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF1D4ED8)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(buttonLabel, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp) }
            }
        }
    }
}

@Composable
fun ReservedRoundCard(
    time: String,
    dayNight: String,
    reached: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color(0xFFFFFBF2),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xFFF5A524)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = Color(0xFFFFF1D6), contentColor = Color(0xFFB54708), shape = RoundedCornerShape(999.dp)) {
                    Text("예약 예정", modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.width(8.dp))
                Text("$time $dayNight 안전체크", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0B1B3A))
            }
            Spacer(Modifier.height(5.dp))
            Text(
                if (reached) "예약 시각이 되었어요. 지금 작성할 수 있습니다." else "미리 확인해 두세요. ${time}에 작성 버튼이 열려요.",
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF64748B),
            )
            Spacer(Modifier.height(9.dp))
            Button(
                onClick = onClick,
                enabled = reached,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF1D4ED8),
                    contentColor = Color.White,
                    disabledContainerColor = Color(0xFFE7ECF3),
                    disabledContentColor = Color(0xFF64748B),
                ),
                shape = RoundedCornerShape(11.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (reached) "지금 작성하기 →" else "${time}에 작성 활성화", fontWeight = FontWeight.Bold, fontSize = 13.sp) }
        }
    }
}

@Composable
fun WeatherOneLineCard(state: WeatherUiState, onOpenDetail: () -> Unit, modifier: Modifier = Modifier) {
    val w = state.snapshot
    val desc = w?.let { WeatherRepo.info(it.code) }
    Surface(
        color = Color(0xFFEAF4FF),
        contentColor = Color(0xFF10203A),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onOpenDetail),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (w != null && desc != null) {
                Text(desc.emoji, fontSize = 18.sp)
                Spacer(Modifier.width(6.dp))
                Text(WeatherRepo.fmtTemp(w.tempC), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.width(6.dp))
                Text(desc.label, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                val risk = weatherRiskBadgeText(w)
                if (risk != null) StatusPill(risk, PillBlueBg, PillBlueFg)
            } else if (state.error != null) {
                Text("⚠️ 날씨 정보를 불러오지 못했어요", fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            } else {
                Text("🌤️ 오늘 날씨 불러오는 중…", fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
        }
    }
}

private fun weatherRiskBadgeText(w: com.namwon.safetycheck.data.WeatherSnapshot): String? {
    val group = WeatherRepo.info(w.code).group
    when (group) {
        "snow" -> return "❄️ 결빙·눈 주의"
        "fog" -> return "🌫️ 안개 주의"
        "rain", "drizzle", "shower" -> return "🌧️ 강수 주의"
        "thunder" -> return "⛈️ 뇌우 주의"
    }
    if (w.minC != null && w.minC <= -5.0) return "🥶 한파 주의"
    if (w.maxC != null && w.maxC >= 33.0) return "🥵 폭염 주의"
    if (w.precipProb != null && w.precipProb >= 50) return "☔ 강수 주의"
    return null
}

@Composable
fun SafetyCultureCard(
    nowMs: Long = System.currentTimeMillis(),
    onGoNews: (() -> Unit)? = null,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val inspText = SafetyCulture.monthlyInspectionItems(nowMs).joinToString(" / ") { "${it.label} 점검 · ${it.text}" }
    val slogan = SafetyCulture.sloganFor(nowMs)
    SectionCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🛡️ 오늘의 안전문화", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0B1B3A), modifier = Modifier.weight(1f))
            if (compact) Text("매일 챙겨 보세요", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF64748B))
        }
        Spacer(Modifier.height(8.dp))
        CultureRow("주간근무자", SafetyCulture.PLEDGE_WINDOW_DAY, "지나면 지각 제출", Color(0xFFEAF3FF), Color(0xFF1D4ED8))
        Spacer(Modifier.height(5.dp))
        CultureRow("야간근무자", SafetyCulture.PLEDGE_WINDOW_NIGHT, "지나면 지각 제출", Color(0xFFEEF0FF), Color(0xFF4338CA))
        Spacer(Modifier.height(5.dp))
        CultureRow("이달 정기점검", inspText, null, Color(0xFFE9F9F0), Color(0xFF047857))
        Spacer(Modifier.height(9.dp))
        Surface(color = Color(0xFFFBFCFF), shape = RoundedCornerShape(10.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFE2E8F0)), modifier = Modifier.fillMaxWidth()) {
            Text("💙 $slogan", modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0B1B3A))
        }
        Spacer(Modifier.height(7.dp))
        // v1.2.36: 대원 안전의식 문구
        Surface(color = Color(0xFFF0F7FF), shape = RoundedCornerShape(10.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFD6E6FB)), modifier = Modifier.fillMaxWidth()) {
            Text("💪 ${SafetyCulture.AWARENESS_TEXT}", modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1D4ED8))
        }
        Spacer(Modifier.height(8.dp))
        Surface(
            color = Color(0xFFFFF5F5),
            shape = RoundedCornerShape(10.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF6C7C7)),
            modifier = Modifier.fillMaxWidth().then(if (onGoNews != null) Modifier.clip(RoundedCornerShape(10.dp)).clickable { onGoNews() } else Modifier),
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(8.dp).height(8.dp).clip(RoundedCornerShape(999.dp)).background(Color(0xFFDC2626)))
                Spacer(Modifier.width(8.dp))
                Text("오늘 안전사고 뉴스 확인하기", color = Color(0xFFB42318), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (onGoNews != null) Text("→", color = Color(0xFFB42318), fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun CultureRow(title: String, value: String, note: String?, bg: Color, titleColor: Color) {
    Surface(color = bg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = titleColor)
            Spacer(Modifier.width(8.dp))
            Text(value, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0B1B3A), modifier = Modifier.weight(1f))
            if (note != null) Text(note, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF64748B))
        }
    }
}

@Composable
fun ManagerKpiRow(
    checkDone: Int,
    checkTotal: Int,
    pledgeDone: Int,
    pledgeTotal: Int,
    inspectDone: Int,
    inspectTotal: Int,
    onCheck: () -> Unit,
    onPledge: () -> Unit,
    onInspect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KpiBox("안전체크", "$checkDone/$checkTotal", if (checkTotal > 0 && checkDone < checkTotal) "미제출 ${checkTotal - checkDone}" else "", Color(0xFFB42318), onCheck, Modifier.weight(1f))
        KpiBox("안전다짐", "$pledgeDone/$pledgeTotal", if (pledgeTotal > 0 && pledgeDone < pledgeTotal) "미작성 ${pledgeTotal - pledgeDone}" else "", Color(0xFFB54708), onPledge, Modifier.weight(1f))
        KpiBox("정기점검", "$inspectDone/$inspectTotal", if (inspectTotal > 0 && inspectDone < inspectTotal) "미완료 ${inspectTotal - inspectDone}" else "", Color(0xFF047857), onInspect, Modifier.weight(1f), tinted = true)
    }
}

/** v1.2.36: 구버전 N대 — 1대 이상 있을 때만 보여 주는 얇은 1줄 배너 (0대면 화면에서 완전히 숨김) */
@Composable
fun OutdatedOneLineBanner(count: Int, onSend: () -> Unit, modifier: Modifier = Modifier) {
    if (count <= 0) return
    Surface(
        color = Color(0xFFFFFBF2),
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFDE3B5)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("구버전 ${count}대", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = PillAmberFg, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onSend, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                Text("알림 보내기", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun KpiBox(label: String, value: String, sub: String, subColor: Color, onClick: () -> Unit, modifier: Modifier = Modifier, tinted: Boolean = false) {
    Surface(
        color = if (tinted) Color(0xFFF4F8FF) else Color.White,
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (tinted) Color(0xFFC9DCFA) else Color(0xFFDCE5F2)),
        modifier = modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(horizontal = 11.dp, vertical = 10.dp)) {
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF64748B))
            Text(value, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0B1B3A), textAlign = TextAlign.Start)
            if (sub.isNotBlank()) Text(sub, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = subColor)
        }
    }
}
