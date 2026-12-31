#!/usr/bin/env python3
"""firestore.rules 를 Firebase Rules REST API 로 게시한다 (Cloud Shell 용 · gcloud 로그인 필요).

사용법 (Google Cloud Shell):
    cd /tmp/honam && git pull --ff-only && python3 tools/publish_rules.py

- 새 ruleset 을 만들고 projects/{project}/releases/cloud.firestore 릴리스를 새 ruleset 으로 교체합니다.
- gcloud auth print-access-token 의 OAuth 액세스 토큰을 사용합니다(파일 저장 없음).
"""
from __future__ import annotations

import json
import os
import subprocess
import sys
import urllib.error
import urllib.request

PROJECT = os.environ.get("FIREBASE_PROJECT", "honam-safety-on")
RULES_FILE = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "firestore.rules")
RELEASE = f"projects/{PROJECT}/releases/cloud.firestore"


def call(method: str, url: str, token: str, body: dict | None = None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(
        url,
        data=data,
        method=method,
        headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"},
    )
    try:
        with urllib.request.urlopen(req, timeout=60) as res:
            return res.status, json.loads(res.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as exc:
        return exc.code, exc.read().decode("utf-8", "ignore")


def main() -> int:
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    content = open(RULES_FILE, encoding="utf-8").read()
    print(f"firestore.rules: {len(content)} chars")

    code, rs = call(
        "POST",
        f"https://firebaserules.googleapis.com/v1/projects/{PROJECT}/rulesets",
        token,
        {"source": {"files": [{"name": "firestore.rules", "content": content}]}},
    )
    if code != 200:
        print("ruleset 생성 실패:", code, rs)
        return 1
    ruleset_name = rs["name"]
    print("새 ruleset:", ruleset_name)

    # releases.update (PATCH) — 본문은 UpdateReleaseRequest { release, updateMask }
    code, rel = call(
        "PATCH",
        f"https://firebaserules.googleapis.com/v1/{RELEASE}",
        token,
        {"release": {"name": RELEASE, "rulesetName": ruleset_name}, "updateMask": "rulesetName"},
    )
    if code != 200:
        print("release 갱신 실패:", code, rel)
        return 1
    print("게시 완료:", rel.get("release", rel).get("name") if isinstance(rel, dict) else rel)

    code, got = call("GET", f"https://firebaserules.googleapis.com/v1/{RELEASE}", token)
    print("확인:", code, got.get("rulesetName"))
    return 0 if code == 200 and got.get("rulesetName") == ruleset_name else 1


if __name__ == "__main__":
    sys.exit(main())
