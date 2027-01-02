package com.namwon.safetycheck.ui

import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.namwon.safetycheck.data.DailySchedule
import com.namwon.safetycheck.data.JoinMessages
import com.namwon.safetycheck.data.NewsView
import com.namwon.safetycheck.data.PhoneUtils
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.TimeUtils
import com.namwon.safetycheck.data.Vehicle
import com.namwon.safetycheck.data.VehicleLoginLog
import com.namwon.safetycheck.util.PhotoUtils
import kotlinx.coroutines.CancellationException

// ===== 상태 배지 색상 =====
val PillGreenBg = Color(0xFFE3F6E8)
val PillGreenFg = Color(0xFF0F7B36)
val PillRedBg = Color(0xFFFDE7E7)
val PillRedFg = Color(0xFFB42318)
val PillBlueBg = Color(0xFFE1ECFF)
val PillBlueFg = Color(0xFF003594)
val PillAmberBg = Color(0xFFFFF1D6)
val PillAmberFg = Color(0xFF8A5A00)
val PillGrayBg = Color(0xFFE9EDF3)
val PillGrayFg = Color(0xFF475467)
/** v1.2.33: 오늘안전다짐 지각(주황) — 웹앱 .pill-orange 와 동일(#FFEDD5 / #C2410C) */
val PillOrangeBg = Color(0xFFFFEDD5)
val PillOrangeFg = Color(0xFFC2410C)
// v1.2.2: 차량 로그인 상태 배지 — 초록 #16A34A / 빨강 #DC2626 (호잇님 지정 색상)
val PillLoginOnBg = Color(0xFFDCFCE7)
val PillLoginOnFg = Color(0xFF16A34A)
val PillLoginOffBg = Color(0xFFFEE2E2)
val PillLoginOffFg = Color(0xFFDC2626)

/**
 * v1.2.14: 'A · B' 형태로 이름·직함·부제 등을 합쳐 표시할 때,
 *  같은 값(앞뒤 공백 무시)이나 빈 값이 두 번 찍히지 않도록 중복을 제거해 합칩니다.
 *  예) joinDistinct("전휴성", "전휴성") → "전휴성", joinDistinct("남원BP소팀", "") → "남원BP소팀"
 */
fun joinDistinct(vararg parts: String?, sep: String = " · "): String {
    val out = ArrayList<String>(parts.size)
    for (p in parts) {
        val t = p?.trim().orEmpty()
        if (t.isEmpty()) continue
        if (out.none { it == t }) out.add(t)
    }
    return out.joinToString(sep)
}

