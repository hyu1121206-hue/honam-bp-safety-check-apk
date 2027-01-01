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
        // v1.2.21: 재로그인 안내 푸시 — 안전체크 알림이 아니라 일반 채널의 재로그인 안내로 표시
        if (data["type"] == "relogin") {
            NotificationHelper.showReloginNotification(this, title, body)
            return
        }
        // v1.2.22: 위치(GPS) 허용 요청 푸시 — 일반 채널의 안내 알림으로 표시
        if (data["type"] == "gps_notice") {
            NotificationHelper.showGpsNoticeNotification(this, title, body)
            return
        }
        // v1.2.25: ⚠️ 중대재해 알림 — 일반 채널의 안내 알림, 탭하면 [중대재해] 탭으로 이동
        if (data["type"] == "major_disaster") {
            NotificationHelper.showMajorDisasterNotification(this, title, body)
            return
        }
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

    // v1.2.4: 알림 제목·본문 고정 멘트 (스케줄러 dispatch_pushes.py 와 동일)
    @Suppress("UNUSED_PARAMETER")
    private fun defaultTitle(time: String?): String = "호남안전ON"

    private fun defaultBody(): String =
        "오늘도 안전! 안전 메시지 확인하세요."
}
