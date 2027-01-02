#!/usr/bin/env python3
"""dispatch_pushes.py 단위 테스트 (v1.2.4 — 고정 알림 멘트 · 1차·재알림 동시 발송 방지).

실행:
    python3 scheduler/test_dispatch_pushes.py
    (또는) python3 -m unittest discover -s scheduler -p "test_*.py"
"""
from __future__ import annotations

import sys
import unittest
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import dispatch_pushes as dp  # noqa: E402


# ------------------------- 가짜 Firestore -------------------------
class _FakeRef:
    def __init__(self, store, coll, doc_id, notifier):
        self._store = store
        self._coll = coll
        self._id = doc_id
        self._notifier = notifier

    def update(self, patch):
        doc = self._store.setdefault(self._coll, {}).setdefault(self._id, {})
        for key, value in patch.items():
            if "." in key:
                # v1.2.23: Firestore 중첩 필드 경로('targets.v1.sendCount') 지원
                parts = key.split(".")
                cur = doc
                for part in parts[:-1]:
                    nxt = cur.get(part)
                    if not isinstance(nxt, dict):
                        nxt = {}
                        cur[part] = nxt
                    cur = nxt
                cur[parts[-1]] = value
            else:
                doc[key] = value
        self._notifier()

    def set(self, data):
        self._store.setdefault(self._coll, {})[self._id] = dict(data)
        self._notifier()

    def get(self):
        data = self._store.get(self._coll, {}).get(self._id)
        return _FakeDocSnap(self._id, data, self._ref())

    def _ref(self):
        return _FakeRef(self._store, self._coll, self._id, self._notifier)


class _FakeDocSnap:
    def __init__(self, doc_id, data, ref):
        self.id = doc_id
        self._data = data
        self.reference = ref

    @property
    def exists(self):
        return self._data is not None

    def to_dict(self):
        return dict(self._data or {})


class _FakeQuery:
    def __init__(self, store, coll, filters, notifier):
        self._store = store
        self._coll = coll
        self._filters = filters
        self._notifier = notifier

    def where(self, field, op, value):
        # v1.2.30: <= (repeatDueMs) 필터 지원 추가
        assert op in ("==", "<=", "<", ">=", ">"), f"unsupported op {op}"
        return _FakeQuery(self._store, self._coll, self._filters + [(field, op, value)], self._notifier)

    @staticmethod
    def _match(data, field, op, value):
        actual = data.get(field)
        if op == "==":
            return actual == value
        # 숫자 범위 비교 — 필드가 없거나 None 이면 불일치
        if isinstance(actual, bool) or not isinstance(actual, (int, float)):
            return False
        if op == "<=":
            return actual <= value
        if op == "<":
            return actual < value
        if op == ">=":
            return actual >= value
        if op == ">":
            return actual > value
        return False

    def stream(self):
        out = []
        for doc_id, data in list(self._store.get(self._coll, {}).items()):
            if all(self._match(data, f, op, v) for f, op, v in self._filters):
                out.append(_FakeDocSnap(doc_id, data, _FakeRef(self._store, self._coll, doc_id, self._notifier)))
        return iter(out)

    def document(self, doc_id):
        return _FakeRef(self._store, self._coll, doc_id, self._notifier)


class _FakeCollection(_FakeQuery):
    def __init__(self, store, coll, notifier):
        super().__init__(store, coll, [], notifier)

    def document(self, doc_id):
        return _FakeRef(self._store, self._coll, doc_id, self._notifier)


class FakeDB:
    def __init__(self):
        self.store = {}

    def collection(self, name):
        return _FakeCollection(self.store, name, lambda: None)

    # 편의
    def put(self, coll, doc_id, data):
        self.store.setdefault(coll, {})[doc_id] = dict(data)

    def get(self, coll, doc_id):
        return self.store.get(coll, {}).get(doc_id)

    def coll(self, coll):
        return self.store.get(coll, {})


class FakeFirestoreModule:
    SERVER_TIMESTAMP = "__SERVER_TIMESTAMP__"


class FakeMessagingModule:
    pass


class _BaseTest(unittest.TestCase):
    def setUp(self):
        self.db = FakeDB()
        self.sent = []          # send_to_tokens 호출 기록: (tokens, title, body, data)
        self.web_sends = []     # send_web_pushes 호출 기록: (subs, title, body, data, tag, url)
        self.logs = []          # push_logs 기록
        self.now_ms = None

        # 2026-12-31 18:00 · 남원 지사 예약 1건
        self.db.put("daily_schedules", "zz_branch_2026-12-31", {
            "branchId": "zz_branch",
            "date": "2026-12-31",
            "time": "18:00",
            "status": "scheduled",
            "safetyMessages": ["교차로 운전수칙 준수", "도로교통법규 철저 준수"],
            "repeatIntervalMinutes": 5,
            "maxRepeatCount": 6,
            "repeatCount": 0,
        })
        self.db.put("vehicles", "v1", {"branchId": "zz_branch", "active": True, "fcmToken": "tok-1"})

        self._orig = {}
        self._patch("init_firebase", self._fake_init)
        self._patch("fetch_active_vehicles", self._fake_vehicles)
        self._patch("send_to_tokens", self._fake_send)
        self._patch("send_web_pushes", self._fake_web)
        self._patch("write_push_log", self._fake_log)

    def tearDown(self):
        for name, fn in self._orig.items():
            setattr(dp, name, fn)

    def _patch(self, name, fn):
        self._orig[name] = getattr(dp, name)
        setattr(dp, name, fn)

    def _fake_init(self):
        return self.db, FakeFirestoreModule, FakeMessagingModule

    def _fake_vehicles(self, db, branch_id):
        return [dict(v, _id=k) for k, v in db.coll("vehicles").items() if v.get("branchId") == branch_id and v.get("active")]

    def _fake_send(self, messaging, tokens, title, body, data, channel_id=None):
        self.sent.append({"tokens": list(tokens), "title": title, "body": body, "data": dict(data), "channel": channel_id})
        return len(tokens), 0, []

    def _fake_web(self, subs, title, body, data, tag, url=None):
        self.web_sends.append({"subs": list(subs), "title": title, "body": body, "data": dict(data), "tag": tag, "url": url})
        return len(subs), 0, []

    def _fake_log(self, db, firestore, payload, suffix=""):
        log_id = f"{payload['date']}_{payload['branchId']}{suffix}"
        self.logs.append(log_id)
        db.put("push_logs", log_id, dict(payload))

    def run_at(self, hhmm, *extra):
        return dp.main(["--date", "2026-12-31", "--now", hhmm, "--skip-news-refresh", "--grace-minutes", "180", *extra])

    # v1.2.4: 제목은 항상 "호남안전ON" — 1차/재알림은 본문으로 구분합니다.
    def first_sends(self):
        return [s for s in self.sent if "재알림" not in s["body"]]

    def repeats(self):
        return [s for s in self.sent if "재알림" in s["body"]]


class JustSentExclusionTest(_BaseTest):
    def test_first_send_does_not_immediately_repeat_in_same_run(self):
        """18:00 예약을 18:07 에 1차 발송 → 같은 실행에서 재알림 1차가 나가면 안 된다(버그 재현/회귀)."""
        self.run_at("18:07")
        self.assertEqual(len(self.first_sends()), 1)
        self.assertEqual(len(self.repeats()), 0, "같은 실행에서 재알림이 나가면 안 됨")
        sched = self.db.get("daily_schedules", "zz_branch_2026-12-31")
        self.assertEqual(sched["status"], "sent")
        self.assertEqual(sched["repeatCount"], 0)
        self.assertIn("sentAtMs", sched)
        # 로그: 1차 로그만 있어야 함(_r1 로그 없음)
        self.assertEqual(self.logs, ["2026-12-31_zz_branch"])

    def test_repeat_starts_only_after_5_minutes_from_actual_send(self):
        self.run_at("18:07")                      # 1차 발송 (sentAtMs = 18:07)
        self.sent.clear(); self.logs.clear()

        self.run_at("18:11")                      # 4분 경과 → 아직 재알림 없음
        self.assertEqual(len(self.repeats()), 0)

        self.run_at("18:12")                      # 5분 경과 → 재알림 1차
        self.assertEqual(len(self.repeats()), 1)
        self.assertIn("[재알림 1차]", self.repeats()[0]["body"])
        self.assertEqual(self.db.get("daily_schedules", "zz_branch_2026-12-31")["repeatCount"], 1)

        self.sent.clear()
        self.run_at("18:16")                      # 9분 경과(1차 후 4분) → 아직 2차 아님
        self.assertEqual(len(self.repeats()), 0)
        self.run_at("18:17")                      # 10분 경과 → 2차
        self.assertEqual(len(self.repeats()), 1)
        self.assertIn("[재알림 2차]", self.repeats()[0]["body"])

    def test_late_first_send_with_large_grace_still_no_same_run_repeat(self):
        """18:59(허용 180분)에 처음 발송돼도 같은 실행에서 재알림이 튀지 않는다."""
        self.run_at("18:59")
        self.assertEqual(len(self.first_sends()), 1)
        self.assertEqual(len(self.repeats()), 0)
        self.assertEqual(self.db.get("daily_schedules", "zz_branch_2026-12-31")["repeatCount"], 0)

    def test_dry_run_does_not_send_or_repeat(self):
        self.run_at("18:07", "--dry-run")
        self.assertEqual(len(self.sent), 0)
        self.assertEqual(self.db.get("daily_schedules", "zz_branch_2026-12-31")["status"], "scheduled")

    def test_push_data_has_go_check_and_urgent_channel(self):
        self.run_at("18:07")
        self.assertEqual(self.sent[0]["data"].get("go"), "check")
        self.assertEqual(dp.CHANNEL_ID, "honam_safety_urgent_v2")

    def test_fixed_notification_text_first_and_repeat(self):
        """v1.2.4: 제목은 항상 호남안전ON · 1차/재알림 본문은 고정 멘트."""
        self.run_at("18:07")
        first = self.first_sends()[0]
        self.assertEqual(first["title"], "호남안전ON")
        self.assertEqual(first["body"], "오늘도 안전! 안전 메시지 확인하세요.")
        # 안전 문구 원문은 알림 본문에 넣지 않는다 (앱 안에서 확인)
        self.assertNotIn("교차로", first["body"])
        self.sent.clear()
        self.run_at("18:12")
        rep = self.repeats()[0]
        self.assertEqual(rep["title"], "호남안전ON")
        self.assertEqual(rep["body"], "[재알림 1차] 오늘도 안전! 안전 메시지 확인하세요.")


