package com.namwon.safetycheck.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.namwon.safetycheck.R
import com.namwon.safetycheck.data.LoginOutcome
import com.namwon.safetycheck.data.PhoneUtils
import com.namwon.safetycheck.data.RememberedLogin
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.Session
import com.namwon.safetycheck.ui.theme.BrandLightBlue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 연속 로그인 실패 허용 횟수와 쿨다운(초) — 클라이언트 측 기본 방어 */
private const val MAX_LOGIN_FAILS = 3
private const val LOGIN_COOLDOWN_SECONDS = 30

private enum class LoginTab(val label: String) {
    ADMIN("관리자 로그인"),
    VEHICLE("차량 가입/입장"),
    MASTER("마스터"),
}

/**
 * 로그인 / 회원가입 화면 (ADT캡스 공식 배경·로고 적용).
 *
 * 탭 구성:
 *  ① 관리자 로그인 : 본부 관리자(HQ) / 지사팀장(소팀장) — 소팀명(소팀장만) + 소팀장 이름(본부는 본인 이름) + 핸드폰번호 (+선택 PIN)
 *  ② 차량 가입/입장 : 대상 차량 — 소팀명 + 호출부호(예: 592호) + 핸드폰번호 (+선택 PIN)
 *       → 입력한 [소팀명 + 호출부호 + 핸드폰번호]가 지사팀장이 사전 등록한 데이터와 일치할 때만 가입
 *       → 초대 딥링크(honambpsafety://join?tab=vehicle / join-admin?tab=admin)는 해당 탭으로만 이동하며
 *         입력칸은 모두 빈칸 — 가입하는 사람이 직접 입력합니다(자동 채움 없음).
 *  ③ 마스터 : 개발자 마스터 1명 — 이름 + 핸드폰번호 + 영문·숫자 비밀번호 (해시 비교)
 */
