package com.namwon.safetycheck.util

/**
 * v1.0.9: '지사팀장' 대신 로그인한 차량의 소속 팀명으로 소팀장 호칭을 만듭니다.
 *  - "남원BP소팀" → "남원BP소팀장"
 *  - "남원BP팀"   → "남원BP팀장"
 *  - "남원"      → "남원 소팀장"
 *  - 빈 값        → "소팀장"
 */
fun managerRoleLabel(branchName: String?): String {
    val s = branchName?.trim().orEmpty()
    if (s.isEmpty()) return "소팀장"
    if (s.endsWith("소팀장") || s.endsWith("팀장")) return s
    if (s.endsWith("소팀") || s.endsWith("팀")) return s + "장"
    return "$s 소팀장"
}

/** 받침 유무에 따라 조사 '이'/'가'를 고릅니다. (예: 소팀장 → 이 / 남원 → 가) */
fun josaIga(word: String?): String {
    val s = word?.trim().orEmpty()
    if (s.isEmpty()) return "이"
    val c = s.last()
    if (c in '\uAC00'..'\uD7A3') return if ((c.code - 0xAC00) % 28 != 0) "이" else "가"
    return "이"
}
