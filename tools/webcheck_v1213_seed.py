#!/usr/bin/env python3
"""호남안전ON v1.2.13 웹앱 검증용 — 임시 차량의 정기점검 1건 제출 시뮬레이션 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v1213_seed.py insp blackbox      이번 달 블랙박스 점검 1건 생성(제출 완료 상태)
    python3 tools/webcheck_v1213_seed.py insp ladder        이번 달 사다리 점검 1건 생성
    python3 tools/webcheck_v1213_seed.py insp extinguisher  이번 분기 소화기 점검 1건 생성

통합 팝업에서 '이미 제출한 항목은 자동 제외' 되는지 실브라우저로 확인하기 위한 임시 데이터입니다.
정리: webcheck_v1212_seed.py cleanup (monthly_inspections 포함 branchId 로 전부 삭제)
"""
from __future__ import annotations

import json
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH_ID = "zz_web_branch"
VEHICLE_ID = "zz_web_vehicle"

# 소형 검증용 사진(회색 JPEG) — webcheck_v1212_seed.py 와 동일
TINY_JPEG_B64 = (
    "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNywtQFdBRkxOUlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREyYVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT0//wAARCAA8AFADASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwD/2Q=="
)

TYPE_ITEMS = {
    "blackbox": {
        "type": "스마트카로졸음", "power": "양호", "exterior": "양호", "install": "양호", "attach": "양호",
        "innercam": "양호", "cushion": "양호", "uds": "양호", "sd": "양호", "update": "완료", "version": "1월 1일",
    },
    "ladder": {
        "bolts": "양호", "frame": "양호", "slip": "양호", "bent": "양호", "hinge": "양호", "loose": "양호",
        "hingejoint": "양호", "boardwear": "양호",
    },
    "extinguisher": {
        "lost": "양호", "pin": "양호", "gauge": "양호", "age": "양호", "use": "양호", "spares": "2",
    },
}


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": bool(v)}
def i(v): return {"integerValue": str(int(v))}


def call(method: str, url: str, token: str, body: dict | None = None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=40) as r:
            return r.status, json.loads(r.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "ignore")


def run_query(token, collection, field, value):
    body = {"structuredQuery": {
        "from": [{"collectionId": collection}],
        "where": {"fieldFilter": {"field": {"fieldPath": field}, "op": "EQUAL", "value": s(value)}},
    }}
    st, res = call("POST", f"{BASE}:runQuery", token, body)
    if st != 200 or not isinstance(res, list):
        return []
    return [((row or {}).get("document") or {}).get("name", "").rsplit("/", 1)[-1] for row in res if (row or {}).get("document")]


def main() -> int:
    mode = sys.argv[1] if len(sys.argv) > 1 else ""
    if mode == "dels" and len(sys.argv) >= 3:
        itype = sys.argv[2]
        token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
        removed = 0
        for did in run_query(token, "monthly_inspections", "branchId", BRANCH_ID):
            if not did:
                continue
            st, _ = call("GET", f"{BASE}/monthly_inspections/{urllib.parse.quote(did, safe='')}", token)
            if itype not in ("all",) and f"_{itype}_" not in did:
                continue
            st, _ = call("DELETE", f"{BASE}/monthly_inspections/{urllib.parse.quote(did, safe='')}", token)
            print("delete inspection:", did, st)
            removed += 1
        print("DELS_1213", itype, removed)
        return 0
    if mode != "insp" or len(sys.argv) < 3:
        print(__doc__)
        return 1
    itype = sys.argv[2]
    if itype not in TYPE_ITEMS:
        print("unknown type", itype)
        return 1
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    now = time.localtime(time.time() + 9 * 3600)  # KST
    month = time.strftime("%Y-%m", now)
    quarter = f"{now.tm_year}-Q{(now.tm_mon - 1) // 3 + 1}"
    date = time.strftime("%Y-%m-%d", now)
    ms = int(time.time() * 1000)
    doc_id = f"{BRANCH_ID}_{itype}_{quarter if itype == 'extinguisher' else month}_{VEHICLE_ID}_{ms}"
    fields = {
        "type": s(itype), "branchId": s(BRANCH_ID), "branchName": s("남원BP소팀"), "vehicleId": s(VEHICLE_ID),
        "callsign": s("999호"), "area": s("검증"), "month": s(month), "quarter": s(quarter), "date": s(date),
        "createdAtMs": i(ms), "blackboxType": s("스마트카로졸음"), "versionDate": s("1월 1일"),
        "notes": s("검증용 임시 정기점검"), "hasIssue": b(False),
        "items": {"mapValue": {"fields": {k: s(v) for k, v in TYPE_ITEMS[itype].items()}}},
        "photos": {"arrayValue": {"values": [s(TINY_JPEG_B64)]}},
        "inspectorName": s("검증"),
    }
    st, res = call("PATCH", f"{BASE}/monthly_inspections/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})
    print("seed inspection:", doc_id, st, "" if st == 200 else res)
    return 0 if st == 200 else 1


if __name__ == "__main__":
    raise SystemExit(main())
