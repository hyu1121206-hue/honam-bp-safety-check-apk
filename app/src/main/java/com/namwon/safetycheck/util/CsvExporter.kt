package com.namwon.safetycheck.util

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.namwon.safetycheck.data.Branch
import com.namwon.safetycheck.data.CsvDayData
import com.namwon.safetycheck.data.MonthlyInspection
import com.namwon.safetycheck.data.inspectionTypeOf
import com.namwon.safetycheck.data.PhoneUtils
import com.namwon.safetycheck.data.Vehicle
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 엑셀(CSV) 다운로드 — 일별 / 월별.
 * - 한글 엑셀에서 안 깨지도록 UTF-8 BOM(\uFEFF) 을 붙여 저장합니다.
 * - cache/exports 에 파일을 만들고 FileProvider + ACTION_SEND(공유/저장 시트)로 내보냅니다.
 *   (카카오톡·드라이브·파일 저장 등 사용자가 아무 앱이나 골라 저장 가능)
 * - 권한 범위: MASTER/HQ 는 전체 지사, BRANCH_MANAGER 는 자기 지사 데이터만 넘겨서 빌드합니다.
 * - v1.0.4: 일별/월별 선택 + 예정 발송 시각 · 수신 시각 · 제출 상태(제출 완료/수신 대기/미수신/미발송) 열 추가.
 */
object CsvExporter {
    private const val BOM = "\uFEFF"

    private val HEADERS = listOf(
        "날짜", "BP소팀", "호출부호 [담당지역]", "전화번호",
        "예정 발송 시각", "수신 시각", "수신 확인 방법", "제출 상태",
        "제출시각", "BP근무자", "안전문구 체크 수", "확인완료 입력", "날씨", "특이사항", "사진첨부",
        "안전뉴스 시청(건/회)",
    )

    /** CSV에 쓰는 소팀명: 예) 남원BP소팀 */
    fun branchDisplayName(branch: Branch?): String =
        if (branch == null) "BP소팀" else branch.displayTeamName

    fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("[\\\\/:*?\"<>|\\s]"), "_").trim('_')

    /**
     * 파일명 예:
     *  - 마스터·본부 전체 일별: 호남안전ON_안전점검_2026-12-31.csv
     *  - 마스터·본부 전체 월별: 호남안전ON_안전점검_2026-12.csv
     *  - 지사팀장(내 소팀):    호남안전ON_안전점검_남원BP소팀_2026-12-31.csv / …_2026-12.csv
     */
    fun periodFileName(branch: Branch?, periodKey: String): String {
        val scope = if (branch == null) "" else sanitizeFileName(branchDisplayName(branch)) + "_"
        return "호남안전ON_안전점검_${scope}${periodKey}.csv"
    }

    /**
     * 기간(일별 = 하루, 월별 = 그 달의 날짜 목록) CSV.
     * vehicles 는 대상 지사(권한 범위)의 차량 목록이고, dataByDate 는 날짜별 일정·제출·수신 기록입니다.
     */
    fun buildPeriodCsv(
        dates: List<String>,
        branches: List<Branch>,
        vehicles: List<Vehicle>,
        dataByDate: Map<String, CsvDayData>,
    ): String {
        val branchName = branches.associate { it.id to branchDisplayName(it) }
        val scopeLabel = if (branches.size == 1) branchDisplayName(branches.first()) else "전체BP소팀"
        val first = dates.firstOrNull() ?: ""
        val last = dates.lastOrNull() ?: ""
        val periodText = if (dates.size <= 1) first else "$first ~ $last (${dates.size}일)"

        val sb = StringBuilder()
        sb.append(csvRow(listOf("호남안전ON 안전점검 결과", "BP소팀: $scopeLabel", "기간: $periodText")))
        sb.append(csvRow(HEADERS))

        val activeVehicles = vehicles.filter { it.active }
            .sortedWith(compareBy({ branchName[it.branchId] ?: it.branchId }, { it.callsign }))

        dates.forEach { date ->
            val day = dataByDate[date] ?: CsvDayData(date)
            // v1.1.0: 하루에 여러 회차(주간·야간 등) 제출이 있으면 회차별로 한 줄씩 내보낸다(제출이 1건이면 기존과 동일)
            val subMap = day.submissions.groupBy { it.branchId + "_" + it.vehicleId }
            val receiptMap = day.receipts.associateBy { it.branchId + "_" + it.vehicleId }
            // v1.1.1: 차량별 안전 뉴스 시청(건/회) — 기록 없으면 "0건 (0회)"
            val newsViewMap = day.newsViews.associateBy { it.branchId + "_" + it.vehicleId }
            activeVehicles.forEach vehicleLoop@ { v ->
                val key = v.branchId + "_" + v.id
                val newsCell = newsViewMap[key]?.let { nv ->
                    val d = if (nv.viewCount > 0) nv.distinctCount else 0
                    "${d}건 (${nv.viewCount}회)"
                } ?: "0건 (0회)"
                val subs = (subMap[key] ?: emptyList()).sortedWith(compareBy({ it.scheduledTime ?: "" }, { it.submittedAt }))
                val sched = day.schedules[v.branchId]
                val rec = receiptMap[key]
                val sent = sched?.isSent == true
                if (subs.isEmpty()) {
                    val status = when {
                        rec != null -> "수신 대기"
                        sent -> "미수신"
                        else -> "미발송"
                    }
                    val scheduledTime = sched?.time?.takeIf { it.isNotBlank() } ?: ""
                    val receivedAt = rec?.takeIf { it.receivedAtMs > 0L }?.let { fullDateTime(it.receivedAtMs) } ?: ""
                    sb.append(
                        csvRow(
                            listOf(
                                date, branchName[v.branchId] ?: v.branchId, v.displayCallSign, PhoneUtils.pretty(v.phone),
                                scheduledTime, receivedAt, rec?.sourceLabel ?: "", status,
                                "", "", "", "", "", "", "없음", newsCell,
                            )
                        )
                    )
                    return@vehicleLoop
                }
                subs.forEachIndexed { idx, sub ->
                    val scheduledTime = sub.scheduledTime?.takeIf { it.isNotBlank() }
                        ?: sched?.time?.takeIf { it.isNotBlank() } ?: ""
                    val receivedAt = if (idx == 0) rec?.takeIf { it.receivedAtMs > 0L }?.let { fullDateTime(it.receivedAtMs) } ?: "" else ""
                    sb.append(
                        csvRow(
                            listOf(
                                date,
                                branchName[v.branchId] ?: v.branchId,
                                v.displayCallSign,
                                PhoneUtils.pretty(v.phone),
                                scheduledTime,
                                receivedAt,
                                if (idx == 0) rec?.sourceLabel ?: "" else "",
                                "제출 완료",
                                fullDateTime(sub.submittedAt),
                                sub.workerName,
                                "${sub.checkedMessageIndices.size}/${sub.safetyMessages.size}",
                                sub.confirmText,
                                sub.weather,
                                sub.memo,
                                if (sub.hasPhoto) "있음" else "없음",
                                if (idx == 0) newsCell else "",
                            )
                        )
                    )
                }
            }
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


    /** v1.2.0 월별/분기별 정기점검 CSV — BP소팀 열 · 항목별 결과 · 기타 · 사진 장수 · 이상 유무 */
    fun buildInspectionCsv(
        inspections: List<MonthlyInspection>,
        type: String,
        period: String,
        branchNames: Map<String, String>,
    ): String {
        val schema = inspectionTypeOf(type)
        val headers = listOf("점검일", "BP소팀", "호출부호 [담당지역]", "점검 종류") +
            schema.items.map { it.label } + listOf("기타(특이사항)", "사진 첨부(장수)", "이상 유무")
        val sb = StringBuilder()
        sb.append(csvRow(listOf("호남안전ON 정기점검 결과", "점검 종류: ${schema.label}", "기간: $period")))
        sb.append(csvRow(headers))
        inspections.sortedWith(compareBy({ it.date }, { it.createdAtMs })).forEach { insp ->
            val issues = insp.issues
            val row = mutableListOf(
                insp.date,
                branchNames[insp.branchId] ?: insp.branchName.ifBlank { insp.branchId },
                insp.displayCallSign,
                schema.label,
            )
            schema.items.forEach { row.add(insp.items[it.key] ?: "") }
            row.add(insp.notes)
            row.add("${insp.photos.size}장")
            row.add(
                if (issues.isEmpty()) "양호"
                else "이상 ${issues.size}건 (" + issues.joinToString(", ") { "${it.first.label}=${it.second}" } + ")"
            )
            sb.append(csvRow(row))
        }
        return sb.toString()
    }

    fun inspectionFileName(branch: Branch?, period: String, type: String): String {
        val schema = inspectionTypeOf(type)
        val scope = if (branch == null) "" else sanitizeFileName(branchDisplayName(branch)) + "_"
        return "호남안전ON_정기점검_${schema.label}_${scope}${period}.csv"
    }

    private fun csvRow(cols: List<String>): String =
        cols.joinToString(",") { "\"" + it.replace("\"", "\"\"") + "\"" } + "\r\n"

    private fun fullDateTime(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(Date(ms))
}
