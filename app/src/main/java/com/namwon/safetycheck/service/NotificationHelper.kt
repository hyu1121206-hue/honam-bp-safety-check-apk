package com.namwon.safetycheck.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.namwon.safetycheck.MainActivity
import com.namwon.safetycheck.R

/**
 * 호남안전ON 알림 채널/로컬 알림 도우미.
 * 알림을 누르면 MainActivity 로 [type=daily_check, date, time, go=check] extras 가 전달되어
 * 차량 사용자는 오늘의 안전 문구·체크리스트·"확인완료" 입력 화면(안전체크 탭)으로 바로 들어갑니다.
 *
 * v1.2.3: 재난문자급 긴급 알림 채널 `honam_safety_urgent_v2` 추가
 *  - 기존 채널(safety_daily_check)은 Android 가 앱 업데이트 후에도 중요도·소리를 바꿀 수 없으므로 새 채널 ID 가 필수
 *  - IMPORTANCE_HIGH · AudioAttributes.USAGE_ALARM(알람 음량) · 기본 알람 톤(TYPE_ALARM, 없으면 TYPE_NOTIFICATION)
 *  - 강한 진동 패턴 [0, 500, 150, 500, 150, 500, 150, 800]
 *  - PRIORITY_MAX · CATEGORY_ALARM · VISIBILITY_PUBLIC · AUTO_CANCEL
 */
object NotificationHelper {
    const val CHANNEL_ID = "safety_daily_check"
    const val CHANNEL_ID_URGENT = "honam_safety_urgent_v2"
    const val NOTIFICATION_ID = 1001

    /** 재난문자 스타일 강한 진동 패턴 (ms) */
    val URGENT_VIBRATE: LongArray = longArrayOf(0, 500, 150, 500, 150, 500, 150, 800)

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            // 기존 채널(호환 유지) — v1.2.34: .setShowBadge(true) 홈 화면 아이콘 배지 허용
            val legacy = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notification_channel_desc)
                enableVibration(true)
                setShowBadge(true)
            }
            manager.createNotificationChannel(legacy)

            // v1.2.3 긴급 채널 — 알람 음량(USAGE_ALARM) · 기본 알람 톤 · 강한 진동 · 잠금화면 전체 공개
            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val urgent = NotificationChannel(
                CHANNEL_ID_URGENT,
                context.getString(R.string.notification_channel_urgent_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notification_channel_urgent_desc)
                setSound(alarmUri, audioAttrs)
                enableVibration(true)
                vibrationPattern = URGENT_VIBRATE
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setShowBadge(true) // v1.2.34: 홈 화면 아이콘 배지 허용
            }
            manager.createNotificationChannel(urgent)
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    /**
     * v1.2.21: 재로그인 안내 알림(포그라운드 수신용) — 일반 채널(safety_daily_check) · 탭하면 앱만 열림(로그인 화면).
     *  스케줄러(dispatch_pushes.py)의 재로그인 안내 푸시와 같은 제목·본문을 띄웁니다.
     */
    fun showReloginNotification(context: Context, title: String, body: String) {
        showInfoNoticeNotification(context, title, body, "relogin", NOTIFICATION_ID + 1)
    }

    /**
     * v1.2.22: 위치(GPS) 허용 요청 알림(포그라운드 수신용) — 일반 채널(safety_daily_check) · 탭하면 앱 홈이 열립니다.
     *  스케줄러(dispatch_pushes.py)의 GPS 켜기 알림 푸시와 같은 제목·본문을 띄웁니다.
     */
    fun showGpsNoticeNotification(context: Context, title: String, body: String) {
        showInfoNoticeNotification(context, title, body, "gps_notice", NOTIFICATION_ID + 2)
    }

    /**
     * v1.2.25: ⚠️ 중대재해 알림(포그라운드 수신용) — 일반 채널(safety_daily_check) · 탭하면 앱의 [중대재해] 탭이 열립니다.
     *  스케줄러(update_major_disasters.py)의 자동 푸시와 같은 제목·본문을 띄웁니다.
     */
    fun showMajorDisasterNotification(context: Context, title: String, body: String) {
        showInfoNoticeNotification(context, title, body, "major_disaster", NOTIFICATION_ID + 3, extraGo = "disaster")
    }

    private fun showInfoNoticeNotification(
        context: Context, title: String, body: String, type: String, notifyId: Int, extraGo: String? = null,
    ) {
        if (!canPostNotifications(context)) return
        createChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("type", type)
            if (extraGo != null) putExtra("go", extraGo) // v1.2.25: 중대재해 알림 → [중대재해] 탭 직행
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notifyId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            // v1.2.34: 미확인 알림 카운트 +1 → 홈 화면 아이콘 배지 숫자(setNumber) 반영
            .setNumber(BadgeHelper.countForNotify(context, notifyId))
            .setColor(ContextCompat.getColor(context, R.color.brand_navy))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        val manager = NotificationManagerCompat.from(context)
        try {
            manager.notify(notifyId, notification)
        } catch (_: SecurityException) {
            // 알림 권한이 없으면 조용히 무시
        }
    }

    fun showDailyCheckNotification(
        context: Context,
        date: String?,
        time: String?,
        title: String,
        body: String,
        requestCode: Int = NOTIFICATION_ID,
        notificationId: Int = NOTIFICATION_ID,
    ) {
        if (!canPostNotifications(context)) return
        createChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("type", "daily_check")
            putExtra("date", date)
            putExtra("time", time)
            putExtra("go", "check") // v1.2.3: 탭 시 차량 '안전체크' 탭 직행
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID_URGENT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setVibrate(URGENT_VIBRATE)
            // v1.2.34: 미확인 알림 카운트 +1 → 홈 화면 아이콘 배지 숫자(setNumber) 반영
            .setNumber(BadgeHelper.countForNotify(context, notificationId))
            .setColor(ContextCompat.getColor(context, R.color.brand_navy))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = NotificationManagerCompat.from(context)
        try {
            manager.notify(notificationId, notification)
        } catch (_: SecurityException) {
            // 알림 권한이 없으면 조용히 무시
        }
    }
}
