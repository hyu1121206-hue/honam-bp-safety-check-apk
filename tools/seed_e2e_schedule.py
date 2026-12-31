#!/usr/bin/env python3
"""v1.2.3 웹앱 E2E 검증용 — 임시 지사(zz_web_branch)에 '발송됨(sent)' 예약 1건을 만든다 (Cloud Shell · gcloud 로그인 필요).

목적: 차량이 `/app/?mode=vehicle&go=check` 로 들어왔을 때 '안전체크' 탭 + 미제출 회차 1건 작성 모달이
     자동으로 열리는지 실제 배포 URL에서 확인하기 위함.
정리: python3 tools/webcheck_v122.py cleanup (daily_schedules 포함 임시 지사 문서 전체 삭제)
"""
from __future__ import annotations

import json
import subprocess
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime
from zoneinfo import ZoneInfo

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH_ID = "zz_web_branch"
KST = ZoneInfo("Asia/Seoul")


def call(method, url, token, body=None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=40) as r:
            return r.status, json.loads(r.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "ignore")


def main() -> int:
    date = sys.argv[1] if len(sys.argv) > 1 else datetime.now(KST).strftime("%Y-%m-%d")
    time_str = sys.argv[2] if len(sys.argv) > 2 else "14:00"
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    now_ms = int(time.time() * 1000)
    doc_id = f"{BRANCH_ID}_{date}"
    body = {"fields": {
        "branchId": {"stringValue": BRANCH_ID},
        "date": {"stringValue": date},
        "time": {"stringValue": time_str},
        "status": {"stringValue": "sent"},
        "safetyMessages": {"arrayValue": {"values": [
            {"stringValue": "교차로 운전수칙 준수 — 일시정지 · 우회전 보행자 확인 · 신호 준수"},
            {"stringValue": "도로교통법규 철저 준수"},
        ]}},
        "repeatIntervalMinutes": {"integerValue": "5"},
        "maxRepeatCount": {"integerValue": "6"},
        "repeatCount": {"integerValue": "0"},
        "sentAtMs": {"integerValue": str(now_ms)},
        "sentAt": {"timestampValue": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())},
    }}
    st, res = call("PATCH", f"{BASE}/daily_schedules/{doc_id}", token, body)
    print("seed sent schedule:", doc_id, st, "" if st == 200 else res)
    return 0 if st == 200 else 1


if __name__ == "__main__":
    raise SystemExit(main())
