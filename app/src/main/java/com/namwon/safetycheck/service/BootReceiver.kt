package com.namwon.safetycheck.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.namwon.safetycheck.data.LocalAlarmScheduler

/** 재부팅 후 저장된 로컬 백업 알람을 다시 등록 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            runCatching { LocalAlarmScheduler.rescheduleAll(context) }
        }
    }
}
