#!/usr/bin/env python3
"""호남안전ON v1.2.18 Firestore 규칙 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

  python3 tools/publish_rules.py && python3 tools/probe_v1218_rules.py

검증 항목 (vehicles.contactPhone · 통화 가능 번호)
  1) 소팀장 — 차량 create + contactPhone(숫자 0으로 시작 8~11자리) ALLOW
  2) 소팀장 — 차량 create + contactPhone 없음(null) ALLOW
  3) 소팀장 — 차량 update contactPhone null / "" / 유효한 번호 ALLOW
  4) 소팀장 — 차량 update contactPhone 하이픈("010-0000-0009") / 문자("abc") / 숫자타입 / 너무 짧음("1234") DENY
  5) 소팀장 — 차량 create 잘못된 phone("12345") DENY (기존 검증 유지)
  6) 차량 본인 — 본인 문서 update 시 contactPhone 변경 DENY (허용 키에 없음) / isLoggedIn 변경 ALLOW

임시 바인딩·차량·지사는 finally 에서 모두 삭제합니다.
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
BRANCH = "zz_p1218_branch"
MGR_PHONE, MGR_NAME = "01000000021", "프로브소팀장"
VEH_PHONE = "01000000022"
VEH_ID = "zz_p1218_vehicle"
CREATED_IDS = [f"zz_p1218_c{i}" for i in range(1, 4)]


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


def vehicle_fields(*, contact_phone=None, include_contact=True, phone="01000000022", callsign="996호", active=True):
    f = {
        "branchId": s(BRANCH), "callsign": s(callsign), "area": s("검증"),
        "phone": s(phone), "active": b(active), "createdAt": ts(), "updatedAt": ts(),
    }
    if include_contact:
        f["contactPhone"] = nullv() if contact_phone is None else (contact_phone if isinstance(contact_phone, dict) else s(contact_phone))
    return f


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    results = []
    uid_mgr = uid_veh = None

    def record(name, status, expect_allow):
        ok = (status == 200) if expect_allow else (status in (400, 403))
        results.append((name, status, ok))
        print(f"[{'PASS' if ok else 'FAIL'}] {name} → HTTP {status} (기대 {'ALLOW' if expect_allow else 'DENY'})")

    try:
        # ---------- 임시 지사 · 차량(문서) · 바인딩 ----------
        admin_put(token, "branches", BRANCH, {
            "name": s("프로브BP소팀"), "managerTitle": s(MGR_NAME), "managerName": s(MGR_NAME),
            "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        })
        admin_put(token, "vehicles", VEH_ID, vehicle_fields(contact_phone="0630000019", callsign="996호"))

        uid_mgr, tok_mgr = anon_signup()
        st, res = http("PATCH", f"{BASE}/bindings/{uid_mgr}", token, {"fields": {
            "role": s("branch_manager"), "name": s(MGR_NAME), "phone": s(MGR_PHONE),
            "branchId": s(BRANCH), "vehicleId": nullv(), "pinHash": nullv(), "createdAt": ts(),
        }})
        print("bind manager (admin):", st)
        if st != 200:
            print(res); return 1

        uid_veh, tok_veh = anon_signup()
        st, res = http("PATCH", f"{BASE}/bindings/{uid_veh}", token, {"fields": {
            "role": s("vehicle"), "name": s("996호"), "phone": s(VEH_PHONE),
            "branchId": s(BRANCH), "vehicleId": s(VEH_ID), "pinHash": nullv(), "createdAt": ts(),
        }})
        print("bind vehicle (admin):", st)
        if st != 200:
            print(res); return 1

        def mgr_create(doc_id, fields):
            st, _ = http("PATCH", f"{BASE}/vehicles/{doc_id}", tok_mgr, {"fields": fields})
            return st

        def mgr_update(doc_id, fields):
            st, _ = http("PATCH", f"{BASE}/vehicles/{doc_id}", tok_mgr, {"fields": fields})
            return st

        # ---------- 1) 소팀장 create + contactPhone 유효 ----------
        record("1-a) 소팀장 · 차량 create + contactPhone '0630000009'(허용 기대)", mgr_create(CREATED_IDS[0], vehicle_fields(contact_phone="0630000009", callsign="991호", phone="01000000031")), True)
        record("1-b) 소팀장 · 차량 create + contactPhone '01000000010'(허용 기대)", mgr_create(CREATED_IDS[1], vehicle_fields(contact_phone="01000000010", callsign="992호", phone="01000000032")), True)

        # ---------- 2) 소팀장 create + contactPhone 없음(null) ----------
        record("2-a) 소팀장 · 차량 create + contactPhone null(허용 기대)", mgr_create(CREATED_IDS[2], vehicle_fields(contact_phone=None, callsign="993호", phone="01000000033")), True)

        # ---------- 3) 소팀장 update contactPhone 허용 값 ----------
        record("3-a) 소팀장 · 차량 update contactPhone null(허용 기대)", mgr_update(CREATED_IDS[0], vehicle_fields(contact_phone=None, callsign="991호", phone="01000000031")), True)
        record("3-b) 소팀장 · 차량 update contactPhone ''(빈 문자열 · 허용 기대)", mgr_update(CREATED_IDS[0], vehicle_fields(contact_phone="", callsign="991호", phone="01000000031")), True)
        record("3-c) 소팀장 · 차량 update contactPhone '0630000009'(허용 기대)", mgr_update(CREATED_IDS[0], vehicle_fields(contact_phone="0630000009", callsign="991호", phone="01000000031")), True)
        record("3-d) 소팀장 · 차량 update contactPhone '021234567'(서울 유선 9자리 · 허용 기대)", mgr_update(CREATED_IDS[0], vehicle_fields(contact_phone="021234567", callsign="991호", phone="01000000031")), True)

        # ---------- 4) 소팀장 update contactPhone 잘못된 값 DENY ----------
        record("4-a) 소팀장 · 차량 update contactPhone '010-0000-0009'(하이픈 · 거부 기대)", mgr_update(CREATED_IDS[0], vehicle_fields(contact_phone="010-0000-0009", callsign="991호", phone="01000000031")), False)
        record("4-b) 소팀장 · 차량 update contactPhone 'abc'(문자 · 거부 기대)", mgr_update(CREATED_IDS[0], vehicle_fields(contact_phone="abc", callsign="991호", phone="01000000031")), False)
        record("4-c) 소팀장 · 차량 update contactPhone 숫자타입 1000000009(거부 기대)", mgr_update(CREATED_IDS[0], vehicle_fields(contact_phone=i(1000000009), callsign="991호", phone="01000000031")), False)
        record("4-d) 소팀장 · 차량 update contactPhone '1234'(너무 짧음 · 거부 기대)", mgr_update(CREATED_IDS[0], vehicle_fields(contact_phone="1234", callsign="991호", phone="01000000031")), False)
        record("4-e) 소팀장 · 차량 create + contactPhone '010-0000-0009'(하이픈 · 거부 기대)", mgr_create("zz_p1218_bad1", vehicle_fields(contact_phone="010-0000-0009", callsign="994호", phone="01000000034")), False)

        # ---------- 5) 기존 phone 검증 유지 ----------
        record("5-a) 소팀장 · 차량 create 잘못된 phone '12345'(거부 기대)", mgr_create("zz_p1218_bad2", vehicle_fields(contact_phone=None, callsign="995호", phone="12345")), False)

        # ---------- 6) 차량 본인 update (updateMask 로 바뀌는 필드만 지정) ----------
        # 6-a: contactPhone 만 바꾸는 요청 → 허용 키 목록(hasOnly)에 없어 거부돼야 함
        st, _ = http("PATCH", f"{BASE}/vehicles/{VEH_ID}?updateMask.fieldPaths=contactPhone&updateMask.fieldPaths=updatedAt", tok_veh, {"fields": {
            "contactPhone": s("0630000029"), "updatedAt": ts(),
        }})
        record("6-a) 차량 본인 · 본인 문서 contactPhone 변경(거부 기대 — 허용 키 아님)", st, False)
        # 6-b: isLoggedIn 만 바꾸는 요청 → 허용 키(차량 본인 가입·로그인 상태 필드) 중 하나 → 허용돼야 함
        st, _ = http("PATCH", f"{BASE}/vehicles/{VEH_ID}?updateMask.fieldPaths=isLoggedIn&updateMask.fieldPaths=updatedAt", tok_veh, {"fields": {
            "isLoggedIn": b(True), "updatedAt": ts(),
        }})
        record("6-b) 차량 본인 · isLoggedIn 변경(허용 기대)", st, True)
        st, got_veh = http("GET", f"{BASE}/vehicles/{VEH_ID}", token)
        vf = got_veh.get("fields", {}) if st == 200 else {}
        vcp = vf.get("contactPhone", {}).get("stringValue")
        vlog = vf.get("isLoggedIn", {}).get("booleanValue")
        print("   → VEH_ID contactPhone =", vcp, "· isLoggedIn =", vlog, "(기대 0630000019 / True)")
        ok_veh = (st == 200 and vcp == "0630000019" and vlog is True)
        results.append(("6-c) 차량 본인 update 후 상태(contactPhone 유지 · isLoggedIn True)", st, ok_veh))
        print(f"[{'PASS' if ok_veh else 'FAIL'}] 6-c) 차량 본인 update 후 상태(contactPhone 유지 · isLoggedIn True)")

        # 저장 상태 재확인 — 4-a~4-d 가 거부돼 contactPhone 은 '021234567' 유지돼야 함
        st, got = http("GET", f"{BASE}/vehicles/{CREATED_IDS[0]}", token)
        cp = got.get("fields", {}).get("contactPhone", {})
        print("   → zz_p1218_c1.contactPhone =", cp.get("stringValue"), "(기대 '021234567')")
        if st == 200 and cp.get("stringValue") == "021234567":
            results.append(("7) 저장 상태 유지(contactPhone = 021234567)", st, True))
            print("[PASS] 7) 거부된 update 후 저장 상태 유지(contactPhone = 021234567)")
        else:
            results.append(("7) 저장 상태 유지", st, False))
            print("[FAIL] 7) 저장 상태 확인 실패:", st, cp)

    finally:
        for doc_id in CREATED_IDS + [VEH_ID, "zz_p1218_bad1", "zz_p1218_bad2"]:
            try: admin_delete(token, "vehicles", doc_id)
            except Exception: pass
        for uid in (uid_mgr, uid_veh):
            if uid:
                try: admin_delete(token, "bindings", uid)
                except Exception: pass
        try: admin_delete(token, "branches", BRANCH)
        except Exception: pass
        print("cleanup done")

    passed = sum(1 for _, _, ok in results if ok)
    print(f"결과: {passed}/{len(results)} PASS")
    return 0 if results and passed == len(results) else 1


if __name__ == "__main__":
    raise SystemExit(main())
