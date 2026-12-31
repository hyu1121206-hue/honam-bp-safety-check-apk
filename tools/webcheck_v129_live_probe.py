#!/usr/bin/env python3
"""호남안전ON v1.2.9 — 펼친 소팀 실시간 구독 검증용 라이브 쓰기 (Cloud Shell · gcloud 로그인 필요).

  python3 tools/webcheck_v129_live_probe.py add      # 펼친 소팀(zz_web_branch) 19:30 회차에 제출 1건 추가
  python3 tools/webcheck_v129_live_probe.py remove   # 추가한 제출 삭제

웹앱을 새로고침하지 않은 상태에서 '펼친 소팀만 실시간 구독'으로 화면이 즉시 갱신되는지 확인합니다.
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
V1 = "zz_web_vehicle"
DATE = datetime.now(ZoneInfo("Asia/Seoul")).strftime("%Y-%m-%d")
DOC_ID = f"{B1}_{DATE}_{V1}"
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
def b(v): return {"booleanValue": bool(v)}
def i(v): return {"integerValue": str(int(v))}
def arr(vals): return {"arrayValue": {"values": vals}}


def call(method, url, token, body=None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=40) as r:
            return r.status, r.read().decode("utf-8", "ignore")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "ignore")


def main() -> int:
    mode = sys.argv[1] if len(sys.argv) > 1 else "add"
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    url = f"{BASE}/submissions/{urllib.parse.quote(DOC_ID, safe='')}"
    if mode == "remove":
        st, _ = call("DELETE", url, token)
        print("live probe remove:", st, DOC_ID)
        return 0
    now_ms = int(time.time() * 1000)
    fields = {
        "branchId": s(B1), "vehicleId": s(V1), "callsign": s("999호"), "date": s(DATE),
        "scheduledTime": s("19:30"), "scheduleId": s(f"{B1}_{DATE}"),
        "safetyMessages": arr([s(m) for m in MESSAGES]),
        "checkedMessageIndices": arr([i(k) for k in range(len(MESSAGES))]),
        "checkedItemIds": arr([s("t1")]), "checkedItems": arr([s("정기 안전 체크리스트 항목")]),
        "safetyMessageChecked": b(True), "confirmText": s("확인완료"),
        "submittedAt": i(now_ms), "weather": s("맑음"), "workerName": s("실시간검증"), "memo": s(""),
    }
    st, txt = call("PATCH", url, token, {"fields": fields})
    print("live probe add:", st, DOC_ID, txt[:200])
    return 0 if st == 200 else 1


if __name__ == "__main__":
    raise SystemExit(main())
