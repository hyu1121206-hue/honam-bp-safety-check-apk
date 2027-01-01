#!/usr/bin/env python3
"""호남안전ON v1.2.28 — system_config/app_release 갱신 (Cloud Shell · gcloud 로그인 필요).

- latestVersionCode = 41, latestVersionName = "1.2.28", forceUpdate = true
- apkDownloadUrl = https://honam-safety-on.web.app/honam-safety-on.apk
- sha256 = 새 APK 해시(소문자 hex)
- updatedAt = 반드시 integerValue (epoch millis 숫자!)
- 기존 minRequiredVersionCode 는 그대로 유지합니다.
- 배포된 APK URL 을 실제로 내려받아 SHA-256 이 같은지도 확인합니다.
"""
from __future__ import annotations

import hashlib
import json
import subprocess
import time
import urllib.error
import urllib.request

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
APK_URL = "https://honam-safety-on.web.app/honam-safety-on.apk"
APK_SHA256 = "6f99e598da21dc4f9c94ba6607c0a376a7ffa84f1aa891a5b237857c7ca2e482"
RELEASE_NOTES = (
    "🔔 웹 푸시(web_push_subscriptions) 전면 연결 — 긴급 안전 메시지·구버전 업데이트 안내·재로그인 안내·GPS 켜기 알림을 "
    "FCM 토큰이 없는 웹앱(PWA) 차량에도 발송(긴급 0/10회 → 정상 발송·웹앱 잠금화면 알림) · "
    "새 버전 자동 업데이트 안내 강화 — 팝업 제목에 새 버전(vX.X.X) 표시 · [나중에] 뒤에도 상단 새 버전 배너 + [지금 적용] 원터치 적용 · "
    "Android [즉시발송처리 결과] 탭 빨간 \"The coroutine scope left the composition\" 오류 배너 제거(코루틴 정상 취소는 다시 던짐)"
)


def s(v): return {"stringValue": v}
def i(v): return {"integerValue": str(int(v))}
def b(v): return {"booleanValue": bool(v)}


def call(method: str, url: str, token: str, body: dict | None = None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return r.status, json.loads(r.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "ignore")


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()

    st, cur = call("GET", f"{BASE}/system_config/app_release", token)
    min_req = 1
    if st == 200:
        min_req = int(cur.get("fields", {}).get("minRequiredVersionCode", {}).get("integerValue", "1"))
    print("current app_release:", st, "minRequiredVersionCode =", min_req)

    release_fields = {
        "latestVersionCode": i(41),
        "latestVersionName": s("1.2.28"),
        "minRequiredVersionCode": i(min_req),
        "apkDownloadUrl": s(APK_URL),
        "sha256": s(APK_SHA256),
        "forceUpdate": b(True),
        "releaseNotes": s(RELEASE_NOTES),
        "updatedAt": i(int(time.time() * 1000)),
    }
    st, res = call("PATCH", f"{BASE}/system_config/app_release", token, {"fields": release_fields})
    print("app_release write:", st)
    if st != 200:
        print(res)
        return 1

    # 재읽기 검증 (필드 타입 확인 — updatedAt 이 integerValue 인지)
    st, r = call("GET", f"{BASE}/system_config/app_release", token)
    f = r.get("fields", {}) if st == 200 else {}
    print("verify app_release:", st)
    print("  latestVersionCode =", f.get("latestVersionCode"))
    print("  latestVersionName =", f.get("latestVersionName"))
    print("  forceUpdate =", f.get("forceUpdate"))
    print("  releaseNotes =", f.get("releaseNotes"))
    print("  sha256 =", f.get("sha256"))
    print("  updatedAt =", f.get("updatedAt"))
    ok = (st == 200
          and f.get("latestVersionCode", {}).get("integerValue") == "41"
          and f.get("latestVersionName", {}).get("stringValue") == "1.2.28"
          and "integerValue" in f.get("updatedAt", {})
          and f.get("sha256", {}).get("stringValue") == APK_SHA256
          and f.get("forceUpdate", {}).get("booleanValue") is True)
    print("app_release verification:", "PASS" if ok else "FAIL")

    # 배포된 APK 실제 다운로드 → SHA-256 일치 확인
    try:
        req = urllib.request.Request(APK_URL, headers={"User-Agent": "honam-safety-on-release-check"})
        with urllib.request.urlopen(req, timeout=120) as r2:
            data = r2.read()
            got = hashlib.sha256(data).hexdigest()
            print("APK URL:", r2.status, r2.geturl()[:90], "bytes =", len(data), "sha256 =", got)
            print("APK SHA-256 match:", "PASS" if got == APK_SHA256 else "FAIL")
    except Exception as e:  # noqa: BLE001
        print("APK download check failed:", e)

    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
