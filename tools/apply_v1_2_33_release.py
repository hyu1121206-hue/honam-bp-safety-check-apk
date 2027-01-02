#!/usr/bin/env python3
"""호남안전ON v1.2.33 — system_config/app_release 갱신 (Cloud Shell · gcloud 로그인 필요).

- latestVersionCode = 46, latestVersionName = "1.2.33", forceUpdate = true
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
APK_SHA256 = "c2a1a5a16599451f8f02baedb547d6c6db27a4008a47e64c27648be368aec9fa"
RELEASE_NOTES = (
    "📱 Android 네이티브(Compose) 오늘안전다짐 구현 (웹앱 v1.2.32와 100% 동일 동작) — "
    "① 교대(주간 07:00~18:59 · 정시 07:00~10:00 / 야간 19:00~익일 06:59 · 정시 19:00~21:00 · KST 고정) 판정·검증 공용 규칙(SafetyPledgeRules) · "
    "② 차량(BP): 권한 게이트 통과 후 현재 교대 회차 문서가 없으면 닫기·뒤로가기·하단 내비 불가 전체화면 필수 팝업(근무자 이름 1명 + 안전운전 다짐 공백 제외 12자 이상 직접 타이핑 · 보기용 예시 5개 · 정시/지각 배지 · 30초마다 교대 경계·정시 마감 체크) · "
    "③ 관리자(소팀장·본부·마스터): 하단 내비 5탭 유지 · [현황] 안 [오늘안전다짐] 세부 탭(날짜 선택기 · 소팀 필터 · 정시/지각/미작성 요약 · 주간/야간 정상(녹색)/지각(주황)/미작성(회색) · 근무자·작성시각·다짐 문구 · 일별/월별 CSV UTF-8 BOM) · 오늘 현황/전체 현황 상단 간략 안내 박스 + [내역 보기 →] · 접힘 차량 카드 주간 ✓/주간 지각/주간 미작성 · 야간 칩 · "
    "④ 웹앱 APP_VERSION 1.2.33 · sw.js 캐시 honam-safety-on-pwa-v1233-1 동기화 · Android versionCode 46 · versionName 1.2.33"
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
        "latestVersionCode": i(46),
        "latestVersionName": s("1.2.33"),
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
        verify_ok = (f.get("latestVersionCode", {}).get("integerValue") == "46"
                     and f.get("latestVersionName", {}).get("stringValue") == "1.2.33"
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
