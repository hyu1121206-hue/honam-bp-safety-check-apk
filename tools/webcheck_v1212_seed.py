#!/usr/bin/env python3
"""호남안전ON v1.2.12 웹앱 E2E 검증용 임시 지사·차량·스케줄·제출·수신기록 (Cloud Shell · gcloud 로그인 필요).

    python3 tools/webcheck_v1211_seed.py create
        임시 지사 zz_web_branch("남원BP소팀" · 소팀장 "검증소팀장" 010-0000-0007)
        + 차량 zz_web_vehicle(999호 [검증] · 010-0000-0008 · 가입 완료)
    python3 tools/webcheck_v1211_seed.py schedule <date> <time> <scheduled|sent> [legacy|slot]
        그 날짜·시각의 스케줄 1건 생성(대상: zz_web_vehicle 만, 안전 문구 7개)
    python3 tools/webcheck_v1211_seed.py submission <date> <time> <worker> [legacy|slot] [weather] [photo]
        해당 회차의 제출 문서 생성(문구 7개 전부 체크 · 확인완료 · BP근무자 <worker>)
    python3 tools/webcheck_v1211_seed.py receipt <date> <time>
        앱 열기(app_open) 수신 기록 1건 (push_receipts/{date}_{branchId}_{vehicleId})
    python3 tools/webcheck_v1211_seed.py delschedule <docId>
    python3 tools/webcheck_v1212_seed.py hq
        임시 본부 관리자 hq_admins/01000000013("검증본부") — [안전뉴스] 탭 미리보기 검증용 (관리자 로그인 탭: 소팀명 비움·이름 "검증본부"·010-0000-0013·PIN 없음)
    python3 tools/webcheck_v1212_seed.py cleanup
        임시 지사·차량·본부 관리자 문서 + 바인딩 + 감사/로그인 기록 삭제

로그인 정보(임시 · 자리표시 번호):
 - 차량: 소팀명 "남원BP소팀" · 호출부호 "999호" · 핸드폰 010-0000-0008
 - 소팀장: 소팀명 "남원BP소팀" · 이름 "검증소팀장" · 핸드폰 010-0000-0007
 - 본부(임시): 소팀명 비움 · 이름 "검증본부" · 핸드폰 010-0000-0013 · PIN 없음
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
BRANCH_ID = "zz_web_branch"
VEHICLE_ID = "zz_web_vehicle"
VEHICLE_PHONE = "01000000008"
MANAGER_PHONE = "01000000007"
BRANCH_NAME = "남원BP소팀"
HQ_PHONE = "01000000013"
HQ_NAME = "검증본부"

MESSAGES = [
    "출동 지령 시 즉시 이동·출동 우선 원칙 준수 — 불필요한 업무로 출동이 지연되지 않도록",
    "교차로 진입 전 반드시 감속·좌우 확인 — 신호등 없는 교차로는 일시정지 후 안전 확인",
    "운행 전 차량 상태·타이어 상태 점검 — 이상 있으면 조치 후 운행",
    "사다리 설치 시 아웃트리거 반드시 설치 — 지반 상태·수평·고정 상태 확인",
    "현장 도착 후 주변 위험요소 먼저 확인 — 작업 전 안전장비 착용 상태 확인",
    "블랙아이스·도로 결빙 구간 주의 — 제설되지 않은 도로는 무리하게 진입 금지",
    "출동시간보다 안전한 도착이 우선입니다 — 오늘도 무사고로 복귀합시다.",
]

# 80x60 회색빛 JPEG (검증용 현장 사진 자리표시)
TINY_JPEG_B64 = (
    "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNywtQFdBRkxO"
    "UlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREyYVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09P"
    "T09PT09PT0//wAARCAA8AFADASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUF"
    "BAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVW"
    "V1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi"
    "4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAEC"
    "AxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVm"
    "Z2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq"
    "8vP09fb3+Pn6/9oADAMBAAIRAxEAPwC3RRRXccoUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAFFFFABRR"
    "RQAUUUUAFFFFABRRRQAUUUUAFFFFABRRRQAUUUUAf//Z"
)


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": bool(v)}
def i(v): return {"integerValue": str(int(v))}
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


def run_query(token, collection, field, value):
    body = {"structuredQuery": {
        "from": [{"collectionId": collection}],
        "where": {"fieldFilter": {"field": {"fieldPath": field}, "op": "EQUAL", "value": s(value)}},
    }}
    st, res = call("POST", f"{BASE}:runQuery", token, body)
    if st != 200 or not isinstance(res, list):
        return []
    docs = []
    for row in res:
        name = ((row or {}).get("document") or {}).get("name")
        if name:
            docs.append(name.rsplit("/", 1)[-1])
    return docs


def schedule_doc_id(date: str, time_str: str, kind: str) -> str:
    return f"{BRANCH_ID}_{date}" if kind == "legacy" else f"{BRANCH_ID}_{date}_{time_str}"


def submission_doc_id(date: str, time_str: str, kind: str) -> str:
    if kind == "legacy":
        return f"{BRANCH_ID}_{date}_{VEHICLE_ID}"
    return f"{BRANCH_ID}_{date}_{time_str.replace(':', '')}_{VEHICLE_ID}"


def main() -> int:
    mode = sys.argv[1] if len(sys.argv) > 1 else ""
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()

    if mode == "create":
        now_ms = int(time.time() * 1000)
        st, _ = call("PATCH", f"{BASE}/branches/{BRANCH_ID}", token, {"fields": {
            "name": s(BRANCH_NAME), "managerTitle": s("검증소팀장"), "managerName": s("검증소팀장"),
            "managerPhone": s(MANAGER_PHONE), "managerActive": b(True), "active": b(True),
            "approvalStatus": s("APPROVED"), "createdAt": ts(),
        }})
        print("create temp branch:", st)
        st, _ = call("PATCH", f"{BASE}/vehicles/{VEHICLE_ID}", token, {"fields": {
            "branchId": s(BRANCH_ID), "callsign": s("999호"), "area": s("검증"),
            "phone": s(VEHICLE_PHONE), "active": b(True), "registered": b(True),
            "joinedAtMs": i(now_ms), "lastLoginAtMs": i(now_ms), "isLoggedIn": b(True),
            "createdAt": ts(),
        }})
        print("create temp vehicle:", st)
        return 0

    if mode == "schedule":
        date, time_str, status = sys.argv[2], sys.argv[3], sys.argv[4]
        kind = sys.argv[5] if len(sys.argv) > 5 else "slot"
        now_ms = int(time.time() * 1000)
        doc_id = schedule_doc_id(date, time_str, kind)
        fields = {
            "branchId": s(BRANCH_ID), "date": s(date), "time": s(time_str), "mode": s("manual"),
            "status": s(status), "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(0),
            "targetVehicleIds": {"arrayValue": {"values": [s(VEHICLE_ID)]}},
            "safetyMessages": {"arrayValue": {"values": [s(m) for m in MESSAGES]}},
            "createdAt": ts(), "updatedAt": ts(),
        }
        if status == "sent":
            fields["sentAt"] = ts()
            fields["sentAtMs"] = i(now_ms)
        st, res = call("PATCH", f"{BASE}/daily_schedules/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})
        print("seed schedule:", doc_id, st, "" if st == 200 else res)
        return 0 if st == 200 else 1

    if mode == "submission":
        date, time_str, worker = sys.argv[2], sys.argv[3], sys.argv[4]
        kind = sys.argv[5] if len(sys.argv) > 5 else "legacy"
        weather = sys.argv[6] if len(sys.argv) > 6 else "폭설"
        photo = (sys.argv[7] == "photo") if len(sys.argv) > 7 else True
        doc_id = submission_doc_id(date, time_str, kind)
        sched_id = schedule_doc_id(date, time_str, kind)
        sub_ms = int(time.time() * 1000)
        fields = {
            "branchId": s(BRANCH_ID), "vehicleId": s(VEHICLE_ID), "callsign": s("999호"),
            "driverName": s("홍길동"), "date": s(date),
            "safetyMessages": {"arrayValue": {"values": [s(m) for m in MESSAGES]}},
            "checkedMessageIndices": {"arrayValue": {"values": [i(k) for k in range(len(MESSAGES))]}},
            "checkedItems": {"arrayValue": {"values": [
                s("음주·숙취 없음 확인"), s("차량 외관·타이어·등화·브레이크 점검"), s("블랙박스 및 아웃트리거 이상 없음"),
            ]}},
            "confirmText": s("확인완료"), "scheduledTime": s(time_str), "scheduleId": s(sched_id),
            "submittedAt": i(sub_ms), "weather": s(weather), "workerName": s(worker),
            "memo": s("검증용 임시 제출 — 폭설 대비 체인 점검"), "safetyMessageChecked": b(True),
        }
        if photo:
            fields["photoBase64"] = s(TINY_JPEG_B64)
        st, res = call("PATCH", f"{BASE}/submissions/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})
        print("seed submission:", doc_id, st, "" if st == 200 else res)
        return 0 if st == 200 else 1

    if mode == "receipt":
        date, time_str = sys.argv[2], sys.argv[3]
        doc_id = f"{date}_{BRANCH_ID}_{VEHICLE_ID}"
        now_ms = int(time.time() * 1000)
        fields = {
            "date": s(date), "branchId": s(BRANCH_ID), "vehicleId": s(VEHICLE_ID), "callsign": s("999호"),
            "scheduledTime": s(time_str), "receivedAtMs": i(now_ms), "openedAtMs": i(now_ms),
            "source": s("app_open"),
        }
        st, res = call("PATCH", f"{BASE}/push_receipts/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})
        print("seed receipt:", doc_id, st, "" if st == 200 else res)
        return 0 if st == 200 else 1

    if mode == "delschedule":
        doc_id = sys.argv[2]
        st, _ = call("DELETE", f"{BASE}/daily_schedules/{urllib.parse.quote(doc_id, safe='')}", token)
        print("delete schedule:", doc_id, st)
        return 0

    if mode == "hq":
        fields = {
            "name": s(HQ_NAME), "phone": s(HQ_PHONE), "pinHash": {"nullValue": None},
            "approvalStatus": s("APPROVED"), "createdAt": ts(), "approvedAt": ts(),
        }
        st, res = call("PATCH", f"{BASE}/hq_admins/{HQ_PHONE}", token, {"fields": fields})
        print("seed temp hq admin:", st, "" if st == 200 else res)
        return 0 if st == 200 else 1

    if mode == "check":
        left = 0
        for coll, field in (("submissions", "branchId"), ("daily_schedules", "branchId"),
                            ("push_receipts", "branchId"), ("news_views", "branchId"),
                            ("monthly_inspections", "branchId"), ("vehicles", "branchId"),
                            ("vehicle_login_logs", "branchId")):
            ids = run_query(token, coll, field, BRANCH_ID)
            if ids:
                left += len(ids)
            print(f"left {coll}:", ids)
        for coll, field, val in (("bindings", "branchId", BRANCH_ID), ("bindings", "vehicleId", VEHICLE_ID),
                                 ("bindings", "phone", HQ_PHONE), ("hq_admins", "phone", HQ_PHONE)):
            ids = run_query(token, coll, field, val) if coll != "hq_admins" else []
            if ids:
                left += len(ids)
            print(f"left {coll}/{field}={val}:", ids)
        st, _ = call("GET", f"{BASE}/hq_admins/{HQ_PHONE}", token)
        print("get hq_admins temp (404 expected):", st)
        if st == 200:
            left += 1
        st, _ = call("GET", f"{BASE}/branches/{BRANCH_ID}", token)
        print("get branch temp (404 expected):", st)
        if st == 200:
            left += 1
        print("CHECK_1212_LEFT", left, "CLEAN" if left == 0 else "NOT_CLEAN")
        return 0 if left == 0 else 1

    if mode == "cleanup":
        for coll, field in (("submissions", "branchId"), ("daily_schedules", "branchId"),
                            ("push_receipts", "branchId"), ("news_views", "branchId"),
                            ("monthly_inspections", "branchId"), ("vehicles", "branchId"),
                            ("vehicle_login_logs", "branchId")):
            for did in run_query(token, coll, field, BRANCH_ID):
                st, _ = call("DELETE", f"{BASE}/{coll}/{urllib.parse.quote(did, safe='')}", token)
                print(f"delete {coll}/{did}:", st)
        for uid in run_query(token, "bindings", "vehicleId", VEHICLE_ID):
            st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
            print(f"delete bindings/{uid}:", st)
        for uid in run_query(token, "bindings", "branchId", BRANCH_ID):
            st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
            print(f"delete bindings/{uid}:", st)
        # 임시 본부(검증본부) 바인딩 + 감사 로그 + hq_admins 문서
        for uid in run_query(token, "bindings", "phone", HQ_PHONE):
            for log_id in run_query(token, "security_audit_logs", "uid", uid):
                st, _ = call("DELETE", f"{BASE}/security_audit_logs/{log_id}", token)
                print(f"delete security_audit_logs/{log_id}:", st)
            st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
            print(f"delete bindings/{uid}:", st)
        st, _ = call("DELETE", f"{BASE}/hq_admins/{HQ_PHONE}", token)
        print("delete hq_admins temp:", st)
        st, _ = call("DELETE", f"{BASE}/branches/{BRANCH_ID}", token)
        print("delete branch:", st)
        print("CLEANUP_1212_DONE")
        return 0

    print("usage: create | schedule ... | submission ... | receipt ... | delschedule <docId> | hq | cleanup")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
