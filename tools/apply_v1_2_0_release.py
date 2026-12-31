#!/usr/bin/env python3
"""호남안전ON v1.2.0 — system_config/app_release 갱신 (Cloud Shell · gcloud 로그인 필요).

- latestVersionCode = 13, latestVersionName = "1.2.0", forceUpdate = true
- apkDownloadUrl = https://honam-safety-on.web.app/honam-safety-on.apk
- sha256 = 새 APK 해시(소문자 hex)
- updatedAt = 반드시 integerValue (epoch millis 숫자!)
- system_config/security_policy.maintenanceMode 는 읽기만 하고 바꾸지 않습니다.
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
APK_SHA256 = "15a3b4559af4eeee64deb947767152022f38e6d631659c2659788a94434a484b"
RELEASE_NOTES = "차량·관리자 정기점검 메뉴 추가 (블랙박스 11·사다리 8·차량용 소화기 6항목 / 분기 1·4·7·10월 1~2일 자동 팝업·사진 필수 최대 2장·다운로드/공유)"


def s(v): return {"stringValue": v}
def i(v): return {"integerValue": str(int(v))}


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
        "latestVersionCode": i(13),
        "latestVersionName": s("1.2.0"),
        "minRequiredVersionCode": i(min_req),
        "apkDownloadUrl": s(APK_URL),
        "sha256": s(APK_SHA256),
        "forceUpdate": {"booleanValue": True},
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
          and f.get("latestVersionCode", {}).get("integerValue") == "13"
          and f.get("latestVersionName", {}).get("stringValue") == "1.2.0"
          and "integerValue" in f.get("updatedAt", {})
          and f.get("sha256", {}).get("stringValue") == APK_SHA256
          and f.get("forceUpdate", {}).get("booleanValue") is True)
    print("app_release verification:", "PASS" if ok else "FAIL")

    # security_policy.maintenanceMode — 읽기만 (변경하지 않음)
    st, pol = call("GET", f"{BASE}/system_config/security_policy", token)
    print("security_policy read (unchanged):", st, "maintenanceMode =",
          pol.get("fields", {}).get("maintenanceMode", {}).get("booleanValue") if st == 200 else pol)

    # 배포된 APK 실제 다운로드 → SHA-256 일치 확인
    try:
        req = urllib.request.Request(APK_URL, headers={"User-Agent": "honam-safety-on-release-check"})
        with urllib.request.urlopen(req, timeout=120) as r:
            data = r.read()
            got = hashlib.sha256(data).hexdigest()
            print("APK URL:", r.status, r.geturl()[:90], "bytes =", len(data), "sha256 =", got)
            print("APK SHA-256 match:", "PASS" if got == APK_SHA256 else "FAIL")
    except Exception as e:  # noqa: BLE001
        print("APK download check failed:", e)

    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
