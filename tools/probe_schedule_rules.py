#!/usr/bin/env python3
"""daily_schedules 규칙 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

임시 지사(zz_probe_branch) · 임시 소팀장 바인딩 · 임시 차량 바인딩을 만들고
실제 Firebase 클라이언트(익명 인증 idToken) 자격으로 Firestore REST 를 호출해
daily_schedules 규칙의 허용/거부를 측정한 뒤, 만든 임시 문서를 모두 삭제합니다.

    python3 tools/probe_schedule_rules.py

출력: 각 테스트 이름 · HTTP 상태 · 결과(ALLOW/DENY) · 기대값.
"""
from __future__ import annotations

import json
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import date, timedelta

PROJECT = "honam-safety-on"
API_KEY = "AIzaSyBwt6PnQTWMQ3F5Ra5Qc1vid7yyCV89Dws"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
DOC_ROOT = f"projects/{PROJECT}/databases/(default)/documents"
BRANCH_ID = "zz_probe_branch"
OTHER_BRANCH = "zz_probe_other"
VEHICLE_ID = "zz_probe_vehicle"
VEHICLE_PHONE = "01000000002"
MANAGER_PHONE = "01000000001"


def http(method, url, token=None, body=None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(url, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=40) as r:
            raw = r.read().decode("utf-8") or "{}"
            return r.status, json.loads(raw)
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", "ignore")
        try:
            return e.code, json.loads(raw)
        except Exception:
            return e.code, {"raw": raw[:300]}


def s(v):
    return {"stringValue": v}


def b(v):
    return {"booleanValue": v}


def ts():
    return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}


def schedule_fields(branch, d, hhmm, status="scheduled", messages=None):
    return {
        "branchId": s(branch), "date": s(d), "time": s(hhmm), "mode": s("manual"),
        "rangeStart": {"nullValue": None}, "rangeEnd": {"nullValue": None},
        "safetyMessages": {"arrayValue": {"values": [s(m) for m in (messages or ["테스트 안전 문구"])]}},
        "repeatIntervalMinutes": {"integerValue": "5"}, "maxRepeatCount": {"integerValue": "6"},
        "repeatCount": {"integerValue": "0"}, "status": s(status),
        "sentAt": {"nullValue": None}, "sentCount": {"nullValue": None},
        "createdAt": ts(), "updatedAt": ts(),
    }


def doc_name(coll, doc_id):
    return f"{DOC_ROOT}/{coll}/{doc_id}"


def admin_put(token, coll, doc_id, fields):
    st, _ = http("PATCH", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})
    return st


def admin_delete(token, coll, doc_id):
    st, _ = http("DELETE", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token)
    return st


def anon_signup():
    st, j = http("POST", f"https://identitytoolkit.googleapis.com/v1/accounts:signUp?key={API_KEY}", None, {"returnSecureToken": True})
    if st != 200:
        raise SystemExit(f"익명 가입 실패: {st} {j}")
    return j["localId"], j["idToken"]


def anon_delete(id_tok):
    try:
        http("POST", f"https://identitytoolkit.googleapis.com/v1/accounts:delete?key={API_KEY}", None, {"idToken": id_tok})
    except Exception:
        pass


