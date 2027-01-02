#!/usr/bin/env python3
"""호남안전ON v1.2.36 — system_config/app_release 갱신 (Cloud Shell · gcloud 로그인 필요).

- latestVersionCode = 49, latestVersionName = "1.2.36", forceUpdate = true
- apkDownloadUrl = https://honam-safety-on.web.app/honam-safety-on.apk
- sha256 = 새 APK 해시(소문자 hex)
- updatedAt = 반드시 integerValue (epoch millis 숫자!)
- 기존 minRequiredVersionCode 는 그대로 유지합니다.
- 배포된 APK URL 을 실제로 내려받아 SHA-256 이 같은지도 확인합니다.
"""
from __future__ import annotations

import hashlib
import json
import os
import subprocess
import time
import urllib.error
import urllib.request

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
APK_URL = "https://honam-safety-on.web.app/honam-safety-on.apk"
APK_SHA256 = "020561634ab4178ced3d0f0a0013102240f647fe160e3208d86d1052bfd553c8"
RELEASE_NOTES = (
    "✨ 호남안전ON v1.2.36 — 구조 완성·정기점검 답변·교대 기준 배지·읽기 절약 (웹앱 PWA + Android 1:1 동시 반영) — "
    "① 관리자 현황 3탭(요약·안전체크·오늘안전다짐): 요약 KPI 3칸(안전체크·안전다짐·정기점검) + 오늘 날씨 1줄 + 오늘의 알림 1줄 접힘 + 오늘의 안전문화(차량 카드 0장), 구버전 N대는 있을 때만 얇은 1줄 배너 · 안전체크는 날짜·일별/월별 엑셀(CSV)·미제출/완료/전체 필터·깔끔한 접힘 차량 카드(보조 칩은 펼침 시) · 본부·마스터도 요약·안전체크 3탭(소팀 필터 유지), "
    "② 알림>발송 내역 2탭(스케줄 발송 | 긴급 발송, 긴급 옆 미확인 숫자 배지) + 안내 1줄 축소, "
    "③ 정기점검 순서 사다리→블랙박스→소화기 · 확정 기준 문구(사다리 월 1회 · 블랙박스 월 1회 해당 월로 업데이트 후 업로드 · 소화기 분기 1·4·7·10월 내용연한+게이지 녹색) · 소화기 팝업 1~10일 · 미제출 배지(+1, 업로드 즉시 해제) · 관리자 답변(adminReply) 작성·수정·삭제 + 대원 화면 실시간 반영, "
    "④ 배지 규칙 교대 시간 기준(주간 알림 19:00 리셋 · 야간 알림 07:00 리셋 · 긴급/소화기/블랙박스/다짐 유지) + 대원 안전의식 문구, "
    "⑤ 무료 5만건/일 방어: 조회 결과 메모리 캐시 3분 TTL(새로고침·쓰기 시 무효화) · 안전뉴스·중대재해 갱신 하루 3회(KST 07:00·13:00·19:00) · versionCode 49/1.2.36 · 웹 캐시 v1236-1"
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


def get_access_token() -> str:
    """Cloud Shell(gcloud) · GitHub Actions(서비스 계정 GOOGLE_APPLICATION_CREDENTIALS) 모두 지원."""
    env_tok = os.environ.get("GOOGLE_OAUTH_ACCESS_TOKEN", "").strip()
    if env_tok:
        return env_tok
    sa_path = os.environ.get("GOOGLE_APPLICATION_CREDENTIALS", "").strip()
    if sa_path and os.path.exists(sa_path):
        from google.auth.transport.requests import Request
        from google.oauth2 import service_account
        creds = service_account.Credentials.from_service_account_file(sa_path, scopes=["https://www.googleapis.com/auth/cloud-platform"])
        creds.refresh(Request())
        return creds.token
    return subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()


def main() -> int:
    token = get_access_token()

    st, cur = call("GET", f"{BASE}/system_config/app_release", token)
    min_req = None
    if st == 200:
        min_req = int(cur.get("fields", {}).get("minRequiredVersionCode", {}).get("integerValue", "1"))
    print("current app_release:", st, "minRequiredVersionCode =", min_req, "(GET 실패 시 updateMask 로 기존 필드 보존)")

    release_fields = {
        "latestVersionCode": i(49),
        "latestVersionName": s("1.2.36"),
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
        verify_ok = (f.get("latestVersionCode", {}).get("integerValue") == "49"
                     and f.get("latestVersionName", {}).get("stringValue") == "1.2.36"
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
