#!/usr/bin/env python3
"""v1.2.5 안전 문구 최대 7개 확장 — firestore.rules 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

v1.2.5 변경: daily_schedules · submissions 의 safetyMessages 개수 상한 5 → 7.
  - 7개: 허용(ALLOW) · 8개: 거부(DENY) 를 실제 Firebase 클라이언트(익명 인증 idToken) 자격으로 측정합니다.

    python3 tools/probe_message_limit_rules.py

임시 지사(zz_msgprobe) · 차량 · 소팀장/차량 바인딩을 만들고 Firestore REST 로 create 를 호출해
허용/거부를 측정한 뒤, 만든 임시 문서를 모두 삭제합니다.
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
API_KEY = "AIzaSyBwt6PnQTWMQ3F5Ra5Qc1vid7yyCV89Dws"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH = "zz_msgprobe"
MGR_PHONE, MGR_NAME = "01000000016", "문구프로브소팀장"
VEH, VEH_PHONE, VEH_CALL = "zz_msgprobe_vehicle", "01000000017", "995호"
DATE = "2027-01-02"  # 규칙 검증용 미래 날짜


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


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": v}
def i(v): return {"integerValue": str(int(v))}
def nullv(): return {"nullValue": None}
def arr(vals): return {"arrayValue": {"values": vals}}
def ts(): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}


def admin_put(token, coll, doc_id, fields):
    st, res = http("PATCH", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})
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
    except Exception:  # noqa: BLE001
        pass


def schedule_fields(branch, date, time_str, messages):
    return {
        "branchId": s(branch), "date": s(date), "time": s(time_str), "mode": s("manual"),
        "safetyMessages": arr([s(m) for m in messages]),
        "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(0),
        "status": s("scheduled"), "sentAt": nullv(), "sentCount": nullv(),
        "createdAt": ts(), "updatedAt": ts(),
    }


def submission_fields(branch, veh, veh_call, date, messages):
    n = len(messages)
    return {
        "branchId": s(branch), "vehicleId": s(veh), "callsign": s(veh_call), "date": s(date),
        "scheduledTime": s("09:00"), "scheduleId": s(f"{branch}_{date}"),
        "safetyMessages": arr([s(m) for m in messages]),
        "checkedMessageIndices": arr([i(k) for k in range(n)]),
        "checkedItemIds": arr([s("t1")]), "checkedItems": arr([s("점검 항목")]),
        "safetyMessageChecked": b(True), "confirmText": s("확인완료"),
        "submittedAt": i(int(time.time() * 1000)), "weather": s("맑음"), "workerName": s("프로브근무자"),
        "memo": s(""),
    }


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    results = []
    created_docs = []

    def record(name, status, expect_allow):
        ok = (status == 200) if expect_allow else (status == 403)
        results.append((name, status, ok))
        print(f"[{'PASS' if ok else 'FAIL'}] {name} → HTTP {status} (기대 {'ALLOW' if expect_allow else 'DENY'})")

    msgs7 = [f"안전 문구 {k + 1} — 교차로 운전수칙 · 도로교통법규 · 제한속도 준수" for k in range(7)]
    msgs8 = msgs7 + ["8번째 문구"]

    try:
        print("setup branch:", admin_put(token, "branches", BRANCH, {
            "name": s("문구프로브BP소팀"), "managerTitle": s(MGR_NAME), "managerName": s(MGR_NAME),
            "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }))
        print("setup vehicle:", admin_put(token, "vehicles", VEH, {
            "branchId": s(BRANCH), "callsign": s(VEH_CALL), "area": s("프로브"), "phone": s(VEH_PHONE),
            "active": b(True), "registered": b(True), "createdAt": ts(),
        }))

        uid_mgr, tok_mgr = anon_signup()
        st, res = http("PATCH", f"{BASE}/bindings/{uid_mgr}", tok_mgr, {"fields": {
            "role": s("branch_manager"), "name": s(MGR_NAME), "phone": s(MGR_PHONE),
            "branchId": s(BRANCH), "vehicleId": nullv(), "pinHash": nullv(), "createdAt": ts(),
        }})
        print("bind manager:", st)
        if st != 200:
            print(res); return 1

        uid_veh, tok_veh = anon_signup()
        st, res = http("PATCH", f"{BASE}/bindings/{uid_veh}", tok_veh, {"fields": {
            "role": s("vehicle"), "name": s(VEH_CALL), "phone": s(VEH_PHONE),
            "branchId": s(BRANCH), "vehicleId": s(VEH), "pinHash": nullv(), "createdAt": ts(),
        }})
        print("bind vehicle:", st)
        if st != 200:
            print(res); return 1

        def create_schedule(tok, doc_id, time_str, messages):
            st, _ = http("PATCH", f"{BASE}/daily_schedules/{urllib.parse.quote(doc_id, safe='')}", tok,
                         {"fields": schedule_fields(BRANCH, DATE, time_str, messages)})
            if st == 200 and doc_id not in created_docs:
                created_docs.append(doc_id)
            return st

        def create_submission(tok, doc_id, messages):
            st, _ = http("PATCH", f"{BASE}/submissions/{urllib.parse.quote(doc_id, safe='')}", tok,
                         {"fields": submission_fields(BRANCH, VEH, VEH_CALL, DATE, messages)})
            if st == 200 and ("submissions", doc_id) not in created_docs:
                created_docs.append(("submissions", doc_id))
            return st

        # 1) 소팀장 예약: 7개 문구 ALLOW
        record("1) 소팀장 예약 · 안전 문구 7개 (허용 기대)", create_schedule(tok_mgr, f"{BRANCH}_{DATE}", "09:00", msgs7), True)
        # 2) 소팀장 예약: 8개 문구 DENY
        record("2) 소팀장 예약 · 안전 문구 8개 (거부 기대)", create_schedule(tok_mgr, f"{BRANCH}_{DATE}_09:00", "09:00", msgs8), False)
        # 3) 차량 제출: 7개 문구·7개 체크 ALLOW
        record("3) 차량 제출 · 안전 문구 7개 체크 (허용 기대)", create_submission(tok_veh, f"{BRANCH}_{DATE}_{VEH}", msgs7), True)
        # 4) 차량 제출: 8개 문구 DENY
        record("4) 차량 제출 · 안전 문구 8개 (거부 기대)", create_submission(tok_veh, f"{BRANCH}_{DATE}_0900_{VEH}", msgs8), False)

    finally:
        for item in list(created_docs):
            try:
                if isinstance(item, tuple):
                    admin_delete(token, item[0], item[1])
                else:
                    admin_delete(token, "daily_schedules", item)
            except Exception:  # noqa: BLE001
                pass
        for coll, doc_id in (("vehicles", VEH), ("branches", BRANCH)):
            try:
                admin_delete(token, coll, doc_id)
            except Exception:  # noqa: BLE001
                pass
        for uid in (locals().get("uid_mgr"), locals().get("uid_veh")):
            if uid:
                try:
                    admin_delete(token, "bindings", uid)
                except Exception:  # noqa: BLE001
                    pass

    passed = sum(1 for _, _, ok in results if ok)
    print(f"결과: {passed}/{len(results)} PASS")
    return 0 if results and passed == len(results) else 1


if __name__ == "__main__":
    sys.exit(main())
