#!/usr/bin/env python3
"""호남안전ON v1.2.16 — system_config/safety_news 2027-01-01 문서를 원래 3건(복원) + 새 4번째 영상으로 다시 쓰기.

- add_news_item_1216.py 초기 실행 시 mapValue 래퍼를 잘못 벗겨 기존 3건이 빈 문자열로 덮였습니다.
- 기존 3건(KBS GXxEdmjzzbs · JTBC s9sTGrKw28o · YTN 9NGlQn-mYLI)을 원래 값 그대로 복원하고
  YTN 「새해 첫날 한파 속 온수관 파열...눈길 교통사고도 / YTN」(-h62MxBkwDc) 을 4번째로 넣습니다.
- updatedAt 은 반드시 integerValue (epoch millis).
"""
from __future__ import annotations

import json
import subprocess
import time
import urllib.error
import urllib.request

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
DOC_URL = f"{BASE}/system_config/safety_news"
DATE = "2027-01-01"

ITEMS = [
    {
        "title": "[현장연결] ‘쌓인 눈’ 그대로…연휴 ‘한파 사고·빙판길’ 조심 [9시 뉴스] / KBS 2026.12.31.",
        "source": "KBS",
        "youtubeUrl": "https://www.youtube.com/watch?v=GXxEdmjzzbs",
        "videoId": "GXxEdmjzzbs",
        "summary": "이렇게 눈이 내린 뒤 뚝 떨어지는 기온에 빙판길 사고도 우려됩니다. 도로 상황 어떤지, 서울 여의도역에 나가 있는 취재기자 연결 ...",
        "region": "서울",
    },
    {
        "title": "아침 음주 벤츠에 50대 앞차 운전자 숨져…20대 여성 경찰 조사｜지금 이 쇼츠",
        "source": "JTBC",
        "youtubeUrl": "https://www.youtube.com/watch?v=s9sTGrKw28o",
        "videoId": "s9sTGrKw28o",
        "summary": "오늘(31일) 경기 파주경찰서는 20대 여성 A씨를 특정범죄가중처벌법상 위험운전치사와 도로교통법상 음주운전 혐의로 붙잡아 조사 ...",
        "region": "경기",
    },
    {
        "title": "해넘이 가린 눈구름...새해 첫날 '최강 한파·폭설' / YTN",
        "source": "YTN",
        "youtubeUrl": "https://www.youtube.com/watch?v=9NGlQn-mYLI",
        "videoId": "9NGlQn-mYLI",
        "summary": "진행 : 유다원 앵커, 정진형 앵커 □ 출연 : 김민경 기상·재난 전문기자 * 아래 텍스트는 실제 방송 내용과 차이가 있을 수 있으니 보다 ...",
        "region": "전국",
    },
    {
        "title": "새해 첫날 한파 속 온수관 파열...눈길 교통사고도 / YTN",
        "source": "YTN",
        "youtubeUrl": "https://www.youtube.com/watch?v=-h62MxBkwDc",
        "videoId": "-h62MxBkwDc",
        "summary": "새해 첫날 강추위 속 경기 고양에서 온수관이 파열돼 주민들이 불편을 겪고, 곳곳에서 눈길 교통사고도 발생했습니다.",
        "region": "경기",
    },
]
KEYS = ("title", "source", "youtubeUrl", "videoId", "summary", "region")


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


def decode_item(mv: dict) -> dict:
    f = (mv.get("mapValue") or {}).get("fields", {}) if "mapValue" in mv else mv.get("fields", {})
    return {k: f.get(k, {}).get("stringValue", "") for k in KEYS}


def encode_item(it: dict) -> dict:
    return {"mapValue": {"fields": {k: s(it.get(k, "")) for k in KEYS}}}


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    body = {"fields": {
        "date": s(DATE),
        "updatedAt": i(int(time.time() * 1000)),
        "items": {"arrayValue": {"values": [encode_item(it) for it in ITEMS]}},
    }}
    st, res = call("PATCH", DOC_URL, token, body)
    print("PATCH:", st)
    if st != 200:
        print(res)
        return 1
    st, doc2 = call("GET", DOC_URL, token)
    f2 = doc2.get("fields", {})
    items2 = [decode_item(v) for v in f2.get("items", {}).get("arrayValue", {}).get("values", [])]
    upd = f2.get("updatedAt", {})
    print("검증:", st, "items =", len(items2), "· updatedAt =", upd)
    for idx, it in enumerate(items2):
        print(f"  {idx + 1}/4 ·", it.get("source"), it.get("videoId"), "|", it.get("title")[:70], "|", it.get("region"), "|", it.get("summary")[:40])
    ok = (st == 200 and len(items2) == 4
          and all(items2[idx][k] == ITEMS[idx][k] for idx in range(4) for k in KEYS)
          and "integerValue" in upd and f2.get("date", {}).get("stringValue") == DATE)
    print("safety_news verification:", "PASS" if ok else "FAIL")
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
