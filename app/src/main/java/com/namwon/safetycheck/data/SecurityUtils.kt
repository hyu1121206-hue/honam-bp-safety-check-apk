package com.namwon.safetycheck.data

import java.security.MessageDigest

/**
 * 해시 유틸 모음.
 *
 * - PIN(관리자/차량 선택 4자리), 마스터 핸드폰번호, 마스터 비밀번호를 모두 SHA-256 해시로 저장합니다.
 * - 마스터 계정의 system_config/master_admin 문서에는 아래와 같은 형식으로 콘솔에서 만든 해시를 넣습니다.
 *     phoneHash    = sha256("phone:" + SALT + ":" + 핸드폰번호숫자)
 *     passwordHash = sha256("pw:" + SALT + ":" + 비밀번호)
 *   (평문 이름/전화번호/비밀번호는 Firestore에 저장하지 않습니다. 자세한 방법은 README.md 참고)
 */
object SecurityUtils {
    const val SALT = "honam-bp-safety-check-v1"

    fun sha256(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** 관리자/차량 선택 PIN 해시 (앱 내부 등록·로그인 비교용) */
    fun pinHash(pin: String): String = sha256("pin:$SALT:$pin")

    /** 마스터 핸드폰번호 해시 (system_config/master_admin.phoneHash 와 같은 형식) */
    fun phoneHash(phoneDigits: String): String = sha256("phone:$SALT:$phoneDigits")

    /** 마스터 비밀번호 해시 (system_config/master_admin.passwordHash 와 같은 형식) */
    fun passwordHash(password: String): String = sha256("pw:$SALT:$password")
}
