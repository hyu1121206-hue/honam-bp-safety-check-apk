#!/usr/bin/env python3
"""웹앱 v1.2.27 검증용 임시 지사·차량·본부 + 보안 기록(호출부호 표시) 시드 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v1227.py create    # 임시 지사 + 차량 2대 + 본부 1명 + 보안 차단/감사 로그
    python3 tools/webcheck_v1227.py dump      # 시드 문서 확인
    python3 tools/webcheck_v1227.py cleanup   # 임시 데이터 삭제 후 잔여 0 확인(CHECK_LEFT 0 CLEAN)

로그인 정보(임시):
  · 소팀장: 소팀명 "검증BP소팀" · 이름 "검증소팀장" · 핸드폰 010-0000-0121 · PIN 없음
  · 본부 관리자: 이름 "검증본부" · 핸드폰 010-0000-0124 · PIN 없음 (소팀명 비움)
  · 차량 1: 991호 [검증1] · 010-0000-0122 · appVersion 1.2.27
  · 차량 2: 992호 [검증2] · 010-0000-0123 · appVersion 1.2.27

보안 기록 시드 (v1.2.27 호출부호 표시 검증):
  · security_blocks/{UID_STORED}: callsign "991호" 저장 → "991호 [검증1]" 로 표시되어야 함
  · security_blocks/{UID_FALLBACK}: callsign 없음 · V2.linkedUid == UID_FALLBACK → linkedUid 보조 매칭으로 "992호 [검증2]"
  · security_audit_logs 2건: 하나는 callsign/branchId 저장, 하나는 callsign 없음(linkedUid 보조 매칭)
"""
from __future__ import annotations

import json
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH_ID = "zz_p1227_branch"
V1, V2 = "zz_p1227_v1", "zz_p1227_v2"
MGR_PHONE = "01000000121"
HQ_PHONE, HQ_NAME = "01000000124", "검증본부"
P1, P2 = "01000000122", "01000000123"
UID_STORED = "zz_p1227_uid_stored"
UID_FALLBACK = "zz_p1227_uid_fallback"
LOG1, LOG2 = "zz_p1227_log_stored", "zz_p1227_log_fallback"


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": bool(v)}
def i(v): return {"integerValue": str(int(v))}
def nullv(): return {"nullValue": None}
def ts(): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}
def ts_at(ms): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(ms / 1000))}


def call(method, url, token, body=None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=40) as r:
            return r.status, json.loads(r.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "ignore")


def put(token, coll, doc_id, fields):
    return call("PATCH", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})[0]


def delete(token, coll, doc_id):
    return call("DELETE", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token)[0]


def run_query_ids(token, coll, field, value):
    body = {"structuredQuery": {"from": [{"collectionId": coll}], "where": {
        "fieldFilter": {"field": {"fieldPath": field}, "op": "EQUAL", "value": s(value)}}}}
    st, res = call("POST", f"{BASE}:runQuery", token, body)
    if st != 200 or not isinstance(res, list):
        return []
    return [((r or {}).get("document") or {}).get("name", "").rsplit("/", 1)[-1] for r in res if ((r or {}).get("document") or {}).get("name")]


