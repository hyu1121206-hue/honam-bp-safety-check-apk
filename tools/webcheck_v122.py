#!/usr/bin/env python3
"""웹앱 v1.2.2 실브라우저 검증용 (로그인 상태 배지·로그인 기록 포함) (정기점검 3종 포함) 임시 지사·차량 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v122.py create      # 임시 지사 zz_web_branch("남원BP소팀") + 차량 zz_web_vehicle(999호)
    python3 tools/webcheck_v122.py dump        # 오늘 news_views · submissions 문서 확인
    python3 tools/webcheck_v122.py unbind      # 임시 차량/소팀장 바인딩 삭제 (브라우저 재입장 테스트용)
    python3 tools/webcheck_v122.py cleanup     # 임시 지사 + 그 지사의 모든 문서(news_views 포함) 삭제

로그인 정보(임시):
 - 차량 가입/입장: 호출부호 "999호" · 핸드폰 010-0000-0008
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
        # 오늘의 안전 뉴스(system_config/safety_news) 확인 — 실제 운영 문서(읽기만)
        st, news = call("GET", f"{BASE}/system_config/safety_news", token)
        if st == 200:
            items = news.get("fields", {}).get("items", {}).get("arrayValue", {}).get("values", [])
            print("safety_news date:", news.get("fields", {}).get("date", {}).get("stringValue"), "items:", len(items))
        return 0

    if mode == "dump":
        vids = run_query(token, "news_views", "branchId", BRANCH_ID)
        print("news_views of", BRANCH_ID, ":", vids)
        for did in vids:
            st, d = call("GET", f"{BASE}/news_views/{urllib.parse.quote(did, safe='')}", token)
            f = (d or {}).get("fields", {}) if isinstance(d, dict) else {}
            print(" -", did, "| viewCount:", f.get("viewCount"), "| videoIds:", f.get("videoIds"),
                  "| lastViewedAtMs:", f.get("lastViewedAtMs"), "| lastVideoTitle:", f.get("lastVideoTitle"))
        subs = run_query(token, "submissions", "branchId", BRANCH_ID)
        print("submissions of", BRANCH_ID, ":", subs)
        for lid in run_query(token, "vehicle_login_logs", "branchId", BRANCH_ID):
            st, d = call("GET", f"{BASE}/vehicle_login_logs/{urllib.parse.quote(lid, safe='')}", token)
            f = (d or {}).get("fields", {}) if isinstance(d, dict) else {}
            print(" login_log", lid, f.get("vehicleId", {}).get("stringValue"), f.get("action", {}).get("stringValue"), f.get("platform", {}).get("stringValue"), f.get("atMs", {}).get("integerValue"))
        for vid in run_query(token, "vehicles", "branchId", BRANCH_ID):
            st, d = call("GET", f"{BASE}/vehicles/{vid}", token)
            f = (d or {}).get("fields", {}) if isinstance(d, dict) else {}
            print(" vehicle", vid, "registered=", f.get("registered"), "isLoggedIn=", f.get("isLoggedIn"), "joinedAtMs=", f.get("joinedAtMs"), "lastLoginAtMs=", f.get("lastLoginAtMs"), "lastLogoutAtMs=", f.get("lastLogoutAtMs"), "linkedUid=", f.get("linkedUid"))
        mc = run_query(token, "monthly_inspections", "branchId", BRANCH_ID)
        print("monthly_inspections of", BRANCH_ID, ":", mc)
        for did in mc:
            st, d = call("GET", f"{BASE}/monthly_inspections/{urllib.parse.quote(did, safe='')}", token)
            f = (d or {}).get("fields", {}) if isinstance(d, dict) else {}
            photos = f.get("photos", {}).get("arrayValue", {}).get("values", [])
            print(" -", did, "| type:", f.get("type"), "| month:", f.get("month"), "| quarter:", f.get("quarter"),
                  "| date:", f.get("date"), "| hasIssue:", f.get("hasIssue"), "| photos:", len(photos),
                  "| photoLens:", [len(p.get("stringValue", "")) for p in photos],
                  "| versionDate:", f.get("versionDate"), "| blackboxType:", f.get("blackboxType"),
                  "| notes:", f.get("notes"), "| items:", json.dumps({k: v.get("stringValue") for k, v in f.get("items", {}).get("mapValue", {}).get("fields", {}).items()}, ensure_ascii=False))
        return 0

    if mode == "branches":
        st, res = call("GET", f"{BASE}/branches?pageSize=50", token)
        docs = (res or {}).get("documents", []) if isinstance(res, dict) else []
        for d in docs:
            name = d.get("name", "").rsplit("/", 1)[-1]
            f = d.get("fields", {})
            print("branch", name, "| name:", f.get("name", {}).get("stringValue"), "| active:", f.get("active", {}).get("booleanValue"), "| approval:", f.get("approvalStatus", {}).get("stringValue"))
        return 0

    if mode == "unbind":
        for uid in run_query(token, "bindings", "vehicleId", VEHICLE_ID):
            st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
            print(f"delete bindings/{uid} (vehicle):", st)
        for uid in run_query(token, "bindings", "branchId", BRANCH_ID):
            st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
            print(f"delete bindings/{uid} (branch):", st)
        return 0

    if mode == "cleanup":
        for coll, field in (("submissions", "branchId"), ("daily_schedules", "branchId"),
                            ("push_receipts", "branchId"), ("news_views", "branchId"),
                            ("monthly_inspections", "branchId"), ("vehicle_login_logs", "branchId"), ("vehicles", "branchId")):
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
        return 0

    print("usage: create | dump | unbind | cleanup | branches")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