/** 상단 앱 바 (딥 네이비 + 라이트 블루 포인트) */
@Composable
fun AppTopBar(
    title: String,
    subtitle: String? = null,
    onLogout: (() -> Unit)? = null,
    logoutLabel: String = "로그아웃",
    onHelp: (() -> Unit)? = null,
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
) {
    Surface(color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                    )
                }
            }
            if (onAction != null && actionLabel.isNotBlank()) {
                TextButton(onClick = onAction) {
                    Text(actionLabel, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
            if (onHelp != null) {
                TextButton(onClick = onHelp) {
                    Text("? 사용설명", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
            if (onLogout != null) {
                TextButton(onClick = onLogout) {
                    Text(logoutLabel, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
fun StatusPill(text: String, container: Color, contentColor: Color) {
    // v1.2.11: 좁은 폭에서도 배지 글자가 세로로 한 글자씩 찌그러지지 않도록 항상 가로 한 줄로 고정합니다.
    // (여러 배지는 FlowRow 로 감싸 폭이 부족하면 배지 단위로 다음 줄에 이어서 배치합니다.)
    Surface(color = container, contentColor = contentColor, shape = RoundedCornerShape(50)) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** v1.2.2: 가입 완료 배지 — 차량 관리·오늘 현황·현황 탭에서 모두 같은 판정 사용 */
@Composable
fun VehicleJoinPill(vehicle: Vehicle) {
    when {
        !vehicle.joinCompleted -> StatusPill("미가입 · 설치 대기", PillAmberBg, PillAmberFg)
        !vehicle.fcmToken.isNullOrBlank() -> StatusPill("가입 완료 · 앱 연결됨", PillGreenBg, PillGreenFg)
        else -> StatusPill("가입 완료 · 웹앱 사용", PillGreenBg, PillGreenFg)
    }
}

/** v1.2.2: 로그인 상태 배지 — 초록 ● 로그인됨 / 빨강 ● 미로그인 */
@Composable
fun VehicleLoginPill(isLoggedIn: Boolean) {
    if (isLoggedIn) StatusPill("● 로그인됨", PillLoginOnBg, PillLoginOnFg)
    else StatusPill("● 미로그인", PillLoginOffBg, PillLoginOffFg)
}

/** v1.2.20: 1차량 = 1기기 잠금 배지 — 기기 고정됨(초록) / 기기 미연결(회색) */
@Composable
fun VehicleDevicePill(vehicle: Vehicle) {
    if (vehicle.boundDeviceId.isNotBlank()) StatusPill("기기 고정됨", PillGreenBg, PillGreenFg)
    else StatusPill("기기 미연결", PillGrayBg, PillGrayFg)
}

/** v1.2.2: 로그인 배지 옆 시각 — 로그인 중이면 최근 접속, 아니면 최근 로그아웃/마지막 로그인 */
fun vehicleLoginMeta(v: Vehicle): String =
    when {
        v.isLoggedIn -> v.lastLoginAtMs?.takeIf { it > 0L }?.let { "최근 접속 " + TimeUtils.formatStamp(it) } ?: ""
        (v.lastLogoutAtMs ?: 0L) > 0L -> "최근 로그아웃 " + TimeUtils.formatStamp(v.lastLogoutAtMs!!)
        (v.lastLoginAtMs ?: 0L) > 0L -> "마지막 로그인 " + TimeUtils.formatStamp(v.lastLoginAtMs!!)
        else -> ""
    }

/** v1.2.2: [로그인 기록] 팝업 — 해당 차량의 최근 로그인·로그아웃 기록(최신순 50건) */
@Composable
fun VehicleLoginLogDialog(repo: SafetyRepository, vehicle: Vehicle, onDismiss: () -> Unit) {
    var logs by remember { mutableStateOf<List<VehicleLoginLog>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(vehicle.id) {
        runCatchingCancellable { repo.listVehicleLoginLogs(vehicle.id, vehicle.branchId) }
            .onSuccess { logs = it }
            .onFailure { error = it.message ?: "기록을 불러오지 못했습니다." }
    }
    SafeDialog(
        onDismissRequest = onDismiss,
        title = "${vehicle.displayCallSign} 로그인 기록",
        buttons = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("닫기") }
        },
    ) {
        when {
            error != null -> Text("로그인 기록을 불러오지 못했습니다: $error", color = MaterialTheme.colorScheme.error)
            logs == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("불러오는 중…")
            }
            logs.isNullOrEmpty() -> Text("로그인·로그아웃 기록이 없습니다.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> {
                Text(
                    "최근 ${logs!!.size}건 · 최신순 (기록은 로그인·로그아웃 때만 남습니다)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                logs!!.forEach { l ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(TimeUtils.formatFullDateTime(l.atMs), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Text(
                            if (l.isLogin) "🟢 로그인" else "🔴 로그아웃",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = if (l.isLogin) PillLoginOnFg else PillLoginOffFg,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(l.platformLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** v1.1.1: 안전 뉴스 시청 배지 — 0회면 회색 '안전뉴스 미시청', 1건 이상이면 파란/초록 배지 */
@Composable
fun NewsViewBadge(newsView: NewsView?) {
    val count = newsView?.viewCount ?: 0
    if (count <= 0) {
        StatusPill("안전뉴스 미시청", PillGrayBg, PillGrayFg)
    } else {
        val distinct = newsView?.distinctCount ?: 0
        if (distinct >= NewsView.TARGET_COUNT) StatusPill("안전뉴스 ${distinct}/${NewsView.TARGET_COUNT}건 (${count}회)", PillGreenBg, PillGreenFg)
        else StatusPill("안전뉴스 ${distinct}/${NewsView.TARGET_COUNT}건 (${count}회)", PillBlueBg, PillBlueFg)
    }
}

/** v1.1.1: 최근 시청 한 줄 (예: "최근 시청 16:20 · 영상 제목") — 기록 없으면 null */
fun newsViewRecentText(newsView: NewsView?): String? {
    if (newsView == null || newsView.viewCount <= 0) return null
    val t = TimeUtils.formatClock(newsView.lastViewedAtMs)
    val title = newsView.lastVideoTitle.trim()
    val short = if (title.length > 24) title.take(24) + "…" else title
    return "최근 시청 ${t.ifBlank { "-" }}" + (if (short.isNotBlank()) " · $short" else "")
}

@Composable
fun MessageBanner(text: String?, isError: Boolean = true, modifier: Modifier = Modifier) {
    if (text.isNullOrBlank()) return
    val container = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    val content = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Surface(
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(text, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun EmptyHint(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun LoadingBox() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

// ===== v1.2.18: 긴 내용 다이얼로그 공통 틀 =====
/**
 * v1.2.18: 다이얼로그 공통 틀 — 맨 위 제목과 맨 아래 버튼은 항상 고정, 가운데 본문만 스크롤.
 *  - Dialog 창을 화면 끝까지(edge-to-edge) 펼치고 WindowInsets.safeDrawing(상태바·내비게이션 바·컷아웃)만큼
 *    안쪽으로 띄운 뒤 위아래 24.dp 여백을 더합니다 → 어떤 기기에서도 제목·버튼이 상태바/내비게이션 바에 가려지지 않습니다.
 *  - 본문은 weight(1f, fill = false) + verticalScroll → 내용이 짧으면 다이얼로그가 내용만큼만 커지고,
 *    길면 화면 안에서 본문 영역만 스크롤됩니다.
 */
@Composable
fun SafeDialog(
    onDismissRequest: () -> Unit,
    title: String,
    subtitle: String? = null,
    dismissable: Boolean = true,
    buttons: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = { if (dismissable) onDismissRequest() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = dismissable,
            dismissOnClickOutside = dismissable,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 12.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        content = content,
                    )
                    if (buttons != null) {
                        Spacer(Modifier.height(10.dp))
                        Column(Modifier.fillMaxWidth(), content = buttons)
                    }
                }
            }
        }
    }
}

// ===== 전화 / 문자 / 공유 / 복사 =====

/** 원터치 전화 연결 (ACTION_DIAL - 통화 권한 불필요, 다이얼 화면만 열림) */
fun dialPhone(context: Context, phone: String) {
    val digits = PhoneUtils.normalize(phone)
    if (digits.isEmpty()) return
    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits"))
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** 문자(SMS) 앱을 해당 번호 + 문구로 열기 */
fun sendSms(context: Context, phone: String, body: String) {
    val digits = PhoneUtils.normalize(phone)
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$digits")).apply {
        putExtra("sms_body", body)
    }
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** 카카오톡/공유 시트로 문구 보내기 */
fun shareText(context: Context, title: String, body: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, body)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

fun copyText(context: Context, label: String, body: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    manager.setPrimaryClip(ClipData.newPlainText(label, body))
    Toast.makeText(context, "복사되었습니다.", Toast.LENGTH_SHORT).show()
}

/**
 * 가입/배포 링크 보내기 다이얼로그: 링크 종류 칩(전체/안드로이드/아이폰/차량용 웹앱) + 문자(SMS) / 카톡·공유 / 복사
 * - v1.0.6: kindOptions 와 messageFor 를 넘기면 칩을 탭할 때마다 문자 본문이 즉시 바뀝니다.
 */
@Composable
fun SendLinkDialog(
    title: String,
    phone: String,
    message: String,
    onDismiss: () -> Unit,
    kindOptions: List<JoinMessages.LinkKind> = emptyList(),
    initialKind: JoinMessages.LinkKind? = null,
    messageFor: ((JoinMessages.LinkKind) -> String)? = null,
) {
    val context = LocalContext.current
    var selectedKind by remember {
        mutableStateOf(initialKind ?: kindOptions.firstOrNull() ?: JoinMessages.LinkKind.ALL)
    }
    val activeMessage = if (messageFor != null) messageFor(selectedKind) else message
    SafeDialog(
        onDismissRequest = onDismiss,
        title = title,
        buttons = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("닫기") }
        },
    ) {
        Column {
            if (messageFor != null && kindOptions.isNotEmpty()) {
                Text("링크 종류 (탭해서 선택)", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    kindOptions.forEach { k ->
                        WeatherChip(
                            text = k.label,
                            selected = selectedKind == k,
                            onClick = { selectedKind = k },
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("보낼 문구 미리보기", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    activeMessage,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { sendSms(context, phone, activeMessage); onDismiss() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("문자(SMS)로 보내기") }
            Spacer(Modifier.height(6.dp))
            FilledTonalButton(
                onClick = { shareText(context, "가입 링크 보내기", activeMessage); onDismiss() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("카카오톡/공유로 보내기") }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = { copyText(context, "가입 링크", activeMessage); onDismiss() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("문구 복사") }
        }
    }
}

/** 안드로이드 시계 선택 다이얼로그 (24시간제) */
fun openTimePicker(context: Context, initial: String, onPicked: (String) -> Unit) {
    val minutes = TimeUtils.parseMinutes(initial) ?: (4 * 60)
    TimePickerDialog(
        context,
        { _, hour, minute -> onPicked(TimeUtils.formatMinutes(hour * 60 + minute)) },
        minutes / 60,
        minutes % 60,
        true,
    ).show()
}

/** 공용 라디오 선택 행 */
@Composable
fun SelectableRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            color = if (selected) MaterialTheme.colorScheme.secondary else Color.Transparent,
            shape = RoundedCornerShape(50),
            modifier = Modifier.width(12.dp).height(12.dp),
        ) {}
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

/** 날씨·환경 선택 칩 */
@Composable
fun WeatherChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
        shape = RoundedCornerShape(50),
        modifier = modifier.clickable { onClick() },
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

/** 현장 사진 썸네일 (클릭 시 확대 다이얼로그) */
@Composable
fun PhotoThumbnail(photoBase64: String, size: Int = 64, onClick: () -> Unit) {
    val bmp = remember(photoBase64) { PhotoUtils.decodeToImageBitmap(photoBase64) }
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = "현장 사진",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable { onClick() },
        )
    } else {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.size(size.dp).clickable { onClick() },
        ) {
            Box(contentAlignment = Alignment.Center) { Text("사진", style = MaterialTheme.typography.labelSmall) }
        }
    }
}

/** 현장 사진 확대 보기 다이얼로그 */
@Composable
fun PhotoZoomDialog(photoBase64: String, onDismiss: () -> Unit) {
    val bmp = remember(photoBase64) { PhotoUtils.decodeToImageBitmap(photoBase64) }
    SafeDialog(
        onDismissRequest = onDismiss,
        title = "현장 사진",
        buttons = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("닫기") }
        },
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = "현장 사진 확대",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Text("사진을 불러올 수 없습니다.")
        }
    }
}

/* =====================================================================
 * v1.2.27: 하단 고정 내비 5탭 + 상단 세부 탭 (소팀장 · 본부 · 마스터 공통)
 *  · 하단: 현황 / 알림 / 점검 / 뉴스 / 관리 (5개 고정 · 가로 스크롤 0)
 *  · 선택 시 블루(#2563EB) 아이콘·라벨 + 연파랑(#EFF6FF) pill 배경
 *  · navigationBarsPadding() 으로 갤럭시 3버튼·제스처 인디케이터·태블릿·Edge-to-Edge 모두 겹침 0
 * ===================================================================== */
data class SubTabItem(val key: String, val label: String)
data class NavGroup(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val subs: List<SubTabItem>,
)

private val NavActiveBlue = Color(0xFF2563EB)
private val NavActiveBg = Color(0xFFEFF6FF)
private val NavInactive = Color(0xFF5A6B85)

@Composable
fun AppBottomNav(groups: List<NavGroup>, selectedKey: String, onSelect: (String) -> Unit) {
    Surface(color = Color.White, shadowElevation = 10.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            groups.forEach { g ->
                val selected = g.key == selectedKey
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelect(g.key) }
                        .padding(vertical = 2.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .width(46.dp)
                            .height(28.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) NavActiveBg else Color.Transparent),
                    ) {
                        Icon(
                            imageVector = g.icon,
                            contentDescription = g.label,
                            tint = if (selected) NavActiveBlue else NavInactive,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = g.label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) NavActiveBlue else NavInactive,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
fun AppSubTabRow(subs: List<SubTabItem>, selectedKey: String, onSelect: (String) -> Unit) {
    if (subs.isEmpty()) return
    val idx = subs.indexOfFirst { it.key == selectedKey }.let { if (it < 0) 0 else it }
    ScrollableTabRow(
        selectedTabIndex = idx,
        edgePadding = 0.dp,
        containerColor = Color.White,
        contentColor = NavActiveBlue,
    ) {
        subs.forEachIndexed { i, s ->
            val selected = s.key == selectedKey
            Tab(
                selected = selected,
                onClick = { onSelect(s.key) },
                text = {
                    Text(
                        text = s.label,
                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                    )
                },
                selectedContentColor = NavActiveBlue,
                unselectedContentColor = NavInactive,
            )
        }
    }
}

/**
 * v1.2.31: 세부 탭 좌우 스와이프 전환 공용 래퍼 (웹 nav.js attachSubTabSwipe 와 동일 규칙).
 *  · 세부 탭이 2개 이상인 그룹에서만 동작 — 왼쪽 스와이프 → 다음 탭, 오른쪽 스와이프 → 이전 탭.
 *  · 가로 60dp 이상 + 가로 우세(가로 이동이 세로의 1.5배 초과)일 때만 전환(detectHorizontalDragGestures 가
 *    가로 터치 슬롭을 넘은 뒤에만 시작하므로 세로 스크롤·LazyColumn 과 충돌하지 않음).
 *  · 입력칸·가로 스크롤 자식이 터치를 소비하면 해당 제스처는 자동 취소됩니다.
 *  · 첫 탭에서 오른쪽 / 마지막 탭에서 왼쪽 스와이프는 무시합니다.
 */
@Composable
fun SubTabSwipeBox(
    subs: List<SubTabItem>,
    selectedKey: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val subsState by rememberUpdatedState(subs)
    val selectedState by rememberUpdatedState(selectedKey)
    val onSelectState by rememberUpdatedState(onSelect)
    val thresholdPx = with(LocalDensity.current) { 60.dp.toPx() }
    Box(
        modifier = modifier.fillMaxSize().pointerInput(Unit) {
            var totalDx = 0f
            detectHorizontalDragGestures(
                onDragStart = { totalDx = 0f },
                onDragCancel = { totalDx = 0f },
                onDragEnd = {
                    val dx = totalDx
                    totalDx = 0f
                    if (kotlin.math.abs(dx) >= thresholdPx) {
                        val list = subsState
                        if (list.size >= 2) {
                            val idx = list.indexOfFirst { it.key == selectedState }
                            if (idx >= 0) {
                                val next = if (dx < 0f) idx + 1 else idx - 1
                                if (next in list.indices) onSelectState(list[next].key)
                            }
                        }
                    }
                },
                onHorizontalDrag = { _change, dragAmount -> totalDx += dragAmount },
            )
        },
    ) { content() }
}

/**
 * v1.2.31: 오늘(선택 날짜)의 알림 카드 — 기본 접힘 아코디언 (소팀장 오늘 현황 · 본부/마스터 전체 현황 공용).
 *  · 접힘: 헤더(`오늘의 알림 · N건` + 상태 배지 + ▼) + 회차별 1줄 요약(시간 · ☀/🌙 · 발송 대상 · 상태).
 *  · 펼침: 기존과 동일하게 회차별 시간·안전 문구 N개 전체·발송 대상·미제출 재알림 문구.
 *  · 헤더나 회차 줄을 누르면 펼쳐지고, 다시 누르면 접힙니다.stateKey 별로 펼침 상태를 기억합니다.
 */
@Composable
fun TodayNoticeAccordion(
    schedules: List<DailySchedule>,
    vehicles: List<Vehicle>,
    title: String,
    isToday: Boolean,
    stateKey: String,
) {
    var expanded by remember(stateKey) { mutableStateOf(false) }
    val rounds = remember(schedules) { schedules.sortedBy { it.time } }
    val sc = rounds.firstOrNull { it.status == "scheduled" } ?: rounds.lastOrNull()
    SectionCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = rounds.isNotEmpty()) { expanded = !expanded },
        ) {
            Text(
                if (rounds.isNotEmpty()) "$title · ${rounds.size}건" else title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            when {
                rounds.isEmpty() -> StatusPill("미설정", PillGrayBg, PillGrayFg)
                rounds.size > 1 -> StatusPill("${rounds.size}건", PillBlueBg, PillBlueFg)
                sc?.isSent == true -> StatusPill("발송 완료" + (sc.sentAt?.let { " " + TimeUtils.formatClock(it) } ?: ""), PillGreenBg, PillGreenFg)
                sc?.isMissed == true -> StatusPill("놓침", PillRedBg, PillRedFg)
                else -> StatusPill("발송 예정", PillBlueBg, PillBlueFg)
            }
            if (rounds.isNotEmpty()) {
                Spacer(Modifier.width(6.dp))
                Text(if (expanded) "▲" else "▼", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (rounds.isEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                if (isToday) "오늘 알림 시각이 아직 설정되지 않았습니다. [안전 점검스케줄] 탭에서 설정하세요." else "이 날짜에는 등록된 안전 알림이 없습니다.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        } else if (!expanded) {
            Spacer(Modifier.height(6.dp))
            rounds.forEach { item ->
                val isDay = SafetyRepository.isDaytimeTime(item.time)
                val stText = when {
                    item.isSent -> "발송 완료" + (item.sentAt?.let { " " + TimeUtils.formatClock(it) } ?: "")
                    item.isMissed -> "놓침"
                    else -> "발송 예정"
                }
                val stColor = when {
                    item.isSent -> PillGreenFg
                    item.isMissed -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(10.dp)).clickable { expanded = true },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                        Text(item.time, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.width(6.dp))
                        Text(if (isDay) "☀ 주간" else "🌙 야간", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "대상 ${item.targetLabel(vehicles)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stText, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold, color = stColor, maxLines = 1, softWrap = false)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text("카드를 누르면 발송 대상·안전 문구 전체가 펼쳐집니다.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            rounds.forEachIndexed { idx, item ->
                if (idx > 0) {
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.time, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    if (SafetyRepository.isDaytimeTime(item.time)) StatusPill("☀ 주간", PillAmberBg, PillAmberFg) else StatusPill("🌙 야간", PillBlueBg, PillBlueFg)
                    Spacer(Modifier.weight(1f))
                    when {
                        item.isSent -> StatusPill("발송 완료" + (item.sentAt?.let { " " + TimeUtils.formatClock(it) } ?: ""), PillGreenBg, PillGreenFg)
                        item.isMissed -> StatusPill("놓침", PillRedBg, PillRedFg)
                        else -> StatusPill("발송 예정", PillBlueBg, PillBlueFg)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("발송 대상: ${item.targetLabel(vehicles)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(4.dp))
                Text("안전 문구 ${item.safetyMessages.size}개", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                item.safetyMessages.forEachIndexed { i, m ->
                    Text("${i + 1}. $m", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "미제출 재알림: ${item.repeatIntervalMinutes}분 간격 · 최대 ${item.maxRepeatCount}회 (발송 ${item.repeatCount}회) · 제출 완료 차량은 자동 제외",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (rounds.size > 1) {
                Spacer(Modifier.height(6.dp))
                Text("회차마다 별도로 제출받습니다. 알림이 발송된 회차만 재알림됩니다.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * v1.2.28: 코루틴 정상 취소(CancellationException)는 삼키지 않고 다시 던지는 runCatching.
 *  · 탭 전환·화면 이탈·날짜 변경으로 LaunchedEffect 구독/조회가 취소될 때 그 예외를 onFailure 가 받아
 *    "The coroutine scope left the composition" 메시지가 빨간 에러 배너로 뜨던 문제를 막습니다.
 *  · 사용: runCatchingCancellable { repo.xxx() }.onSuccess { … }.onFailure { message = it.message ?: "실패" }
 */
suspend fun <T> runCatchingCancellable(block: suspend () -> T): Result<T> {
    return try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}
