package com.namwon.safetycheck.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.window.Dialog
import com.namwon.safetycheck.data.NewsView
import com.namwon.safetycheck.data.SafetyNews
import com.namwon.safetycheck.data.SafetyNewsItem
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.TimeUtils
import com.namwon.safetycheck.data.WeatherRepo
import com.namwon.safetycheck.data.WeatherSnapshot

/** v1.2.12: GPS 날씨 상태 (차량 홈 · 안전뉴스 탭 · 소팀장/본부/마스터 안전뉴스 탭 공용) */
class WeatherUiState(
    val loading: Boolean = true,
    val snapshot: WeatherSnapshot? = null,
    val error: String? = null,
    val onRefresh: () -> Unit = {},
)

@Composable
fun rememberWeatherState(): WeatherUiState {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf(runCatching { WeatherRepo.readCache(context) }.getOrNull()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var forceNext by remember { mutableStateOf(false) }
    LaunchedEffect(refreshKey) {
        loading = true
        val (snap, err) = WeatherRepo.load(context, forceNext)
        forceNext = false
        if (snap != null) snapshot = snap
        error = err
        loading = false
    }
    return WeatherUiState(loading, snapshot, error) { forceNext = true; refreshKey++ }
}

/* ---------------- 홈·안전뉴스 탭 상단 GPS 날씨 카드 ---------------- */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeatherCard(state: WeatherUiState, onOpenDetail: () -> Unit, modifier: Modifier = Modifier) {
    val w = state.snapshot
    Surface(
        color = Color(0xFFEAF4FF),
        contentColor = Color(0xFF10203A),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onOpenDetail),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🌤️ 오늘의 날씨", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (w != null) {
                    if (w.isFallback) StatusPill("남원(기본)", PillAmberBg, PillAmberFg)
                    else StatusPill("현재 위치 · GPS", PillBlueBg, PillBlueFg)
                } else if (!state.loading) {
                    StatusPill("위치 확인 실패", PillGrayBg, PillGrayFg)
                }
                Spacer(Modifier.width(4.dp))
                TextButton(
                    onClick = state.onRefresh,
                    enabled = !state.loading,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) { Text("↻", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            }
            if (w != null) {
                val desc = WeatherRepo.info(w.code)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(desc.emoji, fontSize = 34.sp)
                    Spacer(Modifier.width(10.dp))
                    Text(WeatherRepo.fmtTemp(w.tempC), fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF092049))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(desc.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("체감 ${WeatherRepo.fmtTemp(w.feelsC)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(4.dp))
                val bits = ArrayList<String>()
                bits.add("최저 ${WeatherRepo.fmtTemp(w.minC)} / 최고 ${WeatherRepo.fmtTemp(w.maxC)}")
                w.precipProb?.let { bits.add("강수확률 $it%") }
                Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Surface(color = Color(0xFFFFF4CE), contentColor = Color(0xFF3D2E00), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(WeatherRepo.tipShort(w), modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "${w.locationDisplay} · ${TimeUtils.formatClock(w.fetchedAt)} 업데이트 · 20분마다 자동 갱신 · 눌러서 자세히 ▸",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (state.error != null) {
                Text("⚠️ 날씨 정보를 불러오지 못했습니다.", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = PillRedFg)
                Text(state.error ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("기상청 날씨누리에서 확인 ↗", style = MaterialTheme.typography.bodySmall, color = PillBlueFg, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
            } else {
                Text("위치를 확인하고 오늘의 날씨를 불러오는 중…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/* ---------------- 오늘의 날씨 안전뉴스 상세 팝업 ---------------- */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeatherDetailDialog(state: WeatherUiState, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val w = state.snapshot
    fun openUrl(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp).heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                Text("🌤️ 오늘의 날씨 안전뉴스", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (w != null) {
                        if (w.isFallback) StatusPill("남원(기본)", PillAmberBg, PillAmberFg) else StatusPill("현재 위치 · GPS", PillBlueBg, PillBlueFg)
                        StatusPill("업데이트 ${TimeUtils.formatClock(w.fetchedAt)}", PillBlueBg, PillBlueFg)
                    } else if (state.loading) StatusPill("불러오는 중", PillGrayBg, PillGrayFg)
                }
                if (w != null) {
                    val desc = WeatherRepo.info(w.code)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(desc.emoji, fontSize = 34.sp)
                        Spacer(Modifier.width(10.dp))
                        Text(WeatherRepo.fmtTemp(w.tempC), fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = PillBlueFg)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(desc.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("체감 ${WeatherRepo.fmtTemp(w.feelsC)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    InfoLine("오늘 최저 / 최고", "${WeatherRepo.fmtTemp(w.minC)} / ${WeatherRepo.fmtTemp(w.maxC)}")
                    InfoLine("체감 온도", WeatherRepo.fmtTemp(w.feelsC))
                    InfoLine("강수확률", w.precipProb?.let { "$it%" } ?: "-")
                    InfoLine("강수량(현재)", w.precipMm?.let { "$it mm" } ?: "-")
                    InfoLine("위치", "${w.locationDisplay} (${String.format(java.util.Locale.US, "%.4f, %.4f", w.lat, w.lon)})")
                    if (w.currentTime.isNotBlank()) InfoLine("관측 시각", w.currentTime.replace("T", " "))
                    Spacer(Modifier.height(8.dp))
                    Text("핵심 운전·현장 안전 수칙", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    WeatherRepo.tips(w).forEachIndexed { idx, t ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        ) {
                            Text("${idx + 1}. $t", modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "날씨 데이터: Open-Meteo 무료 공개 API (API 키 없음) · 위치를 허용하지 않으면 남원(기본) 기준입니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (state.error != null) {
                    Spacer(Modifier.height(6.dp))
                    Text("⚠️ 날씨 정보를 불러오지 못했습니다. ${state.error}", style = MaterialTheme.typography.bodySmall, color = PillRedFg, fontWeight = FontWeight.Bold)
                } else {
                    Spacer(Modifier.height(6.dp))
                    Text("위치를 확인하고 오늘의 날씨를 불러오는 중…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(10.dp))
                Text("기상청 공식 날씨 안내", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { openUrl(WeatherRepo.KMA_HOME_URL) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                        Text("기상청 날씨누리 ↗", fontSize = 12.sp, maxLines = 1)
                    }
                    OutlinedButton(onClick = { openUrl(WeatherRepo.KMA_WARNING_URL) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                        Text("기상청 기상특보 ↗", fontSize = 12.sp, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = state.onRefresh, enabled = !state.loading, modifier = Modifier.weight(1f)) { Text("↻ 새로고침") }
                    Button(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("닫기") }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(k, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(104.dp))
        Text(v, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
    }
}

/* ---------------- 4번째 카드: 🌤️ 날씨·기상 안전뉴스 ---------------- */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeatherNewsCard(state: WeatherUiState, index: Int, total: Int, onOpenDetail: () -> Unit, modifier: Modifier = Modifier) {
    val w = state.snapshot
    Surface(
        color = Color(0xFFFFF9E8),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onOpenDetail),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                    StatusPill("날씨·기상", PillAmberBg, PillAmberFg)
                    if (w != null) {
                        if (w.isFallback) StatusPill("남원(기본)", PillGrayBg, PillGrayFg) else StatusPill("현재 위치 · GPS", PillBlueBg, PillBlueFg)
                    }
                }
                Text("${index + 1}/$total", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            Text("🌤️ 날씨·기상 안전뉴스", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (w != null) {
                val desc = WeatherRepo.info(w.code)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(desc.emoji, fontSize = 20.sp)
                    Spacer(Modifier.width(6.dp))
                    Text("${desc.label} ${WeatherRepo.fmtTemp(w.tempC)}", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(6.dp))
                    Text("최저 ${WeatherRepo.fmtTemp(w.minC)} / 최고 ${WeatherRepo.fmtTemp(w.maxC)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(4.dp))
                Text(WeatherRepo.tipShort(w), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = Color(0xFF3D2E00))
                val bits = ArrayList<String>()
                w.feelsC?.let { bits.add("체감 ${WeatherRepo.fmtTemp(it)}") }
                w.precipProb?.let { bits.add("강수확률 $it%") }
                bits.add(w.locationDisplay)
                Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (state.error != null) {
                Spacer(Modifier.height(4.dp))
                Text("날씨 정보를 불러오지 못했습니다. 눌러서 기상청 날씨누리에서 확인하세요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Spacer(Modifier.height(4.dp))
                Text("위치를 확인하고 오늘의 날씨를 불러오는 중입니다.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            Text("눌러서 오늘의 날씨 안전뉴스 자세히 보기 ▸", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = PillBlueFg)
        }
    }
}

/* ---------------- 안전뉴스 목록 (차량 안전뉴스 탭 · 관리자 미리보기 탭 공용) ---------------- */
@Composable
fun SafetyNewsList(
    news: SafetyNews?,
    vehicleMode: Boolean,
    newsView: NewsView?,
    weather: WeatherUiState,
    onPlay: (SafetyNewsItem) -> Unit,
    onOpenWeatherDetail: () -> Unit,
) {
    val context = LocalContext.current
    val items = news?.items ?: emptyList()
    val total = items.size + 1
    // 헤더
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("오늘의 안전 뉴스", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    if (items.isNotEmpty()) "공식 방송사 뉴스 영상 ${items.size}건 + 🌤️ 날씨·기상 안전뉴스 1건 = ${total}건 · ${news?.date ?: ""}"
                    else "오늘의 공식 방송사 교통·안전사고 뉴스 영상을 불러오는 중입니다. (🌤️ 날씨·기상 안전뉴스는 바로 볼 수 있습니다)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(6.dp))
            StatusPill(if (items.isNotEmpty()) "안전뉴스 ${total}건" else "준비 중", PillBlueBg, PillBlueFg)
        }
        if (vehicleMode) {
            Spacer(Modifier.height(8.dp))
            Surface(color = PillRedBg, contentColor = PillRedFg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Text("※ 출발 전·정차 중에만 시청해 주세요", modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "※ 재생 열람 횟수 기준 · 주행 중(GPS 15km/h 이상)에는 재생이 자동 차단됩니다",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (newsView != null && newsView.viewCount > 0) {
                    StatusPill("오늘 내 시청 ${newsView.summary}", PillBlueBg, PillBlueFg)
                    Text("최근 재생 ${TimeUtils.formatClock(newsView.lastViewedAtMs)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    StatusPill("오늘 내 시청 0건 (0회)", PillGrayBg, PillGrayFg)
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    if (items.isEmpty() && !vehicleMode) {
        EmptyHint("오늘의 공식 방송사 뉴스 영상이 아직 없습니다. 날씨·기상 안전뉴스는 아래에서 볼 수 있습니다.")
    }
    items.forEachIndexed { idx, item ->
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusPill(item.source.ifBlank { "뉴스" }, PillBlueBg, PillBlueFg)
                if (item.region.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    StatusPill(item.region, PillGrayBg, PillGrayFg)
                }
                Spacer(Modifier.weight(1f))
                Text("${idx + 1}/$total", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (item.summary.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(item.summary, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = { onPlay(item) }, modifier = Modifier.fillMaxWidth()) { Text("▶ 공식 영상 재생") }
            TextButton(
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.youtubeUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("유튜브 앱·브라우저에서 열기 ↗") }
        }
        Spacer(Modifier.height(10.dp))
    }
    // 4번째 카드: 🌤️ 날씨·기상 안전뉴스
    WeatherNewsCard(state = weather, index = items.size, total = total, onOpenDetail = onOpenWeatherDetail)
    Spacer(Modifier.height(10.dp))
}

/* ---------------- 차량 홈: 오늘의 안전 뉴스 4건 카드 (영상 3 + 날씨 1) ---------------- */
@Composable
fun HomeNewsCard(
    news: SafetyNews?,
    newsView: NewsView?,
    weather: WeatherUiState,
    onOpenNews: () -> Unit,
    onOpenWeather: () -> Unit,
) {
    val items = news?.items ?: emptyList()
    val total = items.size + 1
    val done = if (newsView != null && newsView.viewCount > 0) newsView.distinctCount else 0
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("📺 오늘의 안전 뉴스 (${total}건)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (done > 0) StatusPill("오늘 시청 ${done}/3건", PillBlueBg, PillBlueFg) else StatusPill("오늘 시청 0/3건", PillGrayBg, PillGrayFg)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "공식 방송사 뉴스 영상 ${items.size}건 + 🌤️ 날씨·기상 안전뉴스 1건 = ${total}건",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        items.forEachIndexed { idx, item ->
            NewsHomeRow(idx = idx + 1, title = "[${item.source.ifBlank { "뉴스" }}] ${item.title}", highlight = false, onClick = onOpenNews)
            Spacer(Modifier.height(6.dp))
        }
        val w = weather.snapshot
        val weatherRowTitle = if (w != null) "🌤️ 날씨·기상 안전뉴스 — ${WeatherRepo.summaryShort(w)}" else "🌤️ 날씨·기상 안전뉴스 — 오늘의 날씨·안전 수칙"
        NewsHomeRow(idx = items.size + 1, title = weatherRowTitle, highlight = true, onClick = onOpenWeather)
        Spacer(Modifier.height(6.dp))
        Text(
            "영상 뉴스를 누르면 안전뉴스 탭으로, ${items.size + 1}번째 날씨 뉴스를 누르면 오늘의 날씨 안전뉴스가 열립니다.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NewsHomeRow(idx: Int, title: String, highlight: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (highlight) Color(0xFFFFF9E8) else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                color = if (highlight) Color(0xFFB7791F) else Color(0xFF003594),
                contentColor = Color.White,
                shape = RoundedCornerShape(50),
            ) {
                Text("$idx", modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            Text("▸", color = PillBlueFg, fontWeight = FontWeight.Bold)
        }
    }
}

/* ---------------- 소팀장 · 본부 · 마스터 [안전뉴스] 탭 (대원 화면 그대로 미리보기) ---------------- */
@Composable
fun NewsPreviewTab(repo: SafetyRepository) {
    val weather = rememberWeatherState()
    var news by remember { mutableStateOf<SafetyNews?>(null) }
    var playing by remember { mutableStateOf<SafetyNewsItem?>(null) }
    var showWeatherDetail by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { news = runCatching { repo.getSafetyNews() }.getOrNull() }
    LaunchedEffect(Unit) {
        runCatching { repo.observeSafetyNews().collect { n -> if (n != null) news = n } }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("📰 안전뉴스 (대원 화면 미리보기)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "대원(차량) 앱의 [안전뉴스] 탭에 보이는 것과 같은 화면입니다. GPS 날씨 카드 + 오늘의 안전뉴스 4건(영상 3 + 🌤️ 날씨·기상 안전뉴스 1).",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        WeatherCard(state = weather, onOpenDetail = { showWeatherDetail = true })
        Spacer(Modifier.height(10.dp))
        SafetyNewsList(
            news = news,
            vehicleMode = false,
            newsView = null,
            weather = weather,
            onPlay = { playing = it },
            onOpenWeatherDetail = { showWeatherDetail = true },
        )
        Text(
            "※ 안전뉴스 등록·수정·교체는 매일 자동 발행 일정으로 처리됩니다. 이 탭은 대원 화면과 같은 내용을 그대로 보여 줍니다.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
    }
    playing?.let { item -> YoutubePlayerDialog(item = item, onDismiss = { playing = null }) }
    if (showWeatherDetail) WeatherDetailDialog(state = weather, onDismiss = { showWeatherDetail = false })
}
