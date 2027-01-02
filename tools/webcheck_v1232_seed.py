#!/usr/bin/env python3
"""웹앱 v1.2.32 오늘안전다짐 검증용 임시 지사·차량·다짐 시드 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v1232_seed.py create    # 임시 지사 + 차량 3대 + 오늘 다짐 2건(정상 1 · 지각 1)
    python3 tools/webcheck_v1232_seed.py dump      # 시드 문서 확인
    python3 tools/webcheck_v1232_seed.py cleanup   # 임시 데이터 삭제 후 잔여 0 확인(CHECK_LEFT 0 CLEAN)

로그인 정보(임시):
  · 소팀장: 소팀명 "검증BP소팀" · 이름 "검증소팀장" · 핸드폰 010-0000-0151 · PIN 없음
  · 차량 1 (zz_p1232_v1): 991호 [검증1] · 010-0000-0152  (오늘 주간 다짐 정상 사전 제출)
  · 차량 2 (zz_p1232_v2): 992호 [검증2] · 010-0000-0153  (오늘 주간 다짐 지각 사전 제출)
  · 차량 3 (zz_p1232_v3): 993호 [검증3] · 010-0000-0154  (오늘 주간·야간 미작성 → 차량 E2E 필수 팝업 검증용)
"""
from __future__ import annotations

import json
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH_ID = "zz_p1232_branch"
V1, V2, V3 = "zz_p1232_v1", "zz_p1232_v2", "zz_p1232_v3"
MGR_PHONE = "01000000151"
P1, P2, P3 = "01000000152", "01000000153", "01000000154"
U1, U2, U3 = "zz_p1232_uid_v1", "zz_p1232_uid_v2", "zz_p1232_uid_v3"
KST = timezone(timedelta(hours=9))
NOW = datetime.now(KST)
TODAY = NOW.strftime("%Y-%m-%d")


def kst_ms(date_str: str, hh: int, mm: int, ss: int = 0) -> int:
    y, m, d = (int(x) for x in date_str.split("-"))
    return int(datetime(y, m, d, hh, mm, ss, tzinfo=KST).timestamp() * 1000)


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": bool(v)}
def i(v): return {"integerValue": str(int(v))}
def nullv(): return {"nullValue": None}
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


def put(token, coll, doc_id, fields):
    return call("PATCH", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})[0]


def delete(token, coll, doc_id):
    return call("DELETE", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token)[0]


def pledge_fields(branch, vehicle, callsign, shift_date, shift, worker, text, status, created_ms):
    return {
        "branchId": s(branch), "vehicleId": s(vehicle), "callsign": s(callsign),
        "shiftDate": s(shift_date), "shift": s(shift), "workerName": s(worker), "text": s(text),
        "status": s(status), "createdAtMs": i(created_ms), "appVersion": s("1.2.32"),
    }


def create(token):
    now_ms = int(time.time() * 1000)
    print("branch:", put(token, "branches", BRANCH_ID, {
        "name": s("검증BP소팀"), "managerTitle": s("검증소팀장"), "managerName": s("검증소팀장"),
        "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
        "approvalStatus": s("APPROVED"), "createdAt": ts(),
    }))
    for vid, call_, area, phone, uid, extra in (
        (V1, "991호", "검증1", P1, U1, {"isLoggedIn": b(True), "notificationPermission": s("granted"), "locationPermission": s("granted")}),
        (V2, "992호", "검증2", P2, U2, {"isLoggedIn": b(False), "notificationPermission": s("granted"), "locationPermission": s("denied")}),
        (V3, "993호", "검증3", P3, U3, {"isLoggedIn": b(False), "notificationPermission": s("granted"), "locationPermission": s("granted")}),
    ):
        fields = {
            "branchId": s(BRANCH_ID), "callsign": s(call_), "area": s(area), "phone": s(phone),
            "active": b(True), "contactPhone": nullv(), "createdAt": ts(), "updatedAt": ts(),
            "appVersion": s("1.2.32"), "appVersionUpdatedAt": i(now_ms - 3600000),
            "linkedUid": s(uid), "registered": b(True), "joinedAtMs": i(now_ms - 86400000),
            "lastLoginAtMs": i(now_ms - 3600000),
        }
        fields.update(extra)
        print("vehicle", vid, put(token, "vehicles", vid, fields))

    # 오늘 다짐 사전 시드 — 정상 1대(991호 주간) · 지각 1대(992호 주간) · 미작성 1대(993호)
    p1 = f"{BRANCH_ID}_{V1}_{TODAY}_day"
    p2 = f"{BRANCH_ID}_{V2}_{TODAY}_day"
    print("pledge day on_time:", p1, put(token, "safety_pledges", p1, pledge_fields(
        BRANCH_ID, V1, "991호", TODAY, "day", "김정상", "오늘도 서두르지 않고 안전하게 출동하겠습니다.", "on_time", kst_ms(TODAY, 8, 15))))
    print("pledge day late:", p2, put(token, "safety_pledges", p2, pledge_fields(
        BRANCH_ID, V2, "992호", TODAY, "day", "박지각", "결빙 구간 감속 운전하고 안전벨트를 꼭 착용하겠습니다.", "late", kst_ms(TODAY, 10, 30))))
    print(f"SEED_DONE today={TODAY}")


