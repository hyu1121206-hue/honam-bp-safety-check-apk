package com.namwon.safetycheck.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namwon.safetycheck.data.Branch
import com.namwon.safetycheck.data.PledgeBranchRef
import com.namwon.safetycheck.data.PledgeRound
import com.namwon.safetycheck.data.PledgeValidation
import com.namwon.safetycheck.data.PledgeVehicleRef
import com.namwon.safetycheck.data.SafetyPledge
import com.namwon.safetycheck.data.SafetyPledgeRules
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.TimeUtils
import com.namwon.safetycheck.data.Vehicle
import com.namwon.safetycheck.util.CsvExporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * v1.2.33: 오늘안전다짐 UI — 웹앱 v1.2.32 `docs/app/js/pledgeui.js` 와 동일 동작.
 *  ① 관리자(소팀장·본부·마스터) 오늘 현황 상단 간략 안내 박스 + [내역 보기 →]
 *  ② 차량(BP) 전체화면 필수 팝업 (닫기·뒤로가기·하단 내비 불가 · 근무자 이름 + 12자 이상 직접 타이핑 · 예시 5개 보기 전용)
 *  ③ 관리자 [오늘안전다짐] 세부 탭 (날짜 선택기 · 소팀 필터 · 정시/지각/미작성 요약 · 주간/야간 목록 · 일별/월별 CSV)
 */

