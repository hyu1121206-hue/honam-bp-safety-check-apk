package com.namwon.safetycheck.data

import android.app.Activity
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/**
 * Firebase Phone Auth(SMS OTP) 연동 훅 — '사전 등록된 핸드폰번호로만' 호출하도록 준비된 선택 기능.
 *
 * 무료/유료 경계:
 *  - 현재 기본 모드(ENABLED = false)는 완전 무료 Spark 플랜에서 동작합니다:
 *      지사팀장이 사전 등록한 [호출부호 + 핸드폰번호] 대조 + (설정한 차량만) 4자리 PIN.
 *      결제 수단 등록이 필요 없습니다.
 *  - SMS OTP 는 Firebase Authentication > 전화(Phone) 로그인을 켠 프로젝트에서만 동작하며,
 *    SMS 발송 한도/요금이 발생할 수 있습니다(Google 정책은 변경될 수 있음).
 *    결제 등록(Blaze)으로 자동 전환되지 않도록 이 앱은 어떤 자동 결제도 하지 않습니다.
 *    사용자가 콘솔에서 전화 인증을 켜고 요금 가능성을 확인한 뒤에만 ENABLED 를 true 로 바꾸세요.
 *
 * 사용 위치(가이드):
 *  - LoginScreen 차량 가입/입장 탭에서 joinVehicle() 의 1단계(사전 등록 대조)가 '일치'한 뒤에만
 *    startVerification(activity, PhoneOtpVerifier.toE164Korean(matched.phone), ...) 을 호출합니다.
 *  - OTP 검증까지 통과하면 joinVehicle() 을 호출해 바인딩을 만듭니다.
 *  - 자세한 단계는 ARCHITECTURE.md "Phone Auth(OTP) 전환 가이드" 참고.
 */
object PhoneOtpVerifier {
    /** 무료 Spark 기본 모드에서는 false. 켜기 전 README 의 요금 안내를 반드시 확인하세요. */
    const val ENABLED = false

    fun isEnabled(): Boolean = ENABLED

    /** 01012345678 -> +821012345678 */
    fun toE164Korean(phoneDigits: String): String =
        if (phoneDigits.startsWith("0")) "+82" + phoneDigits.substring(1) else "+82$phoneDigits"

    /** 사전 등록 번호(E.164)로만 호출하는 OTP 발송 훅 */
    fun startVerification(
        activity: Activity,
        phoneE164: String,
        onCodeSent: (verificationId: String) -> Unit,
        onAutoVerified: () -> Unit,
        onError: (String) -> Unit,
    ) {
        if (!ENABLED) {
            onError("OTP 인증은 무료 기본 모드에서 꺼져 있습니다. 사전 등록 번호 대조 + PIN으로 가입하세요.")
            return
        }
        if (!phoneE164.startsWith("+82")) {
            onError("+82 형식의 사전 등록 번호만 인증할 수 있습니다.")
            return
        }
        val options = PhoneAuthOptions.newBuilder(FirebaseAuth.getInstance())
            .setPhoneNumber(phoneE164)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    onAutoVerified()
                }

                override fun onVerificationFailed(e: FirebaseException) {
                    onError(e.message ?: "OTP 인증에 실패했습니다.")
                }

                override fun onCodeSent(verificationId: String, token: PhoneAuthProvider.ForceResendingToken) {
                    onCodeSent(verificationId)
                }
            })
            .build()
        PhoneAuthProvider.verifyPhoneNumber(options)
    }

    /** 사용자가 입력한 6자리 코드 확인 (OTP 를 켠 프로젝트에서만 사용) */
    suspend fun verifyCode(verificationId: String, code: String): Boolean {
        val credential = PhoneAuthProvider.getCredential(verificationId, code)
        val user = FirebaseAuth.getInstance().signInWithCredential(credential).await().user
        return user?.phoneNumber != null
    }
}
