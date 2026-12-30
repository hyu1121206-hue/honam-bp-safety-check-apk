package com.namwon.safetycheck.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** FCM 이 늦거나 누락됐을 때 로컬 AlarmManager 가 대신 띄우는 백업 알림 */
class SafetyAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val date = intent.getStringExtra("date")
        val time = intent.getStringExtra("time")
        val title = "🚨 호남BP안전체크 — 오늘의 안전점검" + if (!time.isNullOrBlank()) " ($time)" else ""
        val body = "휴대폰 예약 알림입니다. 앱을 열어 안전 문구를 모두 체크하고 '확인완료'를 입력해 주세요."
        NotificationHelper.showDailyCheckNotification(
            context = context,
            date = date,
            time = time,
            title = title,
            body = body,
            requestCode = 2000 + (date?.hashCode() ?: 0),
            notificationId = NotificationHelper.NOTIFICATION_ID,
        )
    }
}
