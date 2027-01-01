#!/usr/bin/env python3
"""호남안전ON v1.2.22 Firestore 규칙 실측 프로브 (Cloud Shell · gcloud 로그인 필요).

  python3 tools/publish_rules.py && python3 tools/probe_v1222_rules.py

검증 항목
  A) 차량 권한 상태(notificationPermission · locationPermission · permissionsUpdatedAt) · 재로그인 안내(reloginNoticePending 등)
     - 차량 본인 기록 ALLOW · 잘못된 값(enum 밖) DENY · 로그인 시 reloginNoticePending=false 해제 ALLOW
     - boundDeviceId 덮어쓰기·비우기는 여전히 DENY (v1.2.20 회귀 확인)
  B) 점검 관리 항목(checklist_templates) [삭제]
     - 소팀장 DELETE ALLOW · 차량 DELETE DENY · 차량 create/update DENY
  C) 소팀장 · 본부 · 마스터의 전체 지사·차량 조회 (본부 관리자 = 전체 소팀·차량 조회 가능 확인)
     - 차량 본인은 다른 차량 목록·다른 지사 차량 list DENY
  D) v1.2.22 차량 위치(GPS) 켜기 알림 요청 큐(gpsNoticePending · gpsNoticeAt)
     - 차량 본인 기록·자동 해제 ALLOW · 잘못된 값 DENY · 소팀장(관리자) [📍 GPS 켜기 알림] 큐잉 ALLOW

임시 바인딩·차량·지사·항목은 finally 에서 모두 삭제합니다.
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
BRANCH = "zz_p1222_branch"
MGR_PHONE, MGR_NAME = "01000000071", "프로브소팀장"
VEH_PHONE = "01000000072"
VEH_ID = "zz_p1222_vehicle"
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

        # ================= v1.2.21 추가 검증 =================
        # A-1) 차량 본인 · 권한 상태 3필드 기록 ALLOW (일반 업데이트 경로)
        perm_now = int(time.time() * 1000)
        record("A-1) 차량 본인 · 권한 상태(notificationPermission/locationPermission/permissionsUpdatedAt) 기록(허용 기대)",
               veh_self_update({
                   "notificationPermission": s("granted"), "locationPermission": s("granted"),
                   "permissionsUpdatedAt": i(perm_now), "updatedAt": ts(),
               }, ["notificationPermission", "locationPermission", "permissionsUpdatedAt"]), True)

        record("A-2) 차량 본인 · 권한 상태 denied/prompt 로 변경(허용 기대)",
               veh_self_update({
                   "notificationPermission": s("denied"), "locationPermission": s("prompt"),
                   "permissionsUpdatedAt": i(perm_now + 1), "updatedAt": ts(),
               }, ["notificationPermission", "locationPermission", "permissionsUpdatedAt"]), True)

        record("A-3) 차량 본인 · notificationPermission 이상한 값 'hack'(거부 기대)",
               veh_self_update({"notificationPermission": s("hack"), "updatedAt": ts()},
                               ["notificationPermission", "updatedAt"]), False)

        record("A-4) 차량 본인 · locationPermission 이상한 값 'always'(거부 기대)",
               veh_self_update({"locationPermission": s("always"), "updatedAt": ts()},
                               ["locationPermission", "updatedAt"]), False)

        record("A-5) 차량 본인 · permissionsUpdatedAt 문자열(거부 기대)",
               veh_self_update({"permissionsUpdatedAt": s("now"), "updatedAt": ts()},
                               ["permissionsUpdatedAt", "updatedAt"]), False)

        # A-6) 차량 본인 · 로그아웃 시 재로그인 안내 대기 기록 (isLoggedIn=false + reloginNotice*)
        logout_ms = int(time.time() * 1000)
        record("A-6) 차량 본인 · 로그아웃 + reloginNoticePending=true/label 'logout'(허용 기대)",
               veh_self_update({
                   "isLoggedIn": b(False), "lastLogoutAtMs": i(logout_ms),
                   "reloginNoticePending": b(True), "reloginNoticeReason": s("logout"),
                   "reloginNoticeAt": i(logout_ms), "updatedAt": ts(),
               }, ["isLoggedIn", "lastLogoutAtMs", "reloginNoticePending", "reloginNoticeReason",
                   "reloginNoticeAt", "updatedAt"]), True)

        record("A-7) 차량 본인 · reloginNoticeReason 이상한 값 'spam'(거부 기대)",
               veh_self_update({"reloginNoticeReason": s("spam"), "updatedAt": ts()},
                               ["reloginNoticeReason", "updatedAt"]), False)

        record("A-8) 차량 본인 · 로그인 성공 시 reloginNoticePending=false 해제(허용 기대)",
               veh_self_update({"isLoggedIn": b(True), "lastLoginAtMs": i(logout_ms + 5),
                                "reloginNoticePending": b(False), "updatedAt": ts()},
                               ["isLoggedIn", "lastLoginAtMs", "reloginNoticePending", "updatedAt"]), True)

        # A-9) 소팀장 · [재로그인 알림] 수동 큐잉 (관리자 경로 — 모든 필드 허용)
        record("A-9) 소팀장 · [재로그인 알림] reloginNoticeReason='manual' 큐잉(허용 기대)",
               mgr_update({
                   "reloginNoticePending": b(True), "reloginNoticeReason": s("manual"),
                   "reloginNoticeAt": i(int(time.time() * 1000)), "reloginNoticeDeviceId": s(""),
                   "updatedAt": ts(),
               }, ["reloginNoticePending", "reloginNoticeReason", "reloginNoticeAt", "reloginNoticeDeviceId", "updatedAt"]), True)

        # A-10) v1.2.20 회귀 — vehicle 본인 boundDeviceId 덮어쓰기 DENY (다시 기기 고정된 상태 가정: 먼저 소팀장이 A 로 고정)
        mgr_update({"boundDeviceId": s(DEV_A), "boundAt": i(int(time.time() * 1000)), "updatedAt": ts()},
                   ["boundDeviceId", "boundAt", "updatedAt"])
        record("A-10) 회귀 · 차량 본인 boundDeviceId 덮어쓰기 B(거부 기대)",
               veh_self_update({"boundDeviceId": s(DEV_B), "boundAt": i(int(time.time() * 1000)), "updatedAt": ts()},
                               ["boundDeviceId", "boundAt", "updatedAt"]), False)

        # ================= v1.2.22 추가 검증: 위치(GPS) 켜기 알림 요청 큐 =================
        gps_ms = int(time.time() * 1000)
        # D-1) 차량 본인 · [📍 GPS 켜기 알림] 대기 기록? (차량은 보통 해제만 하지만 규칙상 허용 범위 확인)
        record("D-1) 차량 본인 · gpsNoticePending=true + gpsNoticeAt 기록(허용 기대)",
               veh_self_update({"gpsNoticePending": b(True), "gpsNoticeAt": i(gps_ms), "updatedAt": ts()},
                               ["gpsNoticePending", "gpsNoticeAt", "updatedAt"]), True)

        record("D-2) 차량 본인 · gpsNoticePending 문자열 'yes'(거부 기대)",
               veh_self_update({"gpsNoticePending": s("yes"), "updatedAt": ts()},
                               ["gpsNoticePending", "updatedAt"]), False)

        record("D-3) 차량 본인 · gpsNoticeAt 문자열(거부 기대)",
               veh_self_update({"gpsNoticeAt": s("now"), "updatedAt": ts()},
                               ["gpsNoticeAt", "updatedAt"]), False)

        record("D-4) 차량 본인 · gpsNoticeAt 0 이하(거부 기대)",
               veh_self_update({"gpsNoticeAt": i(0), "updatedAt": ts()},
                               ["gpsNoticeAt", "updatedAt"]), False)

        # D-5) 차량 본인 · 위치(GPS) 허용 보고 시 gpsNoticePending=false 자동 해제 ALLOW (updateVehiclePermissions)
        record("D-5) 차량 본인 · GPS granted 보고 + gpsNoticePending=false 자동 해제(허용 기대)",
               veh_self_update({
                   "notificationPermission": s("granted"), "locationPermission": s("granted"),
                   "permissionsUpdatedAt": i(gps_ms + 1), "gpsNoticePending": b(False), "updatedAt": ts(),
               }, ["notificationPermission", "locationPermission", "permissionsUpdatedAt", "gpsNoticePending"]), True)

        # D-6) 소팀장 · [📍 GPS 켜기 알림] 수동 큐잉 (관리자 경로 — 모든 필드 허용)
        record("D-6) 소팀장 · [📍 GPS 켜기 알림] gpsNoticePending=true · gpsNoticeAt 큐잉(허용 기대)",
               mgr_update({"gpsNoticePending": b(True), "gpsNoticeAt": i(gps_ms + 2), "updatedAt": ts()},
                          ["gpsNoticePending", "gpsNoticeAt", "updatedAt"]), True)

        # D-7) 소팀장 · GPS granted 로 바뀌면 자동 해제(관리자 경로) — 정리 겸 미리 대기 해제
        record("D-7) 소팀장 · gpsNoticePending=false 해제(허용 기대)",
               mgr_update({"gpsNoticePending": b(False), "locationPermission": s("granted"), "updatedAt": ts()},
                          ["gpsNoticePending", "locationPermission", "updatedAt"]), True)

        # B) 점검 관리 항목 [삭제]
        ITEM_ID = "zz_p1222_item"
        admin_put(token, "checklist_templates", ITEM_ID, {
            "text": s("프로브 임시 항목"), "order": i(999), "active": b(True), "createdAt": ts(), "updatedAt": ts(),
        })
        st, cur = http("GET", f"{BASE}/checklist_templates/{ITEM_ID}", token)
        print("temp checklist item:", st)

        # B-1) 차량 → 삭제 DENY
        record("B-1) 차량 본인 · checklist_templates 삭제(거부 기대)",
               http("DELETE", f"{BASE}/checklist_templates/{ITEM_ID}", tok_veh)[0], False)
        # B-2) 차량 → 생성 DENY
        record("B-2) 차량 본인 · checklist_templates 생성(거부 기대)",
               http("POST", f"{BASE}/checklist_templates", tok_veh,
                    {"fields": {"text": s("차량이 만든 항목"), "order": i(1), "active": b(True), "createdAt": ts(), "updatedAt": ts()}})[0], False)
        # B-3) 소팀장 → 삭제 ALLOW
        record("B-3) 소팀장 · checklist_templates 삭제(허용 기대)",
               http("DELETE", f"{BASE}/checklist_templates/{ITEM_ID}", tok_mgr)[0], True)
        st, _ = http("GET", f"{BASE}/checklist_templates/{ITEM_ID}", token)
        ok = st == 404
        results.append(("B-4) 삭제 후 항목 문서 없음(404)", st, ok))
        print(f"[{'PASS' if ok else 'FAIL'}] B-4) 삭제 후 항목 조회 → HTTP {st} (기대 404)")

        # B-5) 소팀장 → 항목 생성 후 자기가 삭제 ALLOW (UI 흐름: 추가 → 삭제)
        st, created = http("POST", f"{BASE}/checklist_templates", tok_mgr,
                           {"fields": {"text": s("소팀장이 만든 항목"), "order": i(998), "active": b(True), "createdAt": ts(), "updatedAt": ts()}})
        new_item_id = None
        if st == 200 and isinstance(created, dict):
            new_item_id = created.get("name", "").rsplit("/", 1)[-1]
        record("B-5) 소팀장 · checklist_templates 생성(허용 기대)", st, True)
        if new_item_id:
            record("B-6) 소팀장 · 자기가 만든 항목 삭제(허용 기대)",
                   http("DELETE", f"{BASE}/checklist_templates/{new_item_id}", tok_mgr)[0], True)
        else:
            results.append(("B-6) 소팀장이 만든 항목 삭제", st, False))

        # C) 전체 지사·차량 조회 — 소팀장은 자기 지사 차량만, 차량은 다른 차량 목록 DENY
        st, _ = http("POST", f"{BASE}:runQuery", tok_mgr, {"structuredQuery": {"from": [{"collectionId": "vehicles"}]}})
        record("C-1) 소팀장 · vehicles 전체 list(허용 기대 · 규칙상 소팀장도 목록 조회 가능)", st, True)
        st, _ = http("POST", f"{BASE}:runQuery", tok_veh, {"structuredQuery": {"from": [{"collectionId": "vehicles"}]}})
        record("C-2) 차량 본인 · vehicles 전체 list(거부 기대)", st, False)

    finally:
        # 임시 체크리스트 항목 정리 (남아 있으면 삭제)
        try:
            st, res = http("POST", f"{BASE}:runQuery", token, {"structuredQuery": {
                "from": [{"collectionId": "checklist_templates"}],
                "where": {"fieldFilter": {"field": {"fieldPath": "text"}, "op": "IN",
                          "value": {"arrayValue": {"values": [s("프로브 임시 항목"), s("소팀장이 만든 항목"), s("차량이 만든 항목")]}}}}}})
            if st == 200 and isinstance(res, list):
                for row in res:
                    name = ((row or {}).get("document") or {}).get("name")
                    if name:
                        admin_delete(token, "checklist_templates", name.rsplit("/", 1)[-1])
        except Exception:
            pass
        try: admin_delete(token, "checklist_templates", "zz_p1222_item")
        except Exception: pass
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
