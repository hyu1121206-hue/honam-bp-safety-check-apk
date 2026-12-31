#!/usr/bin/env python3
"""호남안전ON v1.2.7 실브라우저 E2E 시드 (Cloud Shell · gcloud 로그인 필요).

임시 지사 zz_web_branch(검증소팀장 · 010-0000-0007) + 차량 999호(010-0000-0008)만 만듭니다.
(정리: python3 tools/webcheck_v122.py cleanup)

시드 목적 (v1.2.7 검증 — 계절×주야 자동 문구 40세트):
  · 안전 점검스케줄에서 겨울 야간(오늘 22:00) '변주 1/5' → 🔄 클릭 → '변주 2/5' (7칸 모두 다르게 채워짐 확인)
  · 여름 주간(다음 해 여름 날짜 + 09:00) '변주 1/5' 확인
  · 야간 문구에 '01시 이후 심야 지연출발은 휴게시간 사용 외 소명 불가.' 포함 확인
"""
from __future__ import annotations

import json
import subprocess
import sys
import time
import urllib.error
import urllib.request

PROJECT = "honam-safety-on"
BASE = f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents"
BRANCH_ID = "zz_web_branch"
VEHICLE_ID = "zz_web_vehicle"
VEHICLE_PHONE = "01000000008"


def s(v): return {"stringValue": v}
def b(v): return {"booleanValue": v}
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
    st, _ = call("PATCH", f"{BASE}/{coll}/{doc_id}", token, {"fields": fields})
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

    print("seed done:", BRANCH_ID, VEHICLE_ID)
    return 0


if __name__ == "__main__":
    sys.exit(main())
