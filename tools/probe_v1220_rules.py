#!/usr/bin/env python3
"""호남안전ON v1.2.20 Firestore 규칙 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

  python3 tools/publish_rules.py && python3 tools/probe_v1220_rules.py

검증 항목 (1차량 = 1기기 잠금 · vehicles.boundDeviceId / boundAt)
  1) 차량 본인 — boundDeviceId 가 비어 있을 때 최초 1회 바인딩(문자열 deviceId + boundAt) ALLOW
  2) 차량 본인 — 이미 다른 기기 값(A)이 있을 때 B 로 덮어쓰기 DENY
  3) 차량 본인 — 이미 값이 있을 때 null 로 비우기 DENY
  4) 차량 본인 — 잘못된 deviceId 형식("abc") 으로 최초 바인딩 DENY
  5) 차량 본인 — boundDeviceId 를 건드리지 않는 일반 업데이트(fcmToken) ALLOW
  6) 소팀장 — [기기 초기화] boundDeviceId=null · boundAt=null · isLoggedIn=false ALLOW
  7) 초기화 후 차량 본인 — 새 기기(B)로 최초 바인딩 ALLOW
  8) 저장 상태 확인 — 최종 boundDeviceId = B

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
BRANCH = "zz_p1220_branch"
MGR_PHONE, MGR_NAME = "01000000041", "프로브소팀장"
VEH_PHONE = "01000000042"
VEH_ID = "zz_p1220_vehicle"
DEV_A = "11111111-aaaa-4bbb-8ccc-111111111111"
DEV_B = "22222222-dddd-4eee-8fff-222222222222"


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
        admin_put(token, "vehicles", VEH_ID, {
            "branchId": s(BRANCH), "callsign": s("996호"), "area": s("검증"),
            "phone": s(VEH_PHONE), "active": b(True), "contactPhone": nullv(),
            "createdAt": ts(), "updatedAt": ts(),
        })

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

        def veh_self_update(fields, mask):
            q = "&".join(f"updateMask.fieldPaths={m}" for m in mask)
            return http("PATCH", f"{BASE}/vehicles/{VEH_ID}?{q}", tok_veh, {"fields": fields})[0]

        def mgr_update(fields, mask):
            q = "&".join(f"updateMask.fieldPaths={m}" for m in mask)
            return http("PATCH", f"{BASE}/vehicles/{VEH_ID}?{q}", tok_mgr, {"fields": fields})[0]

        # ---------- 4) 잘못된 형식 최초 바인딩 DENY (먼저 시도 — 아직 boundDeviceId 비어 있음) ----------
        record("4) 차량 본인 · 잘못된 deviceId 'abc' 최초 바인딩(거부 기대)",
               veh_self_update({"boundDeviceId": s("abc"), "boundAt": i(int(time.time() * 1000)), "updatedAt": ts()},
                               ["boundDeviceId", "boundAt", "updatedAt"]), False)

        # ---------- 5) boundDeviceId 없는 일반 업데이트 ALLOW ----------
        record("5) 차량 본인 · fcmToken 일반 업데이트(boundDeviceId 미변경 · 허용 기대)",
               veh_self_update({"fcmToken": s("probe-token-1"), "updatedAt": ts()}, ["fcmToken", "updatedAt"]), True)

        # ---------- 1) 최초 바인딩 ALLOW (기기 A) ----------
        now_ms = int(time.time() * 1000)
        record("1) 차량 본인 · 최초 기기 고정 A(허용 기대)",
               veh_self_update({
                   "registered": b(True), "registeredAt": i(now_ms), "joinedAtMs": i(now_ms),
                   "linkedUid": s(uid_veh), "isLoggedIn": b(True), "lastLoginAtMs": i(now_ms),
                   "boundDeviceId": s(DEV_A), "boundAt": i(now_ms), "updatedAt": ts(),
               }, ["registered", "registeredAt", "joinedAtMs", "linkedUid", "isLoggedIn", "lastLoginAtMs",
                   "boundDeviceId", "boundAt", "updatedAt"]), True)

        # ---------- 2) 다른 기기(B) 덮어쓰기 DENY ----------
        record("2) 차량 본인 · 다른 기기 B 로 덮어쓰기(거부 기대)",
               veh_self_update({"boundDeviceId": s(DEV_B), "boundAt": i(now_ms), "updatedAt": ts()},
                               ["boundDeviceId", "boundAt", "updatedAt"]), False)
        record("2-b) 차량 본인 · boundDeviceId 만 B 로 변경(거부 기대)",
               veh_self_update({"boundDeviceId": s(DEV_B), "updatedAt": ts()},
                               ["boundDeviceId", "updatedAt"]), False)

        # ---------- 3) 차량 본인이 null 로 비우기 DENY ----------
        record("3) 차량 본인 · boundDeviceId null 로 비우기(거부 기대)",
               veh_self_update({"boundDeviceId": nullv(), "boundAt": nullv(), "updatedAt": ts()},
                               ["boundDeviceId", "boundAt", "updatedAt"]), False)

        # 2·3 이 거부됐는지 저장 상태 확인 (A 유지)
        st, got = http("GET", f"{BASE}/vehicles/{VEH_ID}", token)
        f = got.get("fields", {}) if st == 200 else {}
        cur = f.get("boundDeviceId", {}).get("stringValue")
        ok = st == 200 and cur == DEV_A
        results.append(("저장 상태: 덮어쓰기/비우기 거부 후 boundDeviceId = A 유지", st, ok))
        print(f"[{'PASS' if ok else 'FAIL'}] 저장 상태: boundDeviceId = {cur} (기대 {DEV_A})")

        # ---------- 6) 소팀장 [기기 초기화] ALLOW ----------
        record("6) 소팀장 · [기기 초기화] boundDeviceId=null · boundAt=null · isLoggedIn=false(허용 기대)",
               mgr_update({
                   "boundDeviceId": nullv(), "boundAt": nullv(), "isLoggedIn": b(False),
                   "lastLogoutAtMs": i(int(time.time() * 1000)), "updatedAt": ts(),
               }, ["boundDeviceId", "boundAt", "isLoggedIn", "lastLogoutAtMs", "updatedAt"]), True)

        st, got = http("GET", f"{BASE}/vehicles/{VEH_ID}", token)
        f = got.get("fields", {}) if st == 200 else {}
        cleared = ("boundDeviceId" in f and f["boundDeviceId"].get("nullValue", "x") is None) and f.get("isLoggedIn", {}).get("booleanValue") is False
        results.append(("6-b) 초기화 후 저장 상태: boundDeviceId=null · isLoggedIn=false", st, cleared))
        print(f"[{'PASS' if cleared else 'FAIL'}] 6-b) 초기화 후 저장 상태: boundDeviceId={f.get('boundDeviceId')} · isLoggedIn={f.get('isLoggedIn')}")

        # ---------- 7) 초기화 후 새 기기 B 최초 바인딩 ALLOW ----------
        now2 = int(time.time() * 1000)
        record("7) 초기화 후 차량 본인 · 새 기기 B 최초 바인딩(허용 기대)",
               veh_self_update({
                   "isLoggedIn": b(True), "lastLoginAtMs": i(now2),
                   "boundDeviceId": s(DEV_B), "boundAt": i(now2), "updatedAt": ts(),
               }, ["isLoggedIn", "lastLoginAtMs", "boundDeviceId", "boundAt", "updatedAt"]), True)

        st, got = http("GET", f"{BASE}/vehicles/{VEH_ID}", token)
        f = got.get("fields", {}) if st == 200 else {}
        cur2 = f.get("boundDeviceId", {}).get("stringValue")
        ok2 = st == 200 and cur2 == DEV_B and f.get("boundAt", {}).get("integerValue") == str(now2)
        results.append(("8) 저장 상태: 최종 boundDeviceId = B · boundAt 기록", st, ok2))
        print(f"[{'PASS' if ok2 else 'FAIL'}] 8) 최종 boundDeviceId = {cur2} · boundAt = {f.get('boundAt')} (기대 {DEV_B})")

        # ---------- 9) 소팀장이 다시 덮어쓰기? (관리자 경로는 모든 필드 허용 — 기존 동작 유지) ----------
        record("9) 소팀장 · boundDeviceId=null 재초기화(허용 기대)",
               mgr_update({"boundDeviceId": nullv(), "boundAt": nullv(), "updatedAt": ts()},
                          ["boundDeviceId", "boundAt", "updatedAt"]), True)

    finally:
        for doc_id in (VEH_ID,):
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
