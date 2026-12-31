package com.namwon.safetycheck

import android.app.Application
import android.content.Context
import com.google.firebase.FirebaseApp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 호남안전ON Application.
 *
 * - 앱 프로세스가 만들어질 때 Firebase 를 가장 먼저 초기화합니다.
 * - 전역 UncaughtExceptionHandler 를 붙여, 예상치 못한 예외로 앱이 종료되기 직전에
 *   마지막 오류 요약(발생 시각·스레드·예외 클래스·메시지·스택 상위 25줄)을 기기에 저장합니다.
 *   → 다음 실행 때 MainActivity 가 "이전 오류 보고서 보기" 다이얼로그로 보여 줍니다.
 * - 비밀번호·전화번호 같은 개인정보는 저장하지 않습니다(5자리 이상 연속 숫자는 가림).
 */
class SafetyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
        runCatching { FirebaseApp.initializeApp(this) }
    }

    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // 기록 저장이 실패해도 원래 시스템 크래시 처리는 반드시 이어 가도록 runCatching
            runCatching { CrashLog.record(applicationContext, thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }
}

/** 마지막 크래시 요약을 SharedPreferences 에 저장·조회·삭제합니다. (개인정보 없음) */
object CrashLog {
    private const val PREFS = "safety_crash_prefs"
    private const val KEY_SUMMARY = "last_crash_summary"

    data class Entry(val summary: String)

    fun record(context: Context, thread: Thread, error: Throwable) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val whenText = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA).format(Date())
        val stack = runCatching {
            error.stackTraceToString().lineSequence().take(25).joinToString("\n")
        }.getOrDefault("")

        val raw = buildString {
            appendLine("발생 시각: $whenText")
            appendLine("스레드: ${thread.name}")
            appendLine("오류: ${error.javaClass.name}: ${error.message.orEmpty()}")
            appendLine("앱 버전: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine()
            append(stack)
        }
        prefs.edit()
            .putString(KEY_SUMMARY, mask(raw).take(4000))
            .apply()
    }

    fun peek(context: Context): Entry? {
        val summary = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SUMMARY, null) ?: return null
        return Entry(summary)
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_SUMMARY).apply()
    }

    /** 전화번호·숫자 비밀번호·UID 숫자 등이 스택에 섞이지 않도록 5자리 이상 연속 숫자를 가립니다. */
    private fun mask(text: String): String = text.replace(Regex("\\d{5,}"), "*****")
}
