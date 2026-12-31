#!/usr/bin/env python3
"""v1.2.2 차량 로그인 기록(vehicle_login_logs) · 차량 본인 로그인 상태 필드 규칙 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

임시 지사(zz_probe_branch) · 차량 2대(zz_probe_vehicle / zz_probe_vehicle2) · 소팀장 바인딩을 만들고
실제 Firebase 클라이언트(익명 인증 idToken) 자격으로 Firestore REST 를 호출해 허용/거부를 측정한 뒤,
만든 임시 문서를 모두 삭제합니다.

    python3 tools/probe_vehicle_login_rules.py

측정 항목:
  1) 차량 본인 로그인 기록 생성(login/web)                               → ALLOW
  2) 차량 본인 로그아웃 기록 생성(logout/android)                        → ALLOW
  3) 차량이 다른 차량 vehicleId 로 로그인 기록 생성                      → DENY
  4) 차량이 다른 지사 branchId 로 로그인 기록 생성                       → DENY
  5) 차량이 action='hack' 으로 생성                                     → DENY
  6) 차량이 자기 로그인 기록 수정                                        → DENY
  7) 차량이 자기 로그인 기록 삭제                                        → DENY
  8) 차량이 로그인 기록 목록 조회                                        → DENY
  9) 차량 본인 문서 isLoggedIn/lastLoginAtMs/joinedAtMs/linkedUid 수정   → ALLOW
 10) 차량 본인 문서 phone(허용 외 필드) 수정                             → DENY
 11) 소팀장(자기 지사) 로그인 기록 목록 조회                             → ALLOW
 12) 소팀장 다른 지사 로그인 기록 목록 조회                              → DENY
 13) 소팀장이 로그인 기록 생성                                          → DENY
"""
from __future__ import annotations

import json
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request

PROJECT = "honam-safety-on"
API_KEY = "AIzaSyBwt6PnQTWMQ3F5Ra5Qc1vid7yyCV89Dws"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH = "zz_probe_branch"
OTHER_BRANCH = "zz_probe_other"
MGR_PHONE = "01000000002"
MGR_NAME = "프로브소팀장"
VEH1, VEH1_PHONE, VEH1_CALL = "zz_probe_vehicle", "01000000003", "998호"
VEH2, VEH2_PHONE, VEH2_CALL = "zz_probe_vehicle2", "01000000004", "997호"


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
def ts(): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}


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


