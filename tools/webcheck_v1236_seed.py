#!/usr/bin/env python3
"""웹앱 v1.2.36 관리자 현황 3탭·발송 내역 2탭·정기점검 관리자 답변·날씨 검증용 임시 지사·차량·스케줄·제출·다짐·점검·긴급 시드 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v1236_seed.py create    # 임시 지사 zz_v1236_branch + 차량 2대 + 오늘 스케줄/제출/다짐/정기점검/긴급
    python3 tools/webcheck_v1236_seed.py dump      # 시드 문서 확인
    python3 tools/webcheck_v1236_seed.py cleanup   # 임시 데이터 삭제 후 잔여 0 확인(CHECK_LEFT 0 CLEAN)

로그인 정보(임시):
  · 소팀장: 소팀명 "검증BP소팀" · 이름 "검증소팀장" · 핸드폰 010-0000-0181 · PIN 없음
  · 차량 1 (zz_v1236_v1): 981호 [검증1] · 010-0000-0182  (오늘 08:00·20:00 제출 완료 · 야간 다짐 정상 · 정기점검 3종 완료)
  · 차량 2 (zz_v1236_v2): 982호 [검증2] · 010-0000-0183  (오늘 08:00·20:00 미제출 · 구버전 1.2.35 · 정기점검 미제출)
"""
from __future__ import annotations

import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH_ID = "zz_v1236_branch"
V1, V2 = "zz_v1236_v1", "zz_v1236_v2"
MGR_PHONE = "01000000181"
P1, P2 = "01000000182", "01000000183"
U1, U2 = "zz_v1236_uid_v1", "zz_v1236_uid_v2"
INSP_LADDER = "zz_v1236_insp_ladder_v1"
INSP_BLACKBOX = "zz_v1236_insp_blackbox_v1"
INSP_EXT = "zz_v1236_insp_ext_v1"
URGENT_ID = "zz_v1236_urgent1"
KST = timezone(timedelta(hours=9))
NOW = datetime.now(KST)
TODAY = NOW.strftime("%Y-%m-%d")
MONTH = TODAY[:7]
QUARTER = f"{TODAY[:4]}-Q{(int(TODAY[5:7]) - 1) // 3 + 1}"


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
        "status": s(status), "createdAtMs": i(created_ms), "appVersion": s("1.2.36"),
    }


MSGS = ["심야 지연출발 금지 — 출발 전 충분히 휴식하세요.", "출발 전 차량 상태(타이어·등화·브레이크)를 확인하세요."]


