#!/usr/bin/env python3
"""웹앱 v1.2.24 검증용 임시 지사·차량 데이터 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v1224.py create    # 임시 지사 zz_p1224_branch + 차량 2대(버전·로그인 상태)
    python3 tools/webcheck_v1224.py dump      # 차량·긴급 메시지 확인
    python3 tools/webcheck_v1224.py cleanup   # 임시 데이터 삭제 후 잔여 0 확인(CHECK_LEFT 0 CLEAN)

로그인 정보(임시):
  · 소팀장: 소팀명 "검증BP소팀" · 이름 "검증소팀장" · 핸드폰 010-0000-0111 · PIN 없음
  · 차량 1: 991호 [검증1] · 010-0000-0112 · appVersion 1.2.24(최신) · 로그인됨
  · 차량 2: 992호 [검증2] · 010-0000-0113 · appVersion 1.2.24(최신) · 로그인됨
"""
from __future__ import annotations

import json
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime
from zoneinfo import ZoneInfo

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH_ID = "zz_p1224_branch"
V1, V2 = "zz_p1224_v1", "zz_p1224_v2"
MGR_PHONE = "01000000111"
P1, P2 = "01000000112", "01000000113"
KST = ZoneInfo("Asia/Seoul")
NOW = datetime.now(KST)
TODAY = NOW.strftime("%Y-%m-%d")


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": bool(v)}
def i(v): return {"integerValue": str(int(v))}
def nullv(): return {"nullValue": None}
def ts(): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}


def call(method, url, token, body=None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=40) as r:
            return r.status, json.loads(r.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "ignore")


def put(token, coll, doc_id, fields):
    return call("PATCH", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})[0]


def delete(token, coll, doc_id):
    return call("DELETE", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token)[0]


def run_query_ids(token, coll, field, value):
    body = {"structuredQuery": {"from": [{"collectionId": coll}], "where": {
        "fieldFilter": {"field": {"fieldPath": field}, "op": "EQUAL", "value": s(value)}}}}
    st, res = call("POST", f"{BASE}:runQuery", token, body)
    if st != 200 or not isinstance(res, list):
        return []
    return [((r or {}).get("document") or {}).get("name", "").rsplit("/", 1)[-1] for r in res if ((r or {}).get("document") or {}).get("name")]


def create(token):
    now_ms = int(time.time() * 1000)
    st = put(token, "branches", BRANCH_ID, {
        "name": s("검증BP소팀"), "managerTitle": s("검증소팀장"), "managerName": s("검증소팀장"),
        "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
        "approvalStatus": s("APPROVED"), "createdAt": ts(),
    })
    print("branch:", st)
    put(token, "vehicles", V1, {
        "branchId": s(BRANCH_ID), "callsign": s("991호"), "area": s("검증1"), "phone": s(P1),
        "active": b(True), "contactPhone": nullv(), "createdAt": ts(), "updatedAt": ts(),
        "appVersion": s("1.2.24"), "appVersionUpdatedAt": i(now_ms - 3600000),
        "notificationPermission": s("granted"), "locationPermission": s("granted"),
        "isLoggedIn": b(True), "fcmToken": s("fake-token-v1224-v1"),
    })
    put(token, "vehicles", V2, {
        "branchId": s(BRANCH_ID), "callsign": s("992호"), "area": s("검증2"), "phone": s(P2),
        "active": b(True), "contactPhone": nullv(), "createdAt": ts(), "updatedAt": ts(),
        "appVersion": s("1.2.24"), "appVersionUpdatedAt": i(now_ms),
        "notificationPermission": s("granted"), "locationPermission": s("granted"),
        "isLoggedIn": b(True), "fcmToken": s("fake-token-v1224-v2"),
    })
    print("vehicles seeded")


def dump(token):
    for coll, field in (("vehicles", "branchId"), ("urgent_messages", "branchId")):
        ids = run_query_ids(token, coll, field, BRANCH_ID)
        print(coll, "ids:", ids)
        for did in ids:
            st, doc = call("GET", f"{BASE}/{coll}/{did}", token)
            if st == 200:
                f = doc.get("fields", {})
                if coll == "vehicles":
                    print("  ", did, "appVersion=", f.get("appVersion"), "isLoggedIn=", f.get("isLoggedIn"))
                else:
                    print("  ", did, "dateKey=", f.get("dateKey"), "ackMode=", f.get("ackMode"), "targets=", json.dumps(f.get("targets", {}), ensure_ascii=False)[:400])


def cleanup(token):
    for coll, field in (("urgent_messages", "branchId"), ("vehicles", "branchId"), ("daily_schedules", "branchId"),
                        ("submissions", "branchId"), ("push_receipts", "branchId"), ("news_views", "branchId"),
                        ("push_logs", "branchId"), ("vehicle_login_logs", "branchId"), ("monthly_inspections", "branchId")):
        for did in run_query_ids(token, coll, field, BRANCH_ID):
            delete(token, coll, did)
    delete(token, "branches", BRANCH_ID)
    left = 0
    for coll, field in (("urgent_messages", "branchId"), ("vehicles", "branchId"), ("daily_schedules", "branchId"),
                        ("submissions", "branchId"), ("push_receipts", "branchId"), ("push_logs", "branchId")):
        left += len(run_query_ids(token, coll, field, BRANCH_ID))
    print(f"CHECK_LEFT {left} {'CLEAN' if left == 0 else 'DIRTY'}")


def main():
    if len(sys.argv) < 2 or sys.argv[1] not in ("create", "dump", "cleanup"):
        print(__doc__)
        return 1
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    {"create": create, "dump": dump, "cleanup": cleanup}[sys.argv[1]](token)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
