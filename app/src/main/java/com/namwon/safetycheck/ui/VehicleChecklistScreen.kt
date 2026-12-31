package com.namwon.safetycheck.ui

import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.namwon.safetycheck.data.CONFIRM_TEXT
import com.namwon.safetycheck.data.CheckSubmission
import com.namwon.safetycheck.data.ChecklistItem
import com.namwon.safetycheck.data.DEFAULT_SAFETY_MESSAGES
import com.namwon.safetycheck.data.DailySchedule
import com.namwon.safetycheck.data.LocalAlarmScheduler
import com.namwon.safetycheck.data.PHOTO_REQUIRED_WEATHERS
import com.namwon.safetycheck.data.Role
import com.namwon.safetycheck.data.SafetyNews
import com.namwon.safetycheck.data.SafetyNewsItem
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.Session
import com.namwon.safetycheck.data.TimeUtils
import com.namwon.safetycheck.data.Vehicle
import com.namwon.safetycheck.data.WEATHER_OPTIONS
import com.namwon.safetycheck.data.isConfirmTextValid
import com.namwon.safetycheck.util.PhotoUtils
import com.namwon.safetycheck.util.josaIga
import com.namwon.safetycheck.util.managerRoleLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

private data class VehicleLoad(
    val vehicle: Vehicle?,
    val templates: List<ChecklistItem>,
    val schedule: DailySchedule?,
    val submission: CheckSubmission?,
    val history: List<CheckSubmission>,
    val branchName: String,
)

/**
 * 차량(대원) 화면.
 * 알림을 탭하면 이 화면으로 바로 들어옵니다.
 *
 * 필수 제출 조건 (2단계 이중 확인 + 날씨/사진):
 *  a. 오늘의 안전 문구(소속 팀 소팀장이 설정한 1~5개) 각각의 체크박스를 모두 체크
 *  b. 입력칸에 정확히 "확인완료" 직접 입력 (공백 무시)
 *  c. 체크리스트 항목 모두 체크 + 날씨·환경 선택 (폭설/결빙·빙판은 현장 사진 첨부 필수)
 */