def sched_fields(branch, date, time, status, targets, sent_ms):
    created = {"timestampValue": datetime(int(date[:4]), int(date[5:7]), int(date[8:10]), 0, 10, tzinfo=KST).astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")}
    return {
        "branchId": s(branch), "date": s(date), "time": s(time), "mode": s("manual"),
        "rangeStart": nullv(), "rangeEnd": nullv(), "safetyMessages": {"arrayValue": {"values": [s(m) for m in MSGS]}},
        "targetVehicleIds": {"arrayValue": {"values": [s(t) for t in targets]}},
        "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(0),
        "status": s(status), "sentAt": i(sent_ms) if sent_ms else nullv(),
        "sentCount": i(len(targets)) if sent_ms else nullv(),
        "createdAt": created, "updatedAt": ts(),
    }


def sub_fields(branch, vid, callsign, date, time, submitted_ms, worker):
    return {
        "branchId": s(branch), "vehicleId": s(vid), "callsign": s(callsign), "driverName": s(""),
        "date": s(date), "checkedItemIds": {"arrayValue": {"values": []}}, "checkedItems": {"arrayValue": {"values": []}},
        "memo": s(""), "safetyMessages": {"arrayValue": {"values": [s(m) for m in MSGS]}},
        "checkedMessageIndices": {"arrayValue": {"values": [i(0), i(1)]}}, "safetyMessageChecked": b(True),
        "confirmText": s("확인완료"), "scheduledTime": s(time), "scheduleId": s(f"{branch}_{date}_{time}"),
        "submittedAt": i(submitted_ms), "weather": s("맑음"), "workerName": s(worker),
    }


def insp_fields(kind, quarter_or_month, date, created_ms, vehicle, callsign):
    is_ext = kind == "extinguisher"
    return {
        "type": s(kind), "branchId": s(BRANCH_ID), "branchName": s("검증BP소팀"),
        "vehicleId": s(vehicle), "callsign": s(callsign), "area": s("검증1"),
        "month": s(MONTH), "quarter": s(QUARTER), "date": s(date), "createdAtMs": i(created_ms),
        "blackboxType": s("일반" if kind == "blackbox" else ""), "items": {"mapValue": {"fields": {}}},
        "versionDate": s(TODAY if kind == "blackbox" else ""), "notes": s(""),
        "hasIssue": b(False), "photos": {"arrayValue": {"values": []}},
        "inspectorName": s(callsign),
    }


def create(token):
    now_ms = int(time.time() * 1000)
    print("branch:", put(token, "branches", BRANCH_ID, {
        "name": s("검증BP소팀"), "managerTitle": s("검증소팀장"), "managerName": s("검증소팀장"),
        "managerPhone": s(MGR_PHONE), "managerActive": b(True), "active": b(True),
        "approvalStatus": s("APPROVED"), "createdAt": ts(),
    }))
    for vid, call_, area, phone, uid, ver, extra in (
        (V1, "981호", "검증1", P1, U1, "1.2.36", {"isLoggedIn": b(True), "notificationPermission": s("granted"), "locationPermission": s("granted")}),
        (V2, "982호", "검증2", P2, U2, "1.2.35", {"isLoggedIn": b(True), "notificationPermission": s("granted"), "locationPermission": s("granted")}),
    ):
        fields = {
            "branchId": s(BRANCH_ID), "callsign": s(call_), "area": s(area), "phone": s(phone),
            "active": b(True), "contactPhone": nullv(), "createdAt": ts(), "updatedAt": ts(),
            "appVersion": s(ver), "appVersionUpdatedAt": i(now_ms - 3600000),
            "linkedUid": s(uid), "registered": b(True), "joinedAtMs": i(now_ms - 86400000),
            "lastLoginAtMs": i(now_ms - 3600000),
            "boundDeviceId": nullv(), "boundAt": nullv(),
        }
        fields.update(extra)
        print("vehicle", vid, put(token, "vehicles", vid, fields))

    # 오늘 스케줄 — 08:00 주간 발송(v1 제출 · v2 미제출), 20:00 야간 발송(v1 제출 · v2 미제출)
    for time_, status, targets, sent_ms in (
        ("08:00", "sent", [V1, V2], kst_ms(TODAY, 8, 0)),
        ("20:00", "sent", [V1, V2], kst_ms(TODAY, 20, 0)),
    ):
        sid = f"{BRANCH_ID}_{TODAY}_{time_}"
        print("schedule", status, sid, put(token, "daily_schedules", sid, sched_fields(BRANCH_ID, TODAY, time_, status, targets, sent_ms)))

    for vid, call_, time_, hh, mm, worker in (
        (V1, "981호", "08:00", 8, 5, "김주간"),
        (V1, "981호", "20:00", 20, 5, "김야간"),
    ):
        sbid = f"{BRANCH_ID}_{TODAY}_{time_}_{vid}"
        print("submission", sbid, put(token, "submissions", sbid, sub_fields(BRANCH_ID, vid, call_, TODAY, time_, kst_ms(TODAY, hh, mm), worker)))

    # 오늘안전다짐 — v1 주간(정상)·야간(정상) → 현재 야간 교대 안전다짐 1/2 (v2 미작성)
    for shift, hh, mm, txt in (
        ("day", 8, 15, "오늘도 서두르지 않고 안전하게 출동하겠습니다."),
        ("night", 20, 15, "야간에도 안전거리를 지키고 천천히 운행하겠습니다."),
    ):
        pid = f"{BRANCH_ID}_{V1}_{TODAY}_{shift}"
        print("pledge", shift, put(token, "safety_pledges", pid, pledge_fields(
            BRANCH_ID, V1, "981호", TODAY, shift, "김정상" if shift == "day" else "김야간", txt, "on_time", kst_ms(TODAY, hh, mm))))

    # 정기점검 3종 — v1 완료(이달 사다리·블랙박스 + 이번 분기 소화기) → 요약 KPI 정기점검 1/2
    for doc_id, kind, qm, created in (
        (INSP_LADDER, "ladder", MONTH, now_ms - 7200000),
        (INSP_BLACKBOX, "blackbox", MONTH, now_ms - 7100000),
        (INSP_EXT, "extinguisher", QUARTER, now_ms - 7000000),
    ):
        print("inspection", doc_id, put(token, "monthly_inspections", doc_id, insp_fields(kind, qm, TODAY, created, V1, "981호")))

    # 긴급 메시지 1건(대상 2대 · 확인 0) → 발송 내역 [긴급 발송 2] 배지
    print("urgent", put(token, "urgent_messages", URGENT_ID, {
        "branchId": s(BRANCH_ID), "branchIds": {"arrayValue": {"values": [s(BRANCH_ID)]}},
        "dateKey": s(TODAY), "title": s("폭설 대비 긴급 안전 안내"), "body": s("폭설·결빙 구간 서행 운행하세요."),
        "targetVehicleIds": {"arrayValue": {"values": [s(V1), s(V2)]}},
        "targets": {"mapValue": {"fields": {
            V1: {"mapValue": {"fields": {"status": s("pending"), "ackText": s(""), "sendCount": i(0)}}},
            V2: {"mapValue": {"fields": {"status": s("pending"), "ackText": s(""), "sendCount": i(0)}}},
        }}},
        "createdByName": s("검증소팀장"), "createdByRole": s("branch_manager"), "createdByBranchId": s(BRANCH_ID),
        "createdAt": i(now_ms - 600000), "deleted": b(False), "maxSends": i(10), "intervalMs": i(180000),
        "ackMode": s("text"),
    }))
    print(f"SEED_DONE today={TODAY} branch={BRANCH_ID} month={MONTH} quarter={QUARTER}")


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
                or "zz_v1236" in doc_id_of(d) or field_str(d, "phone") in (MGR_PHONE, P1, P2)]
        print(f"dump {coll}: total={len(docs)} test={len(mine)} {mine}")


