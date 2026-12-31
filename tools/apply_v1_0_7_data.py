#!/usr/bin/env python3
"""호남안전ON v1.0.7 Firestore 초기 데이터 적용 (Cloud Shell 용 · gcloud 로그인 필요).

적용 내용 (projects/honam-safety-on):
  1. system_config/safety_news — 2026-12-31 공식 방송사 교통·안전 뉴스 3건 (updatedAt 은 integerValue)
  2. system_config/app_release — latestVersionCode=8, latestVersionName="1.0.7", forceUpdate=true,
     apkDownloadUrl=https://honam-safety-on.web.app/honam-safety-on.apk, sha256=최신 APK 해시, updatedAt integerValue
  3. system_config/app_distribution.apkDownloadUrl — 같은 주소로 갱신(merge)
  4. 읽기만: system_config/security_policy.maintenanceMode (값을 바꾸지 않음)
  5. 읽기만: bindings/{temp uid} 404 확인 (임시 마스터 바인딩이 남아 있지 않은지)

Firestore REST API 를 gcloud 액세스 토큰(IAM 권한)으로 호출합니다 — 보안 규칙을 우회하는 관리자 경로입니다.
"""
from __future__ import annotations

import json
import subprocess
import time
import urllib.error
import urllib.request

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
APK_URL = "https://honam-safety-on.web.app/honam-safety-on.apk"
APK_SHA256 = "edc08b7291f0bd5700ca2cb8b34c77e5a5db9b6180f3117627657dd864056b43"
NEWS_DATE = "2026-12-31"
TEMP_MASTER_UID = "h0RBgRRj8MZgj6v80sJHES2esGW2"

NEWS_ITEMS = [
    {
        "title": "헬멧도 안 쓰고 질주한 오토바이…10대 2명 사고로 숨져",
        "source": "JTBC",
        "youtubeUrl": "https://www.youtube.com/watch?v=M9N75-j1H-8",
        "videoId": "M9N75-j1H-8",
        "summary": "부산 남구·강서구에서 3시간 사이 오토바이 사고가 잇따라 10대 2명이 숨지고 2명이 다쳤습니다. 숨진 두 사람은 헬멧을 쓰지 않았습니다.",
        "region": "부산",
    },
    {
        "title": "종로·명동·잠실 교통통제…보신각 일대 6시부터",
        "source": "MBC",
        "youtubeUrl": "https://www.youtube.com/watch?v=8qPcMjhuDQk",
        "videoId": "8qPcMjhuDQk",
        "summary": "제야의 종 타종행사와 카운트다운으로 오늘 오후 6시부터 내일 오전 7시까지 보신각 주변 종로·우정국로 등 도심 도로의 차량 통행이 통제됩니다.",
        "region": "서울",
    },
    {
        "title": "대전 도심서 큰불…요양병원 180명 긴급 대피",
        "source": "MBC",
        "youtubeUrl": "https://www.youtube.com/watch?v=etkMAYvdcJc",
        "videoId": "etkMAYvdcJc",
        "summary": "대전 선화동 중고가전 매장에서 불이 나 4시간여 만에 진화됐습니다. 옆 요양병원 환자 180명이 대피했고 인명피해는 없었습니다.",
        "region": "대전",
    },
]


def call(method: str, url: str, token: str, body: dict | None = None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(
        url, data=data, method=method,
        headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"},
    )
    try:
        with urllib.request.urlopen(req, timeout=40) as r:
            return r.status, json.loads(r.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as exc:
        return exc.code, exc.read().decode("utf-8", "ignore")


def s(v): return {"stringValue": v}
def i(v): return {"integerValue": str(int(v))}


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()

    # 1) 오늘의 안전 뉴스
    now_ms = int(time.time() * 1000)
    news_doc = {"fields": {
        "date": s(NEWS_DATE),
        "updatedAt": i(now_ms),
        "items": {"arrayValue": {"values": [
            {"mapValue": {"fields": {k: s(it[k]) for k in ["title", "source", "youtubeUrl", "videoId", "summary", "region"]}}}
            for it in NEWS_ITEMS
        ]}},
    }}
    st, res = call("PATCH", f"{BASE}/system_config/safety_news", token, news_doc)
    print("safety_news write:", st)
    if st != 200:
        print(res)
        return 1

    # 2) app_release (기존 minRequiredVersionCode 유지)
    st, cur = call("GET", f"{BASE}/system_config/app_release", token)
    min_req = 1
    if st == 200:
        min_req = int(cur.get("fields", {}).get("minRequiredVersionCode", {}).get("integerValue", "1"))
    release_fields = {
        "latestVersionCode": i(8),
        "latestVersionName": s("1.0.7"),
        "minRequiredVersionCode": i(min_req),
        "apkDownloadUrl": s(APK_URL),
        "sha256": s(APK_SHA256),
        "forceUpdate": {"booleanValue": True},
        "releaseNotes": s("차량 화면에 매일 자동 교체되는 '오늘의 안전 뉴스(2~3건)' 추가 · 웹 푸시 기반 연결"),
        "updatedAt": i(int(time.time() * 1000)),
    }
    st, res = call("PATCH", f"{BASE}/system_config/app_release", token, {"fields": release_fields})
    print("app_release write:", st, "updatedAt type:", list(res.get("fields", {}).get("updatedAt", {}).keys()) if isinstance(res, dict) else res)
    if st != 200:
        print(res)
        return 1

    # 3) app_distribution.apkDownloadUrl merge
    st, _ = call("PATCH", f"{BASE}/system_config/app_distribution?updateMask.fieldPaths=apkDownloadUrl", token,
                 {"fields": {"apkDownloadUrl": s(APK_URL)}})
    print("app_distribution update:", st)

    # 4) security_policy 읽기만
    st, pol = call("GET", f"{BASE}/system_config/security_policy", token)
    print("security_policy read:", st, "maintenanceMode =", pol.get("fields", {}).get("maintenanceMode", {}).get("booleanValue") if st == 200 else pol)

    # 5) 재읽기 검증 (타입 확인)
    st, n = call("GET", f"{BASE}/system_config/safety_news", token)
    f = n.get("fields", {}) if st == 200 else {}
    print("verify safety_news:", st, "date=", f.get("date", {}).get("stringValue"),
          "updatedAt=", f.get("updatedAt"), "items=", len(f.get("items", {}).get("arrayValue", {}).get("values", [])))
    st, r = call("GET", f"{BASE}/system_config/app_release", token)
    f = r.get("fields", {}) if st == 200 else {}
    print("verify app_release:", st, "code=", f.get("latestVersionCode", {}).get("integerValue"),
          "name=", f.get("latestVersionName", {}).get("stringValue"),
          "force=", f.get("forceUpdate", {}).get("booleanValue"),
          "updatedAt=", f.get("updatedAt"))

    # 6) 임시 마스터 바인딩이 남아 있지 않은지 (404 기대)
    st, _ = call("GET", f"{BASE}/bindings/{TEMP_MASTER_UID}", token)
    print("temp master binding check (expect 404):", st)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