class LegacyScheduleTest(_BaseTest):
    def test_legacy_sent_schedule_without_sent_at_uses_time_fallback(self):
        """v1.2.2 이전에 sent 된 문서(sentAtMs/sentAt 없음)는 예약 시각 기준으로 계산(기존 동작 유지).

        v1.2.30: 재알림 단계는 repeatDueMs 가 지난 스케줄만 조회한다 — 예전 문서(sentAtMs·sentAt 없음)의
        예약 시각 기준 계산은 compute_repeat_due 순수 함수로 검증하고, repeatDueMs 가 없는 구버전 sent 문서는
        매분 재조회되지 않음을 아래에서 확인한다."""
        sched = self.db.get("daily_schedules", "zz_branch_2026-12-31")
        sched["status"] = "sent"
        now_ms = int(datetime(2026, 12, 31, 18, 7, tzinfo=dp.KST).timestamp() * 1000)
        self.assertEqual(dp.compute_repeat_due({"time": "18:00", "repeatCount": 0}, now_ms, 18 * 60 + 7, 5, 6), 1)
        # repeatDueMs 없는 구버전 sent 문서는 새 재알림 조회(repeatDueMs <= now)에 잡히지 않는다 → 재조회 0
        self.run_at("18:07")
        self.assertEqual(len(self.repeats()), 0)

    def test_sent_at_as_datetime_is_used(self):
        sched = self.db.get("daily_schedules", "zz_branch_2026-12-31")
        sched["status"] = "sent"
        # 오늘(실행일) 18:05 KST — --now 는 날짜를 바꾸지 않으므로 실행일 기준으로 만든다
        today_kst = datetime.now(dp.KST)
        sent_at = datetime(today_kst.year, today_kst.month, today_kst.day, 18, 5, tzinfo=dp.KST)
        sched["sentAt"] = sent_at
        # v1.2.30: 다음 재알림 시각(18:10)은 1차 발송 시각(sentAt) 기준으로 계산된 값
        sched["repeatDueMs"] = int(sent_at.timestamp() * 1000) + 5 * 60000
        self.run_at("18:07")                      # 2분 경과 → 아직
        self.assertEqual(len(self.repeats()), 0)
        self.run_at("18:10")                      # 5분 경과 → 1차
        self.assertEqual(len(self.repeats()), 1)


class ComputeRepeatDueTest(unittest.TestCase):
    def test_pure_function(self):
        base = {"time": "18:00", "repeatCount": 0}
        now_ms = int(datetime(2026, 12, 31, 18, 7, tzinfo=timezone.utc).timestamp() * 1000)
        sent_ms = now_ms - 7 * 60000
        sched = dict(base, sentAtMs=sent_ms)
        self.assertIsNone(dp.compute_repeat_due(sched, sent_ms + 4 * 60000, 0, 5, 6))  # 4분
        self.assertEqual(dp.compute_repeat_due(sched, sent_ms + 5 * 60000, 0, 5, 6), 1)
        self.assertEqual(dp.compute_repeat_due(sched, sent_ms + 12 * 60000, 0, 5, 6), 2)
        self.assertEqual(dp.compute_repeat_due(sched, sent_ms + 60 * 60000, 0, 5, 6), 6)  # max 도달
        self.assertIsNone(dp.compute_repeat_due(dict(sched, repeatCount=6), now_ms, 0, 5, 6))
        # 예약 시각 기준 폴백
        self.assertEqual(dp.compute_repeat_due(base, now_ms, 18 * 60 + 7, 5, 6), 1)
        self.assertIsNone(dp.compute_repeat_due(base, now_ms, 18 * 60 + 4, 5, 6))


class TargetVehicleSelectionTest(_BaseTest):
    """v1.2.7: daily_schedules.targetVehicleIds — 체크된 차량에게만 1차 발송 + 재알림."""

    def setUp(self):
        super().setUp()
        self.db.put("vehicles", "v2", {"branchId": "zz_branch", "active": True, "fcmToken": "tok-2"})

    def _set_targets(self, ids):
        self.db.get("daily_schedules", "zz_branch_2026-12-31")["targetVehicleIds"] = ids

    def test_first_send_only_target_vehicles(self):
        self._set_targets(["v1"])
        self.run_at("18:07")
        self.assertEqual(len(self.first_sends()), 1)
        sent_ids = [vid for vid, _ in self.first_sends()[0]["tokens"]]
        self.assertEqual(sent_ids, ["v1"], "체크된 차량(v1)에게만 1차 발송돼야 함")
        self.assertNotIn("v2", sent_ids)

    def test_repeat_only_target_vehicles_and_stops_when_target_submitted(self):
        self._set_targets(["v1"])
        self.run_at("18:07")                      # 1차 → v1 만
        self.sent.clear()
        self.run_at("18:12")                      # 재알림 1차 → v1 만
        self.assertEqual(len(self.repeats()), 1)
        self.assertEqual([vid for vid, _ in self.repeats()[0]["tokens"]], ["v1"])

        # 대상 차량(v1)이 제출하면 재알림 종료 — 제외 차량(v2)에게는 재알림이 가지 않는다
        self.db.put("submissions", "zz_branch_2026-12-31_v1", {
            "branchId": "zz_branch", "vehicleId": "v1", "date": "2026-12-31", "scheduledTime": "18:00",
        })
        self.sent.clear()
        self.run_at("18:17")
        self.assertEqual(len(self.repeats()), 0, "대상 차량이 이미 제출했으면 제외 차량에게 재알림 금지")
        self.assertEqual(self.db.get("daily_schedules", "zz_branch_2026-12-31")["repeatCount"], 6)

    def test_multiple_targets_and_non_target_excluded(self):
        self._set_targets(["v1", "v2"])
        self.run_at("18:07")
        self.assertEqual(sorted(vid for vid, _ in self.first_sends()[0]["tokens"]), ["v1", "v2"])

    def test_missing_or_empty_target_ids_means_all_vehicles(self):
        # 필드 없음(기존 스케줄 하위 호환)
        self.run_at("18:07")
        self.assertEqual(sorted(vid for vid, _ in self.first_sends()[0]["tokens"]), ["v1", "v2"])
        # 빈 배열도 전체 대상
        self.db.get("daily_schedules", "zz_branch_2026-12-31")["status"] = "scheduled"
        self.db.get("daily_schedules", "zz_branch_2026-12-31")["targetVehicleIds"] = []
        self.sent.clear()
        self.run_at("18:07")
        self.assertEqual(sorted(vid for vid, _ in self.first_sends()[0]["tokens"]), ["v1", "v2"])

    def test_unknown_target_vehicle_marks_sent_with_zero_targets(self):
        self._set_targets(["ghost-vehicle"])
        self.run_at("18:07")
        self.assertEqual(len(self.sent), 0)
        sched = self.db.get("daily_schedules", "zz_branch_2026-12-31")
        self.assertEqual(sched["status"], "sent")
        self.assertEqual(sched["note"], "선택한 대상 차량 없음")

    def test_extract_and_filter_helpers(self):
        self.assertEqual(dp.extract_target_vehicle_ids({}), [])
        self.assertEqual(dp.extract_target_vehicle_ids({"targetVehicleIds": []}), [])
        self.assertEqual(dp.extract_target_vehicle_ids({"targetVehicleIds": "v1"}), [])
        self.assertEqual(dp.extract_target_vehicle_ids({"targetVehicleIds": [" v1 ", "v1", "", None, 3, "v2"]}), ["v1", "v2"])
        vehicles = [{"_id": "v1"}, {"_id": "v2"}, {"_id": "v3"}]
        self.assertEqual([v["_id"] for v in dp.filter_target_vehicles(vehicles, {})], ["v1", "v2", "v3"])
        self.assertEqual([v["_id"] for v in dp.filter_target_vehicles(vehicles, {"targetVehicleIds": []})], ["v1", "v2", "v3"])
        self.assertEqual([v["_id"] for v in dp.filter_target_vehicles(vehicles, {"targetVehicleIds": ["v2"]})], ["v2"])


class ReloginNoticeTest(_BaseTest):
    """v1.2.21: 재로그인 안내 푸시 (reloginNoticePending 대기열 → 1회 발송 → 해제)."""

    def setUp(self):
        super().setUp()
        # 이 테스트는 정기 스케줄과 무관 — 예약 제거
        self.db.store.get("daily_schedules", {}).clear()
        self.db.store.get("vehicles", {}).pop("v1", None)

    def _seed_pending(self, **over):
        v = {
            "branchId": "zz_branch", "callsign": "592호", "area": "무주", "active": True,
            "fcmToken": "tok-9", "isLoggedIn": False,
            "reloginNoticePending": True, "reloginNoticeReason": "reset",
            "reloginNoticeAt": 1000, "reloginNoticeDeviceId": "dev-old",
        }
        v.update(over)
        self.db.put("vehicles", "v9", v)
        return v

    def relogin_sends(self):
        return [s for s in self.sent if s["data"].get("type") == "relogin"]

    def test_decide_relogin_action_variants(self):
        self.assertEqual(dp.decide_relogin_action({"isLoggedIn": False, "fcmToken": "t", "reloginNoticeDeviceId": "d", "boundDeviceId": "d"}), "send")
        self.assertEqual(dp.decide_relogin_action({"isLoggedIn": False, "fcmToken": "t", "reloginNoticeDeviceId": "", "boundDeviceId": ""}), "send")
        self.assertEqual(dp.decide_relogin_action({"isLoggedIn": True, "fcmToken": "t"}), "clear")
        self.assertEqual(dp.decide_relogin_action({"isLoggedIn": False, "fcmToken": None}), "clear")
        self.assertEqual(dp.decide_relogin_action({"isLoggedIn": False, "fcmToken": "t", "reloginNoticeDeviceId": "old", "boundDeviceId": "new"}), "clear")
        self.assertEqual(dp.decide_relogin_action({"isLoggedIn": False, "fcmToken": "t", "reloginNoticeDeviceId": "old", "boundDeviceId": "", "reloginNoticeAttempts": 3}), "clear")

    def test_pending_vehicle_gets_exactly_one_relogin_push_and_is_cleared(self):
        self._seed_pending()
        self.run_at("18:07")
        sends = self.relogin_sends()
        self.assertEqual(len(sends), 1)
        s = sends[0]
        self.assertEqual(s["title"], "호남안전ON · 재로그인 필요")
        self.assertEqual(s["body"], "로그인이 해제되었습니다. 안전 알림 수신을 위해 다시 로그인해 주세요.")
        self.assertEqual(s["data"].get("go"), "login")
        self.assertEqual(s["data"].get("url"), "https://honam-safety-on.web.app/app/?mode=vehicle")
        self.assertEqual([vid for vid, _ in s["tokens"]], ["v9"])
        self.assertEqual(s["channel"], "safety_daily_check")
        v = self.db.get("vehicles", "v9")
        self.assertIs(v["reloginNoticePending"], False)
        self.assertEqual(v["reloginNoticeSentAt"], self.now_ms or v["reloginNoticeSentAt"])
        self.assertIn("2026-12-31_relogin_v9", self.db.coll("push_logs"))
        self.assertEqual(self.db.get("push_logs", "2026-12-31_relogin_v9")["status"], "relogin")
        # 두 번째 실행에서는 다시 쏘지 않는다
        self.sent.clear()
        self.run_at("18:12")
        self.assertEqual(len(self.relogin_sends()), 0)

    def test_already_logged_in_is_cleared_without_sending(self):
        self._seed_pending(isLoggedIn=True)
        self.run_at("18:07")
        self.assertEqual(len(self.relogin_sends()), 0)
        self.assertIs(self.db.get("vehicles", "v9")["reloginNoticePending"], False)

    def test_new_device_bound_is_not_sent_and_cleared(self):
        self._seed_pending(boundDeviceId="dev-new")
        self.run_at("18:07")
        self.assertEqual(len(self.relogin_sends()), 0)
        self.assertIs(self.db.get("vehicles", "v9")["reloginNoticePending"], False)

    def test_reset_after_clearing_device_still_sends(self):
        # [기기 초기화] 직후: boundDeviceId 는 비었고 reloginNoticeDeviceId 에 옛 기기 id 가 남아 있음
        self._seed_pending(boundDeviceId="")
        self.run_at("18:07")
        self.assertEqual(len(self.relogin_sends()), 1)
        self.assertIs(self.db.get("vehicles", "v9")["reloginNoticePending"], False)

    def test_no_fcm_token_is_cleared_without_sending(self):
        self._seed_pending(fcmToken=None)
        self.run_at("18:07")
        self.assertEqual(len(self.relogin_sends()), 0)
        self.assertIs(self.db.get("vehicles", "v9")["reloginNoticePending"], False)

    def test_dry_run_does_not_send_or_clear(self):
        self._seed_pending()
        self.run_at("18:07", "--dry-run")
        self.assertEqual(len(self.relogin_sends()), 0)
        self.assertIs(self.db.get("vehicles", "v9")["reloginNoticePending"], True)

    def test_no_relogin_flag_skips(self):
        self._seed_pending()
        self.run_at("18:07", "--no-relogin")
        self.assertEqual(len(self.relogin_sends()), 0)
        self.assertIs(self.db.get("vehicles", "v9")["reloginNoticePending"], True)