/* ======================= 관리자 오늘 현황 상단 간략 안내 박스 ======================= */
/** 컴팩트 1~2줄 카드: 안내 문구 + [내역 보기 →] 버튼(오늘안전다짐 탭 바로 이동) */
@Composable
fun PledgeNoticeCard(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    SectionCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                SafetyPledgeRules.ADMIN_NOTICE,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = onOpen,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(34.dp),
            ) {
                Text("내역 보기 →", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        Spacer(Modifier.height(6.dp))
        // v1.2.36: 대원 안전의식 문구
        Text("💪 ${com.namwon.safetycheck.data.SafetyCulture.AWARENESS_TEXT}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1D4ED8))
    }
}

/* ======================= 차량(BP) 필수 팝업 — 전체화면 · 닫기 불가 ======================= */
/**
 * 오늘안전다짐 필수 팝업 — 권한 게이트 통과 후, 현재 교대 회차 문서가 없을 때만 표시합니다.
 *  · 입력 2가지: ① 오늘 근무자 이름(1명) ② 안전운전 다짐 문구(직접 타이핑 · 공백 제외 12자 이상)
 *  · 예시 5개는 보기 전용(눌러도 입력되지 않음 — 버튼 아님 · 선택 칩/자동 채우기 없음)
 *  · onSubmit 은 성공 시 null, 실패 시 오류 메시지를 반환합니다.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PledgeGateScreen(
    round: PledgeRound,
    nameDraft: String,
    textDraft: String,
    onNameChange: (String) -> Unit,
    onTextChange: (String) -> Unit,
    onSubmit: suspend (String, String) -> String?,
) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // 뒤로가기(BackHandler)로도 빠져나갈 수 없습니다 — 오늘안전다짐 제출 전에는 닫기 불가
    BackHandler(enabled = true) { /* 차단 */ }

    val late = round.late
    val compactLen = SafetyPledgeRules.compactLength(textDraft)

    fun submit() {
        if (busy) return
        error = null
        val nv: PledgeValidation = SafetyPledgeRules.validateName(nameDraft)
        if (!nv.ok) { error = nv.message; return }
        val tv: PledgeValidation = SafetyPledgeRules.validateText(textDraft)
        if (!tv.ok) { error = tv.message; return }
        busy = true
        scope.launch {
            val msg = try {
                onSubmit(nv.value, tv.value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: "제출하지 못했습니다. 잠시 후 다시 시도해 주세요."
            }
            busy = false
            if (msg != null) error = msg
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 20.dp),
        ) {
            // ---- 상단 헤더 + 교대/정시·지각 상태 배지 ----
            Surface(color = Color_092049, contentColor = androidx.compose.ui.graphics.Color.White, shape = RoundedCornerShape(50)) {
                Text(
                    "📋 오늘안전다짐",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "오늘 안전운전 다짐을 작성해 주세요",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val shiftBg = if (round.shift == SafetyPledgeRules.SHIFT_NIGHT) PillBlueBg else PillAmberBg
                val shiftFg = if (round.shift == SafetyPledgeRules.SHIFT_NIGHT) PillBlueFg else PillAmberFg
                StatusPill("${if (round.shift == SafetyPledgeRules.SHIFT_NIGHT) "🌙" else "☀"} ${round.shiftLabel}", shiftBg, shiftFg)
                StatusPill(
                    if (late) "지각 제출" else "정시 작성 가능",
                    if (late) PillOrangeBg else PillGreenBg,
                    if (late) PillOrangeFg else PillGreenFg,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "${round.shiftDate} ${round.shiftLabel} 근무 (${round.shiftRange})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // ---- 취지 안내 + 정시/지각 안내 ----
            Spacer(Modifier.height(10.dp))
            SectionCard {
                Text(
                    SafetyPledgeRules.INTRO,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 21.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (late) "⏰ 정시 작성 시간(${round.onTimeRange})이 지나 지각 제출로 접수됩니다."
                    else "정시 작성 시간: ${round.onTimeRange} (이후 작성하면 지각 제출로 접수됩니다)",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = if (late) PillOrangeFg else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                // v1.2.36: 대원 안전의식 문구
                Text(
                    "💪 ${com.namwon.safetycheck.data.SafetyCulture.AWARENESS_TEXT}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF1D4ED8),
                )
            }

            // ---- 입력 2가지 ----
            Spacer(Modifier.height(10.dp))
            SectionCard {
                Text(
                    "① 오늘 근무자 이름 (1명 · ${SafetyPledgeRules.MIN_NAME_CHARS}자 이상)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { onNameChange(it.replace("\n", " ").take(SafetyPledgeRules.MAX_NAME_CHARS)) },
                    singleLine = true,
                    placeholder = { Text("예) 홍길동") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "② 안전운전 다짐 문구 (직접 타이핑 · 공백 제외 ${SafetyPledgeRules.MIN_TEXT_CHARS}자 이상)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = textDraft,
                    onValueChange = { onTextChange(it.take(SafetyPledgeRules.MAX_TEXT_CHARS)) },
                    minLines = 3,
                    maxLines = 6,
                    placeholder = { Text("안전운전 다짐을 직접 입력해 주세요.") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "공백 제외 ${compactLen}자 / 최소 ${SafetyPledgeRules.MIN_TEXT_CHARS}자 이상",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (compactLen >= SafetyPledgeRules.MIN_TEXT_CHARS) PillGreenFg else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (error != null) {
                    Spacer(Modifier.height(6.dp))
                    MessageBanner(error)
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { submit() },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    Text(if (busy) "제출 중…" else "다짐 제출", fontWeight = FontWeight.ExtraBold)
                }
            }

            // ---- 보기용 예시 5개 — 일반 텍스트(버튼 아님 · 눌러도 입력되지 않음) ----
            Spacer(Modifier.height(10.dp))
            SectionCard {
                Text(
                    "보기용 예시 (눌러도 입력되지 않습니다 — 직접 타이핑해 주세요)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                SafetyPledgeRules.EXAMPLES.forEachIndexed { i, ex ->
                    Text(
                        "${i + 1}. $ex",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** 브랜드 딥 네이비 (앱 상단 바와 동일) */
private val Color_092049 = androidx.compose.ui.graphics.Color(0xFF092049)

/* ======================= 관리자 [오늘안전다짐] 세부 탭 ======================= */
private val StatusPillOnTime = PillGreenBg to PillGreenFg
private val StatusPillLate = PillOrangeBg to PillOrangeFg
private val StatusPillMissing = PillGrayBg to PillGrayFg

@Composable
private fun PledgeStatusPill(p: SafetyPledge?) {
    if (p == null) {
        StatusPill("미작성", StatusPillMissing.first, StatusPillMissing.second)
    } else if (p.status == SafetyPledgeRules.STATUS_LATE) {
        StatusPill("지각", StatusPillLate.first, StatusPillLate.second)
    } else {
        StatusPill("정상", StatusPillOnTime.first, StatusPillOnTime.second)
    }
}

/**
 * 소팀장 · 본부 · 마스터 공용 [오늘안전다짐] 세부 탭.
 * @param onlyBranchId 소팀장이면 자기 지사 ID · 본부/마스터는 null(전체, 소팀 필터 칩 표시)
 * @param branch 소팀장의 지사 객체(있으면 listBranches 없이 사용)
 */
@Composable
fun PledgeAdminTab(
    repo: SafetyRepository,
    onlyBranchId: String? = null,
    branch: Branch? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = remember { SafetyPledgeRules.kstDateStr() }
    var date by remember { mutableStateOf(today) }
    var branches by remember { mutableStateOf<List<Branch>>(emptyList()) }
    var vehicles by remember { mutableStateOf<List<Vehicle>>(emptyList()) }
    var pledges by remember { mutableStateOf<List<SafetyPledge>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var branchFilter by remember { mutableStateOf(onlyBranchId ?: "all") }
    var csvBusy by remember { mutableStateOf(false) }
    var csvError by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }

    // ---- 지사·차량 목록 ----
    LaunchedEffect(Unit) {
        try {
            val bs = if (onlyBranchId != null) {
                listOfNotNull(branch ?: runCatching { repo.getBranch(onlyBranchId) }.getOrNull())
            } else {
                repo.listBranches().filter { it.active }
            }
            branches = if (onlyBranchId != null) bs.filter { it.id == onlyBranchId } else bs
            val vs = mutableListOf<Vehicle>()
            for (b in branches) {
                val list = runCatching { repo.listVehicles(b.id) }.getOrDefault(emptyList())
                vs += list.filter { it.active }
            }
            vehicles = vs
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = e.message ?: "지사·차량 목록을 불러오지 못했습니다."
        }
    }

    // ---- 그 날짜 오늘안전다짐 실시간 구독 ----
    LaunchedEffect(date, reloadKey) {
        loading = true
        message = null
        try {
            val flow = if (onlyBranchId != null) repo.observePledgesOfBranchOnDate(onlyBranchId, date)
            else repo.observePledgesOnDate(date)
            flow.collect { list ->
                pledges = list
                loading = false
                message = null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loading = false
            message = "오늘안전다짐 내역을 실시간으로 불러오지 못했습니다. 새로고침을 눌러 다시 시도해 주세요."
        }
    }

    fun scoped(): Triple<List<Branch>, List<Vehicle>, Map<String, SafetyPledge>> {
        val filterId = onlyBranchId ?: branchFilter
        val sb = if (filterId == "all") branches else branches.filter { it.id == filterId }
        val ids = sb.map { it.id }.toSet()
        val sv = vehicles.filter { it.branchId in ids }
        val sp = pledges.filter { it.branchId in ids }
        return Triple(sb, sv, SafetyPledgeRules.mapPledges(sp))
    }

    fun startCsv(monthly: Boolean) {
        if (csvBusy) return
        val (sb, sv, _) = scoped()
        if (sb.isEmpty()) { csvError = "내려받을 지사가 없습니다."; return }
        val dates = if (monthly) TimeUtils.daysOfMonth(date).filter { it <= today } else listOf(date)
        if (dates.isEmpty()) { csvError = "아직 데이터가 없는 달입니다. [이전날]로 지난달을 선택하세요."; return }
        csvError = null
        csvBusy = true
        scope.launch {
            runCatching {
                val ids = sb.map { it.id }.toSet()
                val all: List<SafetyPledge> = if (!monthly) {
                    pledges.filter { it.branchId in ids }
                } else {
                    val acc = mutableListOf<SafetyPledge>()
                    for (d in dates) {
                        val list = if (onlyBranchId != null) repo.listPledgesOfBranchOnDate(onlyBranchId, d)
                        else repo.listPledgesOnDate(d)
                        acc += list.filter { it.branchId in ids }
                    }
                    acc
                }
                val csv = SafetyPledgeRules.buildPledgeCsvFile(
                    dates,
                    sb.map { PledgeBranchRef(it.id, it.displayTeamName) },
                    sv.map { PledgeVehicleRef(it.id, it.branchId, it.callsign, it.displayCallSign, it.active) },
                    all,
                )
                val key = if (monthly) TimeUtils.monthKey(date) else date
                val fileName = CsvExporter.pledgeFileName(if (sb.size == 1) sb[0] else null, key)
                CsvExporter.shareCsvExact(context, fileName, csv)
                Toast.makeText(context, "오늘안전다짐 엑셀(CSV) 파일을 만들었습니다.", Toast.LENGTH_SHORT).show()
            }.onFailure { csvError = it.message ?: "CSV를 만들지 못했습니다." }
            csvBusy = false
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text("오늘안전다짐", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "교대(주간·야간)마다 차량(BP)이 직접 작성한 오늘 근무자 이름과 안전운전 다짐입니다. 정시 시간이 지나면 지각으로 접수됩니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
        )

        // ---- 날짜 선택기 (◀ 이전날 · 날짜 · 다음날 ▶) ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { date = TimeUtils.minusDay(date); csvError = null }) { Text("◀ 이전날") }
            Text(
                TimeUtils.dayLabel(date),
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Bold,
            )
            OutlinedButton(
                onClick = { if (date < today) { date = TimeUtils.plusDays(date, 1); csvError = null } },
                enabled = date < today,
            ) { Text("다음날 ▶") }
        }

        // ---- 소팀 필터 (본부·마스터) ----
        if (onlyBranchId == null && branches.size > 1) {
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                WeatherChip(text = "전체", selected = branchFilter == "all", onClick = { branchFilter = "all"; csvError = null })
                branches.forEach { b ->
                    WeatherChip(text = b.displayTeamName, selected = branchFilter == b.id, onClick = { branchFilter = b.id; csvError = null })
                }
            }
        }

        if (message != null) {
            Spacer(Modifier.height(6.dp))
            MessageBanner(message)
        }

        if (loading) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Text("불러오는 중…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }

        val (sb, sv, pmap) = scoped()
        val sum = SafetyPledgeRules.summarizePledges(sv.map { it.branchId to it.id }, pmap, date)

        // ---- 요약 숫자 (정시 / 지각 / 미작성) + CSV ----
        Spacer(Modifier.height(8.dp))
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (date == today) "오늘 안전다짐 현황" else "$date 안전다짐 현황",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = { reloadKey++ },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp),
                ) { Text("새로고침", style = MaterialTheme.typography.labelMedium) }
            }
            Text(
                "대상 ${sv.size}대 × 주간·야간 2회차 = ${sum.total}회차",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 6.dp),
            ) {
                StatusPill("정시 ${sum.onTime}", PillGreenBg, PillGreenFg)
                StatusPill("지각 ${sum.late}", PillOrangeBg, PillOrangeFg)
                StatusPill("미작성 ${sum.missing}", PillGrayBg, PillGrayFg)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            ) {
                OutlinedButton(
                    onClick = { startCsv(false) },
                    enabled = !csvBusy,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                ) { Text(if (csvBusy) "CSV 만드는 중…" else "⬇ 일별 CSV 다운로드", fontSize = 12.sp, maxLines = 1, fontWeight = FontWeight.Bold) }
                OutlinedButton(
                    onClick = { startCsv(true) },
                    enabled = !csvBusy,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                ) { Text(if (csvBusy) "CSV 만드는 중…" else "⬇ 월별 CSV 다운로드", fontSize = 12.sp, maxLines = 1, fontWeight = FontWeight.Bold) }
            }
            if (csvError != null) {
                Spacer(Modifier.height(6.dp))
                MessageBanner(csvError)
            }
        }

        // ---- 주간 / 야간별 차량 목록 ----
        for (shift in SafetyPledgeRules.SHIFTS) {
            val isDay = shift == SafetyPledgeRules.SHIFT_DAY
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp),
            ) {
                Text(
                    "${if (isDay) "☀ 주간" else "🌙 야간"} (${SafetyPledgeRules.SHIFT_RANGES[shift] ?: ""})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "정시 ${SafetyPledgeRules.ON_TIME_RANGES[shift] ?: ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (sv.isEmpty()) {
                EmptyHint("등록된 차량이 없습니다.")
                continue
            }
            for (b in sb) {
                val bVehicles = sv.filter { it.branchId == b.id }.sortedBy { it.callsign }
                if (bVehicles.isEmpty()) continue
                if (sb.size > 1) {
                    Text(
                        b.displayTeamName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
                    )
                }
                for (v in bVehicles) {
                    val p = pmap["${v.branchId}_${v.id}_${date}_${shift}"]
                    SectionCard(modifier = Modifier.padding(bottom = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                v.displayTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(6.dp))
                            PledgeStatusPill(p)
                        }
                        if (p != null) {
                            Text(
                                "근무자 ${p.workerName.ifBlank { "-" }} · 작성 ${SafetyPledgeRules.kstClock(p.createdAtMs).ifBlank { "-" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Text(
                                p.text,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        } else {
                            Text(
                                "아직 작성하지 않았습니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
