#!/usr/bin/env python3
"""호남안전ON v1.2.30 — system_config/app_release 갱신 (Cloud Shell · gcloud 로그인 필요).

- latestVersionCode = 43, latestVersionName = "1.2.30", forceUpdate = true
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
APK_SHA256 = "7190472a0ac560db9b3497abc412a4617e5d678377d0ef1dad0c45f4a92eeb4d"
RELEASE_NOTES = (
    "🚏 대원(차량) 화면 하단 고정 내비 5탭(홈 · 안전체크 · 뉴스 · 정기점검 · 제출기록) + 상단 세부 탭 — 관리자와 동일 디자인·동작 · "
    "뉴스 안에 안전뉴스·중대재해, 정기점검 안에 블랙박스·사다리·차량용 소화기 · 가로 스크롤 제거 · "
    "폰 하단 내비바 겹침 방지(safe-area/navigationBarsPadding) · 딥링크(?go=check · ?go=disaster) 유지 · "
    "⚡ Firebase 무료 읽기 한도 보호: 푸시 스케줄러 읽기 최적화(재알림 repeatDueMs 조회 · 업데이트 안내 5분 확인 · 안전뉴스/중대재해 30분 확인 · 차량별 웹구독 조회) + 실행 로그에 estimated_reads 기록"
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
    min_req = None
    if st == 200:
        min_req = int(cur.get("fields", {}).get("minRequiredVersionCode", {}).get("integerValue", "1"))
    print("current app_release:", st, "minRequiredVersionCode =", min_req, "(GET 실패 시 updateMask 로 기존 필드 보존)")

    release_fields = {
        "latestVersionCode": i(43),
        "latestVersionName": s("1.2.30"),
        "apkDownloadUrl": s(APK_URL),
        "sha256": s(APK_SHA256),
        "forceUpdate": b(True),
        "releaseNotes": s(RELEASE_NOTES),
        "updatedAt": i(int(time.time() * 1000)),
    }
    if min_req is not None:
        release_fields["minRequiredVersionCode"] = i(min_req)
    # v1.2.30: 읽기 할당량 429 상태에서도 쓰기 가능 — updateMask 로 지정 필드만 갱신(다른 필드 보존)
    mask = "&".join("updateMask.fieldPaths=" + k for k in release_fields.keys())
    st, res = call("PATCH", f"{BASE}/system_config/app_release?{mask}", token, {"fields": release_fields})
    print("app_release write:", st)
    if st != 200:
        print(res)
        return 1
    write_ok = True

    # 재읽기 검증 (필드 타입 확인 — updatedAt 이 integerValue 인지). 429(읽기 차단)면 검증만 보류
    st, r = call("GET", f"{BASE}/system_config/app_release", token)
    if st != 200:
        print("verify app_release:", st, "(읽기 할당량 429 등으로 재읽기 보류 — 쓰기 PATCH 200 성공)")
        verify_ok = None
    else:
        f = r.get("fields", {})
        print("verify app_release:", st)
        print("  latestVersionCode =", f.get("latestVersionCode"))
        print("  latestVersionName =", f.get("latestVersionName"))
        print("  forceUpdate =", f.get("forceUpdate"))
        print("  releaseNotes =", f.get("releaseNotes"))
        print("  sha256 =", f.get("sha256"))
        print("  updatedAt =", f.get("updatedAt"))
        verify_ok = (f.get("latestVersionCode", {}).get("integerValue") == "43"
                     and f.get("latestVersionName", {}).get("stringValue") == "1.2.30"
                     and "integerValue" in f.get("updatedAt", {})
                     and f.get("sha256", {}).get("stringValue") == APK_SHA256
                     and f.get("forceUpdate", {}).get("booleanValue") is True)
        print("app_release verification:", "PASS" if verify_ok else "FAIL")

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

    return 0 if write_ok and (verify_ok is not False) else 1


if __name__ == "__main__":
    raise SystemExit(main())
