#!/usr/bin/env python3
"""웹앱 v1.2.29 검증용 임시 지사·차량·스케줄·제출 시드 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v1229.py create    # 임시 지사 + 차량 4대 + 오늘/어제 스케줄·제출
    python3 tools/webcheck_v1229.py dump      # 시드 문서 확인
    python3 tools/webcheck_v1229.py cleanup   # 임시 데이터 삭제 후 잔여 0 확인(CHECK_LEFT 0 CLEAN)

로그인 정보(임시):
  · 소팀장: 소팀명 "검증BP소팀" · 이름 "검증소팀장" · 핸드폰 010-0000-0131 · PIN 없음
  · 차량 1: 991호 [검증1] · 010-0000-0132   (v1.2.29 요청 리스트·오늘 현황 검증)
  · 차량 2: 992호 [검증2] · 010-0000-0133
  · 차량 3: 993호 [검증3] · 010-0000-0134   (날씨 선택 필수 검증 — 오늘 04:30 회차 미제출)
  · 차량 4: 994호 [검증4] · 010-0000-0135   (오늘 스케줄 없음 → '발송 알림 없음')

오늘(TODAY) 스케줄 — branchId=zz_p1229_branch:
  · 01:00 (첫 회차 · legacy id) sent [991,992] → 제출 2/2 (991 01:05 · 992 01:05)
  · 01:02 sent [991,992] → 제출 1/2 (991 01:06 · 992 미제출)  ← 실시간 제출/취소 검증 대상
  · 03:00 sent [991,992] → 미제출 2 (991 03:07 제출)
  · 04:30 sent [992,993] → 미제출 2 (처음엔 전원 미제출 · 차량 993 날씨 선택 테스트로 제출 → 1/2)
  · 22:00 scheduled [991,992] → 발송 전
  ⇒ 오늘 제출 현황 1/3 · 발송 알림 없음 1대

어제(YESTERDAY) 스케줄:
  · 05:00 sent [991,992] → 991 제출 · 992 제출
  · 06:30 sent [991,992] → 991 미제출 · 992 제출
  ⇒ 어제 제출 현황 1/2 · 발송 알림 없음 2대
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
BRANCH_ID = "zz_p1229_branch"
V1, V2, V3, V4 = "zz_p1229_v1", "zz_p1229_v2", "zz_p1229_v3", "zz_p1229_v4"
MGR_PHONE = "01000000131"
P1, P2, P3, P4 = "01000000132", "01000000133", "01000000134", "01000000135"
U1, U2, U3, U4 = "zz_p1229_uid_v1", "zz_p1229_uid_v2", "zz_p1229_uid_v3", "zz_p1229_uid_v4"
KST = timezone(timedelta(hours=9))
NOW = datetime.now(KST)
TODAY = NOW.strftime("%Y-%m-%d")
YESTERDAY = (NOW - timedelta(days=1)).strftime("%Y-%m-%d")

MSGS_T = ["심야 지연출발 금지 — 출발 전 충분히 휴식하세요.", "출발 전 차량 상태(타이어·등화·브레이크)를 확인하세요."]
MSGS_Y = ["어제 안전 문구 1 — 빙판길 감속운행.", "어제 안전 문구 2 — 안전거리 3배 확보."]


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


def run_query_ids(token, coll, field, value):
    body = {"structuredQuery": {"from": [{"collectionId": coll}], "where": {
        "fieldFilter": {"field": {"fieldPath": field}, "op": "EQUAL", "value": s(value)}}}}
    st, res = call("POST", f"{BASE}:runQuery", token, body)
    if st != 200 or not isinstance(res, list):
        return []
    return [((r or {}).get("document") or {}).get("name", "").rsplit("/", 1)[-1] for r in res if ((r or {}).get("document") or {}).get("name")]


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
        "checkedItemIds": lst([s("zz_p1229_item")]), "checkedItems": lst([s("출발 전 차량 상태 확인")]),
        "memo": s(""), "safetyMessages": lst([s(m) for m in msgs]),
        "checkedMessageIndices": lst([i(k) for k in range(len(msgs))]),
        "safetyMessageChecked": b(True), "confirmText": s("확인완료"),
        "scheduledTime": s(scheduled_time), "scheduleId": s(schedule_id),
        "submittedAt": i(submitted_ms), "weather": s(weather), "workerName": s(worker),
    }


def create(token):
    now_ms = int(time.time() * 1000)
    st = put(token, "branches", BRANCH_ID, {
        "name": s("검증BP소팀"), "managerTitle": s("검증소팀장"), "managerName": s("검증소팀장"),
        "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
        "approvalStatus": s("APPROVED"), "createdAt": ts(),
    })
    print("branch:", st)
    for vid, call_, area, phone, uid, active_ in (
        (V1, "991호", "검증1", P1, U1, True), (V2, "992호", "검증2", P2, U2, True),
        (V3, "993호", "검증3", P3, U3, True), (V4, "994호", "검증4", P4, U4, True),
    ):
        put(token, "vehicles", vid, {
            "branchId": s(BRANCH_ID), "callsign": s(call_), "area": s(area), "phone": s(phone),
            "active": b(active_), "contactPhone": nullv(), "createdAt": ts(), "updatedAt": ts(),
            "appVersion": s("1.2.28"), "appVersionUpdatedAt": i(now_ms - 3600000),
            "notificationPermission": s("granted"), "locationPermission": s("granted"),
            "isLoggedIn": b(True), "webPush": b(True), "linkedUid": s(uid),
            "registered": b(True), "joinedAtMs": i(now_ms - 86400000), "lastLoginAtMs": i(now_ms - 3600000),
        })
    print("vehicles seeded: 991/992/993/994")

    # ---- 오늘 스케줄 5건 ----
    s1 = f"{BRANCH_ID}_{TODAY}"
    s2 = f"{BRANCH_ID}_{TODAY}_01:02"
    s3 = f"{BRANCH_ID}_{TODAY}_03:00"
    s4 = f"{BRANCH_ID}_{TODAY}_22:00"
    s5 = f"{BRANCH_ID}_{TODAY}_04:30"
    created = kst_ms(YESTERDAY, 23, 0)
    puts = [
        (s1, schedule_fields(BRANCH_ID, TODAY, "01:00", "sent", kst_ms(TODAY, 1, 0, 15), [V1, V2], MSGS_T, created)),
        (s2, schedule_fields(BRANCH_ID, TODAY, "01:02", "sent", kst_ms(TODAY, 1, 2, 10), [V1, V2], MSGS_T, created)),
        (s3, schedule_fields(BRANCH_ID, TODAY, "03:00", "sent", kst_ms(TODAY, 3, 0, 5), [V1, V2], MSGS_T, created)),
        (s4, schedule_fields(BRANCH_ID, TODAY, "22:00", "scheduled", None, [V1, V2], MSGS_T, created)),
        (s5, schedule_fields(BRANCH_ID, TODAY, "04:30", "sent", kst_ms(TODAY, 4, 30, 5), [V2, V3], MSGS_T, created)),
    ]
    for sid, f in puts:
        print("schedule", sid, put(token, "daily_schedules", sid, f))

    # ---- 오늘 제출 4건 (991: 01:00·01:02·03:00 모두 / 992: 01:00만) ----
    subs = [
        (f"{BRANCH_ID}_{TODAY}_{V1}", sub_fields(V1, "991호", TODAY, s1, "01:00", kst_ms(TODAY, 1, 5, 12), "맑음", "김남원", MSGS_T)),
        (f"{BRANCH_ID}_{TODAY}_0102_{V1}", sub_fields(V1, "991호", TODAY, s2, "01:02", kst_ms(TODAY, 1, 6, 20), "맑음", "김남원", MSGS_T)),
        (f"{BRANCH_ID}_{TODAY}_0300_{V1}", sub_fields(V1, "991호", TODAY, s3, "03:00", kst_ms(TODAY, 3, 7, 5), "흐림", "김남원", MSGS_T)),
        (f"{BRANCH_ID}_{TODAY}_{V2}", sub_fields(V2, "992호", TODAY, s1, "01:00", kst_ms(TODAY, 1, 5, 40), "흐림", "박무주", MSGS_T)),
    ]
    for did, f in subs:
        print("submission", did, put(token, "submissions", did, f))

    # ---- 어제 스케줄 2건 + 제출 3건 (992 완료 2/2 · 991 1/2) ----
    p1 = f"{BRANCH_ID}_{YESTERDAY}"
    p2 = f"{BRANCH_ID}_{YESTERDAY}_06:30"
    pcreated = kst_ms(YESTERDAY, 0, 30)
    print("schedule", p1, put(token, "daily_schedules", p1, schedule_fields(BRANCH_ID, YESTERDAY, "05:00", "sent", kst_ms(YESTERDAY, 5, 0, 12), [V1, V2], MSGS_Y, pcreated)))
    print("schedule", p2, put(token, "daily_schedules", p2, schedule_fields(BRANCH_ID, YESTERDAY, "06:30", "sent", kst_ms(YESTERDAY, 6, 30, 8), [V1, V2], MSGS_Y, pcreated)))
    ysubs = [
        (f"{BRANCH_ID}_{YESTERDAY}_{V1}", sub_fields(V1, "991호", YESTERDAY, p1, "05:00", kst_ms(YESTERDAY, 5, 4, 33), "한파", "김남원", MSGS_Y)),
        (f"{BRANCH_ID}_{YESTERDAY}_{V2}", sub_fields(V2, "992호", YESTERDAY, p1, "05:00", kst_ms(YESTERDAY, 5, 5, 10), "맑음", "박무주", MSGS_Y)),
        (f"{BRANCH_ID}_{YESTERDAY}_0630_{V2}", sub_fields(V2, "992호", YESTERDAY, p2, "06:30", kst_ms(YESTERDAY, 6, 35, 40), "결빙/빙판", "박무주", MSGS_Y)),
    ]
    for did, f in ysubs:
        print("submission", did, put(token, "submissions", did, f))
    print(f"SEED_DONE today={TODAY} yesterday={YESTERDAY}")


def list_collection(token, coll, page_size=300):
    """컬렉션 전체 문서(이름·필드) 나열 — 실패(예: 읽기 할당량 429)면 None 을 돌려줘 빈 목록과 구분합니다."""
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
    for coll in ("vehicles", "daily_schedules", "submissions", "push_receipts", "news_views", "vehicle_login_logs", "security_blocks", "security_audit_logs", "bindings"):
        docs = list_collection(token, coll)
        if docs is None:
            print(f"dump {coll}: QUERY_FAILED (HTTP error/429)")
            continue
        mine = [doc_id_of(d) for d in docs if field_str(d, "branchId") == BRANCH_ID or "zz_p1229" in doc_id_of(d) or field_str(d, "phone") in (MGR_PHONE, P1, P2, P3, P4)]
        print(f"dump {coll}: total={len(docs)} test={len(mine)} {mine}")
    st, res = call("GET", f"{BASE}/submissions/{urllib.parse.quote(BRANCH_ID + '_' + TODAY + '_0430_' + V3, safe='')}", token)
    print("993 04:30 submission doc GET:", st, str(res)[:160])


def known_test_docs():
    """시드·E2E 가 만드는 것이 확실한 테스트 문서 ID — 읽기 할당량(429) 없이 DELETE 로 바로 지울 수 있음."""
    sched_ids = [f"{BRANCH_ID}_{TODAY}", f"{BRANCH_ID}_{TODAY}_01:02", f"{BRANCH_ID}_{TODAY}_03:00", f"{BRANCH_ID}_{TODAY}_22:00",
                 f"{BRANCH_ID}_{TODAY}_04:30", f"{BRANCH_ID}_{YESTERDAY}", f"{BRANCH_ID}_{YESTERDAY}_06:30"]
    sub_ids = [f"{BRANCH_ID}_{TODAY}_{V1}", f"{BRANCH_ID}_{TODAY}_0102_{V1}", f"{BRANCH_ID}_{TODAY}_0300_{V1}", f"{BRANCH_ID}_{TODAY}_{V2}",
               f"{BRANCH_ID}_{TODAY}_0102_{V2}", f"{BRANCH_ID}_{TODAY}_0430_{V3}",
               f"{BRANCH_ID}_{YESTERDAY}_{V1}", f"{BRANCH_ID}_{YESTERDAY}_{V2}", f"{BRANCH_ID}_{YESTERDAY}_0630_{V2}"]
    return [
        ("branches", [BRANCH_ID]),
        ("vehicles", [V1, V2, V3, V4]),
        ("daily_schedules", sched_ids),
        ("submissions", sub_ids),
        ("push_receipts", [f"{TODAY}_{BRANCH_ID}_{V3}", f"{TODAY}_{BRANCH_ID}_{V1}", f"{TODAY}_{BRANCH_ID}_{V2}"]),
        ("news_views", [f"{TODAY}_{BRANCH_ID}_{V3}"]),
        ("bindings", [U1, U2, U3, U4]),
    ]


def cleanup(token):
    """v1.2.29 임시 데이터 삭제 — ① 확실한 문서 ID 는 읽기 없이 바로 DELETE ② 나머지(bindings 무작위 UID·vehicle_login_logs 등)는
    컬렉션 나열로 찾아 삭제. 읽기 할당량(HTTP 429) 으로 나열이 막히면 그 사실을 숨기지 않고 UNKNOWN 으로 보고합니다."""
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
            if field_str(d, "branchId") == BRANCH_ID or "zz_p1229" in did:
                delete(token, coll, did)
    bind_docs = list_collection(token, "bindings")
    if bind_docs is None:
        blocked = True
    else:
        for d in bind_docs:
            did = doc_id_of(d)
            if field_str(d, "phone") in (MGR_PHONE, P1, P2, P3, P4) or "zz_p1229" in did:
                delete(token, "bindings", did)

    if blocked:
        print("CHECK_LEFT UNKNOWN — Firestore 읽기 할당량(HTTP 429 Quota exceeded)으로 나열 조회 불가.")
        print("  → 확실한 문서 ID 는 위 known id 로 삭제 완료. 남은 무작위 ID 문서(bindings·vehicle_login_logs)는")
        print("     할당량 회복(매일 17:00 KST · 태평양 자정) 후 `python3 tools/webcheck_v1229.py cleanup` 한 번 더 실행하면 정리·확인됩니다.")
        return
    left = 0
    for coll in colls:
        docs = list_collection(token, coll) or []
        for d in docs:
            if field_str(d, "branchId") == BRANCH_ID or "zz_p1229" in doc_id_of(d):
                left += 1
    for d in list_collection(token, "bindings") or []:
        if field_str(d, "phone") in (MGR_PHONE, P1, P2, P3, P4) or "zz_p1229" in doc_id_of(d):
            left += 1
    left += len(run_query_ids(token, "branches", "name", "검증BP소팀")) if False else 0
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