class GpsNoticeTest(_BaseTest):
    """v1.2.22: 위치(GPS) 켜기 알림 푸시 (gpsNoticePending 대기열 → 1회 발송 → 해제)."""

    def setUp(self):
        super().setUp()
        self.db.store.get("daily_schedules", {}).clear()
        self.db.store.get("vehicles", {}).pop("v1", None)

    def _seed_pending(self, **over):
        v = {
            "branchId": "zz_branch", "callsign": "593호", "area": "진안", "active": True,
            "fcmToken": "tok-gps-9", "isLoggedIn": True,
            "notificationPermission": "granted", "locationPermission": "denied",
            "gpsNoticePending": True, "gpsNoticeAt": 1000,
        }
        v.update(over)
        self.db.put("vehicles", "v9", v)
        return v

    def gps_sends(self):
        return [s for s in self.sent if s["data"].get("type") == "gps_notice"]

    def test_decide_gps_notice_action_variants(self):
        self.assertEqual(dp.decide_gps_notice_action({"fcmToken": "t", "locationPermission": "denied", "notificationPermission": "granted"}), "send")
        self.assertEqual(dp.decide_gps_notice_action({"fcmToken": "t", "locationPermission": "prompt", "notificationPermission": "granted"}), "send")
        self.assertEqual(dp.decide_gps_notice_action({"fcmToken": "t", "locationPermission": ""}), "send")
        self.assertEqual(dp.decide_gps_notice_action({"fcmToken": "t", "locationPermission": "granted", "notificationPermission": "granted"}), "clear")
        self.assertEqual(dp.decide_gps_notice_action({"fcmToken": None, "locationPermission": "denied", "notificationPermission": "granted"}), "clear")
        self.assertEqual(dp.decide_gps_notice_action({"fcmToken": "t", "locationPermission": "denied", "notificationPermission": "denied"}), "clear")
        self.assertEqual(dp.decide_gps_notice_action({"fcmToken": "t", "locationPermission": "denied", "notificationPermission": "default"}), "clear")
        self.assertEqual(dp.decide_gps_notice_action({"fcmToken": "t", "locationPermission": "denied", "notificationPermission": "granted", "gpsNoticeAttempts": 3}), "clear")

    def test_pending_vehicle_gets_exactly_one_gps_push_and_is_cleared(self):
        self._seed_pending()
        self.run_at("18:07")
        sends = self.gps_sends()
        self.assertEqual(len(sends), 1)
        s = sends[0]
        self.assertEqual(s["title"], "호남안전ON · 위치(GPS) 허용 요청")
        self.assertEqual(s["body"], "현재 위치 날씨·안전 확인을 위해 [위치(GPS) 허용]을 켜 주세요.")
        self.assertEqual(s["data"].get("url"), "https://honam-safety-on.web.app/app/?mode=vehicle")
        self.assertEqual([vid for vid, _ in s["tokens"]], ["v9"])
        self.assertEqual(s["channel"], "safety_daily_check")
        v = self.db.get("vehicles", "v9")
        self.assertIs(v["gpsNoticePending"], False)
        self.assertEqual(v["gpsNoticeSentAt"], self.now_ms or v["gpsNoticeSentAt"])
        self.assertIn("2026-12-31_gps_v9", self.db.coll("push_logs"))
        self.assertEqual(self.db.get("push_logs", "2026-12-31_gps_v9")["status"], "gps_notice")
        # 두 번째 실행에서는 다시 쏘지 않는다
        self.sent.clear()
        self.run_at("18:12")
        self.assertEqual(len(self.gps_sends()), 0)

    def test_already_granted_is_cleared_without_sending(self):
        self._seed_pending(locationPermission="granted")
        self.run_at("18:07")
        self.assertEqual(len(self.gps_sends()), 0)
        self.assertIs(self.db.get("vehicles", "v9")["gpsNoticePending"], False)

    def test_no_fcm_token_is_cleared_without_sending(self):
        self._seed_pending(fcmToken=None)
        self.run_at("18:07")
        self.assertEqual(len(self.gps_sends()), 0)
        self.assertIs(self.db.get("vehicles", "v9")["gpsNoticePending"], False)

    def test_notification_denied_is_cleared_without_sending(self):
        self._seed_pending(notificationPermission="denied")
        self.run_at("18:07")
        self.assertEqual(len(self.gps_sends()), 0)
        self.assertIs(self.db.get("vehicles", "v9")["gpsNoticePending"], False)

    def test_dry_run_does_not_send_or_clear(self):
        self._seed_pending()
        self.run_at("18:07", "--dry-run")
        self.assertEqual(len(self.gps_sends()), 0)
        self.assertIs(self.db.get("vehicles", "v9")["gpsNoticePending"], True)

    def test_no_gps_notice_flag_skips(self):
        self._seed_pending()
        self.run_at("18:07", "--no-gps-notice")
        self.assertEqual(len(self.gps_sends()), 0)
        self.assertIs(self.db.get("vehicles", "v9")["gpsNoticePending"], True)

    def test_failure_increments_attempts_and_clears_after_max(self):
        self._seed_pending(gpsNoticeAttempts=2)
        calls = []
        def failing_send(messaging, tokens, title, body, data, channel_id=None):
            calls.append(data.get("type"))
            return 0, 1, []
        self._patch("send_to_tokens", failing_send)
        self.run_at("18:07")
        self.assertEqual(calls.count("gps_notice"), 1)
        v = self.db.get("vehicles", "v9")
        self.assertEqual(v["gpsNoticeAttempts"], 3)
        self.assertIs(v["gpsNoticePending"], False)