@Composable
fun LoginScreen(
    repo: SafetyRepository,
    openTab: String?,
    onTabConsumed: () -> Unit,
    onLoggedIn: (Session) -> Unit,
) {
    val scope = rememberCoroutineScope()

    // 지난번 입력한 비민감 식별 정보(이름·소팀명·호출부호·핸드폰번호·마지막 탭)를 자동으로 채웁니다.
    // 비밀번호·PIN 은 절대 저장하지 않으므로 항상 빈칸으로 시작합니다.
    val remembered = remember { runCatching { repo.loadRememberedLogin() }.getOrDefault(RememberedLogin()) }

    var tab by remember {
        mutableStateOf(
            when (remembered.lastTab) {
                "vehicle" -> LoginTab.VEHICLE
                "master" -> LoginTab.MASTER
                else -> LoginTab.ADMIN
            }
        )
    }

    // ① 관리자 (PIN 은 저장하지 않음 · 항상 빈칸)
    var adminTeam by remember { mutableStateOf(remembered.adminTeam) }
    var name by remember { mutableStateOf(remembered.adminName) }
    var phone by remember { mutableStateOf(remembered.adminPhone) }
    var pin by remember { mutableStateOf("") }

    // ② 차량 (PIN 은 저장하지 않음 · 항상 빈칸)
    var vehicleTeam by remember { mutableStateOf(remembered.vehicleTeam) }
    var callSign by remember { mutableStateOf(remembered.vehicleCallSign) }
    var vehiclePhone by remember { mutableStateOf(remembered.vehiclePhone) }
    var vehiclePin by remember { mutableStateOf("") }

    // ③ 마스터 (비밀번호는 저장하지 않음 · 항상 빈칸)
    var masterName by remember { mutableStateOf(remembered.masterName) }
    var masterPhone by remember { mutableStateOf(remembered.masterPhone) }
    var masterPassword by remember { mutableStateOf("") }

    fun tabKey(t: LoginTab): String = when (t) {
        LoginTab.ADMIN -> "admin"
        LoginTab.VEHICLE -> "vehicle"
        LoginTab.MASTER -> "master"
    }

    var message by remember { mutableStateOf<String?>(null) }
    var banner by remember { mutableStateOf<String?>(null) }
    var pinRequired by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // 자동 로그인 체크박스 — 마지막으로 저장해 둔 선택값(기본: 켜짐)을 그대로 보여 줍니다.
    // 비밀번호는 저장하지 않고 이 값만 기기에 남깁니다.
    var autoLogin by remember { mutableStateOf(runCatching { repo.isAutoLoginEnabled() }.getOrDefault(true)) }
    var hqInitialized by remember { mutableStateOf<Boolean?>(null) }
    var showBootstrap by remember { mutableStateOf(false) }
    var maintenanceOn by remember { mutableStateOf(false) }

    // 마스터 전용 잠금 모드(점검 중) 안내 — 마스터만 로그인 가능
    LaunchedEffect(Unit) {
        runCatching { repo.ensureSignedIn() }
        runCatching { repo.observeSecurityPolicy().collect { maintenanceOn = it?.maintenanceMode == true } }
    }

    // 연속 로그인 실패 쿨다운 (3회 연속 실패 → 30초 동안 버튼 잠금)
    var failStreak by remember { mutableStateOf(0) }
    var cooldownLeft by remember { mutableStateOf(0) }
    LaunchedEffect(cooldownLeft) {
        if (cooldownLeft > 0) {
            delay(1000)
            cooldownLeft -= 1
        }
    }
    fun noteLoginFailure() {
        failStreak += 1
        if (failStreak >= MAX_LOGIN_FAILS) {
            failStreak = 0
            cooldownLeft = LOGIN_COOLDOWN_SECONDS
        }
    }

    LaunchedEffect(Unit) {
        hqInitialized = runCatching {
            repo.ensureSignedIn()
            repo.hqCounterExists()
        }.getOrNull()
    }

    // 초대 링크로 열린 경우: 해당 가입 탭으로만 이동 (입력칸은 빈칸 유지 — 직접 입력)
    LaunchedEffect(openTab) {
        when (openTab) {
            "vehicle" -> {
                tab = LoginTab.VEHICLE
                vehicleTeam = ""
                callSign = ""
                vehiclePhone = ""
                vehiclePin = ""
                banner = "초대 링크로 열렸습니다.\n소팀명(예: 남원BP소팀) · 호출부호(예: 592호) · 핸드폰번호를 직접 입력해 주세요."
                message = null
                onTabConsumed()
            }
            "admin" -> {
                tab = LoginTab.ADMIN
                adminTeam = ""
                name = ""
                phone = ""
                pin = ""
                banner = "초대 링크로 열렸습니다.\n소팀명(예: 남원BP소팀) · 소팀장 이름 · 핸드폰번호를 직접 입력해 주세요."
                message = null
                onTabConsumed()
            }
        }
    }

    fun submitAdmin() {
        if (busy || cooldownLeft > 0) return
        busy = true
        message = null
        pinRequired = false
        scope.launch {
            when (val r = repo.loginAdmin(name, phone, pin, adminTeam)) {
                is LoginOutcome.Success -> {
                    failStreak = 0
                    runCatching { repo.setAutoLoginEnabled(autoLogin) }
                    runCatching {
                        repo.rememberLogin(
                            lastTab = "admin",
                            adminTeam = adminTeam.trim(),
                            adminName = name.trim(),
                            adminPhone = phone.trim(),
                        )
                    }
                    onLoggedIn(r.session)
                }
                is LoginOutcome.Failure -> {
                    message = r.message
                    pinRequired = r.pinRequired
                    noteLoginFailure()
                }
            }
            busy = false
        }
    }

    fun submitVehicle() {
        if (busy || cooldownLeft > 0) return
        busy = true
        message = null
        pinRequired = false
        scope.launch {
            when (val r = repo.joinVehicle(callSign, vehiclePhone, vehiclePin, vehicleTeam)) {
                is LoginOutcome.Success -> {
                    failStreak = 0
                    runCatching { repo.setAutoLoginEnabled(autoLogin) }
                    runCatching {
                        repo.rememberLogin(
                            lastTab = "vehicle",
                            vehicleTeam = vehicleTeam.trim(),
                            vehicleCallSign = callSign.trim(),
                            vehiclePhone = vehiclePhone.trim(),
                        )
                    }
                    onLoggedIn(r.session)
                }
                is LoginOutcome.Failure -> {
                    message = r.message
                    pinRequired = r.pinRequired
                    noteLoginFailure()
                }
            }
            busy = false
        }
    }

    fun submitMaster() {
        if (busy || cooldownLeft > 0) return
        busy = true
        message = null
        pinRequired = false
        scope.launch {
            when (val r = repo.loginMaster(masterName, masterPhone, masterPassword)) {
                is LoginOutcome.Success -> {
                    failStreak = 0
                    runCatching { repo.setAutoLoginEnabled(autoLogin) }
                    runCatching {
                        repo.rememberLogin(
                            lastTab = "master",
                            masterName = masterName.trim(),
                            masterPhone = masterPhone.trim(),
                        )
                    }
                    onLoggedIn(r.session)
                }
                is LoginOutcome.Failure -> {
                    // 계정 존재 여부를 드러내지 않는 일반 메시지 유지
                    message = r.message
                    noteLoginFailure()
                }
            }
            busy = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        // ADT캡스 브랜드 배경 (딥 네이비 그라데이션 + 워터마크)
        Image(
            painter = painterResource(R.drawable.login_bg),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(40.dp))
            Image(
                painter = painterResource(R.drawable.adt_logo_white),
                contentDescription = "ADT캡스",
                modifier = Modifier.height(56.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "호남안전ON",
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "매일 다른 시간 · 안전 문구 확인 · 체크리스트 제출",
                color = BrandLightBlue,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))

            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp)) {
                    TabRow(selectedTabIndex = tab.ordinal) {
                        LoginTab.entries.forEach { t ->
                            Tab(
                                selected = tab == t,
                                onClick = {
                                    tab = t
                                    message = null
                                    pinRequired = false
                                    failStreak = 0
                                    runCatching { repo.rememberLogin(lastTab = tabKey(t)) }
                                },
                                text = { Text(t.label, fontWeight = FontWeight.SemiBold, maxLines = 1) },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "지난번 입력한 이름·소팀명·호출부호·핸드폰번호는 자동으로 채워집니다. PIN·비밀번호는 저장하지 않아 항상 빈칸입니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (banner != null && (tab == LoginTab.VEHICLE || tab == LoginTab.ADMIN)) {
                        MessageBanner(banner, isError = false)
                        Spacer(Modifier.height(6.dp))
                    }
                    if (maintenanceOn) {
                        MessageBanner("현재 마스터 관리자 점검 중이라 접근이 제한됩니다.\n마스터만 로그인할 수 있습니다.")
                        Spacer(Modifier.height(6.dp))
                    }
                    MessageBanner(message)
                    if (cooldownLeft > 0) {
                        MessageBanner("로그인 시도가 많아 ${cooldownLeft}초 후 다시 시도할 수 있습니다.")
                    }
                    if (message != null) Spacer(Modifier.height(8.dp))

                    when (tab) {
                        LoginTab.ADMIN -> {
                            FormField(
                                value = adminTeam,
                                onValueChange = { adminTeam = it },
                                label = "소팀명 (소팀장만 입력 · 본부 관리자는 비워두세요)",
                                placeholder = "예: 광주BP소팀, 남원BP소팀",
                            )
                            Spacer(Modifier.height(6.dp))
                            FormField(
                                value = name,
                                onValueChange = { name = it },
                                label = "소팀장 이름 (본부 관리자는 본인 이름)",
                                placeholder = "예: 홍길동",
                            )
                            Spacer(Modifier.height(6.dp))
                            FormField(
                                value = phone,
                                onValueChange = { phone = it },
                                label = "핸드폰번호",
                                placeholder = "010-1234-5678",
                                keyboardType = KeyboardType.Phone,
                            )
                            Spacer(Modifier.height(6.dp))
                            FormField(
                                value = pin,
                                onValueChange = { pin = it.filter { ch -> ch.isDigit() }.take(4) },
                                label = "PIN 4자리 (선택)",
                                placeholder = "PIN 없는 계정은 비워두세요",
                                keyboardType = KeyboardType.NumberPassword,
                                isPassword = true,
                                supportingText = if (pinRequired) "PIN이 필요합니다." else null,
                            )
                            Spacer(Modifier.height(10.dp))
                            AutoLoginRow(checked = autoLogin, onCheckedChange = { autoLogin = it })
                            Spacer(Modifier.height(6.dp))
                            Button(
                                onClick = { submitAdmin() },
                                enabled = !busy && cooldownLeft == 0,
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) { Text(if (busy) "확인 중…" else if (cooldownLeft > 0) "잠시 후 다시 시도 (${cooldownLeft}초)" else "관리자 로그인", fontWeight = FontWeight.Bold) }

                            Spacer(Modifier.height(10.dp))
                            Text(
                                "· 본부 관리자(HQ): 마스터가 등록한 이름+핸드폰번호로 자동 판별됩니다.\n" +
                                    "· 소팀장: 마스터가 등록한 소팀명+소팀장 이름+핸드폰번호로 입장합니다. " +
                                    "승인 전·재승인 필요 시에는 [마스터 재승인이 필요합니다] 팝업이 뜨며, [재승인 요청하기]로 요청할 수 있습니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            if (hqInitialized == false) {
                                Spacer(Modifier.height(10.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text("아직 본부 관리자가 없습니다.", fontWeight = FontWeight.Bold)
                                        Text(
                                            "처음 한 번만: 첫 본부 관리자(최대 3명 중 1번째)를 등록하세요.",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Button(
                                            onClick = { showBootstrap = true },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("최초 본부 관리자 등록") }
                                    }
                                }
                            }
                        }

                        LoginTab.VEHICLE -> {
                            FormField(
                                value = vehicleTeam,
                                onValueChange = { vehicleTeam = it },
                                label = "소팀명",
                                placeholder = "예: 남원BP소팀",
                            )
                            Spacer(Modifier.height(6.dp))
                            FormField(
                                value = callSign,
                                onValueChange = { callSign = it },
                                label = "호출부호",
                                placeholder = "예: 592호",
                            )
                            Spacer(Modifier.height(6.dp))
                            FormField(
                                value = vehiclePhone,
                                onValueChange = { vehiclePhone = it },
                                label = "핸드폰번호 (지사팀장이 등록한 번호)",
                                placeholder = "010-1234-5678",
                                keyboardType = KeyboardType.Phone,
                            )
                            Spacer(Modifier.height(6.dp))
                            FormField(
                                value = vehiclePin,
                                onValueChange = { vehiclePin = it.filter { ch -> ch.isDigit() }.take(4) },
                                label = "PIN 4자리 (선택)",
                                placeholder = "PIN 없는 차량은 비워두세요",
                                keyboardType = KeyboardType.NumberPassword,
                                isPassword = true,
                                supportingText = if (pinRequired) "PIN이 필요합니다." else null,
                            )
                            Spacer(Modifier.height(10.dp))
                            AutoLoginRow(checked = autoLogin, onCheckedChange = { autoLogin = it })
                            Spacer(Modifier.height(6.dp))
                            Button(
                                onClick = { submitVehicle() },
                                enabled = !busy && cooldownLeft == 0,
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) { Text(if (busy) "확인 중…" else if (cooldownLeft > 0) "잠시 후 다시 시도 (${cooldownLeft}초)" else "가입 / 입장", fontWeight = FontWeight.Bold) }

                            Spacer(Modifier.height(10.dp))
                            Text(
                                "입력한 [소팀명 + 호출부호 + 핸드폰번호]가 지사팀장이 미리 등록한 정보와 일치할 때만 가입됩니다.\n" +
                                    "일치하지 않으면 가입이 차단됩니다. (무료 기본 모드: 사전 등록 데이터 대조 + 선택 PIN. " +
                                    "SMS OTP 인증은 유료 전환 없이 켜지 않음)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        LoginTab.MASTER -> {
                            FormField(
                                value = masterName,
                                onValueChange = { masterName = it },
                                label = "마스터 이름",
                                placeholder = "콘솔에 등록한 이름",
                            )
                            Spacer(Modifier.height(6.dp))
                            FormField(
                                value = masterPhone,
                                onValueChange = { masterPhone = it },
                                label = "핸드폰번호",
                                placeholder = "010-1234-5678",
                                keyboardType = KeyboardType.Phone,
                            )
                            Spacer(Modifier.height(6.dp))
                            FormField(
                                value = masterPassword,
                                onValueChange = { masterPassword = it },
                                label = "비밀번호 (영문+숫자)",
                                placeholder = "콘솔에 등록한 비밀번호",
                                keyboardType = KeyboardType.Password,
                                isPassword = true,
                            )
                            Spacer(Modifier.height(10.dp))
                            AutoLoginRow(checked = autoLogin, onCheckedChange = { autoLogin = it })
                            Spacer(Modifier.height(6.dp))
                            Button(
                                onClick = { submitMaster() },
                                enabled = !busy && cooldownLeft == 0,
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) { Text(if (busy) "확인 중…" else if (cooldownLeft > 0) "잠시 후 다시 시도 (${cooldownLeft}초)" else "마스터 로그인", fontWeight = FontWeight.Bold) }

                            Spacer(Modifier.height(10.dp))
                            Text(
                                "개발자 마스터 1명 전용입니다. Firebase 콘솔의 system_config/master_admin 에\n" +
                                    "이름 · 전화해시 · 비밀번호해시(SHA-256)를 등록해야 로그인됩니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "ADT캡스 남원지사 안전관리 · 호남안전ON",
                color = Color.White.copy(alpha = 0.75f),
                style = MaterialTheme.typography.labelMedium,
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showBootstrap) {
        BootstrapDialog(
            repo = repo,
            initialName = name,
            initialPhone = phone,
            onDismiss = { showBootstrap = false },
            onDone = { session ->
                runCatching { repo.setAutoLoginEnabled(autoLogin) }
                showBootstrap = false
                onLoggedIn(session)
            },
        )
    }
}

@Composable
private fun AutoLoginRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text("자동 로그인", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            Text(
                "체크하면 다음에 앱을 열 때 로그인 화면 없이 바로 들어갑니다. (비밀번호는 저장하지 않음 · 로그아웃하면 해제)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    supportingText: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = if (placeholder.isNotEmpty()) ({ Text(placeholder) }) else null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
        isError = supportingText != null,
        supportingText = if (supportingText != null) ({ Text(supportingText) }) else null,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun BootstrapDialog(
    repo: SafetyRepository,
    initialName: String,
    initialPhone: String,
    onDismiss: () -> Unit,
    onDone: (Session) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initialName) }
    var phone by remember { mutableStateOf(initialPhone) }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("최초 본부 관리자 등록") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "본부 관리자는 최대 3명까지 등록됩니다. 지금 등록하는 분이 1번째 본부 관리자(최종관리자)가 됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("이름") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = phone, onValueChange = { phone = it },
                    label = { Text("핸드폰 번호") }, placeholder = { Text("010-1234-5678") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = pin, onValueChange = { pin = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text("PIN 4자리 (필수)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                MessageBanner(error)
            }
        },
        confirmButton = {
            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        when (val r = repo.bootstrapFirstHq(name, phone, pin)) {
                            is LoginOutcome.Success -> onDone(r.session)
                            is LoginOutcome.Failure -> error = r.message
                        }
                        busy = false
                    }
                },
            ) { Text("등록하고 시작") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}