def log_fields(branch, vehicle, call, action="login", platform="web", at_ms=None):
    return {
        "branchId": s(branch), "vehicleId": s(vehicle), "callsign": s(call),
        "action": s(action), "platform": s(platform), "atMs": i(at_ms or int(time.time() * 1000)),
    }


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    results = []
    created_logs = []

    def record(name, status, expect_allow):
        ok = (status == 200) if expect_allow else (status == 403)
        results.append((name, status, ok))
        print(f"[{'PASS' if ok else 'FAIL'}] {name} → HTTP {status} (기대 {'ALLOW' if expect_allow else 'DENY'})")

    uid1 = uid_mgr = None
    try:
        print("setup branch:", admin_put(token, "branches", BRANCH, {
            "name": s("프로브BP소팀"), "managerTitle": s(MGR_NAME), "managerName": s(MGR_NAME),
            "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }))
        print("setup other branch:", admin_put(token, "branches", OTHER_BRANCH, {
            "name": s("다른프로브BP소팀"), "managerTitle": s("다른프로브소팀장"), "managerName": s("다른프로브소팀장"),
            "managerPhone": s("01000000005"), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }))
        for vid, phone, call in ((VEH1, VEH1_PHONE, VEH1_CALL), (VEH2, VEH2_PHONE, VEH2_CALL)):
            print(f"setup vehicle {vid}:", admin_put(token, "vehicles", vid, {
                "branchId": s(BRANCH), "callsign": s(call), "area": s("프로브"), "phone": s(phone),
                "active": b(True), "registered": b(False), "createdAt": ts(),
            }))

        uid1, tok1 = anon_signup()
        st, res = http("PATCH", f"{BASE}/bindings/{uid1}", tok1, {"fields": {
            "role": s("vehicle"), "name": s(VEH1_CALL), "phone": s(VEH1_PHONE),
            "branchId": s(BRANCH), "vehicleId": s(VEH1), "pinHash": nullv(), "createdAt": ts(),
        }})
        print("bind vehicle1:", st)
        if st != 200:
            print(res)
            return 1

        uid_mgr, tok_mgr = anon_signup()
        st, res = http("PATCH", f"{BASE}/bindings/{uid_mgr}", tok_mgr, {"fields": {
            "role": s("branch_manager"), "name": s(MGR_NAME), "phone": s(MGR_PHONE),
            "branchId": s(BRANCH), "vehicleId": nullv(), "pinHash": nullv(), "createdAt": ts(),
        }})
        print("bind manager:", st)
        if st != 200:
            print(res)
            return 1

        # 1) 자기 로그인 기록 생성 → ALLOW
        st, res = http("POST", f"{BASE}/vehicle_login_logs", tok1, {"fields": log_fields(BRANCH, VEH1, VEH1_CALL, "login", "web")})
        record("1) 차량 본인 로그인 기록 생성(login/web)", st, True)
        if st == 200:
            created_logs.append(res.get("name", "").rsplit("/", 1)[-1])

        # 2) 자기 로그아웃 기록 생성 → ALLOW
        st, res = http("POST", f"{BASE}/vehicle_login_logs", tok1, {"fields": log_fields(BRANCH, VEH1, VEH1_CALL, "logout", "android")})
        record("2) 차량 본인 로그아웃 기록 생성(logout/android)", st, True)
        if st == 200:
            created_logs.append(res.get("name", "").rsplit("/", 1)[-1])

        # 3) 다른 차량 vehicleId → DENY
        st, _ = http("POST", f"{BASE}/vehicle_login_logs", tok1, {"fields": log_fields(BRANCH, VEH2, VEH2_CALL, "login", "web")})
        record("3) 다른 차량 vehicleId 로 생성(거부 기대)", st, False)

        # 4) 다른 지사 branchId → DENY
        st, _ = http("POST", f"{BASE}/vehicle_login_logs", tok1, {"fields": log_fields(OTHER_BRANCH, VEH1, VEH1_CALL, "login", "web")})
        record("4) 다른 지사 branchId 로 생성(거부 기대)", st, False)

        # 5) 잘못된 action → DENY
        st, _ = http("POST", f"{BASE}/vehicle_login_logs", tok1, {"fields": log_fields(BRANCH, VEH1, VEH1_CALL, "hack", "web")})
        record("5) action='hack' 생성(거부 기대)", st, False)

        own_log = created_logs[0] if created_logs else "zz_probe_missing"
        # 6) 자기 로그인 기록 수정 → DENY
        st, _ = http("PATCH", f"{BASE}/vehicle_login_logs/{urllib.parse.quote(own_log, safe='')}", tok1, {"fields": log_fields(BRANCH, VEH1, VEH1_CALL, "login", "web")})
        record("6) 차량 본인 로그인 기록 수정(거부 기대)", st, False)

        # 7) 자기 로그인 기록 삭제 → DENY
        st, _ = http("DELETE", f"{BASE}/vehicle_login_logs/{urllib.parse.quote(own_log, safe='')}", tok1)
        record("7) 차량 본인 로그인 기록 삭제(거부 기대)", st, False)

        # 8) 차량이 로그인 기록 목록 조회 → DENY
        q_logs = {"structuredQuery": {"from": [{"collectionId": "vehicle_login_logs"}], "where": {"compositeFilter": {"op": "AND", "filters": [
            {"fieldFilter": {"field": {"fieldPath": "branchId"}, "op": "EQUAL", "value": s(BRANCH)}},
            {"fieldFilter": {"field": {"fieldPath": "vehicleId"}, "op": "EQUAL", "value": s(VEH1)}},
        ]}}}}
        st, _ = http("POST", f"{BASE}:runQuery", tok1, q_logs)
        record("8) 차량이 로그인 기록 목록 조회(거부 기대)", st, False)

        # 9) 차량 본인 문서 로그인 상태 필드 수정 → ALLOW (updateMask 로 일부 필드만)
        now_ms = int(time.time() * 1000)
        mask = "&".join(f"updateMask.fieldPaths={f}" for f in ["registered", "registeredAt", "joinedAtMs", "linkedUid", "isLoggedIn", "lastLoginAtMs"])
        st, _ = http("PATCH", f"{BASE}/vehicles/{VEH1}?{mask}", tok1, {"fields": {
            "registered": b(True), "registeredAt": i(now_ms), "joinedAtMs": i(now_ms),
            "linkedUid": s(uid1), "isLoggedIn": b(True), "lastLoginAtMs": i(now_ms),
        }})
        record("9) 차량 본인 문서 로그인 상태 필드 수정", st, True)

        # 10) 허용 외 필드(phone) 수정 → DENY
        st, _ = http("PATCH", f"{BASE}/vehicles/{VEH1}?updateMask.fieldPaths=phone", tok1, {"fields": {"phone": s("01099999999")}})
        record("10) 차량 본인 문서 phone 수정(거부 기대)", st, False)

        # 11) 소팀장 자기 지사 로그인 기록 목록 조회 → ALLOW
        st, res = http("POST", f"{BASE}:runQuery", tok_mgr, q_logs)
        ids = [((r or {}).get("document") or {}).get("name", "").rsplit("/", 1)[-1] for r in res] if isinstance(res, list) else []
        ok11 = st == 200 and own_log in ids
        results.append(("11) 소팀장 자기 지사 로그인 기록 목록 조회", st, ok11))
        print(f"[{'PASS' if ok11 else 'FAIL'}] 11) 소팀장 자기 지사 로그인 기록 목록 조회 → HTTP {st} ids={ids}")

        # 12) 소팀장 다른 지사 로그인 기록 목록 조회 → DENY
        q_other = {"structuredQuery": {"from": [{"collectionId": "vehicle_login_logs"}], "where": {"compositeFilter": {"op": "AND", "filters": [
            {"fieldFilter": {"field": {"fieldPath": "branchId"}, "op": "EQUAL", "value": s(OTHER_BRANCH)}},
            {"fieldFilter": {"field": {"fieldPath": "vehicleId"}, "op": "EQUAL", "value": s(VEH1)}},
        ]}}}}
        st, _ = http("POST", f"{BASE}:runQuery", tok_mgr, q_other)
        record("12) 소팀장 다른 지사 로그인 기록 목록 조회(거부 기대)", st, False)

        # 13) 소팀장이 로그인 기록 생성 → DENY
        st, _ = http("POST", f"{BASE}/vehicle_login_logs", tok_mgr, {"fields": log_fields(BRANCH, VEH1, VEH1_CALL, "login", "web")})
        record("13) 소팀장이 로그인 기록 생성(거부 기대)", st, False)

    finally:
        # cleanup
        for lid in created_logs:
            admin_delete(token, "vehicle_login_logs", lid)
        # any leftover logs of probe branch
        st, res = http("POST", f"{BASE}:runQuery", token, {"structuredQuery": {"from": [{"collectionId": "vehicle_login_logs"}], "where": {"fieldFilter": {"field": {"fieldPath": "branchId"}, "op": "EQUAL", "value": s(BRANCH)}}}})
        if isinstance(res, list):
            for row in res:
                d = (row or {}).get("document")
                if d:
                    admin_delete(token, "vehicle_login_logs", d["name"].rsplit("/", 1)[-1])
        for vid in (VEH1, VEH2):
            print("cleanup vehicle", vid, admin_delete(token, "vehicles", vid))
        print("cleanup branches", admin_delete(token, "branches", BRANCH), admin_delete(token, "branches", OTHER_BRANCH))
        for uid in (uid1, uid_mgr):
            if uid:
                print("cleanup binding", admin_delete(token, "bindings", uid))

    failed = [r for r in results if not r[2]]
    print(f"\nTOTAL {len(results)} · PASS {len(results) - len(failed)} · FAIL {len(failed)}")
    return 0 if not failed else 1


if __name__ == "__main__":
    raise SystemExit(main())