@Composable
fun VehicleChecklistScreen(
    repo: SafetyRepository,
    session: Session,
    openTodayOnStart: Boolean,
    onConsumedDeepLink: () -> Unit,
    onLogout: () -> Unit,
    logoutLabel: String = "로그아웃",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val branchId = session.branchId
    val vehicleId = session.vehicleId
    val today = TimeUtils.today()

    var vehicle by remember { mutableStateOf<Vehicle?>(null) }
    var templates by remember { mutableStateOf<List<ChecklistItem>>(emptyList()) }
    var schedule by remember { mutableStateOf<DailySchedule?>(null) }
    var submission by remember { mutableStateOf<CheckSubmission?>(null) }
    var history by remember { mutableStateOf<List<CheckSubmission>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    // v1.0.9: 소속 팀명으로 소팀장 호칭(예: 남원BP소팀장)을 표시하기 위해 자기 지사 문서 1건만 조회
    var branchName by remember { mutableStateOf("") }
    // v1.0.9: '오늘의 안전 메시지' 카드를 누르면 아래 체크리스트로 부드럽게 스크롤 + 잠깐 강조
    val scrollState = rememberScrollState()
    var checklistAnchorY by remember { mutableIntStateOf(0) }
    var highlightChecklist by remember { mutableStateOf(false) }

    // 제출 폼 상태
    var checkedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var memo by remember { mutableStateOf("") }
    var checkedMsgIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var weather by remember { mutableStateOf("") }
    var photoBase64 by remember { mutableStateOf<String?>(null) }
    var confirmInput by remember { mutableStateOf("") }
    val confirmNormalized = confirmInput.filter { !it.isWhitespace() }
    val confirmOk = confirmNormalized == CONFIRM_TEXT
    val confirmWrong = confirmNormalized.isNotEmpty() && !confirmOk
    // BP근무자 이름: 매일 달라지므로 항상 빈칸으로 시작해 그날 직접 입력 (자동 채움 안 함)
    var workerName by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var zoomPhoto by remember { mutableStateOf<String?>(null) }

    // 오늘의 안전 뉴스 (system_config/safety_news 실시간 구독 — 매일 자동 교체)
    var safetyNews by remember { mutableStateOf<SafetyNews?>(null) }
    var showNewsDialog by remember { mutableStateOf(false) }
    var playingNews by remember { mutableStateOf<SafetyNewsItem?>(null) }

    // 카메라 촬영 / 갤러리 선택
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            val b64 = PhotoUtils.loadAndCompress(context, uri)
            if (b64 != null) {
                photoBase64 = b64
                message = null
            } else {
                message = "사진을 처리하지 못했습니다. 다시 촬영해 주세요."
            }
        }
    }
    val pickImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val b64 = PhotoUtils.loadAndCompress(context, uri)
            if (b64 != null) {
                photoBase64 = b64
                message = null
            } else {
                message = "사진을 처리하지 못했습니다(용량/형식). 다른 사진을 선택해 주세요."
            }
        }
    }

    LaunchedEffect(reloadKey) {
        if (branchId == null || vehicleId == null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        runCatching {
            val v = repo.getVehicle(vehicleId)
            val t = repo.listTemplates().filter { it.active }.sortedBy { it.order }
            // v1.0.8: 같은 날 주간·야간 여러 예약이 있을 수 있어 그날 목록에서 대표 예약을 고른다(발송분 우선, 없으면 가장 가까운 예정)
            val sc = repo.getActiveScheduleOnDate(branchId, today)
            val sub = repo.getSubmission(branchId, today, vehicleId)
            val hist = repo.listVehicleSubmissions(branchId, vehicleId, 14)
            // 차량 역할은 자기 지사 문서 1건만 조회 가능(firestore.rules) — 실패해도 화면은 그대로 동작
            val br = runCatching { repo.getBranch(branchId) }.getOrNull()
            // 앞으로 7일 로컬 백업 알람 동기화 (FCM 지연/누락 대비) — 그날 예약이 여러 건이면 모두 등록
            val upcoming = (0..6).flatMap { i ->
                runCatching { repo.listSchedulesOnDate(branchId, TimeUtils.plusDays(today, i.toLong())) }.getOrDefault(emptyList())
            }.map { it.date to it.time }
            runCatching { LocalAlarmScheduler.sync(context, upcoming) }
            VehicleLoad(v, t, sc, sub, hist, br?.name.orEmpty())
        }.onSuccess { load ->
            vehicle = load.vehicle
            templates = load.templates
            schedule = load.schedule
            submission = load.submission
            history = load.history
            branchName = load.branchName
            if (load.submission != null) editing = false
            message = null
            if (load.schedule?.isSent == true) {
                // 알림이 이미 발송된 날: 수신 기록이 비어 있으면 이 화면을 연 시각을 수신 기록으로 남김
                // (백그라운드 알림은 onMessageReceived 가 불리지 않으므로 source=app_open 으로 솔직하게 기록)
                runCatching { repo.recordPushReceipt(session, today, load.schedule.time, source = "app_open", opened = false) }
            }
        }.onFailure { message = it.message ?: "불러오지 못했습니다." }
        loading = false
    }

    LaunchedEffect(openTodayOnStart) {
        if (openTodayOnStart) {
            // 새 알림으로 진입 → BP근무자 이름은 항상 빈칸으로 초기화
            workerName = ""
            onConsumedDeepLink()
            reloadKey++
        }
    }

    // 오늘의 안전 뉴스 실시간 구독: 서버(system_config/safety_news)가 바뀌면 즉시 새 영상으로 교체
    LaunchedEffect(Unit) {
        repo.observeSafetyNews().collect { news ->
            if (news != null) safetyNews = news
        }
    }

    // 날짜가 바뀌거나 새 스케줄(시각 변경)이 들어오면 BP근무자 이름 초기화
    LaunchedEffect(today, schedule?.time, schedule?.id) {
        workerName = ""
    }

    // 체크리스트로 이동한 뒤 잠깐 테두리 강조 후 해제
    LaunchedEffect(highlightChecklist) {
        if (highlightChecklist) {
            delay(1800)
            highlightChecklist = false
        }
    }

    if (branchId == null || vehicleId == null) {
        Column(Modifier.fillMaxSize()) {
            AppTopBar(title = "호남안전ON", subtitle = session.name, onLogout = onLogout, logoutLabel = logoutLabel)
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("차량 정보가 연결되어 있지 않습니다. [차량 가입/입장]에서 다시 가입해 주세요.")
                Spacer(Modifier.height(12.dp))
                Button(onClick = onLogout) { Text(logoutLabel) }
            }
        }
        return
    }

    val sc = schedule
    val sub = submission
    val msgs: List<String> = sc?.safetyMessages?.takeIf { it.isNotEmpty() }
        ?: sub?.safetyMessages?.takeIf { it.isNotEmpty() }
        ?: DEFAULT_SAFETY_MESSAGES
    val vehicleTitle = vehicle?.displayCallSign ?: session.name
    // v1.0.9: '지사팀장' 대신 로그인한 차량의 소속 팀명 기반 호칭(예: 남원BP소팀장이) 자동 표시
    val roleLabel = managerRoleLabel(branchName)
    val roleIga = josaIga(roleLabel)
    val goChecklist: () -> Unit = {
        highlightChecklist = true
        scope.launch { scrollState.animateScrollTo(checklistAnchorY.coerceAtLeast(0)) }
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = "호남안전ON",
                subtitle = "$vehicleTitle 차량 · ${TimeUtils.dayLabel(today)}",
                onLogout = onLogout,
                logoutLabel = logoutLabel,
            )
        }
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(scrollState)
                .padding(16.dp)
        ) {
            val checklistAnchorModifier = Modifier
                .onGloballyPositioned { checklistAnchorY = it.positionInParent().y.toInt() }
                .border(
                    2.dp,
                    if (highlightChecklist) MaterialTheme.colorScheme.primary else Color.Transparent,
                    RoundedCornerShape(14.dp),
                )
            MessageBanner(message)
            MessageBanner(info, isError = false)
            if (loading) Spacer(Modifier.height(4.dp))

            // ---- 오늘 알림 시각 ----
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("오늘 알림 시각", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    when {
                        sc == null -> StatusPill("미설정", PillGrayBg, PillGrayFg)
                        sc.isSent -> StatusPill("알림 발송됨" + (sc.sentAt?.let { " " + TimeUtils.formatClock(it) } ?: ""), PillGreenBg, PillGreenFg)
                        sc.isMissed -> StatusPill("알림 놓침", PillRedBg, PillRedFg)
                        else -> StatusPill("알림 예정", PillBlueBg, PillBlueFg)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    sc?.time ?: "${roleLabel}${roleIga} 아직 오늘 알림 시각을 설정하지 않았습니다.",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (sc != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "제출 전 ${sc.repeatIntervalMinutes}분 간격 · 최대 ${sc.maxRepeatCount}회 재알림 (${sc.repeatCount}/${sc.maxRepeatCount}회 발송)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            // ---- 오늘의 안전 문구 (소속 팀 소팀장 설정 1~5개) — v1.0.9: 카드 전체를 누르면 아래 체크리스트로 이동 ----
            Surface(
                color = Color(0xFFFFF4CE),
                contentColor = Color(0xFF3D2E00),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = goChecklist),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "오늘의 안전 메시지 (${msgs.size}개)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        Text("⌄", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color(0xFF8A5A00))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${roleLabel}${roleIga} 오늘 보낸 안전 문구입니다. 모든 문구를 읽고 하나씩 체크한 뒤 '확인완료'를 입력해 주세요.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "눌러서 체크리스트로 이동",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF8A5A00),
                    )
                }
            }

            // ---- 오늘의 안전 뉴스 (공식 방송사 유튜브 뉴스 2~3건 · 매일 자동 교체) ----
            Spacer(Modifier.height(10.dp))
            val newsItems = safetyNews?.items ?: emptyList()
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("오늘의 안전 뉴스", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            if (newsItems.isNotEmpty()) "공식 방송사 뉴스 영상 ${newsItems.size}건 · ${safetyNews?.date ?: ""}"
                            else "오늘의 공식 방송사 교통·안전사고 뉴스 영상을 불러오는 중입니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusPill(if (newsItems.isNotEmpty()) "${newsItems.size}건" else "준비 중", PillBlueBg, PillBlueFg)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "※ 출발 전·정차 중에만 시청해 주세요",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = PillRedFg,
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { showNewsDialog = true },
                    enabled = newsItems.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("▶ 오늘의 안전 뉴스 보기 (${newsItems.size}건)") }
            }

            if (sub != null && !editing) {
                // ============ 제출 완료 화면 ============
                Spacer(Modifier.height(10.dp))
                SectionCard(modifier = checklistAnchorModifier) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = PillGreenFg, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("오늘 안전체크 제출 완료", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = PillGreenFg)
                            Text(
                                "BP근무자 ${sub.workerName.trim().ifBlank { "-" }}입니다 · 제출 시각 ${TimeUtils.formatStamp(sub.submittedAt)}" + (sub.scheduledTime?.let { " · 알림 $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("확인한 안전 문구 (${sub.checkedMessageIndices.size}/${sub.safetyMessages.size})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    sub.safetyMessages.forEachIndexed { i, m ->
                        val ok = i in sub.checkedMessageIndices
                        Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(vertical = 2.dp)) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = if (ok) PillGreenFg else PillGrayFg,
                                modifier = Modifier.padding(top = 3.dp).size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(m, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = PillGreenFg, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("'$CONFIRM_TEXT' 입력 완료 (${sub.confirmText})", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (sub.checkedItems.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("체크리스트", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        sub.checkedItems.forEach { txt ->
                            Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(vertical = 2.dp)) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = PillGreenFg, modifier = Modifier.padding(top = 3.dp).size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(txt, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    if (sub.weather.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("날씨·환경", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.width(72.dp))
                            StatusPill(sub.weather, PillBlueBg, PillBlueFg)
                        }
                    }
                    if (sub.hasPhoto && sub.photoBase64 != null) {
                        Spacer(Modifier.height(8.dp))
                        Text("현장 사진 (눌러서 확대)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        PhotoThumbnail(photoBase64 = sub.photoBase64, size = 120, onClick = { zoomPhoto = sub.photoBase64 })
                    }
                    if (sub.memo.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text("특이사항 메모", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Text(sub.memo, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            checkedIds = sub.checkedItemIds.filter { id -> templates.any { it.id == id } }.toSet()
                            memo = sub.memo
                            checkedMsgIndices = sub.checkedMessageIndices.filter { it in msgs.indices }.toSet()
                            weather = sub.weather
                            photoBase64 = sub.photoBase64
                            confirmInput = ""
                            // 수정 제출도 오늘 근무자 이름을 다시 입력
                            workerName = ""
                            editing = true
                            message = null
                            info = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("내용 수정") }
                }
            } else {
                // ============ BP근무자 이름(매일 직접 입력) ============
                Spacer(Modifier.height(10.dp))
                SectionCard(modifier = checklistAnchorModifier) {
                    Text("BP근무자 (오늘 근무자 이름 · 매일 직접 입력)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "BP근무자 ${workerName.trim().ifBlank { "[이름 입력]" }} 입니다",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (workerName.isBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = workerName,
                        onValueChange = { workerName = it.take(30) },
                        label = { Text("BP근무자 이름") },
                        placeholder = { Text("예: 홍길동") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "근무자가 매일 달라지므로 알림을 열 때마다 그날 근무자 이름을 직접 입력해야 제출됩니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // ============ 안전 문구 개별 체크 + 체크리스트 입력 ============
                Spacer(Modifier.height(10.dp))
                SectionCard {
                    Text("① 안전 문구 확인 체크 (모두 체크해야 제출)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    msgs.forEachIndexed { index, msg ->
                        val checked = index in checkedMsgIndices
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    checkedMsgIndices = if (checked) checkedMsgIndices - index else checkedMsgIndices + index
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { on ->
                                    checkedMsgIndices = if (on) checkedMsgIndices + index else checkedMsgIndices - index
                                },
                            )
                            Text(
                                msg,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f).padding(top = 12.dp),
                            )
                        }
                    }
                    Text(
                        "체크 ${msgs.indices.count { it in checkedMsgIndices }}/${msgs.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (msgs.indices.all { it in checkedMsgIndices }) PillGreenFg else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Spacer(Modifier.height(10.dp))
                SectionCard {
                    Text("② 오늘의 안전 체크리스트", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    if (templates.isEmpty()) {
                        Text(
                            "체크리스트 항목이 아직 없습니다. ${roleLabel} 또는 본부 관리자에게 문의하세요.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    templates.forEach { item ->
                        val checked = item.id in checkedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { checkedIds = if (checked) checkedIds - item.id else checkedIds + item.id }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { on -> checkedIds = if (on) checkedIds + item.id else checkedIds - item.id },
                            )
                            Text(item.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                // ============ 날씨·환경 + 현장 사진 ============
                SectionCard {
                    Text("③ 오늘의 날씨·환경 (필수)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    WEATHER_OPTIONS.chunked(4).forEach { chunk ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 3.dp)) {
                            chunk.forEach { w ->
                                WeatherChip(text = w, selected = weather == w, onClick = {
                                    weather = if (weather == w) "" else w
                                })
                            }
                        }
                    }
                    val photoHint = weather in PHOTO_REQUIRED_WEATHERS || memo.isNotBlank()
                    if (photoHint) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (weather in PHOTO_REQUIRED_WEATHERS) "'$weather' 선택 · 특이사항이 있으면 현장 사진을 함께 첨부해 주세요 (선택)"
                            else "특이사항이 적혀 있으면 현장 사진을 함께 첨부해 주세요 (선택)",
                            color = PillAmberFg,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("특이사항·폭설/결빙 사진 (특이사항 있을 때만 첨부)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "평소에는 사진 없이 제출됩니다. 사고·도로 이상·폭설·결빙 등 특이사항이 있을 때만 찍어 주세요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (photoBase64 != null) {
                        PhotoThumbnail(photoBase64 = photoBase64!!, size = 140, onClick = { zoomPhoto = photoBase64 })
                        Spacer(Modifier.height(6.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val uri = PhotoUtils.createCameraUri(context)
                                pendingCameraUri = uri
                                takePictureLauncher.launch(uri)
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("카메라 촬영") }
                        OutlinedButton(
                            onClick = {
                                pickImageLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("갤러리 선택") }
                    }
                    if (photoBase64 != null) {
                        TextButton(onClick = { photoBase64 = null }) {
                            Text("사진 삭제", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Text(
                        "사진은 자동으로 긴 변 800px·JPEG 압축되어 저장됩니다(무료 한도 유지).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.height(10.dp))
                // ============ ④ 특이사항 메모 + ⑤ 확인완료 입력 ============
                SectionCard {
                    Text("④ 특이사항 / 건의 메모 (선택)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = memo,
                        onValueChange = { memo = it },
                        label = { Text("특이사항·건의 (선택 입력)") },
                        placeholder = { Text("예: 폭설로 ○○구간 우회, 타이어 공기압 보충 필요") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text("⑤ 확인완료 입력 (필수)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "아래 칸에 정확히 \"$CONFIRM_TEXT\" 라고 직접 입력해 주세요.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = confirmInput,
                        onValueChange = { confirmInput = it },
                        label = { Text("확인 입력") },
                        placeholder = { Text(CONFIRM_TEXT) },
                        singleLine = true,
                        isError = confirmWrong,
                        supportingText = {
                            when {
                                confirmOk -> Text("확인 완료되었습니다.", color = PillGreenFg)
                                confirmWrong -> Text("정확히 '$CONFIRM_TEXT'를 입력해 주세요.", color = MaterialTheme.colorScheme.error)
                                else -> Text("공백은 자동으로 무시됩니다.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Spacer(Modifier.height(10.dp))
                val remaining = templates.count { it.id !in checkedIds }
                val msgsRemaining = msgs.indices.count { it !in checkedMsgIndices }
                // 사진은 특이사항이 있을 때만 선택적으로 첨부 (평소에는 사진 없이도 제출 가능)
                val isSubmitEnabled = workerName.isNotBlank() &&
                    templates.isNotEmpty() &&
                    remaining == 0 &&
                    msgsRemaining == 0 &&
                    weather.isNotEmpty() &&
                    confirmOk

                Button(
                    onClick = {
                        submitting = true
                        message = null
                        scope.launch {
                            val checkedList = templates.filter { it.id in checkedIds }
                            repo.submitChecklist(
                                session = session,
                                date = today,
                                scheduledTime = sc?.time ?: sub?.scheduledTime,
                                checkedItemIds = checkedList.map { it.id },
                                checkedItems = checkedList.map { it.text },
                                memo = memo,
                                callsign = vehicle?.callsign ?: session.name,
                                driverName = vehicle?.driverName,
                                safetyMessages = msgs,
                                checkedMessageIndices = checkedMsgIndices.sorted(),
                                confirmText = confirmNormalized,
                                weather = weather,
                                photoBase64 = photoBase64,
                                workerName = workerName,
                            ).onSuccess {
                                info = "오늘 안전체크를 제출했습니다."
                                editing = false
                                checkedIds = emptySet()
                                memo = ""
                                checkedMsgIndices = emptySet()
                                weather = ""
                                photoBase64 = null
                                confirmInput = ""
                                workerName = ""
                                reloadKey++
                            }.onFailure { message = it.message ?: "제출 실패" }
                            submitting = false
                        }
                    },
                    enabled = isSubmitEnabled && !submitting,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text(
                        if (submitting) "제출 중…" else if (sub == null) "제출하기" else "수정 제출하기",
                        fontWeight = FontWeight.Bold,
                    )
                }

                if (!isSubmitEnabled && templates.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    val hints = buildList {
                        if (workerName.isBlank()) add("BP근무자 이름 입력")
                        if (msgsRemaining > 0) add("안전 문구 체크 ${msgsRemaining}개 남음")
                        if (remaining > 0) add("체크리스트 ${remaining}개 남음")
                        if (weather.isEmpty()) add("날씨·환경 선택")
                        if (!confirmOk) add("'$CONFIRM_TEXT' 입력")
                    }
                    Text(
                        "제출하려면: " + hints.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (sub != null && editing) {
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        onClick = { editing = false; message = null; info = null },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("수정 취소") }
                }
            }

            // ---- 내 최근 제출 기록 (본인 것만) ----
            Spacer(Modifier.height(16.dp))
            Text("내 최근 제출 기록", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            if (history.isEmpty()) EmptyHint("아직 제출 기록이 없습니다.")
            history.forEach { h ->
                Spacer(Modifier.height(6.dp))
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(TimeUtils.dayLabel(h.date), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        StatusPill("제출 ${TimeUtils.formatClock(h.submittedAt)}", PillGreenBg, PillGreenFg)
                    }
                    Text(
                        "BP근무자 ${h.workerName.ifBlank { "-" }} · 문구 체크 ${h.checkedMessageIndices.size}/${h.safetyMessages.size} · '$CONFIRM_TEXT' 입력 " +
                            (if (isConfirmTextValid(h.confirmText)) "✓" else "-") +
                            (if (h.weather.isNotBlank()) " · 날씨 ${h.weather}" else "") +
                            (if (h.hasPhoto) " · 사진 있음" else ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (h.memo.isNotBlank()) Text("메모: ${h.memo}", style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    zoomPhoto?.let { b64 ->
        PhotoZoomDialog(photoBase64 = b64, onDismiss = { zoomPhoto = null })
    }

    if (showNewsDialog) {
        val news = safetyNews
        if (news != null && news.items.isNotEmpty()) {
            SafetyNewsDialog(
                news = news,
                onPlay = { item -> playingNews = item },
                onDismiss = { showNewsDialog = false },
            )
        }
    }

    playingNews?.let { item ->
        YoutubePlayerDialog(item = item, onDismiss = { playingNews = null })
    }
}

/** 오늘의 안전 뉴스 목록 다이얼로그 — 출처·제목·한 줄 요약 카드 + 공식 유튜브 재생 버튼 */
@Composable
private fun SafetyNewsDialog(
    news: SafetyNews,
    onPlay: (SafetyNewsItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text("오늘의 안전 뉴스", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "${news.date} · 공식 방송사 뉴스 영상 ${news.items.size}건",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = PillRedBg,
                    contentColor = PillRedFg,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "※ 출발 전·정차 중에만 시청해 주세요",
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(10.dp))
                news.items.forEachIndexed { idx, item ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusPill(item.source.ifBlank { "뉴스" }, PillBlueBg, PillBlueFg)
                                if (item.region.isNotBlank()) {
                                    Spacer(Modifier.width(6.dp))
                                    StatusPill(item.region, PillGrayBg, PillGrayFg)
                                }
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "${idx + 1}/${news.items.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            if (item.summary.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(item.summary, style = MaterialTheme.typography.bodySmall)
                            }
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { onPlay(item) }, modifier = Modifier.fillMaxWidth()) {
                                Text("▶ 공식 영상 재생")
                            }
                            TextButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(item.youtubeUrl))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("유튜브 앱·브라우저에서 열기") }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("닫기") }
            }
        }
    }
}

/** 공식 유튜브 영상 임베드 재생 다이얼로그 (WebView) + 유튜브 앱/브라우저 열기 폴백 */
@Composable
private fun YoutubePlayerDialog(
    item: SafetyNewsItem,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val videoId = item.videoId.ifBlank {
        Regex("v=([A-Za-z0-9_-]{11})").find(item.youtubeUrl)?.groupValues?.getOrNull(1) ?: ""
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0B1220),
            contentColor = Color.White,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        ) {
            Column(Modifier.padding(12.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(4.dp))
                Text("※ 출발 전·정차 중에만 시청해 주세요", style = MaterialTheme.typography.bodySmall, color = Color(0xFFFFB4AB), fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                if (videoId.isNotBlank()) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.mediaPlaybackRequiresUserGesture = false
                                webViewClient = WebViewClient()
                                setBackgroundColor(android.graphics.Color.BLACK)
                                val html = """
                                    <!DOCTYPE html><html><head>
                                    <meta name="viewport" content="width=device-width, initial-scale=1">
                                    <style>html,body{margin:0;padding:0;background:#000;height:100%;overflow:hidden}iframe{width:100%;height:100%;border:0}</style>
                                    </head><body>
                                    <iframe src="https://www.youtube.com/embed/$videoId?autoplay=1&playsinline=1&rel=0" allow="autoplay; encrypted-media" allowfullscreen></iframe>
                                    </body></html>
                                """.trimIndent()
                                loadDataWithBaseURL("https://www.youtube.com", html, "text/html", "utf-8", null)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                        onRelease = { wv ->
                            runCatching { wv.loadUrl("about:blank"); wv.destroy() }
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Button(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(item.youtubeUrl))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("유튜브 앱·브라우저에서 열기") }
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("닫기", color = Color.White)
                }
            }
        }
    }
}