def create(token):
    now_ms = int(time.time() * 1000)
    st = put(token, "branches", BRANCH_ID, {
        "name": s("검증BP소팀"), "managerTitle": s("검증소팀장"), "managerName": s("검증소팀장"),
        "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
        "approvalStatus": s("APPROVED"), "createdAt": ts(),
    })
    print("branch:", st)
    st_hq = put(token, "hq_admins", HQ_PHONE, {
        "name": s(HQ_NAME), "phone": s(HQ_PHONE), "approvalStatus": s("APPROVED"),
        "createdAt": ts(), "updatedAt": ts(),
    })
    print("hq_admin:", st_hq)
    put(token, "vehicles", V1, {
        "branchId": s(BRANCH_ID), "callsign": s("991호"), "area": s("검증1"), "phone": s(P1),
        "active": b(True), "contactPhone": nullv(), "createdAt": ts(), "updatedAt": ts(),
        "appVersion": s("1.2.27"), "appVersionUpdatedAt": i(now_ms - 3600000),
        "notificationPermission": s("granted"), "locationPermission": s("granted"),
        "isLoggedIn": b(True), "fcmToken": s("fake-token-v1227-v1"), "boundDeviceId": nullv(),
        "linkedUid": s(UID_STORED),
    })
    put(token, "vehicles", V2, {
        "branchId": s(BRANCH_ID), "callsign": s("992호"), "area": s("검증2"), "phone": s(P2),
        "active": b(True), "contactPhone": nullv(), "createdAt": ts(), "updatedAt": ts(),
        "appVersion": s("1.2.27"), "appVersionUpdatedAt": i(now_ms),
        "notificationPermission": s("granted"), "locationPermission": s("granted"),
        "isLoggedIn": b(True), "fcmToken": s("fake-token-v1227-v2"), "boundDeviceId": nullv(),
        "linkedUid": s(UID_FALLBACK),
    })
    print("vehicles seeded")
    # 보안 차단 기록 — 저장된 callsign(991호) / callsign 없음(V2 linkedUid 보조 매칭)
    st1 = put(token, "security_blocks", UID_STORED, {
        "blockedAt": i(now_ms - 60000), "reason": s("v1.2.27 검증 자동 잠금 (호출부호 저장)"),
        "lockedUntil": ts_at(now_ms + 30 * 60000), "permanent": b(False), "active": b(True),
        "targetRole": s("vehicle"), "branchId": s(BRANCH_ID), "callsign": s("991호"),
    })
    st2 = put(token, "security_blocks", UID_FALLBACK, {
        "blockedAt": i(now_ms - 30000), "reason": s("v1.2.27 검증 자동 잠금 (linkedUid 보조 매칭)"),
        "lockedUntil": ts_at(now_ms + 30 * 60000), "permanent": b(False), "active": b(True),
        "targetRole": s("vehicle"), "branchId": s(BRANCH_ID),
    })
    print("security_blocks:", st1, st2)
    # 감사 로그 — callsign/branchId 저장 / 없음(보조 매칭)
    lg1 = put(token, "security_audit_logs", LOG1, {
        "createdAt": i(now_ms - 20000), "uid": s(UID_STORED), "eventType": s("auto_lock"), "targetRole": s("vehicle"),
        "detail": s("v1.2.27 검증 자동 잠금 (callsign 저장)"), "masterRead": b(False),
        "callsign": s("991호"), "branchId": s(BRANCH_ID),
    })
    lg2 = put(token, "security_audit_logs", LOG2, {
        "createdAt": i(now_ms - 10000), "uid": s(UID_FALLBACK), "eventType": s("login_failed"), "targetRole": s("vehicle"),
        "detail": s("v1.2.27 검증 로그인 실패 3회 (linkedUid 보조 매칭)"), "masterRead": b(False),
        "branchId": s(BRANCH_ID),
    })
    print("security_audit_logs:", lg1, lg2)


def dump(token):
    for coll, field in (("vehicles", "branchId"), ("security_blocks", "branchId"), ("security_audit_logs", "branchId")):
        print(coll, "ids:", run_query_ids(token, coll, field, BRANCH_ID))


def cleanup(token):
    for coll, field in (("urgent_messages", "branchId"), ("vehicles", "branchId"), ("daily_schedules", "branchId"),
                        ("submissions", "branchId"), ("push_receipts", "branchId"), ("news_views", "branchId"),
                        ("push_logs", "branchId"), ("vehicle_login_logs", "branchId"), ("monthly_inspections", "branchId"),
                        ("security_blocks", "branchId"), ("security_audit_logs", "branchId")):
        for did in run_query_ids(token, coll, field, BRANCH_ID):
            delete(token, coll, did)
    delete(token, "branches", BRANCH_ID)
    for phone in (MGR_PHONE, HQ_PHONE, P1, P2):
        for did in run_query_ids(token, "bindings", "phone", phone):
            delete(token, "bindings", did)
    delete(token, "hq_admins", HQ_PHONE)
    # 혹시 남아 있을 수 있는 고정 시드 문서 직접 삭제
    for coll, did in (("security_blocks", UID_STORED), ("security_blocks", UID_FALLBACK),
                      ("security_audit_logs", LOG1), ("security_audit_logs", LOG2)):
        delete(token, coll, did)
    left = 0
    for coll, field in (("urgent_messages", "branchId"), ("vehicles", "branchId"), ("daily_schedules", "branchId"),
                        ("submissions", "branchId"), ("push_receipts", "branchId"), ("push_logs", "branchId"),
                        ("news_views", "branchId"), ("vehicle_login_logs", "branchId"), ("monthly_inspections", "branchId"),
                        ("security_blocks", "branchId"), ("security_audit_logs", "branchId")):
        left += len(run_query_ids(token, coll, field, BRANCH_ID))
    left += len(run_query_ids(token, "hq_admins", "phone", HQ_PHONE))
    for phone in (MGR_PHONE, HQ_PHONE, P1, P2):
        left += len(run_query_ids(token, "bindings", "phone", phone))
    st, _ = call("GET", f"{BASE}/branches/{BRANCH_ID}", token)
    if st == 200:
        left += 1
    for coll, did in (("security_blocks", UID_STORED), ("security_blocks", UID_FALLBACK),
                      ("security_audit_logs", LOG1), ("security_audit_logs", LOG2)):
        st, _ = call("GET", f"{BASE}/{coll}/{did}", token)
        if st == 200:
            left += 1
    print(f"CHECK_LEFT {left} {'CLEAN' if left == 0 else 'DIRTY'}")


def main():
    if len(sys.argv) < 2 or sys.argv[1] not in ("create", "dump", "cleanup"):
        print(__doc__)
        return 1
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    {"create": create, "dump": dump, "cleanup": cleanup}[sys.argv[1]](token)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