class UpdateNoticeTest(_BaseTest):
    """v1.2.23: 구버전 차량 업데이트 안내 푸시 (버전당 최대 5회 · 최소 1시간 간격)."""

    def setUp(self):
        super().setUp()
        self.db.store.get("daily_schedules", {}).clear()
        self.db.store.get("vehicles", {}).clear()
        self.db.put("system_config", "app_release", {"latestVersionName": "1.2.23", "latestVersionCode": 36})
        self.db.put("vehicles", "v1", {
            "branchId": "zz_branch", "callsign": "592호", "active": True, "fcmToken": "tok-old-1",
            "notificationPermission": "granted", "appVersion": "1.2.22",
        })

    def update_sends(self):
        return [s for s in self.sent if s["data"].get("type") == "update_notice"]

    def test_old_version_gets_update_notice_with_exact_text(self):
        self.run_at("09:00")
        sends = self.update_sends()
        self.assertEqual(len(sends), 1)
        s = sends[0]
        self.assertEqual(s["title"], "호남안전ON · 새 버전(v1.2.23) 업데이트 안내")
        self.assertEqual(s["body"], "새 버전이 출시되었습니다. 앱을 열어 업데이트를 적용해 주세요.")
        self.assertEqual(s["data"].get("url"), "https://honam-safety-on.web.app/app/?mode=vehicle")
        self.assertEqual([vid for vid, _ in s["tokens"]], ["v1"])
        v = self.db.get("vehicles", "v1")
        self.assertEqual(v["updateNoticeVersion"], "1.2.23")
        self.assertEqual(v["updateNoticeCount"], 1)
        self.assertGreater(v["updateNoticeLastSentAt"], 0)
        self.assertIn("2026-12-31_update_v1", self.db.coll("push_logs"))

    def test_min_one_hour_interval_and_max_five_per_version(self):
        sent_minutes = []
        for hh in range(9, 20):
            before = len(self.update_sends())
            self.run_at(f"{hh:02d}:00")
            if len(self.update_sends()) > before:
                sent_minutes.append(hh)
        self.assertEqual(sent_minutes, [9, 10, 11, 12, 13], "1시간 간격으로 5회까지만 발송")
        self.assertEqual(self.db.get("vehicles", "v1")["updateNoticeCount"], 5)

    def test_within_one_hour_is_skipped(self):
        self.run_at("09:00")
        self.sent.clear()
        self.run_at("09:59")
        self.assertEqual(len(self.update_sends()), 0)
        self.run_at("10:00")
        self.assertEqual(len(self.update_sends()), 1)
        self.assertEqual(self.db.get("vehicles", "v1")["updateNoticeCount"], 2)

    def test_new_version_resets_count_to_zero(self):
        for hh in (9, 10, 11, 12):
            self.run_at(f"{hh:02d}:00")
        self.assertEqual(self.db.get("vehicles", "v1")["updateNoticeCount"], 4)
        self.db.put("system_config", "app_release", {"latestVersionName": "1.2.24"})
        self.sent.clear()
        self.run_at("13:00")
        sends = self.update_sends()
        self.assertEqual(len(sends), 1)
        self.assertEqual(sends[0]["title"], "호남안전ON · 새 버전(v1.2.24) 업데이트 안내")
        v = self.db.get("vehicles", "v1")
        self.assertEqual(v["updateNoticeVersion"], "1.2.24")
        self.assertEqual(v["updateNoticeCount"], 1, "새 버전으로 바뀌면 0부터 다시 시작")

    def test_updated_vehicle_gets_no_more_notices(self):
        self.run_at("09:00")
        self.sent.clear()
        self.db.get("vehicles", "v1")["appVersion"] = "1.2.23"
        self.run_at("11:00")
        self.assertEqual(len(self.update_sends()), 0)

    def test_missing_app_version_is_treated_as_old(self):
        del self.db.get("vehicles", "v1")["appVersion"]
        self.run_at("09:00")
        self.assertEqual(len(self.update_sends()), 1)

    def test_requires_granted_notification_and_token(self):
        self.db.get("vehicles", "v1")["notificationPermission"] = "denied"
        self.run_at("09:00")
        self.assertEqual(len(self.update_sends()), 0)
        self.db.get("vehicles", "v1")["notificationPermission"] = "granted"
        self.db.get("vehicles", "v1")["fcmToken"] = None
        self.run_at("10:00")
        self.assertEqual(len(self.update_sends()), 0)

    def test_dry_run_does_not_send_or_update(self):
        self.run_at("09:00", "--dry-run")
        self.assertEqual(len(self.update_sends()), 0)
        self.assertNotIn("updateNoticeCount", self.db.get("vehicles", "v1"))

    def test_no_update_notice_flag_skips(self):
        self.run_at("09:00", "--no-update-notice")
        self.assertEqual(len(self.update_sends()), 0)

    # ===== v1.2.35: 업데이트 안내 전역 1시간 쿨타임 =====
    def test_global_cooldown_blocks_same_vehicle_when_version_changes_within_one_hour(self):
        """09:00 발송 뒤 09:15 새 버전(1.2.24)으로 배포돼도 전역 1시간 쿨타임 동안은 다시 보내지 않는다."""
        self.run_at("09:00")
        self.assertEqual(len(self.update_sends()), 1)
        self.assertGreater(self.db.get("system_config", "app_release").get("lastUpdateNoticeAtMs", 0), 0)
        self.sent.clear()
        self.db.put("system_config", "app_release", {"latestVersionName": "1.2.24", "lastUpdateNoticeAtMs": self.db.get("system_config", "app_release")["lastUpdateNoticeAtMs"]})
        self.run_at("09:15")
        self.assertEqual(len(self.update_sends()), 0, "새 버전이어도 전역 쿨타임 1시간 안에는 발송 금지")
        self.assertEqual(self.db.get("vehicles", "v1")["updateNoticeVersion"], "1.2.23", "미발송 시 차량 상태도 그대로")
        self.sent.clear()
        self.run_at("10:00")
        sends = self.update_sends()
        self.assertEqual(len(sends), 1, "1시간 경과 후 새 버전 안내 발송")
        self.assertEqual(sends[0]["title"], "호남안전ON · 새 버전(v1.2.24) 업데이트 안내")
        self.assertEqual(self.db.get("vehicles", "v1")["updateNoticeCount"], 1, "새 버전은 1회차부터")

    def test_global_cooldown_blocks_brand_new_vehicle_notice_within_one_hour(self):
        """전역 쿨타임은 다른 차량에도 적용된다 — 한 차량 발송 후 1시간 안에는 아무 차량에도 안 보낸다."""
        self.run_at("09:00")
        self.assertEqual(len(self.update_sends()), 1)
        self.sent.clear()
        self.db.put("vehicles", "v2", {
            "branchId": "zz_branch", "callsign": "593호", "active": True, "fcmToken": "tok-old-2",
            "notificationPermission": "granted", "appVersion": "1.2.20",
        })
        self.run_at("09:30")
        self.assertEqual(len(self.update_sends()), 0)
        self.sent.clear()
        self.run_at("10:00")
        self.assertEqual({vid for s in self.update_sends() for vid, _ in s["tokens"]}, {"v1", "v2"})

    def test_global_cooldown_custom_clock_boundary(self):
        """정확히 3,600,000ms 경과 시 발송 허용(경계값)."""
        now = 100_000_000
        last_global = now - 3_600_000
        base = {"appVersion": "1.2.22", "fcmToken": "t", "notificationPermission": "granted",
                "updateNoticeVersion": "1.2.23", "updateNoticeCount": 1, "updateNoticeLastSentAt": 1}
        self.assertEqual(dp.decide_update_notice(base, "1.2.24", now, None, last_global), "send")
        self.assertEqual(dp.decide_update_notice(base, "1.2.24", now, None, last_global + 1), "skip")

    def test_global_cooldown_dry_run_does_not_write(self):
        self.run_at("09:00", "--dry-run")
        self.assertEqual(len(self.update_sends()), 0)
        self.assertNotIn("lastUpdateNoticeAtMs", self.db.get("system_config", "app_release"))

    def test_pure_decide_function(self):
        latest = "1.2.23"
        now = 10_000_000_000
        base = {"appVersion": "1.2.22", "fcmToken": "t", "notificationPermission": "granted"}
        self.assertEqual(dp.decide_update_notice(base, latest, now), "send")
        self.assertEqual(dp.decide_update_notice(dict(base, appVersion="1.2.23"), latest, now), "skip")
        self.assertEqual(dp.decide_update_notice(dict(base, notificationPermission="default"), latest, now), "skip")
        self.assertEqual(dp.decide_update_notice(dict(base, fcmToken=""), latest, now), "skip")
        sent_recent = dict(base, updateNoticeVersion=latest, updateNoticeCount=1, updateNoticeLastSentAt=now - 1000)
        self.assertEqual(dp.decide_update_notice(sent_recent, latest, now), "skip")
        self.assertEqual(dp.decide_update_notice(sent_recent, latest, now + 3600000), "send")
        full = dict(base, updateNoticeVersion=latest, updateNoticeCount=5, updateNoticeLastSentAt=now - 7200000)
        self.assertEqual(dp.decide_update_notice(full, latest, now), "skip")


class UrgentMessageTest(_BaseTest):
    """v1.2.23: 긴급 안전 메시지 반복 푸시 (3분 간격 · 최대 10회 · 확인(acked) 시 중단)."""

    def setUp(self):
        super().setUp()
        self.db.store.get("daily_schedules", {}).clear()
        self.db.put("vehicles", "v2", {"branchId": "zz_branch", "callsign": "593호", "active": True, "fcmToken": "tok-2"})
        self.db.put("urgent_messages", "u1", {
            "title": "🚨 긴급 안전 메시지",
            "body": "폭우로 하천이 범람하고 있습니다. 교량과 저지대 도로는 절대 통행하지 말고 우회하세요.",
            "branchIds": ["zz_branch"],
            "targetVehicleIds": ["v1"],
            "targets": {"v1": {"status": "pending", "ackedAt": None, "ackText": None, "sendCount": 0, "lastSentAt": 0}},
            "createdByName": "프로브소팀장", "createdByRole": "branch_manager", "createdByBranchId": "zz_branch",
            "createdAt": 1000, "dateKey": "2026-12-31", "deleted": False,
            "maxSends": 10, "intervalMs": 180000,
        })

    def urgent_sends(self):
        return [s for s in self.sent if s["data"].get("type") == "urgent_message"]

    def test_first_send_text_data_and_count(self):
        self.run_at("09:00")
        sends = self.urgent_sends()
        self.assertEqual(len(sends), 1)
        s = sends[0]
        self.assertEqual(s["title"], "🚨 긴급 안전 메시지 (1/10회)")
        self.assertEqual(s["body"], "폭우로 하천이 범람하고 있습니다. 교량과 저지대 도로는 절대 통행하지… · 확인했습니다 안전하게 근무하겠습니다 입력 필요")
        self.assertTrue(s["body"].endswith("확인했습니다 안전하게 근무하겠습니다 입력 필요"))
        self.assertEqual(s["data"].get("url"), "https://honam-safety-on.web.app/app/?mode=vehicle&go=urgent")
        self.assertEqual(s["data"].get("go"), "urgent")
        self.assertEqual(s["data"].get("msgId"), "u1")
        self.assertEqual(s["data"].get("round"), "1")
        self.assertEqual(s["channel"], dp.CHANNEL_ID)
        self.assertEqual([vid for vid, _ in s["tokens"]], ["v1"])
        t = self.db.get("urgent_messages", "u1")["targets"]["v1"]
        self.assertEqual(t["sendCount"], 1)
        self.assertGreater(t["lastSentAt"], 0)

    def test_three_minute_interval(self):
        self.run_at("09:00")
        self.sent.clear()
        self.run_at("09:01")
        self.assertEqual(len(self.urgent_sends()), 0)
        self.run_at("09:02")
        self.assertEqual(len(self.urgent_sends()), 0)
        self.run_at("09:03")
        self.assertEqual(len(self.urgent_sends()), 1)
        self.assertEqual(self.urgent_sends()[0]["title"], "🚨 긴급 안전 메시지 (2/10회)")
        self.assertEqual(self.db.get("urgent_messages", "u1")["targets"]["v1"]["sendCount"], 2)

    def test_max_ten_sends_then_stops(self):
        for i in range(12):
            self.run_at(f"09:{i * 3:02d}")
        sends = self.urgent_sends()
        self.assertEqual(len(sends), 10)
        self.assertEqual(sends[-1]["title"], "🚨 긴급 안전 메시지 (10/10회)")
        self.assertEqual(self.db.get("urgent_messages", "u1")["targets"]["v1"]["sendCount"], 10)
        self.sent.clear()
        self.run_at("09:59")
        self.assertEqual(len(self.urgent_sends()), 0)

    def test_acked_stops_immediately(self):
        self.run_at("09:00")
        self.sent.clear()
        self.db.get("urgent_messages", "u1")["targets"]["v1"]["status"] = "acked"
        self.db.get("urgent_messages", "u1")["targets"]["v1"]["ackedAt"] = 1234
        self.run_at("09:03")
        self.assertEqual(len(self.urgent_sends()), 0)

    def test_deleted_message_is_not_sent(self):
        self.db.get("urgent_messages", "u1")["deleted"] = True
        self.run_at("09:00")
        self.assertEqual(len(self.urgent_sends()), 0)

    def test_missing_token_is_skipped_without_counting(self):
        self.db.get("vehicles", "v1")["fcmToken"] = None
        self.run_at("09:00")
        self.assertEqual(len(self.urgent_sends()), 0)
        self.assertEqual(self.db.get("urgent_messages", "u1")["targets"]["v1"]["sendCount"], 0)

    def test_multiple_targets_only_pending_ones(self):
        msg = self.db.get("urgent_messages", "u1")
        msg["targetVehicleIds"] = ["v1", "v2"]
        msg["targets"]["v2"] = {"status": "pending", "ackedAt": None, "ackText": None, "sendCount": 0, "lastSentAt": 0}
        msg["targets"]["v1"]["status"] = "acked"
        self.run_at("09:00")
        sends = self.urgent_sends()
        self.assertEqual(len(sends), 1)
        self.assertEqual([vid for vid, _ in sends[0]["tokens"]], ["v2"])
        self.assertEqual(self.db.get("urgent_messages", "u1")["targets"]["v2"]["sendCount"], 1)
        self.assertEqual(self.db.get("urgent_messages", "u1")["targets"]["v1"]["sendCount"], 0)

    def test_dry_run_does_not_send_or_update(self):
        self.run_at("09:00", "--dry-run")
        self.assertEqual(len(self.urgent_sends()), 0)
        self.assertEqual(self.db.get("urgent_messages", "u1")["targets"]["v1"]["sendCount"], 0)

    def test_no_urgent_flag_skips(self):
        self.run_at("09:00", "--no-urgent")
        self.assertEqual(len(self.urgent_sends()), 0)

    def test_pure_helpers(self):
        self.assertEqual(dp.summarize_urgent_body("  짧은   문구 "), "짧은 문구")
        self.assertTrue(dp.summarize_urgent_body("가" * 80).endswith("…"))
        self.assertEqual(len(dp.summarize_urgent_body("가" * 80)), 40)
        self.assertEqual(dp.decide_urgent_send({"status": "pending", "sendCount": 0, "lastSentAt": 0}, 1000, 10, 180000), "send")
        self.assertEqual(dp.decide_urgent_send({"status": "acked", "sendCount": 0, "lastSentAt": 0}, 1000, 10, 180000), "skip")
        self.assertEqual(dp.decide_urgent_send({"status": "pending", "sendCount": 10, "lastSentAt": 0}, 1000, 10, 180000), "skip")
        self.assertEqual(dp.decide_urgent_send({"status": "pending", "sendCount": 1, "lastSentAt": 1000}, 180999, 10, 180000), "skip")
        self.assertEqual(dp.decide_urgent_send({"status": "pending", "sendCount": 1, "lastSentAt": 1000}, 181000, 10, 180000), "send")

    # ---------- v1.2.24: 확인 방식 2종(ackMode) ----------
    def test_button_mode_push_text_uses_button_hint(self):
        self.db.get("urgent_messages", "u1")["ackMode"] = "button"
        self.run_at("09:00")
        sends = self.urgent_sends()
        self.assertEqual(len(sends), 1)
        s = sends[0]
        self.assertEqual(s["title"], "🚨 긴급 안전 메시지 (1/10회)")
        self.assertTrue(s["body"].endswith(" · 확인 완료 버튼을 눌러 주세요"))
        self.assertNotIn("입력 필요", s["body"])
        # 2회차도 같은 버튼 안내
        self.sent.clear()
        self.run_at("09:03")
        sends2 = self.urgent_sends()
        self.assertEqual(len(sends2), 1)
        self.assertTrue(sends2[0]["body"].endswith(" · 확인 완료 버튼을 눌러 주세요"))
        # 버튼 확인(acked)되면 반복 푸시 중단
        self.sent.clear()
        self.db.get("urgent_messages", "u1")["targets"]["v1"]["status"] = "acked"
        self.run_at("09:06")
        self.assertEqual(len(self.urgent_sends()), 0)

    def test_text_mode_and_missing_ack_mode_use_typing_hint(self):
        self.db.get("urgent_messages", "u1")["ackMode"] = "text"
        self.run_at("09:00")
        sends = self.urgent_sends()
        self.assertEqual(len(sends), 1)
        self.assertTrue(sends[0]["body"].endswith("확인했습니다 안전하게 근무하겠습니다 입력 필요"))
        self.assertNotIn("버튼을 눌러 주세요", sends[0]["body"])
        # ackMode 필드가 없는 기존 문서 → text 와 동일
        self.sent.clear()
        del self.db.get("urgent_messages", "u1")["ackMode"]
        self.run_at("09:03")
        sends2 = self.urgent_sends()
        self.assertEqual(len(sends2), 1)
        self.assertTrue(sends2[0]["body"].endswith("확인했습니다 안전하게 근무하겠습니다 입력 필요"))

    def test_ack_mode_hint_helper(self):
        self.assertEqual(dp.urgent_ack_hint({}), dp.URGENT_ACK_HINT)
        self.assertEqual(dp.urgent_ack_hint({"ackMode": "text"}), dp.URGENT_ACK_HINT)
        self.assertEqual(dp.urgent_ack_hint({"ackMode": "weird"}), dp.URGENT_ACK_HINT)
        self.assertEqual(dp.urgent_ack_hint({"ackMode": "button"}), dp.URGENT_ACK_HINT_BUTTON)
        self.assertEqual(dp.urgent_ack_hint({"ackMode": "BUTTON"}), dp.URGENT_ACK_HINT_BUTTON)
        self.assertEqual(dp.URGENT_ACK_HINT_BUTTON, "확인 완료 버튼을 눌러 주세요")
        self.assertEqual(
            dp.build_urgent_push_text({"body": "", "ackMode": "button"}, 2, 10),
            ("🚨 긴급 안전 메시지 (2/10회)", "호남안전ON 긴급 안전 메시지 · 확인 완료 버튼을 눌러 주세요"),
        )


