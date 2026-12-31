package com.namwon.safetycheck.service

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.namwon.safetycheck.data.SafetyRepository
import com.namwon.safetycheck.data.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * FCM 수신 서비스(SafetyMessagingService)처럼 Compose 화면 밖에서도 동작해야 하는
 * 푸시 수신 기록(push_receipts/{date}_{branchId}_{vehicleId}) 도우미.
 *
 * - 로그인한 차량의 지사/차량/호출부 정보는 MainActivity 가 SharedPreferences("safety_prefs")에
 *   캐시해 두고(로그아웃 시 삭제), 이 도우미는 그 값으로 기록합니다.
 * - 앱이 백그라운드일 때는 Android 가 알림을 시스템이 직접 표시하므로 onMessageReceived 가 불리지
 *   않습니다. 그 경우 알림을 눌러 앱이 열리거나 체크리스트 화면을 열 때 기록됩니다.
 * - 기록 실패(권한·네트워크 등)는 앱 동작에 영향을 주지 않도록 조용히 무시합니다.
 */
object PushReceiptWriter {
    private const val PREFS = "safety_prefs"
    private const val KEY_BRANCH = "active_vehicle_branch_id"
    private const val KEY_VEHICLE = "active_vehicle_id"
    private const val KEY_CALLSIGN = "active_vehicle_callsign"

    fun cacheVehicleSession(context: Context, branchId: String?, vehicleId: String?, callsign: String?) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (branchId.isNullOrBlank() || vehicleId.isNullOrBlank()) return
        prefs.edit()
            .putString(KEY_BRANCH, branchId)
            .putString(KEY_VEHICLE, vehicleId)
            .putString(KEY_CALLSIGN, callsign ?: "")
            .apply()
    }

    fun clearVehicleSession(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_BRANCH)
            .remove(KEY_VEHICLE)
            .remove(KEY_CALLSIGN)
            .apply()
    }

    /** 백그라운드 스레드에서 push_receipts 에 수신/열람 기록 (없으면 생성, 있으면 열람 시각만 보강) */
    fun recordAsync(
        context: Context,
        date: String?,
        scheduledTime: String?,
        branchIdFromPush: String?,
        source: String,
        opened: Boolean = false,
    ) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val branchId = prefs.getString(KEY_BRANCH, null) ?: return
        val vehicleId = prefs.getString(KEY_VEHICLE, null) ?: return
        val callsign = prefs.getString(KEY_CALLSIGN, "") ?: ""
        if (!branchIdFromPush.isNullOrBlank() && branchIdFromPush != branchId) return
        val d = date?.takeIf { TimeUtils.isValidDate(it) } ?: TimeUtils.today()

        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                if (FirebaseAuth.getInstance().currentUser == null) return@runCatching
                val db = FirebaseFirestore.getInstance()
                val ref = db.collection("push_receipts").document(SafetyRepository.receiptDocId(d, branchId, vehicleId))
                val snap = ref.get().await()
                val now = System.currentTimeMillis()
                if (!snap.exists()) {
                    val data = hashMapOf<String, Any?>(
                        "date" to d,
                        "branchId" to branchId,
                        "vehicleId" to vehicleId,
                        "callsign" to callsign,
                        "scheduledTime" to (scheduledTime ?: ""),
                        "receivedAtMs" to now,
                        "receivedAt" to FieldValue.serverTimestamp(),
                        "source" to source,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                    if (opened) data["openedAtMs"] = now
                    ref.set(data).await()
                } else {
                    val updates = hashMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
                    if (snap.getLong("receivedAtMs") == null) {
                        updates["receivedAtMs"] = now
                        updates["receivedAt"] = FieldValue.serverTimestamp()
                        updates["source"] = source
                    }
                    if (opened && snap.getLong("openedAtMs") == null) updates["openedAtMs"] = now
                    if (updates.size > 1) ref.update(updates).await()
                }
            }
        }
    }
}
