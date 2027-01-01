package com.namwon.safetycheck.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.namwon.safetycheck.BuildConfig
import com.namwon.safetycheck.data.AppReleaseInfo
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.TimeUtils
import kotlinx.coroutines.launch

/**
 * 마스터 > 배포 관리 탭.
 *
 * system_config/app_release 문서(현재 배포 정보)를 조회·수정합니다.
 * 새 APK 를 https:// 주소에 올린 뒤 아래 버전 숫자·링크만 바꿔 저장하면,
 * 모든 폰의 앱이 실시간으로 새 버전 안내(필요 시 필수 업데이트)를 띄웁니다.
 */
@Composable
fun AppReleaseTab(repo: SafetyRepository) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var loaded by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var loadedOnce by remember { mutableStateOf(false) }

    var versionCode by remember { mutableStateOf("") }
    var versionName by remember { mutableStateOf("") }
    var minRequired by remember { mutableStateOf("1") }
    var downloadUrl by remember { mutableStateOf("") }
    var sha256 by remember { mutableStateOf("") }
    var forceUpdate by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf("") }

    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(reloadKey) {
        runCatchingCancellable { repo.getAppRelease() }
            .onSuccess { rel ->
                loadError = null
                loaded = rel
                if (rel != null) {
                    versionCode = rel.latestVersionCode.toString()
                    versionName = rel.latestVersionName
                    minRequired = rel.minRequiredVersionCode.toString()
                    downloadUrl = rel.apkDownloadUrl
                    sha256 = rel.sha256
                    forceUpdate = rel.forceUpdate
                    notes = rel.releaseNotes
                } else if (!loadedOnce) {
                    versionCode = (BuildConfig.VERSION_CODE + 1).toString()
                    versionName = ""
                    minRequired = "1"
                }
                loadedOnce = true
            }
            .onFailure { loadError = it.message ?: "배포 정보를 불러오지 못했습니다." }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text("새 버전 배포 정보", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "새 APK 를 https:// 주소에 올린 뒤 아래 버전 번호·링크만 바꿔 저장하세요. " +
                "모든 폰의 호남안전ON 앱이 자동으로 업데이트 안내를 띄웁니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "이 폰에 설치된 앱: v${BuildConfig.VERSION_NAME} (versionCode ${BuildConfig.VERSION_CODE})",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )

        Spacer(Modifier.height(8.dp))
        MessageBanner(loadError)
        MessageBanner(message)
        MessageBanner(info, isError = false)

        // ---- 현재 등록된 배포 정보 ----
        Spacer(Modifier.height(8.dp))
        SectionCard {
            Text("현재 등록된 배포 정보", fontWeight = FontWeight.Bold)
            val rel = loaded
            if (rel == null) {
                Spacer(Modifier.height(4.dp))
                EmptyHint("아직 배포 정보(system_config/app_release)가 없습니다. 아래에서 처음 등록하세요.")
            } else {
                Spacer(Modifier.height(6.dp))
                RelInfoRow("최신 버전", "v${rel.latestVersionName} (${rel.latestVersionCode})")
                RelInfoRow("최소 요구 버전", rel.minRequiredVersionCode.toString())
                RelInfoRow("강제 업데이트", if (rel.forceUpdate) "예 (닫기 불가)" else "아니오")
                RelInfoRow("다운로드 링크", rel.apkDownloadUrl.ifBlank { "-" })
                if (rel.sha256.isNotBlank()) RelInfoRow("SHA-256", rel.sha256)
                if (rel.releaseNotes.isNotBlank()) RelInfoRow("변경 사항", rel.releaseNotes)
                rel.updatedAt?.let { RelInfoRow("최종 수정", TimeUtils.formatStamp(it)) }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    enabled = rel.apkDownloadUrl.startsWith("https://"),
                    onClick = { openHttpsUrl(context, rel.apkDownloadUrl) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("등록된 다운로드 링크 열기") }
            }
        }

        // ---- 새 버전 배포 정보 편집 ----
        Spacer(Modifier.height(10.dp))
        SectionCard {
            Text("새 버전 배포 정보 편집", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "versionCode 는 지금 설치된 앱보다 반드시 커야 업데이트 안내가 뜹니다. " +
                    "(버전 이름 글자가 아니라 숫자 versionCode 로 비교합니다.)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = versionCode,
                onValueChange = { v -> versionCode = v.filter { it.isDigit() }.take(7) },
                label = { Text("새 버전 번호 (latestVersionCode)") },
                placeholder = { Text("예: 2") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = versionName,
                onValueChange = { versionName = it.take(30) },
                label = { Text("새 버전 이름 (latestVersionName)") },
                placeholder = { Text("예: 1.0.1") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = minRequired,
                onValueChange = { v -> minRequired = v.filter { it.isDigit() }.take(7) },
                label = { Text("최소 요구 버전 (minRequiredVersionCode)") },
                placeholder = { Text("예: 1") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = downloadUrl,
                onValueChange = { downloadUrl = it.take(500) },
                label = { Text("APK 다운로드 링크 (https://)") },
                placeholder = { Text("https://...") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = sha256,
                onValueChange = { sha256 = it.trim().take(64) },
                label = { Text("APK SHA-256 (선택 · 64자리)") },
                placeholder = { Text("비워 두면 안내에 표시하지 않음") },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("강제 업데이트", fontWeight = FontWeight.SemiBold)
                    Text(
                        "켜면 이 버전 미만 앱은 업데이트 전까지 사용할 수 없습니다(닫기 불가).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = forceUpdate, onCheckedChange = { forceUpdate = it })
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it.take(1000) },
                label = { Text("변경 사항 (releaseNotes)") },
                placeholder = { Text("예: 보안 강화 및 자동 업데이트 기능 추가") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Button(
                enabled = !saving,
                onClick = {
                    val code = versionCode.toIntOrNull() ?: 0
                    val min = minRequired.toIntOrNull() ?: 1
                    saving = true
                    message = null
                    info = null
                    scope.launch {
                        repo.saveAppRelease(
                            latestVersionCode = code,
                            latestVersionName = versionName,
                            minRequiredVersionCode = min,
                            apkDownloadUrl = downloadUrl,
                            sha256Hex = sha256,
                            forceUpdate = forceUpdate,
                            releaseNotes = notes,
                        ).onSuccess {
                            info = "배포 정보를 저장했습니다. 모든 폰의 앱에 새 버전 안내가 즉시 반영됩니다."
                            reloadKey++
                        }.onFailure { message = it.message ?: "저장 실패" }
                        saving = false
                    }
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) { Text(if (saving) "저장 중…" else "배포 정보 저장", fontWeight = FontWeight.Bold) }
        }

        Spacer(Modifier.height(10.dp))
        SectionCard {
            Text("새 버전 올리는 순서", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "1. 새 APK 를 빌드해 다운로드 가능한 https:// 주소(예: GitHub Releases)에 올립니다.\n" +
                    "2. 위 [새 버전 배포 정보 편집]에 versionCode(예: 3) · 버전 이름(예: 1.0.2) · https 링크 · SHA-256 · 변경 사항을 넣고 저장합니다.\n" +
                    "3. 앱이 켜져 있는 모든 폰에 [새 버전이 나왔습니다] 안내가 자동으로 뜹니다. " +
                    "긴급할 때만 [강제 업데이트]를 켜거나 최소 요구 버전을 올리세요.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun RelInfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            label,
            modifier = Modifier.weight(0.32f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            modifier = Modifier.weight(0.68f),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
