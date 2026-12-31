#!/usr/bin/env python3
"""v1.2.6 실브라우저 E2E 시드 (Cloud Shell · gcloud 로그인 필요).

임시 지사 zz_web_branch(남원BP소팀 · 검증소팀장 · 010-0000-0007) + 차량 999호(010-0000-0008)를 만들고
오늘/어제/내일 알림 회차와 제출을 시드합니다. (정리: python3 tools/webcheck_v122.py cleanup)

시드 목적 (v1.2.6 검증):
  · 오늘 회차가 일부러 뒤섞인 문서 ID 로 저장되어 있어도 화면은 항상 HH:mm 오름차순이어야 함:
      - 19:30 sent (문서 ID = 기존 형식 {branchId}_{date} · 미제출)  → ❌ 19:30 미제출
      - 15:35 sent (문서 ID = {branchId}_{date}_15:35 · 제출 15:41)   → ✅ 15:35 완료 (15:41)
      - 18:00 sent (문서 ID = {branchId}_{date}_18:00 · 제출 18:33)   → ✅ 18:00 완료 (18:33)
    → 오늘 현황: 안전메시지 체크: 2 / 3회 완료 · 시간순 15:35 → 18:00 → 19:30
    → 요청 리스트에서 18:00 [삭제] → 오늘 현황(다른 탭, 새로고침 없이) 1 / 2회 완료 (삭제된 18:00 제출 흔적은 제외)
  · 어제 22:00 missed → 요청 리스트 [놓침]
  · 내일 06:00 scheduled · 모레 04:00 scheduled → 요청 리스트 [예정] · [취소] 동작 검증
"""
from __future__ import annotations

import json
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH_ID = "zz_web_branch"
VEHICLE_ID = "zz_web_vehicle"
VEHICLE_PHONE = "01000000008"
KST = ZoneInfo("Asia/Seoul")
NOW = datetime.now(KST)
DATE = NOW.strftime("%Y-%m-%d")
YESTERDAY = (NOW - timedelta(days=1)).strftime("%Y-%m-%d")
TOMORROW = (NOW + timedelta(days=1)).strftime("%Y-%m-%d")
DAY_AFTER = (NOW + timedelta(days=2)).strftime("%Y-%m-%d")
MESSAGES = [
    "교차로 운전수칙 · 도로교통법규 · 제한속도 준수 — 일시정지·보행자 확인 후 감속 운행",
    "관제 출동 보고 후 출발 — 01시 이후 심야 지연출발은 즉시 사유 보고",
    "운행 중 휴대전화·무전기 조작 금지 (반드시 정차 후 사용)",
    "사다리 아웃트리거 완전 전개·안전모 착용 필수 (당사 지정 사다리만 사용)",
    "결빙·블랙아이스 구간 감속, 산간·외곽 야생동물 출현 주의",
]


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": v}
def i(v): return {"integerValue": str(int(v))}
def arr(vals): return {"arrayValue": {"values": vals}}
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
    st, _ = call("PATCH", f"{BASE}/{coll}/{urllib.parse.quote(doc_id, safe='')}", token, {"fields": fields})
    print(f"seed {coll}/{doc_id}: {st}")
    return st


def epoch_ms(date_str, hhmm):
    return int(datetime.strptime(date_str + " " + hhmm, "%Y-%m-%d %H:%M").replace(tzinfo=KST).timestamp() * 1000)


def schedule_fields(date_str, time_str, status, sent_at_ms=None):
    f = {
        "branchId": s(BRANCH_ID), "date": s(date_str), "time": s(time_str), "mode": s("manual"),
        "safetyMessages": arr([s(m) for m in MESSAGES]),
        "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(0),
        "status": s(status), "sentCount": i(1) if status == "sent" else {"nullValue": None},
        "createdAt": ts(), "updatedAt": ts(),
    }
    if status == "sent":
        f["sentAtMs"] = i(sent_at_ms or int(time.time() * 1000))
        f["sentAt"] = ts()
    return f


