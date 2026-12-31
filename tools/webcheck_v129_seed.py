#!/usr/bin/env python3
"""호남안전ON v1.2.9 실브라우저 E2E 시드 (Cloud Shell · gcloud 로그인 필요).

임시 지사 2곳 + 차량 3대 + 오늘 스케줄·제출·수신기록·안전뉴스·정기점검 기록을 만든다.
  · zz_web_branch  "남원BP소팀" (검증소팀장 · 010-0000-0007)
      - zz_web_vehicle  (999호 [검증])  : 가입 완료·웹앱 사용·로그인됨
          * 19:30 발송 완료 스케줄은 미제출(❌ 12-31 19:30 미제출) — 상태 배지 '미제출 1회'/'미제출 1대' 검증
          * 18:33:14 제출 기록은 삭제된 18:00 회차의 잔여 제출(고아 제출) — 마지막 제출 12-31 18:33:14 검증
          * 확인(앱 열기) 수신 기록 15:40 · 안전뉴스 2/3건 (6회) · 블랙박스/사다리 완료 · 소화기 미제출
      - zz_web_vehicle2 (998호 [검증2]) : 가입 완료 · 23:50 예정 회차(⏳ 12-31 23:50 예정 · 발송 전)
  · zz_web_branch2 "북광주BP소팀" (검증소팀장2 · 010-0000-0010)
      - zz_web_vehicle3 (997호 [북광주]): 19:00 발송·제출 완료(✅ 12-31 19:00 완료 (12-31 19:05:07)) → '전원 제출'
  · 아코디언: 소팀 2곳 → 첫 소팀(남원BP소팀)만 기본 펼침, 북광주BP소팀은 기본 접힘

v1.2.9 추가: 30일 지난 vehicle_login_logs 3건 · push_receipts 3건 + 20일 지난(보존 대상) 각 1건 → 원터치 DB 정리 검증
  · economyMode ON/OFF 실시간 반영 · 접힌 소팀 실시간 구독 끄기 검증

정리: python3 tools/webcheck_v129_seed.py cleanup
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
B1 = "zz_web_branch"
B2 = "zz_web_branch2"
V1 = "zz_web_vehicle"
V2 = "zz_web_vehicle2"
V3 = "zz_web_vehicle3"
HQ_PHONE = "01000000012"  # 임시 본부 관리자(검증본부) — 관리자 로그인으로 현황 탭 확인용
PHONES = {V1: "01000000008", V2: "01000000009", V3: "01000000011"}
KST = ZoneInfo("Asia/Seoul")
NOW = datetime.now(KST)
DATE = NOW.strftime("%Y-%m-%d")
MONTH = NOW.strftime("%Y-%m")
QUARTER = f"{NOW.year}-Q{(NOW.month - 1) // 3 + 1}"
MESSAGES = [
    "교차로 진입 전 반드시 감속·좌우 확인 — 신호등 없는 교차로는 일시정지 후 안전 확인",
    "관제 출동 보고 후 출발 원칙 준수, 무보고 출발 금지 — 01시 이후 심야 지연출발은 휴게시간 사용 외 소명 불가.",
    "심야 졸음운전 주의 — 졸음이 느껴지면 무리한 운행 금지, 안전한 곳에 정차·휴식",
    "어두운 도로 보행자·장애물 확인 — 산간·외곽 도로 야생동물 출현 각별 주의, 급핸들 조작 금지",
    "사다리 설치 시 아웃트리거 반드시 설치 — 지반 상태·수평·고정 상태 확인",
    "새벽 서리·살얼음 주의 — 어두운 결빙 구간은 특히 감속 운행",
    "추운 새벽일수록 서두르지 마세요 — 안전한 도착이 가장 빠른 출동입니다.",
]


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": v}
def i(v): return {"integerValue": str(int(v))}
def arr(vals): return {"arrayValue": {"values": vals}}
def mapv(d): return {"mapValue": {"fields": {k: s(v) for k, v in d.items()}}}


def ts(epoch_ms=None):
    if epoch_ms is None:
        return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}
    return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(epoch_ms / 1000))}


def today_ms(hh, mm, ss=0):
    dt = NOW.replace(hour=hh, minute=mm, second=ss, microsecond=0)
    return int(dt.timestamp() * 1000)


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
    st, _ = call("PATCH", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})
    print(f"seed {coll}/{doc_id}: {st}")
    return st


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


def cleanup(token):
    # 임시 본부 관리자 + 그 바인딩 삭제
    st, _ = call("DELETE", f"{BASE}/hq_admins/{HQ_PHONE}", token)
    print("delete hq_admins/HQ:", st)
    for uid in run_query(token, "bindings", "phone", HQ_PHONE):
        st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
        print(f"delete bindings/{uid}:", st)
    for bid, vid in ((B1, V1), (B2, V3)):
        for coll, field in (("submissions", "branchId"), ("daily_schedules", "branchId"),
                            ("push_receipts", "branchId"), ("news_views", "branchId"),
                            ("monthly_inspections", "branchId"), ("vehicle_login_logs", "branchId"),
                            ("vehicles", "branchId")):
            for did in run_query(token, coll, field, bid):
                st, _ = call("DELETE", f"{BASE}/{coll}/{urllib.parse.quote(did, safe='')}", token)
                print(f"delete {coll}/{did}: {st}")
        for uid in run_query(token, "bindings", "vehicleId", vid):
            st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
            print(f"delete bindings/{uid}: {st}")
        for uid in run_query(token, "bindings", "branchId", bid):
            st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
            print(f"delete bindings/{uid}: {st}")
        if bid == B1:
            # B1 의 두 번째 차량 정리
            for coll in ("submissions", "daily_schedules", "push_receipts", "news_views",
                         "monthly_inspections", "vehicle_login_logs"):
                for did in run_query(token, coll, "vehicleId", V2):
                    st, _ = call("DELETE", f"{BASE}/{coll}/{urllib.parse.quote(did, safe='')}", token)
                    print(f"delete {coll}/{did}: {st}")
            for uid in run_query(token, "bindings", "vehicleId", V2):
                st, _ = call("DELETE", f"{BASE}/bindings/{uid}", token)
                print(f"delete bindings/{uid}: {st}")
            st, _ = call("DELETE", f"{BASE}/vehicles/{V2}", token)
            print("delete vehicles/V2:", st)
        st, _ = call("DELETE", f"{BASE}/branches/{bid}", token)
        print(f"delete branch/{bid}:", st)
    print("V129_CLEANUP_DONE")


def seed(token):
    # ---------- 임시 본부 관리자 (승인됨 · PIN 없음) ----------
    put(token, "hq_admins", HQ_PHONE, {
        "name": s("검증본부"), "phone": s(HQ_PHONE), "active": b(True),
        "approvalStatus": s("APPROVED"), "approvedAt": ts(), "createdAt": ts(),
    })
    # ---------- 지사 2곳 ----------
    put(token, "branches", B1, {
        "name": s("남원BP소팀"), "managerTitle": s("검증소팀장"), "managerName": s("검증소팀장"),
        "managerPhone": s("01000000007"), "managerActive": b(True), "active": b(True),
        "approvalStatus": s("APPROVED"), "createdAt": ts(),
    })
    put(token, "branches", B2, {
        "name": s("북광주BP소팀"), "managerTitle": s("검증소팀장2"), "managerName": s("검증소팀장2"),
        "managerPhone": s("01000000010"), "managerActive": b(True), "active": b(True),
        "approvalStatus": s("APPROVED"), "createdAt": ts(),
    })

    # ---------- 차량 3대 ----------
    put(token, "vehicles", V1, {
        "branchId": s(B1), "callsign": s("999호"), "area": s("검증"), "phone": s(PHONES[V1]),
        "active": b(True), "registered": b(True), "webPush": b(True),
        "isLoggedIn": b(True), "lastLoginAtMs": i(today_ms(19, 46)), "joinedAtMs": i(today_ms(9, 0)),
        "createdAt": ts(),
    })
    put(token, "vehicles", V2, {
        "branchId": s(B1), "callsign": s("998호"), "area": s("검증2"), "phone": s(PHONES[V2]),
        "active": b(True), "registered": b(True), "webPush": b(True),
        "isLoggedIn": b(False), "joinedAtMs": i(today_ms(9, 5)), "createdAt": ts(),
    })
    put(token, "vehicles", V3, {
        "branchId": s(B2), "callsign": s("997호"), "area": s("북광주"), "phone": s(PHONES[V3]),
        "active": b(True), "registered": b(True), "webPush": b(True),
        "isLoggedIn": b(True), "lastLoginAtMs": i(today_ms(18, 40)), "joinedAtMs": i(today_ms(9, 10)),
        "createdAt": ts(),
    })

    # ---------- 오늘 스케줄 ----------
    # B1 19:30 발송 완료 — 999호만 대상(미제출) → '미제출 1대' / '미제출 1회' 모순 수정 검증
    sched_b1_1930 = f"{B1}_{DATE}"
    put(token, "daily_schedules", sched_b1_1930, {
        "branchId": s(B1), "date": s(DATE), "time": s("19:30"), "mode": s("manual"),
        "safetyMessages": arr([s(m) for m in MESSAGES]),
        "targetVehicleIds": arr([s(V1)]),
        "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(0),
        "status": s("sent"), "sentCount": i(1), "targetCount": i(1),
        "sentAtMs": i(today_ms(19, 30)), "sentAt": ts(today_ms(19, 30)),
        "createdAt": ts(), "updatedAt": ts(),
    })
    # B1 23:50 예정 — 998호만 대상(발송 전) → '⏳ 12-31 23:50 예정' / '발송 전' 검증
    sched_b1_2350 = f"{B1}_{DATE}_23:50"
    put(token, "daily_schedules", sched_b1_2350, {
        "branchId": s(B1), "date": s(DATE), "time": s("23:50"), "mode": s("manual"),
        "safetyMessages": arr([s(m) for m in MESSAGES]),
        "targetVehicleIds": arr([s(V2)]),
        "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(0),
        "status": s("scheduled"),
        "createdAt": ts(), "updatedAt": ts(),
    })
    # B2 19:00 발송 완료 — 997호 대상 + 제출 완료 → '✅ 12-31 19:00 완료 (12-31 19:05:07)' / '전원 제출' 검증
    sched_b2_1900 = f"{B2}_{DATE}_19:00"
    put(token, "daily_schedules", sched_b2_1900, {
        "branchId": s(B2), "date": s(DATE), "time": s("19:00"), "mode": s("manual"),
        "safetyMessages": arr([s(m) for m in MESSAGES]),
        "targetVehicleIds": arr([s(V3)]),
        "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(0),
        "status": s("sent"), "sentCount": i(1), "targetCount": i(1),
        "sentAtMs": i(today_ms(19, 0)), "sentAt": ts(today_ms(19, 0)),
        "createdAt": ts(), "updatedAt": ts(),
    })

    # ---------- 제출 ----------
    # 999호: 삭제된 18:00 회차의 잔여 제출(고아) — 18:33:14 제출. 현재 19:30 회차는 미제출
    orphan_id = f"{B1}_{DATE}_1800_{V1}"
    put(token, "submissions", orphan_id, {
        "branchId": s(B1), "vehicleId": s(V1), "callsign": s("999호"), "date": s(DATE),
        "scheduledTime": s("18:00"), "scheduleId": s(f"{B1}_{DATE}_18:00"),
        "safetyMessages": arr([s(m) for m in MESSAGES]),
        "checkedMessageIndices": arr([i(k) for k in range(len(MESSAGES))]),
        "checkedItemIds": arr([s("t1")]), "checkedItems": arr([s("정기 안전 체크리스트 항목")]),
        "safetyMessageChecked": b(True), "confirmText": s("확인완료"),
        "submittedAt": i(today_ms(18, 33, 14)), "weather": s("흐림"), "workerName": s("검증근무자"),
        "memo": s(""),
    })
    # 997호: 19:00 회차 제출 완료 — 19:05:07
    put(token, "submissions", f"{B2}_{DATE}_1900_{V3}", {
        "branchId": s(B2), "vehicleId": s(V3), "callsign": s("997호"), "date": s(DATE),
        "scheduledTime": s("19:00"), "scheduleId": s(sched_b2_1900),
        "safetyMessages": arr([s(m) for m in MESSAGES]),
        "checkedMessageIndices": arr([i(k) for k in range(len(MESSAGES))]),
        "checkedItemIds": arr([s("t1")]), "checkedItems": arr([s("정기 안전 체크리스트 항목")]),
        "safetyMessageChecked": b(True), "confirmText": s("확인완료"),
        "submittedAt": i(today_ms(19, 5, 7)), "weather": s("맑음"), "workerName": s("검증근무자2"),
        "memo": s(""),
    })

    # ---------- 999호 푸시 수신(확인·앱 열기) 15:40 ----------
    put(token, "push_receipts", f"{DATE}_{B1}_{V1}", {
        "date": s(DATE), "branchId": s(B1), "vehicleId": s(V1), "callsign": s("999호"),
        "scheduledTime": s("19:30"), "receivedAtMs": i(today_ms(15, 40)), "openedAtMs": i(today_ms(15, 40)),
        "source": s("app_open"), "receivedAt": ts(today_ms(15, 40)), "updatedAt": ts(),
    })

    # ---------- 999호 안전뉴스 2/3건 (6회) · 최근 시청 17:54 ----------
    put(token, "news_views", f"{DATE}_{B1}_{V1}", {
        "date": s(DATE), "branchId": s(B1), "vehicleId": s(V1), "callsign": s("999호"),
        "viewCount": i(6), "videoIds": arr([s("v1"), s("v2")]),
        "lastViewedAtMs": i(today_ms(17, 54)),
        "lastVideoTitle": s("종로·명동·잠실 교통통제…보신각 일대 6시부터 차량 통행 제한"),
    })

    # ---------- 999호 정기점검: 블랙박스 완료 · 사다리 완료 · 소화기 미제출 ----------
    put(token, "monthly_inspections", f"zz_bb_{B1}_{V1}", {
        "type": s("blackbox"), "branchId": s(B1), "branchName": s("남원BP소팀"),
        "vehicleId": s(V1), "callsign": s("999호"), "area": s("검증"),
        "month": s(MONTH), "date": s(DATE), "createdAtMs": i(today_ms(10, 0)),
        "blackboxType": s("스마트카로졸음"), "versionDate": s("12월 14일"),
        "items": mapv({
            "type": "스마트카로졸음", "power": "양호", "exterior": "양호", "install": "양호",
            "attach": "양호", "innercam": "양호", "cushion": "양호", "uds": "양호",
            "sd": "양호", "update": "완료", "version": "12월 14일",
        }),
        "notes": s(""), "hasIssue": b(False), "photos": arr([]), "inspectorName": s("검증소팀장"),
    })
    put(token, "monthly_inspections", f"zz_ld_{B1}_{V1}", {
        "type": s("ladder"), "branchId": s(B1), "branchName": s("남원BP소팀"),
        "vehicleId": s(V1), "callsign": s("999호"), "area": s("검증"),
        "month": s(MONTH), "date": s(DATE), "createdAtMs": i(today_ms(10, 5)),
        "items": mapv({
            "bolts": "양호", "frame": "양호", "slip": "양호", "bent": "양호",
            "hinge": "양호", "loose": "양호", "hingejoint": "양호", "boardwear": "양호",
        }),
        "notes": s(""), "hasIssue": b(False), "photos": arr([]), "inspectorName": s("검증소팀장"),
    })

    # ---------- v1.2.9: 30일 지난 로그(정리 대상) · 20일 지난 로그(보존 대상) ----------
    from datetime import timedelta
    old_dates = [(NOW - timedelta(days=31 + k)).strftime("%Y-%m-%d") for k in range(3)]
    keep_date = (NOW - timedelta(days=20)).strftime("%Y-%m-%d")
    for k, d in enumerate(old_dates):
        put(token, "vehicle_login_logs", f"zz_old_login_{k + 1}", {
            "branchId": s(B1), "vehicleId": s(V1), "callsign": s("999호"),
            "action": s("login"), "platform": s("web"),
            "atMs": i(int((NOW - timedelta(days=31 + k)).timestamp() * 1000)),
        })
        put(token, "push_receipts", f"{d}_{B1}_{V1}", {
            "date": s(d), "branchId": s(B1), "vehicleId": s(V1), "callsign": s("999호"),
            "scheduledTime": s("04:30"),
            "receivedAtMs": i(int((NOW - timedelta(days=31 + k)).timestamp() * 1000)),
            "source": s("fcm"), "receivedAt": ts(), "updatedAt": ts(),
        })
    put(token, "vehicle_login_logs", "zz_recent_login_1", {
        "branchId": s(B1), "vehicleId": s(V1), "callsign": s("999호"),
        "action": s("logout"), "platform": s("web"),
        "atMs": i(int((NOW - timedelta(days=20)).timestamp() * 1000)),
    })
    put(token, "push_receipts", f"{keep_date}_{B1}_{V1}", {
        "date": s(keep_date), "branchId": s(B1), "vehicleId": s(V1), "callsign": s("999호"),
        "scheduledTime": s("04:30"),
        "receivedAtMs": i(int((NOW - timedelta(days=20)).timestamp() * 1000)),
        "source": s("fcm"), "receivedAt": ts(), "updatedAt": ts(),
    })

    print("seed done:", DATE, MONTH, QUARTER)
    print("V129_SEED_DONE")
    return 0


def main() -> int:
    mode = sys.argv[1] if len(sys.argv) > 1 else "seed"
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    if mode == "cleanup":
        cleanup(token)
        return 0
    return seed(token)


if __name__ == "__main__":
    sys.exit(main())
