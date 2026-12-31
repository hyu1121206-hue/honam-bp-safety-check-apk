#!/usr/bin/env python3
"""호남안전ON v1.2.9 Firestore 규칙 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

  python3 tools/probe_v129_rules.py

검증 항목
  1) 본부(HQ) — security_policy economyMode 변경 DENY / economyMode 읽기 ALLOW
  2) 본부(HQ) — vehicle_login_logs 삭제 DENY / push_receipts 삭제 DENY (v1.2.9: 마스터 전용으로 강화)
  3) 마스터 — security_policy economyMode 변경 ALLOW (bool 만) / 잘못된 타입 DENY
  4) 마스터 — 30일 지난 vehicle_login_logs · push_receipts 삭제 ALLOW
  5) 마스터 — system_config/master_admin 읽기 ALLOW / 본부 DENY

임시 바인딩·문서는 finally 에서 모두 삭제하고 security_policy 는 원래 값으로 되돌립니다.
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
HQ_PHONE, HQ_NAME = "01000000019", "규칙프로브본부"
BRANCH = "zz_p129_branch"
LOG_DOC = "zz_p129_old_login"
RECEIPT_DOC = "zz_p129_old_receipt"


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


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    results = []

    def record(name, status, expect_allow):
        ok = (status == 200) if expect_allow else (status in (400, 403))
        results.append((name, status, ok))
        print(f"[{'PASS' if ok else 'FAIL'}] {name} → HTTP {status} (기대 {'ALLOW' if expect_allow else 'DENY'})")

    uid_hq = uid_master = None
    orig_policy_fields = None

    try:
        # ---------- 원본 security_policy · master_admin 해시 읽기 (Admin) ----------
        st, pol = http("GET", f"{BASE}/system_config/security_policy", token)
        orig_policy_fields = pol.get("fields", {}) if st == 200 else {}
        orig_maint = bool(orig_policy_fields.get("maintenanceMode", {}).get("booleanValue", False))
        orig_read = int(orig_policy_fields.get("lastReadAt", {}).get("integerValue", "0"))
        orig_eco = orig_policy_fields.get("economyMode", {}).get("booleanValue", True) if "economyMode" in orig_policy_fields else None
        print("orig security_policy:", "maintenance=", orig_maint, "lastReadAt=", orig_read, "economyMode=", orig_eco)

        st, ma = http("GET", f"{BASE}/system_config/master_admin", token)
        mf = ma.get("fields", {}) if st == 200 else {}
        m_name = mf.get("name", {}).get("stringValue", "")
        m_phone_hash = mf.get("phoneHash", {}).get("stringValue", "")
        m_pass_hash = mf.get("passwordHash", {}).get("stringValue", "")
        print("master_admin read (hash only):", st, "has hashes =", bool(m_name and m_phone_hash and m_pass_hash))

        # ---------- 임시 문서·본부 ----------
        admin_put(token, "branches", BRANCH, {
            "name": s("규칙프로브BP소팀"), "managerTitle": s("규칙프로브소팀장"), "managerName": s("규칙프로브소팀장"),
            "managerPhone": s("01000000018"), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        })
        admin_put(token, "hq_admins", HQ_PHONE, {
            "name": s(HQ_NAME), "approvalStatus": s("APPROVED"), "phone": s(HQ_PHONE), "createdAt": ts(),
        })
        old_ms = int(time.time() * 1000) - 40 * 24 * 3600 * 1000
        admin_put(token, "vehicle_login_logs", LOG_DOC, {
            "branchId": s(BRANCH), "vehicleId": s("zz_p129_vehicle"), "callsign": s("995호"),
            "action": s("login"), "platform": s("web"), "atMs": i(old_ms),
        })
        admin_put(token, "push_receipts", RECEIPT_DOC, {
            "date": s("2026-01-01"), "branchId": s(BRANCH), "vehicleId": s("zz_p129_vehicle"), "callsign": s("995호"),
            "scheduledTime": s("04:30"), "receivedAtMs": i(old_ms), "source": s("fcm"),
            "receivedAt": ts(), "updatedAt": ts(),
        })

        # ---------- 익명 로그인 + 바인딩 (본부 / 마스터) ----------
        uid_hq, tok_hq = anon_signup()
        st, res = http("PATCH", f"{BASE}/bindings/{uid_hq}", tok_hq, {"fields": {
            "role": s("hq"), "name": s(HQ_NAME), "phone": s(HQ_PHONE),
            "branchId": nullv(), "vehicleId": nullv(), "pinHash": nullv(), "createdAt": ts(),
        }})
        print("bind hq:", st)
        if st != 200:
            print(res); return 1

        uid_master, tok_master = anon_signup()
        st, res = http("PATCH", f"{BASE}/bindings/{uid_master}", token, {"fields": {
            "role": s("master"), "name": s(m_name), "phone": s(""),
            "phoneHash": s(m_phone_hash), "passwordHash": s(m_pass_hash),
            "branchId": nullv(), "vehicleId": nullv(), "pinHash": nullv(), "createdAt": ts(),
        }})
        print("bind master (admin):", st)
        if st != 200:
            print(res); return 1

        # ---------- 1) 본부: economyMode 변경 DENY / 읽기 ALLOW ----------
        st, _ = http("PATCH", f"{BASE}/system_config/security_policy", tok_hq, {"fields": {
            "maintenanceMode": b(orig_maint), "lastReadAt": i(orig_read), "economyMode": b(not (orig_eco if orig_eco is not None else True)),
            "updatedAt": i(int(time.time() * 1000)),
        }})
        record("1-a) 본부 · security_policy economyMode 변경(거부 기대)", st, False)
        st, _ = http("GET", f"{BASE}/system_config/security_policy", tok_hq)
        record("1-b) 본부 · security_policy 읽기(허용 기대)", st, True)

        # ---------- 2) 본부: 로그·수신기록 삭제 DENY ----------
        st, _ = http("DELETE", f"{BASE}/vehicle_login_logs/{LOG_DOC}", tok_hq)
        record("2-a) 본부 · vehicle_login_logs 삭제(거부 기대)", st, False)
        st, _ = http("DELETE", f"{BASE}/push_receipts/{RECEIPT_DOC}", tok_hq)
        record("2-b) 본부 · push_receipts 삭제(거부 기대 · v1.2.9 마스터 전용)", st, False)

        # ---------- 3) 마스터: economyMode 변경 ALLOW / 잘못된 타입 DENY ----------
        new_eco = not (orig_eco if orig_eco is not None else True)
        st, _ = http("PATCH", f"{BASE}/system_config/security_policy", tok_master, {"fields": {
            "maintenanceMode": b(orig_maint), "lastReadAt": i(orig_read), "economyMode": b(new_eco),
            "updatedAt": i(int(time.time() * 1000)),
        }})
        record("3-a) 마스터 · security_policy economyMode 변경(허용 기대)", st, True)
        st, got = http("GET", f"{BASE}/system_config/security_policy", tok_master)
        got_eco = got.get("fields", {}).get("economyMode", {}).get("booleanValue")
        print("   → economyMode now =", got_eco, "(expected", new_eco, ")")
        st, _ = http("PATCH", f"{BASE}/system_config/security_policy", tok_master, {"fields": {
            "maintenanceMode": b(orig_maint), "lastReadAt": i(orig_read), "economyMode": s("yes"),
            "updatedAt": i(int(time.time() * 1000)),
        }})
        record("3-b) 마스터 · economyMode 잘못된 타입(string)(거부 기대)", st, False)

        # ---------- 4) 마스터: 오래된 로그·수신기록 삭제 ALLOW ----------
        st, _ = http("DELETE", f"{BASE}/vehicle_login_logs/{LOG_DOC}", tok_master)
        record("4-a) 마스터 · vehicle_login_logs 삭제(허용 기대)", st, True)
        st, _ = http("DELETE", f"{BASE}/push_receipts/{RECEIPT_DOC}", tok_master)
        record("4-b) 마스터 · push_receipts 삭제(허용 기대)", st, True)

        # ---------- 5) master_admin 읽기 ----------
        st, _ = http("GET", f"{BASE}/system_config/master_admin", tok_master)
        record("5-a) 마스터 · master_admin 읽기(허용 기대)", st, True)
        st, _ = http("GET", f"{BASE}/system_config/master_admin", tok_hq)
        record("5-b) 본부 · master_admin 읽기(거부 기대)", st, False)

    finally:
        # ---------- 정리: 문서·바인딩·임시 계정·정책 원복 ----------
        for coll, doc_id in (("vehicle_login_logs", LOG_DOC), ("push_receipts", RECEIPT_DOC),
                             ("hq_admins", HQ_PHONE), ("branches", BRANCH)):
            try: admin_delete(token, coll, doc_id)
            except Exception: pass
        for uid in (uid_hq, uid_master):
            if uid:
                try: admin_delete(token, "bindings", uid)
                except Exception: pass
        try:
            if orig_policy_fields is not None:
                restore = {
                    "maintenanceMode": b(orig_maint), "lastReadAt": i(orig_read),
                    "updatedAt": i(int(time.time() * 1000)),
                }
                if orig_eco is not None:
                    restore["economyMode"] = b(orig_eco)
                http("PATCH", f"{BASE}/system_config/security_policy", token, {"fields": restore})
                print("security_policy restored (economyMode =", orig_eco, ")")
        except Exception as e:  # noqa: BLE001
            print("restore failed:", e)

    passed = sum(1 for _, _, ok in results if ok)
    print(f"결과: {passed}/{len(results)} PASS")
    return 0 if results and passed == len(results) else 1


if __name__ == "__main__":
    raise SystemExit(main())