def known_test_docs():
    return [
        ("branches", [BRANCH_ID]),
        ("vehicles", [V1, V2]),
        ("daily_schedules", [f"{BRANCH_ID}_{TODAY}_08:00", f"{BRANCH_ID}_{TODAY}_20:00"]),
        ("submissions", [f"{BRANCH_ID}_{TODAY}_08:00_{V1}", f"{BRANCH_ID}_{TODAY}_20:00_{V1}"]),
        ("safety_pledges", [f"{BRANCH_ID}_{V1}_{TODAY}_day", f"{BRANCH_ID}_{V1}_{TODAY}_night"]),
        ("monthly_inspections", [INSP_LADDER, INSP_BLACKBOX, INSP_EXT]),
        ("urgent_messages", [URGENT_ID]),
        ("bindings", [U1, U2]),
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
            if field_str(d, "branchId") == BRANCH_ID or "zz_v1236" in did:
                delete(token, coll, did)
    bind_docs = list_collection(token, "bindings")
    if bind_docs is None:
        blocked = True
    else:
        for d in bind_docs:
            did = doc_id_of(d)
            if field_str(d, "phone") in (MGR_PHONE, P1, P2) or "zz_v1236" in did or did in (U1, U2):
                delete(token, "bindings", did)

    if blocked:
        print("CHECK_LEFT UNKNOWN — Firestore 나열 조회 불가")
        return
    left = 0
    for coll in ALL_COLLS:
        docs = list_collection(token, coll) or []
        for d in docs:
            if field_str(d, "branchId") == BRANCH_ID or "zz_v1236" in doc_id_of(d):
                left += 1
    for d in list_collection(token, "bindings") or []:
        if field_str(d, "phone") in (MGR_PHONE, P1, P2) or "zz_v1236" in doc_id_of(d) or doc_id_of(d) in (U1, U2):
            left += 1
    br = list_collection(token, "branches") or []
    if any(doc_id_of(d) == BRANCH_ID for d in br):
        left += 1
    print(f"CHECK_LEFT {left} {'CLEAN' if left == 0 else 'DIRTY'}")


def get_access_token() -> str:
    env_tok = os.environ.get("GOOGLE_OAUTH_ACCESS_TOKEN", "").strip()
    if env_tok:
        return env_tok
    sa_path = os.environ.get("GOOGLE_APPLICATION_CREDENTIALS", "").strip()
    if sa_path and os.path.exists(sa_path):
        from google.auth.transport.requests import Request
        from google.oauth2 import service_account
        creds = service_account.Credentials.from_service_account_file(sa_path, scopes=["https://www.googleapis.com/auth/cloud-platform"])
        creds.refresh(Request())
        return creds.token
    return subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()


def main():
    if len(sys.argv) < 2 or sys.argv[1] not in ("create", "dump", "cleanup"):
        print(__doc__)
        return 1
    token = get_access_token()
    {"create": create, "dump": dump, "cleanup": cleanup}[sys.argv[1]](token)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
