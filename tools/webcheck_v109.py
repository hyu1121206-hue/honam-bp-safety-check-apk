#!/usr/bin/env python3
"""웹앱 v1.0.9 차량 화면 실접속 검증용 임시 지사·차량 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v109.py create    # 임시 지사 zz_web_branch("남원BP소팀") + 차량 zz_web_vehicle(999호)
    python3 tools/webcheck_v109.py cleanup   # 임시 지사 + 그 지사의 vehicles·daily_schedules·submissions·push_receipts·bindings 삭제

로그인 정보(임시): 차량 가입/입장 — 호출부호 "999호" · 핸드폰 010-0000-0008
지사 name = "남원BP소팀" → 화면에 "남원BP소팀장이 ..." 로 표시되어야 합니다.
실제 데이터와 겹치지 않는 ID 만 만들고, cleanup 에서 모두 지웁니다.
"""
from __future__ import annotations

import json
import subprocess
import sys
import time
import urllib.error
import urllib.request

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH_ID = "zz_web_branch"
VEHICLE_ID = "zz_web_vehicle"
PHONE = "01000000007"
VEHICLE_PHONE = "01000000008"


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": v}


def call(method, url, token, body=None):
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
    out = []
    for row in res:
        name = ((row or {}).get("document") or {}).get("name")
        if name:
            out.append(name.rsplit("/", 1)[-1])
    return out


def main() -> int:
    mode = sys.argv[1] if len(sys.argv) > 1 else ""
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()

    if mode == "create":
        now = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
        st, _ = call("PATCH", f"{BASE}/branches/{BRANCH_ID}", token, {"fields": {
            "name": s("남원BP소팀"), "managerTitle": s("검증소팀장"), "managerName": s("검증소팀장"),
            "managerPhone": s(PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": {"timestampValue": now},
        }})
        print("create temp branch:", st)
        st, _ = call("PATCH", f"{BASE}/vehicles/{VEHICLE_ID}", token, {"fields": {
            "branchId": s(BRANCH_ID), "callsign": s("999호"), "area": s("검증"),
            "phone": s(VEHICLE_PHONE), "active": b(True), "registered": b(False),
            "createdAt": {"timestampValue": now},
        }})
        print("create temp vehicle:", st)
        return 0

    if mode == "cleanup":
        for coll, field in (("daily_schedules", "branchId"), ("vehicles", "branchId"),
                            ("submissions", "branchId"), ("push_receipts", "branchId"),
                            ("bindings", "branchId")):
            for did in run_query(token, coll, field, BRANCH_ID):
                st, _ = call("DELETE", f"{BASE}/{coll}/{did}", token)
                print(f"delete {coll}/{did}:", st)
        # bindings are keyed by uid — also remove the temp vehicle binding by vehicleId field if any
        for uid in run_query(token, "bindings", "vehicleId", VEHICLE_ID):
            st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
            print(f"delete bindings/{uid}:", st)
        st, _ = call("DELETE", f"{BASE}/branches/{BRANCH_ID}", token)
        print("delete branch:", st)
        return 0

    print("usage: create | cleanup")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
