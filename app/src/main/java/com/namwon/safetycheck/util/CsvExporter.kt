package com.namwon.safetycheck.util

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.namwon.safetycheck.data.Branch
import com.namwon.safetycheck.data.CheckSubmission
import com.namwon.safetycheck.data.PhoneUtils
import com.namwon.safetycheck.data.Vehicle
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 엑셀(CSV) 다운로드.
 * - 한글 엑셀에서 안 깨지도록 UTF-8 BOM(\uFEFF) 을 붙여 저장합니다.
 * - cache/exports 에 파일을 만들고 FileProvider + ACTION_SEND(공유/저장 시트)로 내보냅니다.
 *   (카카오톡·드라이브·파일 저장 등 사용자가 아무 앱이나 골라 저장 가능)
 * - 권한 범위: MASTER/HQ 는 전체 지사, BRANCH_MANAGER 는 자기 지사 데이터만 넘겨서 빌드합니다.
 */
object CsvExporter {
    private const val BOM = "\uFEFF"

    private val HEADERS = listOf(
        "날짜", "BP소팀", "호출부호 [담당지역]", "전화번호", "설정 알림시각", "제출시각",
        "확인상태", "BP근무자", "안전문구 체크 수", "확인완료 입력", "날씨", "특이사항", "사진첨부",
    )

    /** CSV에 쓰는 소팀명: 예) 남원BP소팀 */
    fun branchDisplayName(branch: Branch?): String =
        if (branch == null) "BP소팀" else branch.displayTeamName

    fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("[\\\\/:*?\"<>|\\s]"), "_").trim('_')

    /** 소팀장(내 소팀) 파일명: 호남BP안전체크_남원BP소팀_{날짜}.csv / 전체: 호남BP안전체크_전체BP소팀_{날짜}.csv */
    fun dailyFileName(branch: Branch?, date: String): String {
        val scope = if (branch == null) "전체BP소팀" else sanitizeFileName(branchDisplayName(branch))
        return "호남BP안전체크_${scope}_${date}.csv"
    }

    /** 하루치(선택 날짜) 전체 차량 행 — 미제출 차량도 포함. 지사명은 실제 지역/지사명으로 표기 */
    fun buildDailyCsv(
        date: String,
        branches: List<Branch>,
        vehicles: List<Vehicle>,
        submissions: List<CheckSubmission>,
    ): String {
        val branchName = branches.associate { it.id to branchDisplayName(it) }
        val subByKey = submissions.associateBy { it.branchId + "_" + it.vehicleId }
        val scopeLabel = if (branches.size == 1) branchDisplayName(branches.first()) else "전체BP소팀"

        val sb = StringBuilder()
        // 메타 헤더: 소팀명과 출력 날짜
        sb.append(csvRow(listOf("호남BP안전체크 안전점검 결과", "BP소팀: $scopeLabel", "출력 기준일: $date")))
        sb.append(csvRow(HEADERS))
        vehicles.filter { it.active }
            .sortedWith(compareBy({ branchName[it.branchId] ?: it.branchId }, { it.callsign }))
            .forEach { v ->
                val sub = subByKey[v.branchId + "_" + v.id]
                sb.append(
                    csvRow(
                        listOf(
                            date,
                            branchName[v.branchId] ?: v.branchId,
                            v.displayCallSign,
                            PhoneUtils.pretty(v.phone),
                            sub?.scheduledTime ?: "",
                            sub?.let { fullDateTime(it.submittedAt) } ?: "",
                            if (sub != null) "제출 완료" else "미제출",
                            sub?.workerName ?: "",
                            sub?.let { "${it.checkedMessageIndices.size}/${it.safetyMessages.size}" } ?: "",
                            sub?.confirmText ?: "",
                            sub?.weather ?: "",
                            sub?.memo ?: "",
                            if (sub?.hasPhoto == true) "있음" else "없음",
                        )
                    )
                )
            }
        return sb.toString()
    }

    /** BOM 붙여 UTF-8 로 저장 후 공유 시트 열기 */
    fun shareCsv(context: Context, fileName: String, csvContent: String) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeText(BOM + csvContent, Charsets.UTF_8)

        val authority = context.packageName + ".fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(
                Intent.createChooser(intent, "엑셀(CSV) 저장·공유").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    private fun csvRow(cols: List<String>): String =
        cols.joinToString(",") { "\"" + it.replace("\"", "\"\"") + "\"" } + "\r\n"

    private fun fullDateTime(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(Date(ms))
}
