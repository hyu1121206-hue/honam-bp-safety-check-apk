package com.namwon.safetycheck.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.namwon.safetycheck.service.SafetyAlarmReceiver
import org.json.JSONArray
import org.json.JSONObject

/**
 * FCM 푸시가 늦거나 누락됐을 때를 대비한 '로컬 백업 알람'.
 * 차량 앱이 앞으로 7일간의 알림 일정을 받아 두고 AlarmManager 로 같은 시각에
 * 로컬 알림을 띄웁니다. (정확 알람 권한 없이 setAndAllowWhileIdle 사용 → 몇 분 정도 늦을 수 있음)
 */
object LocalAlarmScheduler {
    private const val PREFS = "safety_alarm_prefs"
    private const val KEY = "scheduled_json"

    /** 앞으로의 일정 목록(date to time)으로 로컬 알람을 다시 등록 */
    fun sync(context: Context, schedules: List<Pair<String, String>>) {
        val app = context.applicationContext
        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val now = System.currentTimeMillis()

        // 기존에 등록했던 알람 취소
        readStored(app).forEach { (date, _) -> alarmManager.cancel(buildPendingIntent(app, date, "")) }

        val future = schedules
            .filter { (date, time) -> TimeUtils.isValidTime(time) && TimeUtils.dateTimeMillis(date, time) > now }
            .distinctBy { it.first }

        store(app, future)

        future.forEach { (date, time) ->
            val triggerAt = TimeUtils.dateTimeMillis(date, time)
            val pi = buildPendingIntent(app, date, time)
            runCatching { alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) }
        }
    }

    /** 재부팅 후 저장된 일정으로 다시 등록 */
    fun rescheduleAll(context: Context) {
        val app = context.applicationContext
        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val now = System.currentTimeMillis()
        readStored(app)
            .filter { (date, time) -> TimeUtils.isValidTime(time) && TimeUtils.dateTimeMillis(date, time) > now }
            .forEach { (date, time) ->
                val pi = buildPendingIntent(app, date, time)
                runCatching { alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, TimeUtils.dateTimeMillis(date, time), pi) }
            }
    }

    private fun buildPendingIntent(context: Context, date: String, time: String): PendingIntent {
        val intent = Intent(context, SafetyAlarmReceiver::class.java).apply {
            action = "com.namwon.safetycheck.LOCAL_ALARM_$date"
            putExtra("date", date)
            putExtra("time", time)
        }
        return PendingIntent.getBroadcast(
            context,
            date.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun store(context: Context, list: List<Pair<String, String>>) {
        val arr = JSONArray()
        list.forEach { (date, time) ->
            arr.put(JSONObject().put("date", date).put("time", time))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }

    private fun readStored(context: Context): List<Pair<String, String>> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                obj.getString("date") to obj.getString("time")
            }
        }.getOrDefault(emptyList())
    }
}
