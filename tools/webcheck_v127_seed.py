#!/usr/bin/env python3
"""호남안전ON v1.2.7 실브라우저 E2E 시드 (Cloud Shell · gcloud 로그인 필요).

임시 지사 zz_web_branch(검증소팀장 · 010-0000-0007) + 차량 2대
  · 999호 (zz_web_vehicle  · 010-0000-0008)
  · 998호 (zz_web_vehicle2 · 010-0000-0009)
+ 오늘 19:00 발송 완료 스케줄 1건(targetVehicleIds = [999호만]) + 999호 제출 1건.
(정리: python3 tools/webcheck_v122.py cleanup)

시드 목적 (v1.2.7 검증):
  1) 계절×주야 자동 문구 40세트 — 겨울 야간 '변주 1/5' → 🔄 → '변주 2/5', 여름 주간 '변주 1/5'
  2) 발송 대상 차량 선택 — 맨 위 ① 체크박스(기본 0대) · 2대 중 999호만 체크해 등록 →
     요청 리스트 '대상: 선택 1대 (999호)' 배지 · 선택된 999호 화면엔 보이고 제외된 998호 화면엔 안 보임
  3) 오늘 현황 카운트 — 19:00 발송분(999호만 대상)은 999호 1/1회 완료 · 998호는 '발송 회차 없음'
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
VEHICLE_ID = "zz_web_vehicle"     # 999호 — 대상에 포함(체크)
VEHICLE2_ID = "zz_web_vehicle2"   # 998호 — 대상에서 제외
VEHICLE_PHONE = "01000000008"
VEHICLE2_PHONE = "01000000009"
KST = ZoneInfo("Asia/Seoul")
NOW = datetime.now(KST)
DATE = NOW.strftime("%Y-%m-%d")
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
def ts(epoch_ms=None):
    if epoch_ms is None:
        return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}
    return {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(epoch_ms / 1000))}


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
    put(token, "vehicles", VEHICLE2_ID, {
        "branchId": s(BRANCH_ID), "callsign": s("998호"), "area": s("검증2"),
        "phone": s(VEHICLE2_PHONE), "active": b(True), "registered": b(True),
        "createdAt": ts(),
    })

    # 오늘 19:00 발송 완료 스케줄 — 발송 대상은 999호 1대만 (targetVehicleIds)
    sent_ms = int((NOW.replace(hour=19, minute=0, second=0, microsecond=0)).timestamp() * 1000)
    if sent_ms > int(NOW.timestamp() * 1000):
        sent_ms = int(NOW.timestamp() * 1000) - 60_000
    sched_id = f"{BRANCH_ID}_{DATE}"
    put(token, "daily_schedules", sched_id, {
        "branchId": s(BRANCH_ID), "date": s(DATE), "time": s("19:00"), "mode": s("manual"),
        "safetyMessages": arr([s(m) for m in MESSAGES]),
        "targetVehicleIds": arr([s(VEHICLE_ID)]),
        "repeatIntervalMinutes": i(5), "maxRepeatCount": i(6), "repeatCount": i(0),
        "status": s("sent"), "sentCount": i(1), "targetCount": i(1),
        "sentAtMs": i(sent_ms), "sentAt": ts(sent_ms),
        "createdAt": ts(), "updatedAt": ts(),
    })
    # 999호 제출 완료(1/1회 완료 표시용)
    put(token, "submissions", f"{BRANCH_ID}_{DATE}_{VEHICLE_ID}", {
        "branchId": s(BRANCH_ID), "vehicleId": s(VEHICLE_ID), "callsign": s("999호"),
        "date": s(DATE), "scheduledTime": s("19:00"), "scheduleId": s(sched_id),
        "safetyMessages": arr([s(m) for m in MESSAGES]),
        "checkedMessageIndices": arr([i(k) for k in range(len(MESSAGES))]),
        "checkedItemIds": arr([s("t1")]), "checkedItems": arr([s("정기 안전 체크리스트 항목")]),
        "safetyMessageChecked": b(True), "confirmText": s("확인완료"),
        "submittedAt": i(sent_ms + 5 * 60 * 1000), "weather": s("맑음"), "workerName": s("검증근무자"),
        "memo": s("E2E 시드 메모"),
    })

    print("seed done:", DATE, BRANCH_ID, VEHICLE_ID, VEHICLE2_ID)
    return 0


if __name__ == "__main__":
    sys.exit(main())
