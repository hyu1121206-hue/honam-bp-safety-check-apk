package com.namwon.safetycheck.ui

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.namwon.safetycheck.data.AppReleaseInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * https:// 주소만 외부 브라우저(다운로더)로 엽니다.
 * http://, javascript:, file://, intent: 스킴 등은 모두 차단합니다.
 */
fun openHttpsUrl(context: Context, url: String): Boolean {
    val trimmed = url.trim()
    if (!trimmed.startsWith("https://") || trimmed.length < 12) return false
    return runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(trimmed)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

// ======================= 인앱 APK 다운로드(DownloadManager) + 설치 확인 창 =======================

private sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(val percent: Int) : UpdateDownloadState
    data object Verifying : UpdateDownloadState
    data class ReadyToInstall(val file: File, val shaChecked: Boolean) : UpdateDownloadState
    data class Failed(val message: String) : UpdateDownloadState
}

private fun updateDownloadDir(context: Context): File {
    // getExternalFilesDir(DIRECTORY_DOWNLOADS) = .../files/Download → 그 아래 updates/
    // 파일 제공자 경로(file_paths.xml): external-files-path path="Download/updates/"
    val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
    return File(base, "updates").apply { mkdirs() }
}

/** APK 를 앱 전용 다운로드 폴더에 내려받도록 DownloadManager 에 등록합니다. */
private fun enqueueApkDownload(context: Context, url: String, versionName: String): Pair<Long, File> {
    val dir = updateDownloadDir(context)
    // 이전에 받아 둔 업데이트 파일 정리
    dir.listFiles()?.forEach { f -> runCatching { f.delete() } }
    val safeName = versionName.replace(Regex("[^0-9A-Za-z._-]"), "_").ifEmpty { "new" }
    val target = File(dir, "honam-safety-on-$safeName.apk")
    val request = DownloadManager.Request(Uri.parse(url))
        .setTitle("호남안전ON 새 버전 다운로드")
        .setDescription("업데이트 파일을 내려받는 중입니다…")
        .setMimeType("application/vnd.android.package-archive")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationUri(Uri.fromFile(target))
        .setAllowedOverMetered(true)
        .setAllowedOverRoaming(true)
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val id = dm.enqueue(request)
    return id to target
}

private fun sha256OfFile(file: File): String? = runCatching {
    val md = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
    }
    md.digest().joinToString("") { "%02x".format(it) }
}.getOrNull()

/** APK 는 ZIP 형식이므로 첫 두 바이트가 "PK" 인지 확인합니다. (로그인 페이지 HTML 등 걸러내기) */
private fun isZipApk(file: File): Boolean = runCatching {
    file.inputStream().use { input ->
        val head = ByteArray(4)
        val n = input.read(head)
        n >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
    }
}.getOrDefault(false)

private fun canInstallPackages(context: Context): Boolean =
    runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

