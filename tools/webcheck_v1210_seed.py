#!/usr/bin/env python3
"""호남안전ON v1.2.10 웹앱 E2E 검증용 임시 지사·차량·스케줄 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v1210_seed.py create
        임시 지사 zz_web_branch("남원BP소팀" · 소팀장 "검증소팀장" 010-0000-0007)
        + 차량 zz_web_vehicle(999호 [검증] · 010-0000-0008) 생성 (스케줄 없음)
    python3 tools/webcheck_v1210_seed.py schedule <date> <time> <scheduled|sent>
        그 날짜·시각의 스케줄 1건 생성(대상: zz_web_vehicle 만) — 스케줄 있을 때 동작 확인용
    python3 tools/webcheck_v1210_seed.py delschedule <docId>
        임시 스케줄 삭제
    python3 tools/webcheck_v1210_seed.py cleanup
        임시 지사의 모든 문서 + 바인딩 + 지사 문서 삭제

로그인 정보(임시 · 자리표시 번호):
 - 차량: 소팀명 "남원BP소팀" · 호출부호 "999호" · 핸드폰 010-0000-0008
 - 소팀장: 소팀명 "남원BP소팀" · 이름 "검증소팀장" · 핸드폰 010-0000-0007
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
VEHICLE_PHONE = "01000000008"
MANAGER_PHONE = "01000000007"


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": v}
def i(v): return {"integerValue": str(int(v))}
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


def run_query(token, collection, field, value):
    body = {"structuredQuery": {
        "from": [{"collectionId": collection}],
        "where": {"fieldFilter": {"field": {"fieldPath": field}, "op": "EQUAL", "value": s(value)}},
    }}
    st, res = call("POST", f"{BASE}:runQuery", token, body)
    if st != 200 or not isinstance(res, list):
        return []
    docs = []
    for row in res:
        name = ((row or {}).get("document") or {}).get("name")
        if name:
            docs.append(name.rsplit("/", 1)[-1])
    return docs


def main() -> int:
    mode = sys.argv[1] if len(sys.argv) > 1 else ""
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()

    if mode == "create":
        st, _ = call("PATCH", f"{BASE}/branches/{BRANCH_ID}", token, {"fields": {
            "name": s("남원BP소팀"), "managerTitle": s("검증소팀장"), "managerName": s("검증소팀장"),
            "managerPhone": s(MANAGER_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }})
        print("create temp branch:", st)
        st, _ = call("PATCH", f"{BASE}/vehicles/{VEHICLE_ID}", token, {"fields": {
            "branchId": s(BRANCH_ID), "callsign": s("999호"), "area": s("검증"),
            "phone": s(VEHICLE_PHONE), "active": b(True), "registered": b(False), "createdAt": ts(),
        }})
        print("create temp vehicle:", st)
        return 0

    if mode == "schedule":
        date, time_str = sys.argv[2], sys.argv[3]
        status = sys.argv[4] if len(sys.argv) > 4 else "scheduled"
        now_ms = int(time.time() * 1000)
        doc_id = f"{BRANCH_ID}_{date}_{time_str}"
        fields = {
            "branchId": s(BRANCH_ID), "date": s(date), "time": s(time_str), "mode": s("manual"),
            "status": s(status), "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(0),
            "targetVehicleIds": {"arrayValue": {"values": [s(VEHICLE_ID)]}},
            "safetyMessages": {"arrayValue": {"values": [
                s("교차로 운전수칙 준수 — 일시정지 · 우회전 보행자 확인 · 신호 준수"),
                s("도로교통법규 철저 준수"),
            ]}},
            "createdAt": ts(), "updatedAt": ts(),
        }
        if status == "sent":
            fields["sentAt"] = ts()
            fields["sentAtMs"] = i(now_ms)
        st, res = call("PATCH", f"{BASE}/daily_schedules/{doc_id}", token, {"fields": fields})
        print("seed schedule:", doc_id, st, "" if st == 200 else res)
        return 0 if st == 200 else 1

    if mode == "delschedule":
        doc_id = sys.argv[2]
        st, _ = call("DELETE", f"{BASE}/daily_schedules/{urllib.parse.quote(doc_id, safe='')}", token)
        print("delete schedule:", doc_id, st)
        return 0

    if mode == "cleanup":
        for coll, field in (("submissions", "branchId"), ("daily_schedules", "branchId"),
                            ("push_receipts", "branchId"), ("news_views", "branchId"),
                            ("monthly_inspections", "branchId"), ("vehicles", "branchId")):
            for did in run_query(token, coll, field, BRANCH_ID):
                st, _ = call("DELETE", f"{BASE}/{coll}/{urllib.parse.quote(did, safe='')}", token)
                print(f"delete {coll}/{did}:", st)
        for uid in run_query(token, "bindings", "vehicleId", VEHICLE_ID):
            st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
            print(f"delete bindings/{uid}:", st)
        for uid in run_query(token, "bindings", "branchId", BRANCH_ID):
            st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
            print(f"delete bindings/{uid}:", st)
        st, _ = call("DELETE", f"{BASE}/branches/{BRANCH_ID}", token)
        print("delete branch:", st)
        print("CLEANUP_1210_DONE")
        return 0

    print("usage: create | schedule <date> <time> <scheduled|sent> | delschedule <docId> | cleanup")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
