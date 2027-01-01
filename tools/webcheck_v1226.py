#!/usr/bin/env python3
"""웹앱 v1.2.26 검증용 임시 지사·차량·본부·정기점검 기록 시드 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v1226.py create    # 임시 지사 zz_p1226_branch + 차량 2대 + 본부 1명 + 정기점검 3종 기록
    python3 tools/webcheck_v1226.py dump      # 차량·정기점검 문서 확인
    python3 tools/webcheck_v1226.py cleanup   # 임시 데이터 삭제 후 잔여 0 확인(CHECK_LEFT 0 CLEAN)

로그인 정보(임시):
  · 소팀장: 소팀명 "검증BP소팀" · 이름 "검증소팀장" · 핸드폰 010-0000-0121 · PIN 없음
  · 본부 관리자: 이름 "검증본부" · 핸드폰 010-0000-0124 · PIN 없음 (소팀명 비움)
  · 차량 1: 991호 [검증1] · 010-0000-0122 · appVersion 1.2.26 · boundDeviceId 초기화
  · 차량 2: 992호 [검증2] · 010-0000-0123 · appVersion 1.2.26 · boundDeviceId 초기화

시드 정기점검(이번 달 2027-01 · 소화기 2027-Q1): 차량 2대 × 3종(블랙박스·사다리·소화기) = 6건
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
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH_ID = "zz_p1226_branch"
V1, V2 = "zz_p1226_v1", "zz_p1226_v2"
MGR_PHONE = "01000000121"
HQ_PHONE, HQ_NAME = "01000000124", "검증본부"
P1, P2 = "01000000122", "01000000123"
KST = ZoneInfo("Asia/Seoul")
NOW = datetime.now(KST)
TODAY = NOW.strftime("%Y-%m-%d")
MONTH = TODAY[:7]
Q = (int(TODAY[5:7]) - 1) // 3 + 1
QUARTER = f"{TODAY[:4]}-Q{Q}"
TINY_PHOTO = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": bool(v)}
def i(v): return {"integerValue": str(int(v))}
def nullv(): return {"nullValue": None}
def ts(): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}
def lst(vals): return {"arrayValue": {"values": vals}}
def mp(fields): return {"mapValue": {"fields": fields}}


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


def records():
    """시드 정기점검 목록: (docId, type, vehicleId, callsign, area, createdAtMs)"""
    base_ms = int(time.time() * 1000)
    out = []
    for vi, (vid, cs, area) in enumerate(((V1, "991호", "검증1"), (V2, "992호", "검증2"))):
        for ti, typ in enumerate(("blackbox", "ladder", "extinguisher")):
            ms = base_ms - 3600_000 + vi * 60_000 + ti * 1000
            out.append((f"{BRANCH_ID}_{typ}_{MONTH}_{vid}_{ms}", typ, vid, cs, area, ms))
    return out


def insp_fields(typ, vid, cs, area, ms):
    if typ == "blackbox":
        items = {"type": "스마트카로졸음", "power": "양호", "exterior": "양호", "install": "양호", "attach": "양호",
                 "innercam": "양호", "cushion": "양호", "uds": "양호", "sd": "양호", "update": "완료", "version": "2026-12"}
    elif typ == "ladder":
        items = {"bolts": "양호", "frame": "양호", "slip": "양호", "bent": "양호", "hinge": "양호", "loose": "양호", "hingejoint": "양호", "boardwear": "양호"}
    else:
        items = {"lost": "양호", "pin": "양호", "gauge": "양호", "age": "양호", "use": "양호", "spares": "2"}
    return {
        "type": s(typ), "branchId": s(BRANCH_ID), "branchName": s("검증BP소팀"),
        "vehicleId": s(vid), "callsign": s(cs), "area": s(area),
        "month": s(MONTH), "quarter": s(QUARTER), "date": s(TODAY), "createdAtMs": i(ms),
        "blackboxType": s("아이트로닉스" if typ == "blackbox" else ""),
        "items": mp({k: s(v) for k, v in items.items()}),
        "versionDate": s("2026-12" if typ == "blackbox" else ""),
        "notes": s("v1226 E2E 테스트 기록"), "hasIssue": b(False),
        "photos": lst([s(TINY_PHOTO)]),
        "inspectorName": s(cs),
    }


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
        "appVersion": s("1.2.26"), "appVersionUpdatedAt": i(now_ms - 3600000),
        "notificationPermission": s("granted"), "locationPermission": s("granted"),
        "isLoggedIn": b(True), "fcmToken": s("fake-token-v1226-v1"), "boundDeviceId": nullv(),
    })
    put(token, "vehicles", V2, {
        "branchId": s(BRANCH_ID), "callsign": s("992호"), "area": s("검증2"), "phone": s(P2),
        "active": b(True), "contactPhone": nullv(), "createdAt": ts(), "updatedAt": ts(),
        "appVersion": s("1.2.26"), "appVersionUpdatedAt": i(now_ms),
        "notificationPermission": s("granted"), "locationPermission": s("granted"),
        "isLoggedIn": b(True), "fcmToken": s("fake-token-v1226-v2"), "boundDeviceId": nullv(),
    })
    print("vehicles seeded")
    n = 0
    for did, typ, vid, cs, area, ms in records():
        st = put(token, "monthly_inspections", did, insp_fields(typ, vid, cs, area, ms))
        if st == 200:
            n += 1
        else:
            print("  seed fail:", did, st)
    print(f"monthly_inspections seeded: {n}/6 · month={MONTH} quarter={QUARTER}")


def dump(token):
    for coll, field in (("vehicles", "branchId"), ("monthly_inspections", "branchId")):
        print(coll, "ids:", run_query_ids(token, coll, field, BRANCH_ID))
    ids = run_query_ids(token, "monthly_inspections", "branchId", BRANCH_ID)
    for did in ids:
        st, doc = call("GET", f"{BASE}/monthly_inspections/{urllib.parse.quote(did, safe='')}", token)
        if st == 200:
            f = doc.get("fields", {})
            print("  -", did, f.get("type", {}).get("stringValue"), f.get("vehicleId", {}).get("stringValue"))


def cleanup(token):
    for coll, field in (("urgent_messages", "branchId"), ("vehicles", "branchId"), ("daily_schedules", "branchId"),
                        ("submissions", "branchId"), ("push_receipts", "branchId"), ("news_views", "branchId"),
                        ("push_logs", "branchId"), ("vehicle_login_logs", "branchId"), ("monthly_inspections", "branchId")):
        for did in run_query_ids(token, coll, field, BRANCH_ID):
            delete(token, coll, did)
    delete(token, "branches", BRANCH_ID)
    for phone in (MGR_PHONE, HQ_PHONE, P1, P2):
        for did in run_query_ids(token, "bindings", "phone", phone):
            delete(token, "bindings", did)
    delete(token, "hq_admins", HQ_PHONE)
    left = 0
    for coll, field in (("urgent_messages", "branchId"), ("vehicles", "branchId"), ("daily_schedules", "branchId"),
                        ("submissions", "branchId"), ("push_receipts", "branchId"), ("push_logs", "branchId"),
                        ("news_views", "branchId"), ("vehicle_login_logs", "branchId"), ("monthly_inspections", "branchId")):
        left += len(run_query_ids(token, coll, field, BRANCH_ID))
    left += len(run_query_ids(token, "hq_admins", "phone", HQ_PHONE))
    for phone in (MGR_PHONE, HQ_PHONE, P1, P2):
        left += len(run_query_ids(token, "bindings", "phone", phone))
    # 지사 문서 자체도 남았는지 확인
    st, _ = call("GET", f"{BASE}/branches/{BRANCH_ID}", token)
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
