#!/usr/bin/env python3
"""v1.2.4 daily_schedules delete 규칙 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

v1.2.4 변경: 소팀장(자기 지사)·본부·마스터는 발송 완료(status=sent)·놓침 포함 모든 상태의 예약 삭제 허용.
  - 타 지사 소팀장 · 차량은 그대로 403.

    python3 tools/probe_schedule_delete_rules.py

임시 지사(zz_delprobe) · 다른 지사(zz_delprobe_other) · 차량 · 소팀장/본부 바인딩을 만들고
실제 Firebase 클라이언트(익명 인증 idToken) 자격으로 Firestore REST DELETE 를 호출해 허용/거부를 측정한 뒤,
만든 임시 문서를 모두 삭제합니다.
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
BRANCH = "zz_delprobe"
OTHER_BRANCH = "zz_delprobe_other"
MGR_PHONE, MGR_NAME = "01000000012", "삭제프로브소팀장"
OTHER_MGR_PHONE, OTHER_MGR_NAME = "01000000013", "다른삭제프로브소팀장"
HQ_PHONE, HQ_NAME = "01000000014", "삭제프로브본부"
VEH, VEH_PHONE, VEH_CALL = "zz_delprobe_vehicle", "01000000015", "996호"
DATE = datetime.now(ZoneInfo("Asia/Seoul")).strftime("%Y-%m-%d")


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


def schedule_fields(branch, date, time_str, status):
    return {
        "branchId": s(branch), "date": s(date), "time": s(time_str), "mode": s("manual"),
        "safetyMessages": arr([s("교차로 운전수칙 준수")]),
        "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(0),
        "status": s(status), "sentAt": nullv(), "sentCount": nullv(),
        "createdAt": ts(), "updatedAt": ts(),
    }


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    results = []
    created_docs = []

    def record(name, status, expect_allow):
        ok = (status == 200) if expect_allow else (status == 403)
        results.append((name, status, ok))
        print(f"[{'PASS' if ok else 'FAIL'}] {name} → HTTP {status} (기대 {'ALLOW' if expect_allow else 'DENY'})")

    def seed(doc_id, branch, time_str, status):
        # 규칙/권한과 무관하게 Admin SDK(액세스 토큰)로 시드
        admin_put(token, "daily_schedules", doc_id, schedule_fields(branch, DATE, time_str, status))
        created_docs.append(doc_id)

    try:
        # ---------- 임시 지사·차량·본부 준비 ----------
        print("setup branch:", admin_put(token, "branches", BRANCH, {
            "name": s("삭제프로브BP소팀"), "managerTitle": s(MGR_NAME), "managerName": s(MGR_NAME),
            "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }))
        print("setup other branch:", admin_put(token, "branches", OTHER_BRANCH, {
            "name": s("다른삭제프로브BP소팀"), "managerTitle": s(OTHER_MGR_NAME), "managerName": s(OTHER_MGR_NAME),
            "managerPhone": s(OTHER_MGR_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }))
        print("setup hq:", admin_put(token, "hq_admins", HQ_PHONE, {
            "name": s(HQ_NAME), "approvalStatus": s("APPROVED"), "phone": s(HQ_PHONE), "createdAt": ts(),
        }))
        print("setup vehicle:", admin_put(token, "vehicles", VEH, {
            "branchId": s(BRANCH), "callsign": s(VEH_CALL), "area": s("프로브"), "phone": s(VEH_PHONE),
            "active": b(True), "registered": b(True), "createdAt": ts(),
        }))

        # ---------- 익명 로그인 + 바인딩 ----------
        uid_mgr, tok_mgr = anon_signup()
        st, res = http("PATCH", f"{BASE}/bindings/{uid_mgr}", tok_mgr, {"fields": {
            "role": s("branch_manager"), "name": s(MGR_NAME), "phone": s(MGR_PHONE),
            "branchId": s(BRANCH), "vehicleId": nullv(), "pinHash": nullv(), "createdAt": ts(),
        }})
        print("bind own manager:", st)
        if st != 200:
            print(res); return 1

        uid_other, tok_other = anon_signup()
        st, res = http("PATCH", f"{BASE}/bindings/{uid_other}", tok_other, {"fields": {
            "role": s("branch_manager"), "name": s(OTHER_MGR_NAME), "phone": s(OTHER_MGR_PHONE),
            "branchId": s(OTHER_BRANCH), "vehicleId": nullv(), "pinHash": nullv(), "createdAt": ts(),
        }})
        print("bind other manager:", st)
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

        uid_hq, tok_hq = anon_signup()
        st, res = http("PATCH", f"{BASE}/bindings/{uid_hq}", tok_hq, {"fields": {
            "role": s("hq"), "name": s(HQ_NAME), "phone": s(HQ_PHONE),
            "branchId": nullv(), "vehicleId": nullv(), "pinHash": nullv(), "createdAt": ts(),
        }})
        print("bind hq:", st)
        if st != 200:
            print(res); return 1

        def delete_as(tok, doc_id):
            st, _ = http("DELETE", f"{BASE}/daily_schedules/{urllib.parse.quote(doc_id, safe='')}", tok)
            if st == 200 and doc_id in created_docs:
                created_docs.remove(doc_id)
            return st

        # 1) 소팀장(자기 지사) — 발송 완료(sent) 삭제 ALLOW
        d1 = f"{BRANCH}_{DATE}"
        seed(d1, BRANCH, "22:00", "sent")
        record("1) 자기 지사 소팀장 · sent 예약 삭제", delete_as(tok_mgr, d1), True)

        # 2) 소팀장(자기 지사) — 예정(scheduled) 삭제 ALLOW (기존 동작 유지)
        d2 = f"{BRANCH}_{DATE}_14:00"
        seed(d2, BRANCH, "14:00", "scheduled")
        record("2) 자기 지사 소팀장 · scheduled 예약 삭제", delete_as(tok_mgr, d2), True)

        # 3) 소팀장(자기 지사) — 놓침(missed) 삭제 ALLOW
        d3 = f"{BRANCH}_{DATE}_02:00"
        seed(d3, BRANCH, "02:00", "missed")
        record("3) 자기 지사 소팀장 · missed 예약 삭제", delete_as(tok_mgr, d3), True)

        # 4) 다른 지사 소팀장 — 타 지사 sent 삭제 DENY
        d4 = f"{BRANCH}_{DATE}_04:00"
        seed(d4, BRANCH, "04:00", "sent")
        record("4) 다른 지사 소팀장 · 타 지사 sent 삭제(거부 기대)", delete_as(tok_other, d4), False)

        # 5) 차량 — 자기 지사 sent 삭제 DENY
        record("5) 차량 · 자기 지사 sent 삭제(거부 기대)", delete_as(tok_veh, d4), False)

        # 6) 본부 — 타 지사 sent 삭제 ALLOW
        record("6) 본부 관리자 · sent 예약 삭제", delete_as(tok_hq, d4), True)

        # 7) 차량 — scheduled 삭제 DENY
        d7 = f"{BRANCH}_{DATE}_06:00"
        seed(d7, BRANCH, "06:00", "scheduled")
        record("7) 차량 · scheduled 삭제(거부 기대)", delete_as(tok_veh, d7), False)

    finally:
        # ---------- 정리 ----------
        for doc_id in list(created_docs):
            try:
                admin_delete(token, "daily_schedules", doc_id)
            except Exception:  # noqa: BLE001
                pass
        for coll, doc_id in (("vehicles", VEH), ("branches", BRANCH), ("branches", OTHER_BRANCH), ("hq_admins", HQ_PHONE)):
            try:
                admin_delete(token, coll, doc_id)
            except Exception:  # noqa: BLE001
                pass
        for uid in (locals().get("uid_mgr"), locals().get("uid_other"), locals().get("uid_veh"), locals().get("uid_hq")):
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
