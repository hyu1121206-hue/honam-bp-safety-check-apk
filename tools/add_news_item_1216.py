#!/usr/bin/env python3
"""호남안전ON v1.2.16 — system_config/safety_news 에 4번째 공식 방송사 뉴스 영상 1건 추가 (Cloud Shell · gcloud 로그인 필요).

- 2027-01-01 문서의 기존 3건(KBS GXxEdmjzzbs · JTBC s9sTGrKw28o · YTN 9NGlQn-mYLI)은 그대로 두고
  YTN 「새해 첫날 한파 속 온수관 파열...눈길 교통사고도 / YTN」 (-h62MxBkwDc) 을 4번째로 append 합니다.
- YouTube oEmbed 200(임베드 허용) · 썸네일 hqdefault.jpg 200 을 확인한 영상만 넣습니다.
- updatedAt 은 반드시 integerValue (epoch millis).
- 이미 들어 있으면 아무 것도 하지 않습니다(멱등).
"""
from __future__ import annotations

import json
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
DOC_URL = f"{BASE}/system_config/safety_news"

NEW_ITEM = {
    "title": "새해 첫날 한파 속 온수관 파열...눈길 교통사고도 / YTN",
    "source": "YTN",
    "youtubeUrl": "https://www.youtube.com/watch?v=-h62MxBkwDc",
    "videoId": "-h62MxBkwDc",
    "summary": "새해 첫날 강추위 속 경기 고양에서 온수관이 파열돼 주민들이 불편을 겪고, 곳곳에서 눈길 교통사고도 발생했습니다.",
    "region": "경기",
}


def call(method: str, url: str, token: str, body: dict | None = None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return r.status, json.loads(r.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "ignore")


def s(v): return {"stringValue": v}
def i(v): return {"integerValue": str(int(v))}


def decode_str(f: dict) -> str:
    return f.get("stringValue", "")


def decode_item(mv: dict) -> dict:
    # REST 응답의 배열 원소는 {"mapValue": {"fields": {...}}} 형태
    f = (mv.get("mapValue") or {}).get("fields", {}) if "mapValue" in mv else mv.get("fields", {})
    return {k: decode_str(f.get(k, {})) for k in ("title", "source", "youtubeUrl", "videoId", "summary", "region")}


def encode_item(it: dict) -> dict:
    return {"mapValue": {"fields": {k: s(it.get(k, "")) for k in ("title", "source", "youtubeUrl", "videoId", "summary", "region")}}}


def check_youtube(video_id: str) -> tuple[bool, str]:
    try:
        oembed = "https://www.youtube.com/oembed?url=" + urllib.parse.quote(f"https://www.youtube.com/watch?v={video_id}") + "&format=json"
        with urllib.request.urlopen(urllib.request.Request(oembed, headers={"User-Agent": "honam-safety-on-news-check"}), timeout=20) as r:
            if r.status != 200:
                return False, f"oEmbed {r.status}"
            j = json.loads(r.read().decode("utf-8"))
        with urllib.request.urlopen(urllib.request.Request(f"https://i.ytimg.com/vi/{video_id}/hqdefault.jpg", headers={"User-Agent": "honam-safety-on-news-check"}), timeout=20) as r2:
            if r2.status != 200:
                return False, f"thumb {r2.status}"
        return True, f"oEmbed 200 · author={j.get('author_name')} · title={j.get('title')} · thumb 200"
    except Exception as e:  # noqa: BLE001
        return False, f"예외: {e}"


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()

    ok, detail = check_youtube(NEW_ITEM["videoId"])
    print("YouTube 확인:", "PASS" if ok else "FAIL", "·", detail)
    if not ok:
        return 1

    st, doc = call("GET", DOC_URL, token)
    if st != 200:
        print("safety_news 읽기 실패:", st, doc)
        return 1
    fields = doc.get("fields", {})
    date = decode_str(fields.get("date", {}))
    items = [decode_item(v) for v in fields.get("items", {}).get("arrayValue", {}).get("values", [])]
    print("현재:", date, "items =", len(items))
    for it in items:
        print("  ·", it.get("source"), it.get("videoId"), it.get("title", "")[:60])

    if any(it.get("videoId") == NEW_ITEM["videoId"] for it in items):
        print("이미 4번째 영상이 들어 있습니다 → 변경 없음")
        return 0
    if len(items) >= 4:
        print("이미 4건 이상입니다 → 변경 없음")
        return 0

    items.append(NEW_ITEM)
    body = {"fields": {
        "date": s(date),
        "updatedAt": i(int(time.time() * 1000)),
        "items": {"arrayValue": {"values": [encode_item(it) for it in items]}},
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
        print(f"  {idx + 1}/4 ·", it.get("source"), it.get("videoId"), it.get("title", "")[:70])
    ok2 = (st == 200 and len(items2) == 4 and items2[3].get("videoId") == NEW_ITEM["videoId"]
           and "integerValue" in upd and decode_str(f2.get("date", {})) == date)
    print("safety_news verification:", "PASS" if ok2 else "FAIL")
    return 0 if ok2 else 1


if __name__ == "__main__":
    raise SystemExit(main())
