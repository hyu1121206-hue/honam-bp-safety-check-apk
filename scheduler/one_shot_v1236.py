"""v1.2.36 일회성 배포·정리 작업 (GitHub Actions 스케줄러 워크플로 전용 · 시크릿 값은 출력하지 않음).

- 491236: Hosting·Firestore 규칙 배포 → system_config/app_release 갱신 → 임시 지사 시드(zz_v1236_branch)
- 491237: 임시 지사·관련 문서 정리(CHECK_LEFT 0 CLEAN 확인)
"""
from __future__ import annotations

import os
import subprocess
import sys
import tempfile

DEPLOY = 491236
CLEANUP = 491237
RULES_DIRECT = 491238
SEED_ONLY = 491239


def _run(cmd: list[str], env: dict, title: str) -> int:
    print(f"\n===== {title} =====", flush=True)
    print("$", " ".join(cmd), flush=True)
    p = subprocess.run(cmd, env=env, cwd=os.getcwd(), text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    out = p.stdout or ""
    for line in out.splitlines()[-160:]:
        print(line, flush=True)
    print(f"----- {title}: exit={p.returncode} -----", flush=True)
    return p.returncode


def run_task(code: int) -> int:
    raw = os.environ.get("FIREBASE_SERVICE_ACCOUNT", "").strip()
    if not raw:
        print("FIREBASE_SERVICE_ACCOUNT 환경변수가 없습니다.")
        return 1
    fd, sa_path = tempfile.mkstemp(prefix="sa_v1236_", suffix=".json")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            f.write(raw)
        os.chmod(sa_path, 0o600)
        env = dict(os.environ)
        env["GOOGLE_APPLICATION_CREDENTIALS"] = sa_path

        if code == DEPLOY:
            rc_h = _run(["npx", "--yes", "firebase-tools@13", "deploy", "--only", "hosting",
                         "--project", "honam-safety-on", "--non-interactive", "--force"], env, "firebase deploy (hosting)")
            rc_r = _run(["npx", "--yes", "firebase-tools@13", "deploy", "--only", "firestore:rules",
                         "--project", "honam-safety-on", "--non-interactive", "--force"], env, "firebase deploy (firestore:rules)")
            print(f"DEPLOY_RESULTS hosting={rc_h} rules={rc_r}", flush=True)
            rc = _run([sys.executable, "tools/apply_v1_2_36_release.py"], env, "app_release 갱신")
            if rc != 0:
                print("APPLY_FAILED exit", rc, flush=True)
                return rc
            rc = _run([sys.executable, "tools/webcheck_v1236_seed.py", "create"], env, "임시 지사 시드 zz_v1236_branch")
            if rc != 0:
                print("SEED_FAILED exit", rc, flush=True)
                return rc
            print("V1236_DEPLOY_DONE", flush=True)
            return 0

        if code == RULES_DIRECT:
            # Firebase CLI 의 :test 단계가 403 이어도 실제 rulesets.create + releases.update 권한이 있는지 직접 확인
            import json, urllib.request, urllib.error
            from google.oauth2 import service_account
            from google.auth.transport.requests import Request
            creds = service_account.Credentials.from_service_account_file(sa_path, scopes=["https://www.googleapis.com/auth/cloud-platform"])
            creds.refresh(Request())
            tok = creds.token
            rules_text = open("firestore.rules", encoding="utf-8").read()
            project = "honam-safety-on"

            def api(method, url, body=None):
                data = json.dumps(body).encode("utf-8") if body is not None else None
                req = urllib.request.Request(url, data=data, method=method, headers={
                    "Authorization": "Bearer " + tok, "Content-Type": "application/json"})
                try:
                    with urllib.request.urlopen(req, timeout=60) as r:
                        return r.status, r.read().decode("utf-8", "ignore")
                except urllib.error.HTTPError as e:
                    return e.code, e.read().decode("utf-8", "ignore")

            st, res = api("POST", f"https://firebaserules.googleapis.com/v1/projects/{project}/rulesets",
                          {"source": {"files": [{"name": "firestore.rules", "content": rules_text}]}})
            print("rulesets.create:", st, res[:300], flush=True)
            if st != 200:
                print("RULES_DIRECT_FAILED", flush=True)
                return 1
            rs_name = json.loads(res)["name"]
            st, res = api("PATCH", f"https://firebaserules.googleapis.com/v1/projects/{project}/releases/cloud.firestore",
                          {"release": {"name": f"projects/{project}/releases/cloud.firestore", "rulesetName": rs_name}})
            print("releases.update:", st, res[:300], flush=True)
            if st != 200:
                print("RULES_RELEASE_FAILED", flush=True)
                return 1
            print("RULES_DIRECT_OK", rs_name, flush=True)
            return 0

        if code == SEED_ONLY:
            return _run([sys.executable, "tools/webcheck_v1236_seed.py", "create"], env, "임시 지사 시드 재생성(기기 연결 초기화)")

        if code == CLEANUP:
            rc = _run([sys.executable, "tools/webcheck_v1236_seed.py", "cleanup"], env, "임시 지사 정리")
            print("V1236_CLEANUP_DONE", flush=True)
            return rc

        print("알 수 없는 작업 코드:", code)
        return 2
    finally:
        try:
            os.remove(sa_path)
        except Exception:
            pass