class WebPushChannelsTest(_BaseTest):
    """v1.2.28: 웹 푸시(web_push_subscriptions) 전면 연결 — 업데이트 안내 · 긴급 · 재로그인 · GPS.

    fcmToken 이 없는 웹앱(PWA) 차량도 활성 웹 푸시 구독이 있으면 발송되어야 합니다.
    """

    def setUp(self):
        super().setUp()
        self.db.store.get("daily_schedules", {}).clear()
        self.db.store.get("vehicles", {}).clear()
        self.db.put("system_config", "app_release", {"latestVersionName": "1.2.28", "latestVersionCode": 41})

    def _sub(self, uid, vid, **over):
        s = {
            "active": True, "role": "vehicle", "branchId": "zz_branch", "vehicleId": vid, "name": "590호",
            "endpoint": "https://push.example/e1", "p256dh": "p1", "auth": "a1",
        }
        s.update(over)
        self.db.put("web_push_subscriptions", uid, s)
        return s

    def _web_vehicle(self, vid="v_web", **over):
        v = {
            "branchId": "zz_branch", "callsign": "590호", "active": True,
            "notificationPermission": "granted", "locationPermission": "granted", "isLoggedIn": True,
            # 기본은 최신 버전 → 업데이트 안내가 끼어들지 않게 한다(업데이트 테스트는 appVersion="1.2.27" 을 넘김)
            "appVersion": "1.2.28",
        }
        v.update(over)
        self.db.put("vehicles", vid, v)
        return v

    def _urgent_msg(self, **over):
        m = {
            "title": "🚨 긴급 안전 메시지", "body": "폭우로 하천이 범람하고 있습니다. 교량과 저지대 도로는 절대 통행하지 마세요.",
            "branchIds": ["zz_branch"], "targetVehicleIds": ["v_web"],
            "targets": {"v_web": {"status": "pending", "ackedAt": None, "ackText": None, "sendCount": 0, "lastSentAt": 0}},
            "createdByName": "프로브소팀장", "createdByRole": "branch_manager", "createdByBranchId": "zz_branch",
            "createdAt": 1000, "dateKey": "2026-12-31", "deleted": False,
            "maxSends": 10, "intervalMs": 180000, "ackMode": "button",
        }
        m.update(over)
        self.db.put("urgent_messages", "u1", m)
        return m

    # ---------- 헬퍼 ----------
    def test_usable_sub_and_map_filters(self):
        self.assertFalse(dp.usable_web_push_sub({"endpoint": "", "p256dh": "p", "auth": "a"}))
        self.assertFalse(dp.usable_web_push_sub({"endpoint": "e", "p256dh": "p"}))
        self.assertTrue(dp.usable_web_push_sub({"endpoint": "e", "p256dh": "p", "auth": "a"}))
        self._sub("s_ok", "v1")
        self._sub("s_off", "v1", active=False)
        self._sub("s_mgr", "v1", role="branch_manager")
        self._sub("s_bad", "v1", auth="")
        self._sub("s_other", "v2")
        m = dp.fetch_vehicle_web_push_subscriptions(self.db)
        self.assertEqual(sorted(x["_id"] for x in m.get("v1", [])), ["s_ok"])
        self.assertEqual(sorted(x["_id"] for x in m.get("v2", [])), ["s_other"])
        only_v1 = dp.fetch_vehicle_web_push_subscriptions(self.db, ["v1"])
        self.assertEqual(list(only_v1.keys()), ["v1"])

    # ---------- 1) 업데이트 안내 ----------
    def test_update_notice_web_only_vehicle_without_fcm_token(self):
        self._web_vehicle(appVersion="1.2.27")  # fcmToken 없음 · 구버전 v1.2.27
        self._sub("s_upd", "v_web")
        self.run_at("09:00")
        self.assertEqual(len(self.sent), 0, "FCM 토큰이 없으니 FCM 발송은 없음")
        self.assertEqual(len(self.web_sends), 1)
        ws = self.web_sends[0]
        self.assertEqual(ws["title"], "호남안전ON · 새 버전(v1.2.28) 업데이트 안내")
        self.assertEqual(ws["body"], "새 버전이 출시되었습니다. 앱을 열어 업데이트를 적용해 주세요.")
        self.assertEqual([s["_id"] for s in ws["subs"]], ["s_upd"])
        self.assertEqual(ws["url"], dp.UPDATE_NOTICE_CLICK_URL)
        self.assertEqual(ws["data"].get("type"), "update_notice")
        self.assertEqual(ws["data"].get("version"), "1.2.28")
        self.assertEqual(ws["data"].get("go"), "update")
        v = self.db.get("vehicles", "v_web")
        self.assertEqual(v["updateNoticeVersion"], "1.2.28")
        self.assertEqual(v["updateNoticeCount"], 1)
        self.assertGreater(v["updateNoticeLastSentAt"], 0)
        log = self.db.get("push_logs", "2026-12-31_update_v_web")
        self.assertEqual(log["webSentCount"], 1)
        self.assertEqual(log["webTargetCount"], 1)
        self.assertEqual(log["sentCount"], 0)

    def test_update_notice_web_only_respects_one_hour_and_max_five(self):
        self._web_vehicle(appVersion="1.2.27")
        self._sub("s_upd", "v_web")
        hours = []
        for hh in range(9, 20):
            before = len(self.web_sends)
            self.run_at(f"{hh:02d}:00")
            if len(self.web_sends) > before:
                hours.append(hh)
        self.assertEqual(hours, [9, 10, 11, 12, 13], "버전당 최대 5회 · 1시간 간격")
        self.assertEqual(self.db.get("vehicles", "v_web")["updateNoticeCount"], 5)

    def test_update_notice_both_channels_when_token_and_web_sub(self):
        self._web_vehicle(appVersion="1.2.27", fcmToken="tok-and")
        self._sub("s_upd", "v_web")
        self.run_at("09:00")
        self.assertEqual(len(self.sent), 1)
        self.assertEqual(len(self.web_sends), 1)
        self.assertEqual(self.db.get("vehicles", "v_web")["updateNoticeCount"], 1)
        self.assertEqual(self.db.get("push_logs", "2026-12-31_update_v_web")["sentCount"], 1)
        self.assertEqual(self.db.get("push_logs", "2026-12-31_update_v_web")["webSentCount"], 1)

    def test_update_notice_skips_vehicle_without_any_channel(self):
        self._web_vehicle(appVersion="1.2.27")  # 토큰도 없고 구독도 없음
        self.run_at("09:00")
        self.assertEqual(len(self.sent), 0)
        self.assertEqual(len(self.web_sends), 0)
        self.assertNotIn("updateNoticeCount", self.db.get("vehicles", "v_web"))

    def test_update_notice_not_sent_for_latest_version_or_inactive_sub(self):
        self._web_vehicle(appVersion="1.2.28")
        self._sub("s_upd", "v_web")
        self.run_at("09:00")
        self.assertEqual(len(self.web_sends), 0)
        self._web_vehicle(appVersion="1.2.27")
        self.db.get("web_push_subscriptions", "s_upd")["active"] = False
        self.run_at("10:00")
        self.assertEqual(len(self.web_sends), 0)
    def test_decide_update_notice_accepts_web_subs(self):
        latest = "1.2.28"
        now = 10_000_000_000
        sub = [{"endpoint": "e", "p256dh": "p", "auth": "a"}]
        base = {"appVersion": "1.2.27"}
        self.assertEqual(dp.decide_update_notice(base, latest, now), "skip")
        self.assertEqual(dp.decide_update_notice(base, latest, now, web_subs=sub), "send")
        self.assertEqual(dp.decide_update_notice(dict(base, appVersion="1.2.28"), latest, now, web_subs=sub), "skip")
        full = dict(base, updateNoticeVersion=latest, updateNoticeCount=5, updateNoticeLastSentAt=now - 7200000)
        self.assertEqual(dp.decide_update_notice(full, latest, now, web_subs=sub), "skip")

    # ---------- 2) 긴급 안전 메시지 ----------
    def test_urgent_web_only_vehicle_gets_web_push_and_count_advances(self):
        self._web_vehicle()
        self._sub("s_urg", "v_web")
        self._urgent_msg()
        self.run_at("09:00")
        self.assertEqual(len(self.sent), 0)
        self.assertEqual(len(self.web_sends), 1)
        ws = self.web_sends[0]
        self.assertEqual(ws["title"], "🚨 긴급 안전 메시지 (1/10회)")
        self.assertTrue(ws["body"].endswith(" · 확인 완료 버튼을 눌러 주세요"))
        self.assertEqual(ws["url"], dp.URGENT_CLICK_URL)
        self.assertEqual(ws["data"].get("type"), "urgent_message")
        self.assertEqual(ws["data"].get("msgId"), "u1")
        self.assertEqual(ws["data"].get("round"), "1")
        self.assertEqual(ws["data"].get("go"), "urgent")
        self.assertEqual(ws["tag"], "urgent-u1-1")
        t = self.db.get("urgent_messages", "u1")["targets"]["v_web"]
        self.assertEqual(t["sendCount"], 1)
        self.assertGreater(t["lastSentAt"], 0)
        # 3분 뒤 2회차 — 여전히 웹 푸시로 나가고 카운트가 2가 된다
        self.web_sends.clear()
        self.run_at("09:02")
        self.assertEqual(len(self.web_sends), 0)
        self.run_at("09:03")
        self.assertEqual(len(self.web_sends), 1)
        self.assertEqual(self.web_sends[0]["title"], "🚨 긴급 안전 메시지 (2/10회)")
        self.assertEqual(self.db.get("urgent_messages", "u1")["targets"]["v_web"]["sendCount"], 2)

    def test_urgent_both_channels_and_acked_stops(self):
        self._web_vehicle(fcmToken="tok-urg")
        self._sub("s_urg", "v_web")
        self._urgent_msg()
        self.run_at("09:00")
        self.assertEqual(len(self.sent), 1)
        self.assertEqual(len(self.web_sends), 1)
        self.assertEqual(self.db.get("urgent_messages", "u1")["targets"]["v_web"]["sendCount"], 1)
        self.web_sends.clear(); self.sent.clear()
        self.db.get("urgent_messages", "u1")["targets"]["v_web"]["status"] = "acked"
        self.run_at("09:03")
        self.assertEqual(len(self.web_sends), 0)
        self.assertEqual(len(self.sent), 0)

    def test_urgent_without_token_or_sub_is_not_counted(self):
        self._web_vehicle()
        self._urgent_msg()
        self.run_at("09:00")
        self.assertEqual(len(self.web_sends), 0)
        self.assertEqual(self.db.get("urgent_messages", "u1")["targets"]["v_web"]["sendCount"], 0)

    def test_urgent_web_push_failure_does_not_advance_count(self):
        self._web_vehicle()
        self._sub("s_urg", "v_web")
        self._urgent_msg()
        self._patch("send_web_pushes", lambda subs, title, body, data, tag, url=None: (0, len(subs), []))
        self.run_at("09:00")
        self.assertEqual(self.db.get("urgent_messages", "u1")["targets"]["v_web"]["sendCount"], 0)

    def test_expired_web_subscription_is_deactivated(self):
        self._web_vehicle()
        self._sub("s_dead", "v_web")
        self._urgent_msg()
        self._patch("send_web_pushes", lambda subs, title, body, data, tag, url=None: (0, len(subs), [s["_id"] for s in subs]))
        self.run_at("09:00")
        self.assertIs(self.db.get("web_push_subscriptions", "s_dead")["active"], False)
        self.assertEqual(self.db.get("urgent_messages", "u1")["targets"]["v_web"]["sendCount"], 0)

    # ---------- 3) 재로그인 안내 ----------
    def test_relogin_web_only_vehicle_gets_web_push_and_is_cleared(self):
        self._web_vehicle(isLoggedIn=False, reloginNoticePending=True, reloginNoticeReason="reset",
                          reloginNoticeDeviceId="dev-old", boundDeviceId="dev-old")
        self._sub("s_rel", "v_web")
        self.run_at("09:00")
        self.assertEqual(len(self.sent), 0)
        self.assertEqual(len(self.web_sends), 1)
        ws = self.web_sends[0]
        self.assertEqual(ws["title"], dp.RELOGIN_TITLE)
        self.assertEqual(ws["body"], dp.RELOGIN_BODY)
        self.assertEqual(ws["data"].get("type"), "relogin")
        self.assertEqual(ws["data"].get("go"), "login")
        self.assertEqual(ws["url"], dp.RELOGIN_CLICK_URL)
        v = self.db.get("vehicles", "v_web")
        self.assertIs(v["reloginNoticePending"], False)
        self.assertEqual(v["reloginNoticeAttempts"], 0)
        log = self.db.get("push_logs", "2026-12-31_relogin_v_web")
        self.assertEqual(log["status"], "relogin")
        self.assertEqual(log["webSentCount"], 1)

    def test_relogin_decide_with_web_push(self):
        base = {"isLoggedIn": False, "reloginNoticeDeviceId": "d", "boundDeviceId": "d"}
        self.assertEqual(dp.decide_relogin_action(base), "clear", "기본값(웹 푸시 없음)은 기존처럼 clear")
        self.assertEqual(dp.decide_relogin_action(base, has_web_push=True), "send")
        self.assertEqual(dp.decide_relogin_action(dict(base, isLoggedIn=True), has_web_push=True), "clear")
        self.assertEqual(dp.decide_relogin_action(dict(base, boundDeviceId="new"), has_web_push=True), "clear")
        self.assertEqual(dp.decide_relogin_action(dict(base, reloginNoticeAttempts=3), has_web_push=True), "clear")

    # ---------- 4) GPS 켜기 알림 ----------
    def test_gps_notice_web_only_vehicle_gets_web_push_and_is_cleared(self):
        self._web_vehicle(locationPermission="prompt", gpsNoticePending=True, gpsNoticeAt=1000)
        self._sub("s_gps", "v_web")
        self.run_at("09:00")
        self.assertEqual(len(self.sent), 0)
        self.assertEqual(len(self.web_sends), 1)
        ws = self.web_sends[0]
        self.assertEqual(ws["title"], dp.GPS_NOTICE_TITLE)
        self.assertEqual(ws["body"], dp.GPS_NOTICE_BODY)
        self.assertEqual(ws["data"].get("type"), "gps_notice")
        self.assertEqual(ws["url"], dp.GPS_NOTICE_CLICK_URL)
        v = self.db.get("vehicles", "v_web")
        self.assertIs(v["gpsNoticePending"], False)
        log = self.db.get("push_logs", "2026-12-31_gps_v_web")
        self.assertEqual(log["status"], "gps_notice")
        self.assertEqual(log["webSentCount"], 1)

    def test_gps_notice_already_granted_or_no_channel_is_cleared(self):
        self._web_vehicle(locationPermission="granted", gpsNoticePending=True)
        self._sub("s_gps", "v_web")
        self.run_at("09:00")
        self.assertEqual(len(self.web_sends), 0)
        self.assertIs(self.db.get("vehicles", "v_web")["gpsNoticePending"], False)
        # 구독 없는 차량은 여전히 발송 없이 대기 해제
        self.db.get("vehicles", "v_web")["locationPermission"] = "prompt"
        self.db.get("vehicles", "v_web")["gpsNoticePending"] = True
        self.db.get("web_push_subscriptions", "s_gps")["active"] = False
        self.run_at("10:00")
        self.assertEqual(len(self.web_sends), 0)
        self.assertIs(self.db.get("vehicles", "v_web")["gpsNoticePending"], False)

    def test_gps_decide_with_web_push(self):
        base = {"locationPermission": "prompt"}
        self.assertEqual(dp.decide_gps_notice_action(base), "clear")
        self.assertEqual(dp.decide_gps_notice_action(base, has_web_push=True), "send")
        self.assertEqual(dp.decide_gps_notice_action(dict(base, locationPermission="granted"), has_web_push=True), "clear")
        self.assertEqual(dp.decide_gps_notice_action(dict(base, fcmToken="t", notificationPermission="denied"), has_web_push=True), "send")
        self.assertEqual(dp.decide_gps_notice_action(dict(base, gpsNoticeAttempts=3), has_web_push=True), "clear")

    # ---------- 5) 실제 운영 시나리오 (남원BP 5대 웹앱 전원 fcmToken 없음) ----------
    def test_live_like_scenario_web_only_branch_all_channels(self):
        # 5대 모두 fcmToken 없음 · 웹 푸시 구독 있음 · v1.2.27 사용 중
        for i in range(1, 6):
            vid = f"v{i}"
            self._web_vehicle(vid, appVersion="1.2.27")
            self._sub(f"s{i}", vid)
        self._urgent_msg(targetVehicleIds=["v1", "v2", "v3", "v4", "v5"],
                         targets={f"v{i}": {"status": "pending", "ackedAt": None, "ackText": None, "sendCount": 0, "lastSentAt": 0} for i in range(1, 6)})
        self.run_at("09:00")
        self.assertEqual(len(self.sent), 0)
        self.assertEqual(len(self.web_sends), 10, "업데이트 안내 5대 + 긴급 5대 × 1회 = 10회(웹 푸시 호출)")
        for i in range(1, 6):
            t = self.db.get("urgent_messages", "u1")["targets"][f"v{i}"]
            self.assertEqual(t["sendCount"], 1)
            self.assertEqual(self.db.get("vehicles", f"v{i}")["updateNoticeCount"], 1)
        urgent_calls = [w for w in self.web_sends if w["data"].get("type") == "urgent_message"]
        update_calls = [w for w in self.web_sends if w["data"].get("type") == "update_notice"]
        self.assertEqual(len(urgent_calls), 5)
        self.assertEqual(len(update_calls), 5)


