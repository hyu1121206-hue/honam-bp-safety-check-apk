package com.namwon.safetycheck.service

import android.content.Context
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * 호남안전ON FCM 수신 서비스.
 * - 백그라운드: 스케줄러가 보낸 notification+data 메시지를 시스템이 자동 표시하고,
 *   탭하면 MainActivity 가 data(type=daily_check, date, time, branchId)를 받아 오늘 체크리스트로 진입합니다.
 * - 포그라운드: onMessageReceived 가 호출되므로 같은 채널로 로컬 알림을 직접 띄웁니다.
 */
class SafetyMessagingService : FirebaseMessagingService() {

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannel(this)
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        // 다음에 앱이 열릴 때 로그인 세션에 맞는 문서(차량/팀장/본부)로 저장됩니다.
        getSharedPreferences("safety_prefs", Context.MODE_PRIVATE)
            .edit().putString("pending_fcm_token", token).apply()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val date = data["date"]
        val time = data["time"]
        val title = message.notification?.title ?: defaultTitle(time)
        val body = message.notification?.body ?: defaultBody()
        NotificationHelper.showDailyCheckNotification(this, date, time, title, body)
        // 포그라운드에서 실제로 FCM 을 받은 순간을 push_receipts 에 기록 (실패해도 알림에는 영향 없음)
        if (data["type"] == "daily_check" || data["type"] == null) {
            PushReceiptWriter.recordAsync(
                context = this,
                date = date,
                scheduledTime = time,
                branchIdFromPush = data["branchId"],
                source = "fcm",
            )
        }
    }

    private fun defaultTitle(time: String?): String =
        "🚨 호남안전ON — 오늘의 안전점검" + if (!time.isNullOrBlank()) " ($time)" else ""

    private fun defaultBody(): String =
        "알림을 눌러 오늘의 안전 문구를 모두 체크하고 '확인완료'를 입력해 주세요."
}
