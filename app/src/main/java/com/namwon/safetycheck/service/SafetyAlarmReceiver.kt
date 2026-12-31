package com.namwon.safetycheck.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** FCM 이 늦거나 누락됐을 때 로컬 AlarmManager 가 대신 띄우는 백업 알림 */
class SafetyAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val date = intent.getStringExtra("date")
        val time = intent.getStringExtra("time")
        // v1.2.4: 알림 제목·본문 고정 멘트 (FCM 알림과 동일)
        val title = "호남안전ON"
        val body = "오늘도 안전! 안전 메시지 확인하세요."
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
