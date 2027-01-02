#!/usr/bin/env python3
"""웹앱 v1.2.31 핫픽스(fcmToken null.trim() 크래시) 검증용 임시 지사·차량 시드 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v1231hf.py create    # 임시 지사 + 차량 4대(fcmToken null/누락/""/"abc") + 오늘 01:00 스케줄 1건
    python3 tools/webcheck_v1231hf.py dump      # 시드 문서 확인
    python3 tools/webcheck_v1231hf.py cleanup   # 임시 데이터 삭제 후 잔여 0 확인(CHECK_LEFT 0 CLEAN)

로그인 정보(임시):
  · 소팀장: 소팀명 "핫픽스BP소팀" · 이름 "핫픽스소팀장" · 핸드폰 010-0000-0141 · PIN 없음
  · 차량 1 (zz_p1231hf_v1): 981호 [핫픽스1] · 010-0000-0142   fcmToken 필드 = null (크래시 재현 조건)
  · 차량 2 (zz_p1231hf_v2): 982호 [핫픽스2] · 010-0000-0143   fcmToken 필드 누락 · 로그아웃 상태
  · 차량 3 (zz_p1231hf_v3): 983호 [핫픽스3] · 010-0000-0144   fcmToken = "" · 구버전(1.2.29)
  · 차량 4 (zz_p1231hf_v4): 984호 [핫픽스4] · 010-0000-0145   fcmToken = "abc"

오늘(TODAY) 스케줄 — branchId=zz_p1231hf_branch:
  · 01:00 sent [981,982,983,984] → 981 제출 1/1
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
BRANCH_ID = "zz_p1231hf_branch"
V1, V2, V3, V4 = "zz_p1231hf_v1", "zz_p1231hf_v2", "zz_p1231hf_v3", "zz_p1231hf_v4"
MGR_PHONE = "01000000141"
P1, P2, P3, P4 = "01000000142", "01000000143", "01000000144", "01000000145"
U1, U2, U3, U4 = "zz_p1231hf_uid_v1", "zz_p1231hf_uid_v2", "zz_p1231hf_uid_v3", "zz_p1231hf_uid_v4"
KST = timezone(timedelta(hours=9))
NOW = datetime.now(KST)
TODAY = NOW.strftime("%Y-%m-%d")

MSGS_T = ["심야 지연출발 금지 — 출발 전 충분히 휴식하세요.", "출발 전 차량 상태(타이어·등화·브레이크)를 확인하세요."]


def kst_ms(date_str: str, hh: int, mm: int, ss: int = 0) -> int:
    y, m, d = (int(x) for x in date_str.split("-"))
    return int(datetime(y, m, d, hh, mm, ss, tzinfo=KST).timestamp() * 1000)


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": bool(v)}
def i(v): return {"integerValue": str(int(v))}
def nullv(): return {"nullValue": None}
def ts(): return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}
def lst(vals): return {"arrayValue": {"values": vals}}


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


def schedule_fields(doc_branch, date, time_str, status, sent_at_ms, targets, msgs, created_ms):
    return {
        "branchId": s(doc_branch), "date": s(date), "time": s(time_str), "mode": s("manual"),
        "rangeStart": nullv(), "rangeEnd": nullv(),
        "safetyMessages": lst([s(m) for m in msgs]),
        "targetVehicleIds": lst([s(t) for t in targets]),
        "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(1 if status == "sent" else 0),
        "status": s(status),
        "sentAt": i(sent_at_ms) if sent_at_ms else nullv(),
        "sentCount": i(len(targets)) if status == "sent" else nullv(),
        "createdAt": i(created_ms), "updatedAt": i(created_ms),
    }


def sub_fields(vehicle_id, callsign, date, schedule_id, scheduled_time, submitted_ms, weather, worker, msgs):
    return {
        "branchId": s(BRANCH_ID), "vehicleId": s(vehicle_id), "callsign": s(callsign), "date": s(date),
        "checkedItemIds": lst([s("zz_p1231hf_item")]), "checkedItems": lst([s("출발 전 차량 상태 확인")]),
        "memo": s(""), "safetyMessages": lst([s(m) for m in msgs]),
        "checkedMessageIndices": lst([i(k) for k in range(len(msgs))]),
        "safetyMessageChecked": b(True), "confirmText": s("확인완료"),
        "scheduledTime": s(scheduled_time), "scheduleId": s(schedule_id),
        "submittedAt": i(submitted_ms), "weather": s(weather), "workerName": s(worker),
    }


def create(token):
    now_ms = int(time.time() * 1000)
    st = put(token, "branches", BRANCH_ID, {
        "name": s("핫픽스BP소팀"), "managerTitle": s("핫픽스소팀장"), "managerName": s("핫픽스소팀장"),
        "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
        "approvalStatus": s("APPROVED"), "createdAt": ts(),
    })
    print("branch:", st)
    # v1: fcmToken null · v2: fcmToken 필드 없음(누락) · v3: fcmToken "" · v4: fcmToken "abc"
    vehicles = [
        (V1, "981호", "핫픽스1", P1, U1, {"fcmToken": nullv(), "webPushActive": b(True), "isLoggedIn": b(True),
                                          "notificationPermission": s("granted"), "locationPermission": s("denied"),
                                          "appVersion": s("1.2.31")}),
        (V2, "982호", "핫픽스2", P2, U2, {"webPush": b(True), "isLoggedIn": b(False),  # fcmToken 키 자체 없음
                                          "notificationPermission": s("granted"), "locationPermission": s("denied"),
                                          "appVersion": s("1.2.31")}),
        (V3, "983호", "핫픽스3", P3, U3, {"fcmToken": s(""), "isLoggedIn": b(True),
                                          "notificationPermission": s("granted"), "locationPermission": s("prompt"),
                                          "appVersion": s("1.2.29")}),
        (V4, "984호", "핫픽스4", P4, U4, {"fcmToken": s("abc"), "webPushActive": b(False), "isLoggedIn": b(True),
                                          "notificationPermission": s("granted"), "locationPermission": s("denied"),
                                          "appVersion": s("1.2.31")}),
    ]
    for vid, call_, area, phone, uid, extra in vehicles:
        fields = {
            "branchId": s(BRANCH_ID), "callsign": s(call_), "area": s(area), "phone": s(phone),
            "active": b(True), "contactPhone": nullv(), "createdAt": ts(), "updatedAt": ts(),
            "appVersionUpdatedAt": i(now_ms - 3600000),
            "linkedUid": s(uid),
            "registered": b(True), "joinedAtMs": i(now_ms - 86400000), "lastLoginAtMs": i(now_ms - 3600000),
        }
        fields.update(extra)
        print("vehicle", vid, put(token, "vehicles", vid, fields))

    sid = f"{BRANCH_ID}_{TODAY}"
    created = kst_ms(TODAY, 0, 10)
    print("schedule", sid, put(token, "daily_schedules", sid, schedule_fields(
        BRANCH_ID, TODAY, "01:00", "sent", kst_ms(TODAY, 1, 0, 15), [V1, V2, V3, V4], MSGS_T, created)))
    did = f"{BRANCH_ID}_{TODAY}_0100_{V1}"
    print("submission", did, put(token, "submissions", did, sub_fields(
        V1, "981호", TODAY, sid, "01:00", kst_ms(TODAY, 1, 7, 12), "맑음", "김핫픽스", MSGS_T)))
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


def dump(token):
    for coll in ("vehicles", "daily_schedules", "submissions", "push_receipts", "news_views",
                 "vehicle_login_logs", "security_blocks", "security_audit_logs", "bindings"):
        docs = list_collection(token, coll)
        if docs is None:
            print(f"dump {coll}: QUERY_FAILED (HTTP error/429)")
            continue
        mine = [doc_id_of(d) for d in docs if field_str(d, "branchId") == BRANCH_ID
                or "zz_p1231hf" in doc_id_of(d) or field_str(d, "phone") in (MGR_PHONE, P1, P2, P3, P4)]
        print(f"dump {coll}: total={len(docs)} test={len(mine)} {mine}")


def known_test_docs():
    return [
        ("branches", [BRANCH_ID]),
        ("vehicles", [V1, V2, V3, V4]),
        ("daily_schedules", [f"{BRANCH_ID}_{TODAY}", f"{BRANCH_ID}_{TODAY}_0100"]),
        ("submissions", [f"{BRANCH_ID}_{TODAY}_0100_{V1}", f"{BRANCH_ID}_{TODAY}_{V1}"]),
        ("push_receipts", [f"{TODAY}_{BRANCH_ID}_{V1}", f"{TODAY}_{BRANCH_ID}_{V2}",
                           f"{TODAY}_{BRANCH_ID}_{V3}", f"{TODAY}_{BRANCH_ID}_{V4}"]),
        ("news_views", [f"{TODAY}_{BRANCH_ID}_{V1}"]),
        ("bindings", [U1, U2, U3, U4]),
    ]


def cleanup(token):
    """임시 데이터 삭제 — ① 확실한 문서 ID 는 읽기 없이 바로 DELETE ② 나머지(무작위 UID bindings·login_logs 등)는
    컬렉션 나열로 찾아 삭제. 읽기 할당량(HTTP 429)으로 나열이 막히면 UNKNOWN 으로 정직하게 보고."""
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

    colls = ("urgent_messages", "vehicles", "daily_schedules", "submissions", "push_receipts", "news_views",
             "push_logs", "vehicle_login_logs", "monthly_inspections", "security_blocks", "security_audit_logs")
    blocked = False
    for coll in colls:
        docs = list_collection(token, coll)
        if docs is None:
            blocked = True
            continue
        for d in docs:
            did = doc_id_of(d)
            if field_str(d, "branchId") == BRANCH_ID or "zz_p1231hf" in did:
                delete(token, coll, did)
    bind_docs = list_collection(token, "bindings")
    if bind_docs is None:
        blocked = True
    else:
        for d in bind_docs:
            did = doc_id_of(d)
            if field_str(d, "phone") in (MGR_PHONE, P1, P2, P3, P4) or "zz_p1231hf" in did:
                delete(token, "bindings", did)

    if blocked:
        print("CHECK_LEFT UNKNOWN — Firestore 읽기 할당량(HTTP 429 Quota exceeded)으로 나열 조회 불가.")
        return
    left = 0
    for coll in colls:
        docs = list_collection(token, coll) or []
        for d in docs:
            if field_str(d, "branchId") == BRANCH_ID or "zz_p1231hf" in doc_id_of(d):
                left += 1
    for d in list_collection(token, "bindings") or []:
        if field_str(d, "phone") in (MGR_PHONE, P1, P2, P3, P4) or "zz_p1231hf" in doc_id_of(d):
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
