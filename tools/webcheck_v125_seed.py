#!/usr/bin/env python3
"""v1.2.5 실브라우저 E2E 시드 (Cloud Shell · gcloud 로그인 필요).

임시 지사 zz_web_branch(남원BP소팀 · 검증소팀장 · 010-0000-0007) + 차량 999호(010-0000-0008)를 만들고
오늘/어제 알림 회차와 제출 1건을 시드합니다. (정리: python3 tools/webcheck_v122.py cleanup)

시드 내용:
  · 어제 22:00 sent      (최근 24시간 뷰에 보여야 함 — 미제출)
  · 오늘 04:00 sent      (미제출 → ❌ 배지)
  · 오늘 14:00 sent      (제출 완료 → ✅ 배지 · 실시간 삭제 E2E 대상)
  · 오늘 22:00 scheduled (⏳ 예정 배지)
  · 안전 문구 7개 (v1.2.5 최대 7개 규칙 허용 확인용)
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
MESSAGES = [
    "교차로 운전수칙 · 도로교통법규 · 제한속도 준수 — 일시정지·보행자 확인 후 감속 운행",
    "관제 출동 보고 후 출발 — 01시 이후 심야 지연출발은 즉시 사유 보고",
    "운행 중 휴대전화·무전기 조작 금지 (반드시 정차 후 사용)",
    "결빙·블랙아이스 구간 감속, 제설 미완료 구간 진입 금지",
    "사다리 아웃트리거 완전 전개·안전모 착용 필수 (당사 지정 사다리만 사용)",
    "산간·외곽 야생동물 출현 주의 — 급핸들 조작 금지",
    "야간 운행 시 전조등·비상등 점등, 반사조끼 착용으로 시인성 확보",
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


def schedule_fields(time_str, status, sent_at_ms=None):
    f = {
        "branchId": s(BRANCH_ID), "date": s(DATE), "time": s(time_str), "mode": s("manual"),
        "safetyMessages": arr([s(m) for m in MESSAGES]),
        "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(0),
        "status": s(status), "sentCount": i(1) if status == "sent" else {"nullValue": None},
        "createdAt": ts(), "updatedAt": ts(),
    }
    if status == "sent":
        f["sentAtMs"] = i(sent_at_ms or int(time.time() * 1000))
        f["sentAt"] = ts()
    return f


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

    # 어제 22:00 sent (문서 ID: {branchId}_{date}) — 최근 24시간 뷰용
    y_sent = int((datetime.strptime(YESTERDAY + " 22:00", "%Y-%m-%d %H:%M").replace(tzinfo=KST)).timestamp() * 1000)
    put(token, "daily_schedules", f"{BRANCH_ID}_{YESTERDAY}",
        {**schedule_fields("22:00", "sent", y_sent), "date": s(YESTERDAY)})

    # 오늘 04:00 sent (미제출)
    t04 = int(datetime.strptime(DATE + " 04:00", "%Y-%m-%d %H:%M").replace(tzinfo=KST).timestamp() * 1000)
    put(token, "daily_schedules", f"{BRANCH_ID}_{DATE}_04:00", schedule_fields("04:00", "sent", t04))

    # 오늘 14:00 sent (제출 완료)
    t14 = int(datetime.strptime(DATE + " 14:00", "%Y-%m-%d %H:%M").replace(tzinfo=KST).timestamp() * 1000)
    put(token, "daily_schedules", f"{BRANCH_ID}_{DATE}_14:00", schedule_fields("14:00", "sent", t14))

    # 오늘 22:00 scheduled (예정)
    put(token, "daily_schedules", f"{BRANCH_ID}_{DATE}_22:00", schedule_fields("22:00", "scheduled"))

    # 오늘 14:00 회차 제출 1건
    sub_id = f"{BRANCH_ID}_{DATE}_1400_{VEHICLE_ID}"
    put(token, "submissions", sub_id, {
        "branchId": s(BRANCH_ID), "vehicleId": s(VEHICLE_ID), "callsign": s("999호"),
        "date": s(DATE), "scheduledTime": s("14:00"), "scheduleId": s(f"{BRANCH_ID}_{DATE}_14:00"),
        "safetyMessages": arr([s(m) for m in MESSAGES]),
        "checkedMessageIndices": arr([i(0), i(1), i(2), i(3), i(4), i(5), i(6)]),
        "checkedItemIds": arr([s("t1")]), "checkedItems": arr([s("정기 안전 체크리스트 항목")]),
        "safetyMessageChecked": b(True), "confirmText": s("확인완료"),
        "submittedAt": i(t14 + 40 * 60 * 1000), "weather": s("맑음"), "workerName": s("검증근무자"),
        "memo": s("E2E 시드 메모"),
    })
    print("seed done:", DATE, "yesterday:", YESTERDAY)
    return 0


if __name__ == "__main__":
    sys.exit(main())