private fun openInstallPermissionSettings(context: Context) {
    runCatching {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

/** FileProvider 로 안전하게 공유한 APK 설치 확인 창(시스템 설치 화면)을 자동으로 엽니다. */
private fun launchApkInstaller(context: Context, file: File): Boolean = runCatching {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
    true
}.getOrDefault(false)

/**
 * 인앱 업데이트 안내 다이얼로그.
 * - 앱 진입(로그인 화면 포함) 즉시 표시: 현재 BuildConfig.VERSION_CODE < latestVersionCode.
 * - [업데이트 다운로드] → DownloadManager 로 APK 다운로드(진행률 표시) → ZIP/SHA-256 검증 → 설치 확인 창 자동 실행.
 * - forceUpdate == true 이거나 현재 버전이 minRequiredVersionCode 미만이면 닫기 불가(필수 업데이트).
 * - 다운로드 실패·로그인 필요 링크(HTML 응답) 등은 [브라우저로 열기] 안전 폴백을 제공합니다.
 */
@Composable
fun AppUpdateDialog(
    info: AppReleaseInfo,
    currentVersionCode: Int,
    currentVersionName: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val required = info.forceUpdate || currentVersionCode < info.minRequiredVersionCode
    val canDownload = info.apkDownloadUrl.trim().startsWith("https://")

    var state by remember(info.latestVersionCode) { mutableStateOf<UpdateDownloadState>(UpdateDownloadState.Idle) }
    var downloadId by remember(info.latestVersionCode) { mutableStateOf(-1L) }
    var targetFile by remember(info.latestVersionCode) { mutableStateOf<File?>(null) }
    var permissionNotice by remember(info.latestVersionCode) { mutableStateOf(false) }

    // 다운로드 진행 상태 감시 (DownloadManager 폴링)
    LaunchedEffect(downloadId) {
        val id = downloadId
        if (id < 0) return@LaunchedEffect
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        var running = true
        while (running) {
            var status = -1
            var percent = -1
            var reason = -1
            val cursor = runCatching { dm.query(DownloadManager.Query().setFilterById(id)) }.getOrNull()
            if (cursor != null) {
                runCatching {
                    if (cursor.moveToFirst()) {
                        status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        val so = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        if (total > 0) percent = ((so * 100L) / total).toInt().coerceIn(0, 100)
                        reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    }
                }
                runCatching { cursor.close() }
            }
            when (status) {
                DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING -> {
                    state = UpdateDownloadState.Downloading(percent)
                    delay(500)
                }
                DownloadManager.STATUS_SUCCESSFUL -> {
                    state = UpdateDownloadState.Verifying
                    val file = targetFile
                    val result = withContext(Dispatchers.IO) {
                        when {
                            file == null || !file.exists() || file.length() < 1024L ->
                                UpdateDownloadState.Failed("내려받은 파일이 없습니다. 다시 시도하거나 브라우저에서 받아 주세요.")
                            !isZipApk(file) -> {
                                runCatching { file.delete() }
                                UpdateDownloadState.Failed("APK 가 아닌 응답을 받았습니다. 로그인이 필요한 링크일 수 있어 브라우저로 여는 것이 안전합니다.")
                            }
                            info.sha256.isNotBlank() &&
                                sha256OfFile(file) != info.sha256.trim().lowercase() -> {
                                runCatching { file.delete() }
                                UpdateDownloadState.Failed("SHA-256 무결성 검증에 실패했습니다. 파일이 손상되었거나 변조되었습니다.")
                            }
                            else -> UpdateDownloadState.ReadyToInstall(file, info.sha256.isNotBlank())
                        }
                    }
                    state = result
                    running = false
                }
                DownloadManager.STATUS_FAILED -> {
                    state = UpdateDownloadState.Failed("다운로드에 실패했습니다. (코드 $reason) 네트워크를 확인하거나 브라우저에서 받아 주세요.")
                    running = false
                }
                else -> delay(300)
            }
        }
    }

    // v1.2.18: SafeDialog — 제목·하단 버튼 고정, 변경 사항·다운로드 상태 본문만 스크롤
    SafeDialog(
        onDismissRequest = { if (!required) onDismiss() },
        title = if (required) "필수 업데이트" else "새 버전이 나왔습니다",
        dismissable = !required,
        buttons = {
            when (val s = state) {
                is UpdateDownloadState.Idle -> Button(
                    enabled = canDownload,
                    onClick = {
                        runCatching {
                            val (id, file) = enqueueApkDownload(context, info.apkDownloadUrl.trim(), info.latestVersionName)
                            targetFile = file
                            downloadId = id
                            permissionNotice = false
                            state = UpdateDownloadState.Downloading(-1)
                        }.onFailure { e ->
                            state = UpdateDownloadState.Failed("다운로드를 시작하지 못했습니다: ${e.message ?: "알 수 없는 오류"}")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("업데이트 다운로드") }
                is UpdateDownloadState.Downloading -> Button(enabled = false, onClick = {}, modifier = Modifier.fillMaxWidth()) { Text("다운로드 중…") }
                is UpdateDownloadState.Verifying -> Button(enabled = false, onClick = {}, modifier = Modifier.fillMaxWidth()) { Text("확인 중…") }
                is UpdateDownloadState.ReadyToInstall -> Button(
                    onClick = {
                        if (!canInstallPackages(context)) {
                            permissionNotice = true
                            openInstallPermissionSettings(context)
                        } else if (!launchApkInstaller(context, s.file)) {
                            state = UpdateDownloadState.Failed("설치 화면을 열지 못했습니다. 브라우저에서 받아 설치해 주세요.")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("지금 설치") }
                is UpdateDownloadState.Failed -> Button(
                    enabled = canDownload,
                    onClick = { openHttpsUrl(context, info.apkDownloadUrl) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("브라우저로 열기") }
            }
            if (!required) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("나중에") }
            }
        },
    ) {
                Text(
                    "현재 버전: v$currentVersionName ($currentVersionCode)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "새 버전: v${info.latestVersionName} (${info.latestVersionCode})",
                    fontWeight = FontWeight.Bold,
                )
                if (currentVersionCode < info.minRequiredVersionCode) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "이 버전(v${info.minRequiredVersionCode} 미만)은 더 이상 사용할 수 없습니다. 업데이트 후 계속 이용해 주세요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (info.forceUpdate) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "중요한 변경이 있어 반드시 업데이트해야 합니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (info.releaseNotes.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text("변경 사항", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            info.releaseNotes,
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (info.sha256.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text("파일 무결성(SHA-256)", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        info.sha256,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }

                // ---- 다운로드 진행 상태 ----
                when (val s = state) {
                    is UpdateDownloadState.Idle -> Unit
                    is UpdateDownloadState.Downloading -> {
                        Spacer(Modifier.height(12.dp))
                        if (s.percent in 0..100) {
                            LinearProgressIndicator(
                                progress = { s.percent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(4.dp))
                            Text("다운로드 중… ${s.percent}%", style = MaterialTheme.typography.bodySmall)
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(4.dp))
                            Text("다운로드 준비 중…", style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            "다운로드가 끝나면 설치 화면이 자동으로 열립니다. 앱을 닫지 마세요.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is UpdateDownloadState.Verifying -> {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(4.dp))
                        Text("다운로드한 파일을 확인하는 중…", style = MaterialTheme.typography.bodySmall)
                    }
                    is UpdateDownloadState.ReadyToInstall -> {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (s.shaChecked) "다운로드 완료 · SHA-256 일치 확인됨" else "다운로드 완료",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            "[지금 설치]를 누르면 시스템 설치 확인 창이 열립니다. 설치를 눌러 마무리하세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (permissionNotice) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "이 앱의 '출처를 알 수 없는 앱 설치'가 꺼져 있습니다. 열린 설정에서 허용한 뒤 돌아와 [지금 설치]를 다시 눌러주세요.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    is UpdateDownloadState.Failed -> {
                        Spacer(Modifier.height(12.dp))
                        Text(s.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { state = UpdateDownloadState.Idle }) { Text("다시 시도") }
                    }
                }

                if (!canDownload) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "다운로드 링크가 아직 등록되지 않았습니다. 관리자에게 문의하세요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
    }
}
