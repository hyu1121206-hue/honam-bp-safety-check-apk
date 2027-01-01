#!/usr/bin/env python3
"""웹앱 v1.2.20 '1차량 = 1기기 잠금 · [기기 초기화]' 실브라우저 E2E 검증용 임시 지사·차량 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v1220.py create    # 임시 지사 zz_p1220_branch(검증BP소팀 · 검증소팀장 · 010-0000-0051) + 차량 zz_p1220_vehicle(997호 · 010-0000-0052)
    python3 tools/webcheck_v1220.py dump      # 현재 차량 문서(boundDeviceId 등) 확인
    python3 tools/webcheck_v1220.py cleanup   # 임시 지사·차량·바인딩·로그인 기록 등 삭제 후 잔여 0 확인(CHECK_LEFT 0 CLEAN)

로그인 정보(임시·실제 데이터와 겹치지 않음 · 모두 정리):
  · 소팀장(관리자 로그인): 소팀명 "검증BP소팀" · 이름 "검증소팀장" · 핸드폰 010-0000-0051 · PIN 없음
  · 차량(차량 가입/입장): 호출부호 "997호" · 핸드폰 010-0000-0052 · PIN 없음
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
BRANCH_ID = "zz_p1220_branch"
VEHICLE_ID = "zz_p1220_vehicle"
MGR_PHONE = "01000000051"
VEH_PHONE = "01000000052"
CLEAN_COLLS = ["vehicles", "bindings", "vehicle_login_logs", "daily_schedules", "submissions", "push_receipts", "news_views", "monthly_inspections"]


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": v}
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
        st, _ = call("PATCH", f"{BASE}/branches/{BRANCH_ID}", token, {"fields": {
            "name": s("검증BP소팀"), "managerTitle": s("검증소팀장"), "managerName": s("검증소팀장"),
            "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }})
        print("create temp branch:", st)
        st2, _ = call("PATCH", f"{BASE}/vehicles/{VEHICLE_ID}", token, {"fields": {
            "branchId": s(BRANCH_ID), "callsign": s("997호"), "area": s("검증"),
            "phone": s(VEH_PHONE), "active": b(True), "contactPhone": nullv(),
            "registered": b(False), "registeredAt": nullv(), "fcmToken": nullv(), "pinHash": nullv(),
            "joinedAtMs": nullv(), "linkedUid": nullv(), "isLoggedIn": b(False), "lastLoginAtMs": nullv(),
            "lastLogoutAtMs": nullv(), "boundDeviceId": nullv(), "boundAt": nullv(),
            "createdAt": ts(), "updatedAt": ts(),
        }})
        print("create temp vehicle:", st2)
        return 0 if st == 200 and st2 == 200 else 1

    if mode == "dump":
        st, j = call("GET", f"{BASE}/vehicles/{VEHICLE_ID}", token)
        f = j.get("fields", {}) if st == 200 else {}
        keep = {k: f.get(k) for k in ("boundDeviceId", "boundAt", "isLoggedIn", "lastLoginAtMs", "lastLogoutAtMs", "registered", "linkedUid") if k in f}
        print("vehicle:", st, json.dumps(keep, ensure_ascii=False))
        print("vehicles:", run_query(token, "vehicles", "branchId", BRANCH_ID))
        print("bindings:", run_query(token, "bindings", "branchId", BRANCH_ID))
        print("vehicle_login_logs:", run_query(token, "vehicle_login_logs", "branchId", BRANCH_ID))
        return 0

    if mode == "cleanup":
        deleted = 0
        for coll in CLEAN_COLLS:
            for did in run_query(token, coll, "branchId", BRANCH_ID):
                st, _ = call("DELETE", f"{BASE}/{coll}/{did}", token)
                print(f"delete {coll}/{did}: {st}")
                if st == 200:
                    deleted += 1
        # bindings 중 branchId 없이 vehicleId 로만 연결된 것이 있으면 함께 정리
        for did in run_query(token, "bindings", "vehicleId", VEHICLE_ID):
            st, _ = call("DELETE", f"{BASE}/bindings/{did}", token)
            print(f"delete bindings/{did} (vehicleId): {st}")
            if st == 200:
                deleted += 1
        st, _ = call("DELETE", f"{BASE}/branches/{BRANCH_ID}", token)
        print("delete branch:", st)
        # 잔여 확인
        left = 0
        for coll in CLEAN_COLLS:
            ids = run_query(token, coll, "branchId", BRANCH_ID)
            if coll == "bindings":
                ids = sorted(set(ids) | set(run_query(token, "bindings", "vehicleId", VEHICLE_ID)))
            if ids:
                print(f"LEFT {coll}: {ids}")
                left += len(ids)
        st, _ = call("GET", f"{BASE}/branches/{BRANCH_ID}", token)
        if st == 200:
            print("LEFT branches: zz_p1220_branch")
            left += 1
        print(f"deleted={deleted} CHECK_LEFT {left} {'CLEAN' if left == 0 else 'NOT_CLEAN'}")
        return 0 if left == 0 else 1

    print("usage: create | dump | cleanup")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
