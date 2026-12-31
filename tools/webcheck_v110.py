#!/usr/bin/env python3
"""웹앱 v1.1.0 회차별 안전체크 실브라우저 검증용 임시 지사·차량·예약 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v110.py create      # 임시 지사 zz_web_branch("남원BP소팀") + 차량 zz_web_vehicle(999호) + 오전(04:30) 발송 회차
    python3 tools/webcheck_v110.py add-slot    # 오후(15:35) 추가 발송 회차 예약 추가
    python3 tools/webcheck_v110.py dump        # 오늘 제출된 submissions 문서 확인
    python3 tools/webcheck_v110.py cleanup     # 임시 지사 + 그 지사의 모든 문서 삭제

로그인 정보(임시): 차량 가입/입장 — 호출부호 "999호" · 핸드폰 010-0000-0008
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
BRANCH_ID = "zz_web_branch"
VEHICLE_ID = "zz_web_vehicle"
VEHICLE_PHONE = "01000000008"
KST = ZoneInfo("Asia/Seoul")
DATE = datetime.now(KST).strftime("%Y-%m-%d")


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


def schedule_fields(doc_time, messages, doc_id):
    now_ms = int(time.time() * 1000)
    return {
        "branchId": s(BRANCH_ID), "date": s(DATE), "time": s(doc_time), "mode": s("manual"),
        "rangeStart": s("04:00"), "rangeEnd": s("16:00"),
        "safetyMessages": {"arrayValue": {"values": [s(m) for m in messages]}},
        "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(0),
        "status": s("sent"), "sentAt": ts(), "sentCount": i(1),
        "createdAt": ts(), "updatedAt": ts(),
    }


def main() -> int:
    mode = sys.argv[1] if len(sys.argv) > 1 else ""
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()

    if mode == "create":
        st, _ = call("PATCH", f"{BASE}/branches/{BRANCH_ID}", token, {"fields": {
            "name": s("남원BP소팀"), "managerTitle": s("검증소팀장"), "managerName": s("검증소팀장"),
            "managerPhone": s("01000000007"), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }})
        print("create temp branch:", st)
        st, _ = call("PATCH", f"{BASE}/vehicles/{VEHICLE_ID}", token, {"fields": {
            "branchId": s(BRANCH_ID), "callsign": s("999호"), "area": s("검증"),
            "phone": s(VEHICLE_PHONE), "active": b(True), "registered": b(False),
            "createdAt": ts(),
        }})
        print("create temp vehicle:", st)
        legacy_id = f"{BRANCH_ID}_{DATE}"
        st, _ = call("PATCH", f"{BASE}/daily_schedules/{urllib.parse.quote(legacy_id, safe='')}", token, {"fields": schedule_fields(
            "04:30",
            ["[오전] 심야 지연출발 금지 · 출발 전 차량 점검 후 안전운행 하세요.", "[오전] 음주·숙취 상태에서는 절대 운행하지 마세요."],
            legacy_id,
        )})
        print(f"create morning schedule ({legacy_id}, 04:30, sent):", st)
        return 0

    if mode == "add-slot":
        slot_id = f"{BRANCH_ID}_{DATE}_15:35"
        st, _ = call("PATCH", f"{BASE}/daily_schedules/{urllib.parse.quote(slot_id, safe='')}", token, {"fields": schedule_fields(
            "15:35",
            ["[오후] 폭설 시 감속운행 · 안전거리를 평소의 3배 이상 확보하세요.", "[오후] 전조등·비상등을 켜고 서행하세요."],
            slot_id,
        )})
        print(f"create afternoon slot schedule ({slot_id}, 15:35, sent):", st)
        return 0

    if mode == "dump":
        subs = run_query(token, "submissions", "branchId", BRANCH_ID)
        print("submissions of", BRANCH_ID, ":", subs)
        for did in subs:
            st, d = call("GET", f"{BASE}/submissions/{urllib.parse.quote(did, safe='')}", token)
            f = (d or {}).get("fields", {}) if isinstance(d, dict) else {}
            print(" -", did, "| scheduleId:", f.get("scheduleId", {}).get("stringValue"),
                  "| scheduledTime:", f.get("scheduledTime", {}).get("stringValue"),
                  "| workerName:", f.get("workerName", {}).get("stringValue"),
                  "| weather:", f.get("weather", {}).get("stringValue"))
        scheds = run_query(token, "daily_schedules", "branchId", BRANCH_ID)
        print("schedules:", scheds)
        return 0

    if mode == "unbind":
        for uid in run_query(token, "bindings", "vehicleId", VEHICLE_ID):
            st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
            print(f"delete bindings/{uid}:", st)
        return 0

    if mode == "cleanup":
        for coll, field in (("submissions", "branchId"), ("daily_schedules", "branchId"),
                            ("push_receipts", "branchId"), ("vehicles", "branchId")):
            for did in run_query(token, coll, field, BRANCH_ID):
                st, _ = call("DELETE", f"{BASE}/{coll}/{urllib.parse.quote(did, safe='')}", token)
                print(f"delete {coll}/{did}:", st)
        for uid in run_query(token, "bindings", "vehicleId", VEHICLE_ID):
            st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
            print(f"delete bindings/{uid}:", st)
        st, _ = call("DELETE", f"{BASE}/branches/{BRANCH_ID}", token)
        print("delete branch:", st)
        return 0

    print("usage: create | add-slot | dump | cleanup")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