def client_get(id_tok, coll, doc_id):
    return http("GET", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", id_tok)


def client_commit(id_tok, writes):
    return http("POST", f"{BASE}:commit", id_tok, {"writes": writes})


def update_write(coll, doc_id, fields, exists_check=None):
    w = {"update": {"name": doc_name(coll, doc_id), "fields": fields}}
    if exists_check is not None:
        w["currentDocument"] = {"exists": exists_check}
    return w


def delete_write(coll, doc_id):
    return {"delete": doc_name(coll, doc_id)}


def run_query(id_tok, collection, field_filters):
    filters = [{"fieldFilter": {"field": {"fieldPath": f}, "op": "EQUAL", "value": s(v)}} for f, v in field_filters]
    structured = {
        "from": [{"collectionId": collection}],
        "where": filters[0] if len(filters) == 1 else {"compositeFilter": {"op": "AND", "filters": filters}},
    }
    return http("POST", f"{BASE}:runQuery", id_tok, {"structuredQuery": structured})


def classify(st, j):
    if st == 200:
        return "ALLOW(200)"
    if st == 404:
        return "NOT_FOUND(404)"
    if st == 403:
        msg = ""
        if isinstance(j, dict):
            msg = (j.get("error", {}) or {}).get("status", "") or j.get("raw", "")[:40]
        return f"DENY(403 {msg})"
    return f"HTTP {st}"


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    today = date.today()
    d1 = (today + timedelta(days=1)).isoformat()
    d2 = (today + timedelta(days=2)).isoformat()
    d3 = (today + timedelta(days=3)).isoformat()
    d4 = (today + timedelta(days=4)).isoformat()
    results = []

    def rec(name, st, j, expect):
        got = classify(st, j)
        ok = ("PASS" if any(x in got for x in expect.split("|")) else "FAIL") if expect else ""
        results.append((name, got, expect, ok))
        print(f"{name:46s} | {got:28s} | expect {expect or '-':16s} | {ok}")

    # ---------- 임시 데이터 생성 (Admin) ----------
    st = admin_put(token, "branches", BRANCH_ID, {
        "name": s("프로브BP소팀"), "managerTitle": s("프로브소팀장"), "managerName": s("프로브소팀장"),
        "managerPhone": s(MANAGER_PHONE), "managerActive": b(True), "active": b(True),
        "approvalStatus": s("APPROVED"), "createdAt": ts(),
    })
    print("temp branch:", st)
    st = admin_put(token, "vehicles", VEHICLE_ID, {
        "branchId": s(BRANCH_ID), "callsign": s("998호"), "area": s("프로브"), "phone": s(VEHICLE_PHONE),
        "active": b(True), "registered": b(False), "createdAt": ts(),
    })
    print("temp vehicle:", st)

    legacy_id = f"{BRANCH_ID}_{d1}"
    legacy_id3 = f"{BRANCH_ID}_{d3}"
    slot_id3 = f"{BRANCH_ID}_{d3}_20:00"
    sent_id4 = f"{BRANCH_ID}_{d4}"
    other_id = f"{OTHER_BRANCH}_{d1}"
    print("admin create legacy(d1):", admin_put(token, "daily_schedules", legacy_id, schedule_fields(BRANCH_ID, d1, "04:30")))
    print("admin create sent(d4):", admin_put(token, "daily_schedules", sent_id4, schedule_fields(BRANCH_ID, d4, "04:30", status="sent")))
    print("admin create other-branch(d1):", admin_put(token, "daily_schedules", other_id, schedule_fields(OTHER_BRANCH, d1, "04:30")))

    uid_m, tok_m = anon_signup()
    uid_v, tok_v = anon_signup()
    st = admin_put(token, "bindings", uid_m, {
        "role": s("branch_manager"), "name": s("프로브소팀장"), "phone": s(MANAGER_PHONE),
        "branchId": s(BRANCH_ID), "createdAt": ts(),
    })
    print("binding(manager):", st)
    st = admin_put(token, "bindings", uid_v, {
        "role": s("vehicle"), "name": s("998호"), "phone": s(VEHICLE_PHONE),
        "branchId": s(BRANCH_ID), "vehicleId": s(VEHICLE_ID), "createdAt": ts(),
    })
    print("binding(vehicle):", st)

    try:
        # ---------- 소팀장 테스트 ----------
        st, j = client_get(tok_m, "daily_schedules", legacy_id)
        rec("M1 manager get existing legacy doc", st, j, "ALLOW")

        missing_id = f"{BRANCH_ID}_{d2}"
        st, j = client_get(tok_m, "daily_schedules", missing_id)
        rec("M2 manager get MISSING doc", st, j, "NOT_FOUND")

        st, j = run_query(tok_m, "daily_schedules", [("branchId", BRANCH_ID)])
        rec("M3 manager list where branchId==", st, j, "ALLOW")

        st, j = run_query(tok_m, "daily_schedules", [("branchId", BRANCH_ID), ("date", d1)])
        rec("M3b manager list branchId== & date==", st, j, "ALLOW")

        st, j = client_commit(tok_m, [update_write("daily_schedules", legacy_id3, schedule_fields(BRANCH_ID, d3, "12:00"), False)])
        rec("M4 manager create legacy id", st, j, "ALLOW")

        st, j = client_commit(tok_m, [update_write("daily_schedules", slot_id3, schedule_fields(BRANCH_ID, d3, "20:00"), False)])
        rec("M5 manager create slot id (date_time)", st, j, "ALLOW")

        st, j = client_commit(tok_m, [update_write("daily_schedules", legacy_id3, schedule_fields(BRANCH_ID, d3, "12:00", messages=["수정 문구"]), True)])
        rec("M6 manager update scheduled legacy", st, j, "ALLOW")

        forged_id = f"{BRANCH_ID}_not-a-date"
        st, j = client_commit(tok_m, [update_write("daily_schedules", forged_id, schedule_fields(BRANCH_ID, d3, "13:00"), False)])
        rec("M7 manager create forged id", st, j, "DENY")

        st, j = client_commit(tok_m, [delete_write("daily_schedules", legacy_id3)])
        rec("M8 manager delete scheduled legacy", st, j, "ALLOW")

        st, j = client_commit(tok_m, [delete_write("daily_schedules", slot_id3)])
        rec("M8b manager delete scheduled slot (if exists)", st, j, "ALLOW|NOT_FOUND")

        st, j = client_commit(tok_m, [delete_write("daily_schedules", sent_id4)])
        rec("M9 manager delete SENT doc (must deny)", st, j, "DENY")

        st, j = client_commit(tok_m, [update_write("daily_schedules", sent_id4, schedule_fields(BRANCH_ID, d4, "05:00"), True)])
        rec("M10 manager update SENT doc (must deny)", st, j, "DENY")

        st, j = client_get(tok_m, "daily_schedules", other_id)
        rec("M11 manager get other branch doc (deny)", st, j, "DENY")

        st, j = http("POST", f"{BASE}:runQuery", tok_m, {"structuredQuery": {"from": [{"collectionId": "safety_templates"}]}})
        rec("M12 manager list safety_templates", st, j, "ALLOW")

        # ---------- 차량 테스트 ----------
        st, j = client_get(tok_v, "daily_schedules", legacy_id)
        rec("V1 vehicle get existing legacy doc", st, j, "ALLOW")

        st, j = run_query(tok_v, "daily_schedules", [("branchId", BRANCH_ID), ("date", d1)])
        rec("V2 vehicle list branchId== & date==", st, j, "ALLOW")

        st, j = client_get(tok_v, "daily_schedules", missing_id)
        rec("V3 vehicle get missing doc", st, j, "NOT_FOUND")
    finally:
        # ---------- 정리 (Admin) ----------
        for coll, did in (
            ("daily_schedules", legacy_id), ("daily_schedules", legacy_id3), ("daily_schedules", slot_id3),
            ("daily_schedules", sent_id4), ("daily_schedules", other_id), ("daily_schedules", f"{BRANCH_ID}_not-a-date"),
            ("bindings", uid_m), ("bindings", uid_v), ("vehicles", VEHICLE_ID), ("branches", BRANCH_ID),
        ):
            admin_delete(token, coll, did)
        anon_delete(tok_m)
        anon_delete(tok_v)
        print("cleanup done")

    return 0


if __name__ == "__main__":
    sys.exit(main())
