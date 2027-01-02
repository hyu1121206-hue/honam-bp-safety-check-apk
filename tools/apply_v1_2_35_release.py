#!/usr/bin/env python3
"""호남안전ON v1.2.35 — system_config/app_release 갱신 (Cloud Shell · gcloud 로그인 필요).

- latestVersionCode = 48, latestVersionName = "1.2.35", forceUpdate = true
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
APK_SHA256 = "27c01382faa171f86eba19123edcaf17ccf035f4e8815e3bbd80a6ec5313ea45"
RELEASE_NOTES = (
    "✨ 호남안전ON v1.2.35 — 심플 리디자인·메뉴 정리·버그 통합 (웹앱 PWA + Android 1:1 동시 반영) — "
    "① 버그개선 3건: 스케줄러 업데이트 안내 전역 1시간 쿨타임(버전이 바뀌어도 같은 차량이 1시간 안에 두 번 받지 않음) · Android 배지 활성 알림 수 동기화(교체 시 누적 +1 금지, 복귀 시 0이면 cancelAll) · 날짜 달력 파싱 방어, "
    "② 예약 예정 안전체크 미리보기 카드(주황 테두리, 예약 시각 도달 시 작성 버튼 자동 활성화) · 예약된 미제출 회차도 제출 전까지 홈 배지 유지, "
    "③ 오늘의 안전문화(주간 07:00~10:00 · 야간 19:00~21:00 지각 제출, 이달 정기점검 자동, 한 줄 슬로건, 오늘 안전사고 뉴스 확인하기→뉴스 탭) · 대원 홈 오늘 날씨 1줄, "
    "④ 심플 리디자인: 관리자 오늘 현황 KPI 3칸(체크·다짐·구버전)·오늘의 알림 1줄 접힘·색깔 점 차량 카드·접힌 카드 회차별 제출/미제출(01:00 ✓ · 06:00 ✕ / 3/3 ✓ / 2/3 (06:00 미) / 22:00 예정)·상단 더보기(≡) 메뉴, "
    "⑤ 메뉴 정리: 차량 관리→관리 탭, 요청 리스트+즉시발송처리 결과→알림>발송 내역 필터 칩(전체/점검 요청/긴급 결과), "
    "⑥ 모든 안전체크 CSV에 근무구분(주간/야간) 컬럼 추가 · versionCode 48/1.2.35 · 웹 캐시 v1235-1"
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
        "latestVersionCode": i(48),
        "latestVersionName": s("1.2.35"),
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
        verify_ok = (f.get("latestVersionCode", {}).get("integerValue") == "48"
                     and f.get("latestVersionName", {}).get("stringValue") == "1.2.35"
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
