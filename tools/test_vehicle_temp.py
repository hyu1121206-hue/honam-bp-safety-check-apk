#!/usr/bin/env python3
"""임시 테스트 차량으로 '사전 등록 차량 = 승인 없이 즉시 사용'을 확인하기 위한 생성/정리 스크립트 (Cloud Shell).

    python3 tools/test_vehicle_temp.py create   # 임시 지사(PENDING) + 차량 1대 생성
    python3 tools/test_vehicle_temp.py cleanup  # 임시 문서 삭제

테스트 전용 문서 ID: branch `zz_test_branch`, vehicle `zz_test_vehicle` (실제 데이터와 겹치지 않음)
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
BRANCH_ID = "zz_test_branch"
VEHICLE_ID = "zz_test_vehicle"


def call(method: str, url: str, token: str, body: dict | None = None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, json.loads(r.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as exc:
        return exc.code, exc.read().decode("utf-8", "ignore")


def s(v): return {"stringValue": v}


def main() -> int:
    mode = sys.argv[1] if len(sys.argv) > 1 else ""
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    now = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())

    if mode == "create":
        st, _ = call("PATCH", f"{BASE}/branches/{BRANCH_ID}", token, {"fields": {
            "name": s("테스트BP소팀"), "managerTitle": s("테스트소팀장"), "managerName": s("테스트소팀장"),
            "managerPhone": s("01000000000"), "managerActive": {"booleanValue": False},
            "active": {"booleanValue": True}, "approvalStatus": s("PENDING"),
            "createdAt": {"timestampValue": now},
        }})
        print("create temp branch:", st)
        st, _ = call("PATCH", f"{BASE}/vehicles/{VEHICLE_ID}", token, {"fields": {
            "branchId": s(BRANCH_ID), "callsign": s("999호"), "area": s("테스트"),
            "phone": s("01000009999"), "active": {"booleanValue": True},
            "registered": {"booleanValue": False}, "createdAt": {"timestampValue": now},
        }})
        print("create temp vehicle:", st)
        return 0

    if mode == "cleanup":
        for coll, doc_id in (("vehicles", VEHICLE_ID), ("branches", BRANCH_ID)):
            st, _ = call("DELETE", f"{BASE}/{coll}/{doc_id}", token)
            print(f"delete {coll}/{doc_id}:", st)
        return 0

    print("usage: create | cleanup")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