def list_collection(token, coll, page_size=300):
    out, page = [], None
    while True:
        url = f"{BASE}/{coll}?pageSize={page_size}"
        if page:
            url += "&pageToken=" + urllib.parse.quote(page, safe="")
        st, data = call("GET", url, token)
        if st != 200 or not isinstance(data, dict):
            print(f"  [list {coll}] HTTP {st} {str(data)[:120]}")
            return None
        out.extend(data.get("documents", []))
        page = data.get("nextPageToken")
        if not page:
            break
    return out


def doc_id_of(doc):
    return doc.get("name", "").rsplit("/", 1)[-1]


def field_str(doc, key):
    v = (doc.get("fields") or {}).get(key) or {}
    return v.get("stringValue", "")


ALL_COLLS = ("safety_pledges", "vehicles", "daily_schedules", "submissions", "push_receipts", "news_views",
             "vehicle_login_logs", "monthly_inspections", "security_blocks", "security_audit_logs", "urgent_messages")


def dump(token):
    for coll in ALL_COLLS + ("bindings",):
        docs = list_collection(token, coll)
        if docs is None:
            print(f"dump {coll}: QUERY_FAILED (HTTP error/429)")
            continue
        mine = [doc_id_of(d) for d in docs if field_str(d, "branchId") == BRANCH_ID
                or "zz_p1232" in doc_id_of(d) or field_str(d, "phone") in (MGR_PHONE, P1, P2, P3)]
        print(f"dump {coll}: total={len(docs)} test={len(mine)} {mine}")


def known_test_docs():
    return [
        ("branches", [BRANCH_ID]),
        ("vehicles", [V1, V2, V3]),
        ("safety_pledges", [f"{BRANCH_ID}_{V1}_{TODAY}_day", f"{BRANCH_ID}_{V2}_{TODAY}_day",
                            f"{BRANCH_ID}_{V3}_{TODAY}_day", f"{BRANCH_ID}_{V3}_{TODAY}_night"]),
        ("bindings", [U1, U2, U3]),
    ]


def cleanup(token):
    deleted = {}
    for coll, ids in known_test_docs():
        n = 0
        for did in ids:
            st = delete(token, coll, did)
            if st in (200, 204, 404):
                n += 1
            else:
                print(f"  [delete {coll}/{did}] HTTP {st}")
        deleted[coll] = n
    print("deleted by known id:", deleted)

    blocked = False
    for coll in ALL_COLLS:
        docs = list_collection(token, coll)
        if docs is None:
            blocked = True
            continue
        for d in docs:
            did = doc_id_of(d)
            if field_str(d, "branchId") == BRANCH_ID or "zz_p1232" in did:
                delete(token, coll, did)
    bind_docs = list_collection(token, "bindings")
    if bind_docs is None:
        blocked = True
    else:
        for d in bind_docs:
            did = doc_id_of(d)
            if field_str(d, "phone") in (MGR_PHONE, P1, P2, P3) or "zz_p1232" in did or did in (U1, U2, U3):
                delete(token, "bindings", did)

    if blocked:
        print("CHECK_LEFT UNKNOWN — Firestore 나열 조회 불가")
        return
    left = 0
    for coll in ALL_COLLS:
        docs = list_collection(token, coll) or []
        for d in docs:
            if field_str(d, "branchId") == BRANCH_ID or "zz_p1232" in doc_id_of(d):
                left += 1
    for d in list_collection(token, "bindings") or []:
        if field_str(d, "phone") in (MGR_PHONE, P1, P2, P3) or "zz_p1232" in doc_id_of(d) or doc_id_of(d) in (U1, U2, U3):
            left += 1
    br = list_collection(token, "branches") or []
    if any(doc_id_of(d) == BRANCH_ID for d in br):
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