class ReadOptimizationTest(_BaseTest):
    """v1.2.30: Firestore 무료(Spark) 읽기 한도 보호 — 스케줄러 읽기 최적화 회귀 테스트.

    · 할 일 없는 분(대기 없음)의 reads 가 쿼리 최소 과금 수준(5)으로 유지되는지
    · 업데이트 안내 단계는 5분 경계에서만, 후보 차량이 없으면 웹 구독 0건 조회인지
    · 재알림은 repeatDueMs <= now 조회 + 처리 후 다음 시각으로 갱신 / 종료 시 해제
    · 회차 제출 확인은 쿼리 1번, 웹 구독은 차량별(vehicleId ==) 조회
    · 안전뉴스·중대재해 문서 확인은 30분 경계에서만
    """

    def _fresh(self):
        self.db.store.get("daily_schedules", {}).clear()
        self.db.store.get("vehicles", {}).clear()
        self.db.store.get("web_push_subscriptions", {}).clear()
        self.sent.clear(); self.web_sends.clear(); self.logs.clear()

    @staticmethod
    def _at_ms(hhmm):
        """--now 는 시·분만 바꾸므로 실행일(오늘 KST) 날짜 기준 epoch ms."""
        h, m = [int(x) for x in hhmm.split(":")]
        t = datetime.now(dp.KST)
        return int(datetime(t.year, t.month, t.day, h, m, tzinfo=dp.KST).timestamp() * 1000)

    def test_periodic_check_due_pure(self):
        mk = lambda m: datetime(2027, 1, 2, 9, m, tzinfo=dp.KST)
        self.assertTrue(dp.periodic_check_due(mk(0), 5))
        self.assertTrue(dp.periodic_check_due(mk(5), 5))
        self.assertFalse(dp.periodic_check_due(mk(1), 5))
        self.assertEqual(dp.UPDATE_NOTICE_CHECK_WINDOW_MIN, 1)
        self.assertTrue(dp.periodic_check_due(mk(30), 30))
        self.assertFalse(dp.periodic_check_due(mk(7), 30))
        # 30분 확인은 시작 지연 대비 경계 뒤 2분까지 허용 (00·01·30·31분)
        self.assertTrue(dp.NEWS_REFRESH_CHECK_WINDOW_MIN == 2)
        self.assertTrue(dp.periodic_check_due(mk(1), 30, 2))
        self.assertTrue(dp.periodic_check_due(mk(31), 30, 2))
        self.assertFalse(dp.periodic_check_due(mk(2), 30, 2))
        self.assertTrue(dp.periodic_check_due(mk(7), 0))  # 0 = 항상

    def test_daily_refresh_due_v1236(self):
        """v1.2.36: 안전뉴스·중대재해 갱신은 하루 3회 KST 07:00·13:00·19:00 경계(+2분 지연 허용)에만."""
        def at(h, m):
            return datetime(2027, 1, 2, h, m, tzinfo=dp.KST)
        # 경계 시각 (정각 + 시작 지연 1분까지 허용)
        for h in (7, 13, 19):
            self.assertTrue(dp.daily_refresh_due(at(h, 0)), f"{h}:00 경계")
            self.assertTrue(dp.daily_refresh_due(at(h, 1)), f"{h}:01 지연 허용")
            self.assertFalse(dp.daily_refresh_due(at(h, 2)), f"{h}:02 경계 밖")
        # 30분 경계 포함 비경계 시각은 모두 스킵
        for h, m in ((0, 0), (6, 59), (7, 30), (9, 0), (12, 0), (13, 30), (16, 0), (18, 59), (19, 30), (23, 0)):
            self.assertFalse(dp.daily_refresh_due(at(h, m)), f"{h:02d}:{m:02d} 스킵")
        self.assertEqual(tuple(dp.NEWS_REFRESH_HOURS_KST), (7, 13, 19))
        self.assertTrue(dp.daily_refresh_due(at(3, 17), ()))  # 빈 시간대 = 항상

    def test_idle_minute_reads_only_minimum_queries(self):
        """할 일 없는 분: 예정·재알림·재로그인·GPS·긴급 쿼리 각 1 read + v1.2.31 수동 업데이트 대기열 1 read = 6 (자동 업데이트 안내는 5분 경계만)."""
        self._fresh()
        self.db.put("system_config", "app_release", {"latestVersionName": "1.2.30"})
        self.db.put("vehicles", "v1", {
            "branchId": "zz_branch", "active": True, "fcmToken": "tok-1", "appVersion": "1.2.30",
            "notificationPermission": "granted",
        })
        self.db.put("web_push_subscriptions", "s1", {
            "active": True, "role": "vehicle", "branchId": "zz_branch", "vehicleId": "v1",
            "endpoint": "https://push.example/e1", "p256dh": "p1", "auth": "a1",
        })
        self.run_at("09:01")  # 5분 경계 아님 → 자동 업데이트 안내 단계 건너뜀
        self.assertEqual(dp.LAST_RUN_METER.total, 6, dp.LAST_RUN_METER.summary())
        self.assertEqual(dp.LAST_RUN_METER.sections.get("manual_update"), 1, dp.LAST_RUN_METER.summary())
        self.assertNotIn("update", dp.LAST_RUN_METER.sections)
        self.assertNotIn("news", dp.LAST_RUN_METER.sections)
        # 09:05: 업데이트 안내 단계 실행 — app_release 1 + vehicles 1 (후보 0대 → 웹 구독 조회 0) = +2
        self.run_at("09:05")
        self.assertEqual(dp.LAST_RUN_METER.sections.get("update"), 2, dp.LAST_RUN_METER.summary())
        self.assertEqual(dp.LAST_RUN_METER.total, 8, dp.LAST_RUN_METER.summary())
        self.assertIn("estimated_reads=8", dp.LAST_RUN_METER.summary())

    def test_update_notice_candidate_reads_only_its_subscription(self):
        self._fresh()
        self.db.put("system_config", "app_release", {"latestVersionName": "1.2.30"})
        self.db.put("vehicles", "v1", {
            "branchId": "zz_branch", "active": True, "appVersion": "1.2.29",
            "notificationPermission": "granted", "fcmToken": "tok-old",
        })
        self.db.put("vehicles", "v2", {"branchId": "zz_branch", "active": True, "appVersion": "1.2.30"})
        for i in (1, 2):
            self.db.put("web_push_subscriptions", f"s{i}", {
                "active": True, "role": "vehicle", "branchId": "zz_branch", "vehicleId": f"v{i}",
                "endpoint": "https://push.example/e1", "p256dh": "p1", "auth": "a1",
            })
        self.run_at("09:05")
        # app_release 1 + vehicles 2 + 구버전 후보 v1 구독 1 = 4 (최신 v2 구독은 조회하지 않음)
        self.assertEqual(dp.LAST_RUN_METER.sections.get("update"), 4, dp.LAST_RUN_METER.summary())
        self.assertEqual(len([s for s in self.sent if s["data"].get("type") == "update_notice"]), 1)
        self.assertEqual(len([w for w in self.web_sends if w["data"].get("type") == "update_notice"]), 1)

    def test_first_send_sets_repeat_due_and_repeat_clears_when_done(self):
        self.run_at("18:07")
        sched = self.db.get("daily_schedules", "zz_branch_2026-12-31")
        self.assertEqual(sched["repeatDueMs"], self._at_ms("18:07") + 5 * 60000)
        self.sent.clear()
        self.run_at("18:12")
        self.assertEqual(len(self.repeats()), 1)
        self.assertEqual(sched["repeatDueMs"], self._at_ms("18:07") + 10 * 60000)
        for hhmm, want in (("18:17", 2), ("18:22", 3), ("18:27", 4), ("18:32", 5), ("18:37", 6)):
            self.run_at(hhmm)
            self.assertEqual(sched["repeatCount"], want)
            if want < 6:
                self.assertEqual(sched["repeatDueMs"], self._at_ms("18:07") + (want + 1) * 5 * 60000)
        self.assertIsNone(sched["repeatDueMs"], "마지막 재알림 뒤에는 repeatDueMs 해제 → 다시 조회되지 않음")
        self.sent.clear()
        self.run_at("18:42")
        self.assertEqual(len(self.repeats()), 0)

    def test_repeat_due_query_not_read_again_before_due(self):
        """1차 발송 후 5분 전(18:11)에는 재알림 조회가 빈 결과(1 read) — 스케줄 문서를 다시 읽지 않는다."""
        self.run_at("18:07")
        self.run_at("18:11")
        self.assertEqual(len(self.repeats()), 0)
        self.assertEqual(dp.LAST_RUN_METER.sections.get("repeat"), 1, dp.LAST_RUN_METER.summary())

    def test_repeat_submission_state_single_query(self):
        for i in range(2, 6):
            self.db.put("vehicles", f"v{i}", {"branchId": "zz_branch", "active": True, "fcmToken": f"tok-{i}"})
        self.db.put("submissions", "zz_branch_2026-12-31_v1", {
            "branchId": "zz_branch", "vehicleId": "v1", "date": "2026-12-31", "scheduledTime": "18:00",
        })
        sched = dict(self.db.get("daily_schedules", "zz_branch_2026-12-31"), _id="zz_branch_2026-12-31")
        meter = dp.ReadMeter(); mdb = meter.wrap(self.db)
        submitted = dp.load_round_submission_state(mdb, "zz_branch", "2026-12-31", sched, ["v1", "v2", "v3", "v4", "v5"])
        self.assertEqual(submitted, {"v1"})
        self.assertEqual(meter.total, 1, "쿼리 1번(제출 문서 1건) = 1 read — 차량별 get 2×N reads 제거")
        # 추가 회차: slot 문서 존재 또는 legacy 문서의 scheduledTime 일치를 그대로 인정
        self.db.put("submissions", "zz_branch_2026-12-31_1800_v2", {
            "branchId": "zz_branch", "vehicleId": "v2", "date": "2026-12-31", "scheduledTime": "18:00",
        })
        sched2 = dict(sched, _id="zz_branch_2026-12-31_18:00")
        meter2 = dp.ReadMeter(); mdb2 = meter2.wrap(self.db)
        got = dp.load_round_submission_state(mdb2, "zz_branch", "2026-12-31", sched2, ["v1", "v2", "v3"])
        self.assertEqual(got, {"v1", "v2"})
        self.assertEqual(meter2.total, 2)  # 제출 문서 2건 = 2 reads

    def test_web_push_subscription_fetch_scans_only_requested_vehicle(self):
        for vid in ("v1", "v2", "v3"):
            self.db.put("web_push_subscriptions", f"s_{vid}", {
                "active": True, "role": "vehicle", "branchId": "zz_branch", "vehicleId": vid,
                "endpoint": "https://push.example/e1", "p256dh": "p1", "auth": "a1",
            })
        self.db.put("web_push_subscriptions", "s_off", {
            "active": False, "role": "vehicle", "branchId": "zz_branch", "vehicleId": "v1",
            "endpoint": "https://push.example/e1", "p256dh": "p1", "auth": "a1",
        })
        meter = dp.ReadMeter(); mdb = meter.wrap(self.db)
        got = dp.fetch_vehicle_web_push_subscriptions(mdb, ["v1"])
        self.assertEqual(list(got.keys()), ["v1"])
        self.assertEqual([s["_id"] for s in got["v1"]], ["s_v1"])
        self.assertEqual(meter.total, 1, "요청 차량 구독 1건만 읽음(전체 active 스캔 3~4 reads 제거)")
        meter2 = dp.ReadMeter(); mdb2 = meter2.wrap(self.db)
        self.assertEqual(dp.fetch_vehicle_web_push_subscriptions(mdb2, ["v9"]), {})
        self.assertEqual(meter2.total, 1, "구독 없는 차량도 빈 쿼리 1 read")
        meter3 = dp.ReadMeter(); mdb3 = meter3.wrap(self.db)
        self.assertEqual(dp.fetch_vehicle_web_push_subscriptions(mdb3, []), {})
        self.assertEqual(meter3.total, 0, "대상 0대면 조회 자체를 하지 않음")

    def test_fetch_web_push_subscribers_filters_by_branch(self):
        self.db.put("web_push_subscriptions", "s_other", {
            "active": True, "role": "branch_manager", "branchId": "other_branch",
            "endpoint": "https://push.example/e1", "p256dh": "p1", "auth": "a1",
        })
        self.db.put("web_push_subscriptions", "s_mgr", {
            "active": True, "role": "branch_manager", "branchId": "zz_branch",
            "endpoint": "https://push.example/e1", "p256dh": "p1", "auth": "a1",
        })
        meter = dp.ReadMeter(); mdb = meter.wrap(self.db)
        subs = dp.fetch_web_push_subscribers(mdb, "zz_branch", ["v1"])
        self.assertEqual([s["_id"] for s in subs], ["s_mgr"])
        self.assertEqual(meter.total, 1, "다른 지사 구독은 읽지 않음")

    def test_news_and_disaster_checks_only_at_daily_3_boundaries(self):
        """v1.2.36: 안전뉴스·중대재해 문서 확인은 하루 3회 KST 07:00·13:00·19:00 경계에서만 — 30분 경계 확인 제거."""
        from unittest import mock
        import update_safety_news
        import update_major_disasters
        calls = {"news": 0, "disaster": 0}

        def fake_news(*a, **k):
            calls["news"] += 1
            return False

        def fake_disaster(*a, **k):
            calls["disaster"] += 1
            return False

        with mock.patch.object(update_safety_news, "refresh_safety_news", side_effect=fake_news), \
                mock.patch.object(update_major_disasters, "refresh_major_disaster_alerts", side_effect=fake_disaster):
            dp.main(["--date", "2026-12-31", "--now", "09:30", "--grace-minutes", "180"])
            self.assertEqual((calls["news"], calls["disaster"]), (0, 0), "30분 경계는 더 이상 확인하지 않음 → 읽기 0")
            dp.main(["--date", "2026-12-31", "--now", "06:59", "--grace-minutes", "180"])
            self.assertEqual((calls["news"], calls["disaster"]), (0, 0), "07:00 직전 → 문서를 읽지 않음")
            dp.main(["--date", "2026-12-31", "--now", "07:00", "--grace-minutes", "180"])
            self.assertEqual((calls["news"], calls["disaster"]), (1, 1), "07:00 경계 → 확인 실행")
            dp.main(["--date", "2026-12-31", "--now", "07:01", "--grace-minutes", "180"])
            self.assertEqual((calls["news"], calls["disaster"]), (2, 2), "경계 뒤 1분(지연)도 확인 실행")
            dp.main(["--date", "2026-12-31", "--now", "07:02", "--grace-minutes", "180"])
            self.assertEqual((calls["news"], calls["disaster"]), (2, 2), "경계 뒤 2분부터 스킵")
            dp.main(["--date", "2026-12-31", "--now", "13:00", "--grace-minutes", "180"])
            self.assertEqual((calls["news"], calls["disaster"]), (3, 3), "13:00 경계 → 확인 실행")
            dp.main(["--date", "2026-12-31", "--now", "19:00", "--grace-minutes", "180"])
            self.assertEqual((calls["news"], calls["disaster"]), (4, 4), "19:00 경계 → 확인 실행")