def submission_fields(date_str, time_str, schedule_id, submitted_ms):
    return {
        "branchId": s(BRANCH_ID), "vehicleId": s(VEHICLE_ID), "callsign": s("999호"),
        "date": s(date_str), "scheduledTime": s(time_str), "scheduleId": s(schedule_id),
        "safetyMessages": arr([s(m) for m in MESSAGES]),
        "checkedMessageIndices": arr([i(k) for k in range(len(MESSAGES))]),
        "checkedItemIds": arr([s("t1")]), "checkedItems": arr([s("정기 안전 체크리스트 항목")]),
        "safetyMessageChecked": b(True), "confirmText": s("확인완료"),
        "submittedAt": i(submitted_ms), "weather": s("맑음"), "workerName": s("검증근무자"),
        "memo": s("E2E 시드 메모"),
    }


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()

    put(token, "branches", BRANCH_ID, {
        "name": s("남원BP소팀"), "managerTitle": s("검증소팀장"), "managerName": s("검증소팀장"),
        "managerPhone": s("01000000007"), "managerActive": b(True), "active": b(True),
        "approvalStatus": s("APPROVED"), "createdAt": ts(),
    })
    put(token, "vehicles", VEHICLE_ID, {
        "branchId": s(BRANCH_ID), "callsign": s("999호"), "area": s("검증"),
        "phone": s(VEHICLE_PHONE), "active": b(True), "registered": b(True),
        "createdAt": ts(),
    })

    # 어제 22:00 missed → 요청 리스트 [놓침]
    put(token, "daily_schedules", f"{BRANCH_ID}_{YESTERDAY}",
        {**schedule_fields(YESTERDAY, "22:00", "missed"), "date": s(YESTERDAY)})

    # 오늘 — 일부러 문서 ID 순서(기존 형식이 가장 앞)와 시각 순서를 다르게 시드
    #  1) 기존 형식 문서 = 19:30 sent (미제출)  ← 문서 ID 가 가장 앞이라 예전 정렬이면 맨 앞에 나옴
    put(token, "daily_schedules", f"{BRANCH_ID}_{DATE}", schedule_fields(DATE, "19:30", "sent", epoch_ms(DATE, "19:30")))
    #  2) 15:35 sent + 제출(15:41)
    put(token, "daily_schedules", f"{BRANCH_ID}_{DATE}_15:35", schedule_fields(DATE, "15:35", "sent", epoch_ms(DATE, "15:35")))
    put(token, "submissions", f"{BRANCH_ID}_{DATE}_1535_{VEHICLE_ID}",
        submission_fields(DATE, "15:35", f"{BRANCH_ID}_{DATE}_15:35", epoch_ms(DATE, "15:41")))
    #  3) 18:00 sent + 제출(18:33) — E2E 에서 [삭제] 대상
    put(token, "daily_schedules", f"{BRANCH_ID}_{DATE}_18:00", schedule_fields(DATE, "18:00", "sent", epoch_ms(DATE, "18:00")))
    put(token, "submissions", f"{BRANCH_ID}_{DATE}_1800_{VEHICLE_ID}",
        submission_fields(DATE, "18:00", f"{BRANCH_ID}_{DATE}_18:00", epoch_ms(DATE, "18:33")))

    # 예정 회차 (내일 06:00 · 모레 04:00) → 요청 리스트 [예정] · [취소] 검증
    put(token, "daily_schedules", f"{BRANCH_ID}_{TOMORROW}", schedule_fields(TOMORROW, "06:00", "scheduled"))
    put(token, "daily_schedules", f"{BRANCH_ID}_{DAY_AFTER}", schedule_fields(DAY_AFTER, "04:00", "scheduled"))

    print("seed done:", DATE, "yesterday:", YESTERDAY, "tomorrow:", TOMORROW, "day_after:", DAY_AFTER)
    return 0


if __name__ == "__main__":
    sys.exit(main())
