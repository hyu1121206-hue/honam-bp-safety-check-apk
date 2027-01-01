package com.namwon.safetycheck.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object TimeUtils {
    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val STAMP_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
    private val STAMP_SEC_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
    private val FULL_STAMP_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val CLOCK_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun today(): String = LocalDate.now().format(DATE_FMT)

    /** v1.2.9: 해당 날짜(KST) 00:00:00 의 epoch millis */
    fun kstDayStartMs(date: String): Long =
        LocalDate.parse(date, DATE_FMT).atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant().toEpochMilli()

    /** v1.2.9: epoch millis 를 KST 날짜 문자열(yyyy-MM-dd)로 */
    fun kstDateOfMs(ms: Long): String =
        Instant.ofEpochMilli(ms).atZone(ZoneId.of("Asia/Seoul")).toLocalDate().format(DATE_FMT)

    fun plusDays(date: String, days: Long): String =
        LocalDate.parse(date, DATE_FMT).plusDays(days).format(DATE_FMT)

    fun minusDay(date: String): String = plusDays(date, -1)

    fun isValidDate(text: String): Boolean =
        text.length == 10 && runCatching { LocalDate.parse(text, DATE_FMT) }.isSuccess

    /** "HH:mm" -> 자정 기준 분. 형식 오류면 null */
    fun parseMinutes(time: String): Int? {
        val parts = time.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    fun isValidTime(text: String): Boolean = text.length == 5 && parseMinutes(text) != null

    fun formatMinutes(total: Int): String {
        val t = ((total % 1440) + 1440) % 1440
        return "%02d:%02d".format(t / 60, t % 60)
    }

    /** "yyyy-MM" (예: 2026-12) */
    fun monthKey(date: String): String = date.take(7)

    /** 월 표시: "2026년 12월" */
    fun monthLabel(date: String): String {
        val d = runCatching { LocalDate.parse(date, DATE_FMT) }.getOrNull() ?: return date
        return "${d.year}년 ${d.monthValue}월"
    }

    /** 그 달 1일 */
    fun monthStart(date: String): String = monthKey(date) + "-01"

    /** 달 이동 (해당 달 1일 기준) */
    fun plusMonths(date: String, months: Long): String {
        val d = runCatching { LocalDate.parse(monthStart(date), DATE_FMT) }.getOrNull() ?: return date
        return d.plusMonths(months).format(DATE_FMT)
    }

    /** 그 달의 모든 날짜 목록 (예: 12월 → 01..31) */
    fun daysOfMonth(date: String): List<String> {
        val first = runCatching { LocalDate.parse(monthStart(date), DATE_FMT) }.getOrNull() ?: return emptyList()
        return (0 until first.lengthOfMonth()).map { first.plusDays(it.toLong()).format(DATE_FMT) }
    }

    fun nowMinutes(): Int {
        val now = LocalTime.now()
        return now.hour * 60 + now.minute
    }

    fun dateTimeMillis(date: String, time: String): Long =
        LocalDateTime.of(LocalDate.parse(date, DATE_FMT), LocalTime.parse(time, TIME_FMT))
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    /** 예: "12-30 04:23" */
    fun formatStamp(ms: Long): String =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).format(STAMP_FMT)

    /** v1.2.8: 제출 시각 표시용 — 예: "12-31 18:33:14" (초까지) */
    fun formatStampSec(ms: Long): String =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).format(STAMP_SEC_FMT)

    /** v1.2.2: 로그인 기록용 — 예: "2026-12-31 17:54:12" */
    fun formatFullDateTime(ms: Long): String =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).format(FULL_STAMP_FMT)

    /** 예: "04:23" */
    fun formatClock(ms: Long): String =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).format(CLOCK_FMT)

    /** 예: "오늘 · 12월 30일 (수)" */
    fun dayLabel(date: String): String {
        val d = runCatching { LocalDate.parse(date, DATE_FMT) }.getOrNull() ?: return date
        val today = LocalDate.now()
        val prefix = when (d) {
            today -> "오늘 · "
            today.plusDays(1) -> "내일 · "
            today.minusDays(1) -> "어제 · "
            else -> ""
        }
        return "$prefix${d.monthValue}월 ${d.dayOfMonth}일 (${weekdayKo(d.dayOfWeek)})"
    }

    /** v1.2.29: "1월 1일 (금)" — 오늘/어제/내일 접두어 없는 짧은 날짜 라벨 (오늘 현황 요약 제목용) */
    fun dateTitle(date: String): String {
        val d = runCatching { LocalDate.parse(date, DATE_FMT) }.getOrNull() ?: return date
        return "${d.monthValue}월 ${d.dayOfMonth}일 (${weekdayKo(d.dayOfWeek)})"
    }

    private fun weekdayKo(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "월"
        DayOfWeek.TUESDAY -> "화"
        DayOfWeek.WEDNESDAY -> "수"
        DayOfWeek.THURSDAY -> "목"
        DayOfWeek.FRIDAY -> "금"
        DayOfWeek.SATURDAY -> "토"
        DayOfWeek.SUNDAY -> "일"
    }
}

object PhoneUtils {
    /** 숫자만 남기고, +82 로 시작하면 0 으로 정규화 */
    fun normalize(raw: String): String {
        var digits = raw.filter { it.isDigit() }
        if (digits.startsWith("82") && !digits.startsWith("820")) {
            digits = "0" + digits.substring(2)
        }
        return digits
    }

    fun isValid(digits: String): Boolean = digits.matches(Regex("^0\\d{8,10}$"))

    /** v1.2.18: 통화 가능 번호(contactPhone) — 유선·대표번호 포함이라 휴대폰(01x)보다 관대하게 검사(0으로 시작, 8~11자리) */
    fun isValidContact(digits: String): Boolean = digits.matches(Regex("^0\\d{7,10}$"))

    /** 예: 01012345678 -> 010-1234-5678 */
    fun pretty(digits: String): String = when (digits.length) {
        11 -> "${digits.substring(0, 3)}-${digits.substring(3, 7)}-${digits.substring(7)}"
        10 -> "${digits.substring(0, 3)}-${digits.substring(3, 6)}-${digits.substring(6)}"
        else -> digits
    }
}