class ManualUpdateNoticeTest(_BaseTest):
    """v1.2.31: 관리자 수동 [🔄 업데이트 알림 보내기] — 즉시 1회 발송 · 대기 해제 · read 최소화."""

    def _fresh(self):
        self.db.store.get("daily_schedules", {}).clear()
        self.db.store.get("vehicles", {}).clear()
        self.db.store.get("web_push_subscriptions", {}).clear()
        self.db.store.pop("push_logs", None)
        self.sent.clear(); self.web_sends.clear(); self.logs.clear()
        self.db.put("system_config", "app_release", {"latestVersionName": "1.2.31", "latestVersionCode": 44})

    @staticmethod
    def _at_ms(hhmm):
        h, m = [int(x) for x in hhmm.split(":")]
        t = datetime.now(dp.KST)
        return int(datetime(t.year, t.month, t.day, h, m, tzinfo=dp.KST).timestamp() * 1000)

    def test_manual_pending_sends_immediately_off_boundary_and_clears(self):
        self._fresh()
        self.db.put("vehicles", "v2", {
            "branchId": "zz_branch", "callsign": "592호", "active": True, "appVersion": "1.2.30",
            "fcmToken": "tok-2", "notificationPermission": "denied",
            "manualUpdateNoticePending": True, "manualUpdateNoticeRequestedAtMs": 1767312000000,
            "manualUpdateNoticeRequestedBy": "남원BP소팀장 홍길동",
        })
        self.db.put("web_push_subscriptions", "s2", {
            "active": True, "role": "vehicle", "branchId": "zz_branch", "vehicleId": "v2",
            "endpoint": "https://push.example/e2", "p256dh": "p2", "auth": "a2",
        })
        # 09:03 — 5분 경계가 아니어도 대기 차량은 즉시 발송
        self.run_at("09:03")
        manual_sends = [s for s in self.sent if s["data"].get("type") == "update_notice"]
        manual_webs = [w for w in self.web_sends if w["data"].get("type") == "update_notice"]
        self.assertEqual(len(manual_sends), 1, "FCM 1회 즉시 발송")
        self.assertEqual(len(manual_webs), 1, "웹 푸시도 동시 발송")
        self.assertIn("v1.2.31", manual_sends[0]["title"])
        self.assertIn("업데이트 요청", manual_sends[0]["title"])
        self.assertEqual(manual_sends[0]["data"].get("manual"), "1")
        self.assertEqual(manual_sends[0]["data"].get("go"), "update")
        self.assertEqual(manual_webs[0]["tag"], "update-manual-v2-1.2.31")
        v2 = self.db.get("vehicles", "v2")
        self.assertIs(v2["manualUpdateNoticePending"], False, "발송 후 대기 해제")
        self.assertEqual(v2["manualUpdateNoticeResult"], "sent")
        self.assertEqual(v2["manualUpdateNoticeSentAtMs"], self._at_ms("09:03"))
        self.assertEqual(v2["manualUpdateNoticeTargetVersion"], "1.2.31")
        self.assertEqual(v2["updateNoticeVersion"], "1.2.31")
        self.assertEqual(v2["updateNoticeLastSentAt"], self._at_ms("09:03"))
        self.assertEqual(v2.get("updateNoticeCount", 0), 0, "자동 발송 횟수는 늘리지 않음")
        log = self.db.get("push_logs", "2026-12-31_update_manual_v2")
        self.assertIsNotNone(log)
        self.assertEqual(log["status"], "update_notice")
        self.assertIn("수동 업데이트 요청", log["note"])
        # read: 대기열 쿼리 1 + app_release 1 + 차량 구독 1 = manual_update 3
        self.assertEqual(dp.LAST_RUN_METER.sections.get("manual_update"), 3, dp.LAST_RUN_METER.summary())

    def test_manual_pending_already_latest_clears_without_send(self):
        self._fresh()
        self.db.put("vehicles", "v2", {
            "branchId": "zz_branch", "active": True, "appVersion": "1.2.31", "fcmToken": "tok-2",
            "manualUpdateNoticePending": True, "manualUpdateNoticeRequestedBy": "마스터",
        })
        self.run_at("09:03")
        self.assertEqual([s for s in self.sent if s["data"].get("type") == "update_notice"], [])
        v2 = self.db.get("vehicles", "v2")
        self.assertIs(v2["manualUpdateNoticePending"], False)
        self.assertEqual(v2["manualUpdateNoticeResult"], "already_latest")

    def test_manual_pending_no_channel_clears_and_logs(self):
        self._fresh()
        self.db.put("vehicles", "v2", {
            "branchId": "zz_branch", "active": True, "appVersion": "1.2.30",
            "manualUpdateNoticePending": True, "manualUpdateNoticeRequestedBy": "소팀장",
        })
        self.run_at("09:03")
        self.assertEqual([s for s in self.sent if s["data"].get("type") == "update_notice"], [])
        v2 = self.db.get("vehicles", "v2")
        self.assertIs(v2["manualUpdateNoticePending"], False)
        self.assertEqual(v2["manualUpdateNoticeResult"], "no_channel")
        log = self.db.get("push_logs", "2026-12-31_update_manual_v2")
        self.assertIsNotNone(log)
        self.assertIn("수신 채널 없음", log["note"])

    def test_manual_pending_web_push_only_vehicle_sends_webpush(self):
        self._fresh()
        self.db.put("vehicles", "v2", {
            "branchId": "zz_branch", "active": True, "appVersion": "1.2.30",
            "webPushActive": True, "manualUpdateNoticePending": True, "manualUpdateNoticeRequestedBy": "소팀장",
        })
        self.db.put("web_push_subscriptions", "s2", {
            "active": True, "role": "vehicle", "branchId": "zz_branch", "vehicleId": "v2",
            "endpoint": "https://push.example/e2", "p256dh": "p2", "auth": "a2",
        })
        self.run_at("09:03")
        self.assertEqual([s for s in self.sent if s["data"].get("type") == "update_notice"], [], "fcmToken 없으면 FCM 없음")
        webs = [w for w in self.web_sends if w["data"].get("type") == "update_notice"]
        self.assertEqual(len(webs), 1)
        self.assertIs(self.db.get("vehicles", "v2")["manualUpdateNoticePending"], False)

    def test_manual_pending_failure_retries_then_clears_after_max_attempts(self):
        self._fresh()
        self.db.put("vehicles", "v2", {
            "branchId": "zz_branch", "active": True, "appVersion": "1.2.30", "fcmToken": "tok-2",
            "manualUpdateNoticePending": True,
        })
        self._patch("send_to_tokens", lambda messaging, tokens, title, body, data, channel_id=None: (0, len(tokens), []))
        self.run_at("09:03")
        v2 = self.db.get("vehicles", "v2")
        self.assertIs(v2["manualUpdateNoticePending"], True, "1회 실패 시 재시도 대기 유지")
        self.assertEqual(v2["manualUpdateNoticeAttempts"], 1)
        self.run_at("09:04")
        self.assertEqual(self.db.get("vehicles", "v2")["manualUpdateNoticeAttempts"], 2)
        self.run_at("09:05")
        v2 = self.db.get("vehicles", "v2")
        self.assertIs(v2["manualUpdateNoticePending"], False, "최대 시도 도달 시 대기 해제")
        self.assertEqual(v2["manualUpdateNoticeResult"], "failed")

    def test_no_manual_update_flag_skips_read(self):
        self._fresh()
        self.run_at("09:01", "--no-manual-update")
        self.assertNotIn("manual_update", dp.LAST_RUN_METER.sections)
        self.assertEqual(dp.LAST_RUN_METER.total, 5, dp.LAST_RUN_METER.summary())


if __name__ == "__main__":
    unittest.main(verbosity=2)
