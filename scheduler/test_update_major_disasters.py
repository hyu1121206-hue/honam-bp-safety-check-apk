#!/usr/bin/env python3
"""update_major_disasters.py 단위 테스트 (v1.2.25).

실행:
    python3 scheduler/test_update_major_disasters.py
    (또는) python3 -m unittest discover -s scheduler -p "test_*.py"

검증 범위
  · 제목 필터(사고 사례만 · 정책/해외/비산업 사고 제외) · 사고유형/지역/업종 분류 · 요약/예방수칙
  · 같은 사고를 다룬 여러 기사 묶기(중복 제거)
  · 최신 15건 + 고용노동부 공식 발표 최대 3건 합치기
  · 새 글 1회 푸시 문구(제목/본문/클릭주소) 와 중복 푸시 방지
  · 최초 부트스트랩(초기 적재분은 절대 푸시하지 않음)
  · 푸시 대상 필터(알림 허용+토큰 차량 · 승인된 토큰 보유 관리자 · 활성 웹 푸시 구독자)
"""
from __future__ import annotations

import sys
import unittest
from datetime import datetime
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import update_major_disasters as umd  # noqa: E402
from test_dispatch_pushes import FakeDB, FakeFirestoreModule  # noqa: E402

NOW = datetime(2027, 1, 1, 21, 0, tzinfo=umd.KST)


def news_item(title, source="KBS 뉴스", date="2026-12-31", hour=9):
    dt = datetime.strptime(f"{date} {hour:02d}:00", "%Y-%m-%d %H:%M").replace(tzinfo=umd.KST)
    return {"title": title, "source": source, "url": "https://news.google.com/rss/articles/x" + str(abs(hash(title)) % 9999), "pub_dt": dt, "date": date}


def make_alert(aid, title="인천 공장서 근로자 추락 사망", accident_type="추락", date="2026-12-31", ts=1000.0, kind="news"):
    return {
        "id": aid, "title": title, "date": date, "region": "인천", "industry": "제조",
        "accidentType": accident_type, "summary": "요약", "prevention": umd.build_prevention(accident_type),
        "source": "KBS 뉴스", "url": "https://example.com/" + aid, "fetchedAt": 1, "_ts": ts, "_kind": kind,
    }


class ClassifyTest(unittest.TestCase):
    def test_accident_type(self):
        self.assertEqual(umd.classify_accident_type("건설현장서 60대 근로자 추락해 숨져"), "추락")
        self.assertEqual(umd.classify_accident_type("인천 벽돌공장서 컨베이어 끼임 사고…80대 숨져"), "끼임")
        self.assertEqual(umd.classify_accident_type("전주 공사 현장서 감전 사고…50대 중상"), "감전")
        self.assertEqual(umd.classify_accident_type("밀폐공간 질식 사고로 작업자 숨져"), "질식")
        self.assertEqual(umd.classify_accident_type("예산 화학공장서 폭발·화재…1명 사망"), "화재·폭발")
        self.assertEqual(umd.classify_accident_type("한화오션 거제조선소에서 근로자 사망사고"), "기타")

    def test_region(self):
        self.assertEqual(umd.classify_region("평택 물류창고서 근로자 사망"), "경기 평택")
        self.assertEqual(umd.classify_region("거제 조선소서 근로자 사망"), "경남 거제")
        self.assertEqual(umd.classify_region("울산 공사장 추락사"), "울산")
        self.assertEqual(umd.classify_region("전국 현장 안전 점검"), "전국")
        self.assertEqual(umd.classify_region("전라남도 여수공장 폭발"), "전남 여수")
        self.assertEqual(umd.classify_region("전라남도 일대 안전 점검"), "전남")

    def test_industry(self):
        self.assertEqual(umd.classify_industry("울산 공사장 추락사"), "건설")
        self.assertEqual(umd.classify_industry("CJ대한통운 평택 야적장서 40대 근로자 사망"), "물류")
        self.assertEqual(umd.classify_industry("한화오션 거제조선소서 40대 추락 사망"), "조선")
        self.assertEqual(umd.classify_industry("당진 변전소 공사장서 근로자 사망"), "건설")
        self.assertEqual(umd.classify_industry("예산 화학공장서 폭발·화재"), "화학")
        self.assertEqual(umd.classify_industry("인천 벽돌공장서 컨베이어 끼임 사고"), "제조")

    def test_summary_and_prevention(self):
        s = umd.build_news_summary("여주 물류센터 타워크레인서 작업자 추락…2명 숨져", "추락", "경기 여주", "건설")
        self.assertIn("경기 여주 건설업 현장", s)
        self.assertIn("근로자 2명이 숨진", s)
        # '80대'를 인원수(80명)로 잘못 읽지 않는다
        s2 = umd.build_news_summary("인천 벽돌공장서 컨베이어 끼임 사고…80대 일용직 숨져", "끼임", "인천", "제조")
        self.assertIn("근로자가 숨진", s2)
        self.assertNotIn("80명", s2)
        for t in umd.ACCIDENT_TYPES:
            self.assertTrue(umd.build_prevention(t))

    def test_title_filter(self):
        self.assertTrue(umd.is_accident_case_title("인천 벽돌공장서 컨베이어 끼임 사고…80대 일용직 숨져"))
        self.assertTrue(umd.is_accident_case_title("한화오션 거제조선소서 40대 근로자 추락 사망"))
        # 정책·발표·칼럼
        self.assertFalse(umd.is_accident_case_title("제조업 「6+1 핵심 위험요인」 집중 감독"))
        self.assertFalse(umd.is_accident_case_title("중대재해처벌법 시행 5년…죽음의 일터는 달라졌나"))
        self.assertFalse(umd.is_accident_case_title("산재 사망사고 현장소장, 징역 구형에도 벌금형 받은 사례"))
        # 해외
        self.assertFalse(umd.is_accident_case_title("호치민시 가스 사업장에서 큰 화재 발생"))
        # 비산업(교통)
        self.assertFalse(umd.is_accident_case_title("계룡서 SUV 가로수 충돌 운전자 숨져"))
        self.assertFalse(umd.is_korean_outlet("Laodong.vn"))
        self.assertFalse(umd.is_korean_outlet("韓聯社"))
        self.assertTrue(umd.is_korean_outlet("KBS 뉴스"))

    def test_alert_id_stable(self):
        self.assertEqual(umd.build_alert_id("인천 끼임 사고"), umd.build_alert_id("인천  끼임 사고!"))
        self.assertTrue(umd.build_alert_id("인천 끼임 사고").startswith("md_"))
        self.assertNotEqual(umd.build_alert_id("인천 끼임 사고"), umd.build_alert_id("울산 추락 사고"))


class ClusterTest(unittest.TestCase):
    def test_same_accident_multiple_outlets_merge(self):
        raws = [
            news_item("양주 건설 현장서 60대 근로자 지하로 추락해 숨져", "연합뉴스"),
            news_item("양주 건설현장서 추락 사고…철근 작업하던 60대 숨져", "경기일보"),
            news_item("양주시 남면 건설 현장서 60대 작업자 추락 사망", "뉴스1"),
            news_item("인천 벽돌공장서 컨베이어 끼임 사고…80대 일용직 숨져", "뉴스1"),
        ]
        cands = [c for r in raws if (c := umd._news_candidate(r, NOW))]
        reps = umd.collect_news_alerts(raws, NOW)
        self.assertEqual(len(reps), 2)
        titles = [r["title"] for r in reps]
        self.assertTrue(any("양주" in t for t in titles))
        self.assertTrue(any("인천" in t for t in titles))

    def test_same_company_diff_type_merges_and_upgrades_type(self):
        raws = [
            news_item("한화오션, 근로자 사망사고에 거제조선소 일시 생산중단", "더팩트", date="2026-12-29"),
            news_item("한화오션 거제조선소서 40대 근로자 추락 사망", "조선일보", date="2026-12-25"),
            news_item("인천 벽돌공장서 컨베이어 끼임 사고…80대 일용직 숨져", "뉴스1", date="2026-12-31"),
        ]
        reps = umd.collect_news_alerts(raws, NOW)
        self.assertEqual(len(reps), 2)
        hwa = next(r for r in reps if "한화오션" in r["title"])
        self.assertEqual(hwa["accidentType"], "추락")

    def test_different_accidents_same_region_stay_separate(self):
        raws = [
            news_item("인천 벽돌공장서 컨베이어 끼임 사고…80대 일용직 숨져", "뉴스1"),
            news_item("인천 물류창고 신축 현장서 근로자 추락해 숨져", "연합뉴스"),
        ]
        reps = umd.collect_news_alerts(raws, NOW)
        self.assertEqual(len(reps), 2)


class MergeTest(unittest.TestCase):
    def test_limits_and_official_slots(self):
        news = [make_alert(f"n{i}", title=f"사고 {i}", ts=1000 - i, date=f"2026-12-{31 - (i % 10):02d}") for i in range(20)]
        official = [make_alert(f"o{i}", title=f"공식 {i}", ts=900 - i, date="2026-12-20", kind="official") for i in range(5)]
        merged = umd.merge_alerts(news, official)
        self.assertEqual(len(merged), umd.MAX_ALERTS)
        self.assertEqual(sum(1 for a in merged if a["id"].startswith("o")), umd.MAX_OFFICIAL)
        # 내부 정렬 키 제거 · 저장 필드만 포함
        self.assertEqual(
            set(merged[0].keys()),
            {"id", "title", "date", "region", "industry", "accidentType", "summary", "prevention", "source", "url", "fetchedAt"},
        )

    def test_fills_with_more_official_when_news_short(self):
        news = [make_alert("n1")]
        official = [make_alert(f"o{i}", ts=900 - i) for i in range(5)]
        merged = umd.merge_alerts(news, official)
        self.assertEqual(len(merged), 6)  # 뉴스 1 + 공식 5 (뉴스가 적으면 남는 자리를 공식 발표로 채움, 최대 15건)


class PushTextTest(unittest.TestCase):
    def test_single_and_multiple(self):
        a = make_alert("a1", title="인천 벽돌공장서 컨베이어 끼임 사고…80대 일용직 숨져", accident_type="끼임")
        title, body = umd.build_push_notification([a])
        self.assertEqual(title, "⚠️ 중대재해 알림 · 끼임")
        self.assertIn("인천 벽돌공장서 컨베이어 끼임 사고", body)
        self.assertTrue(body.endswith("— 현장 안전 수칙을 꼭 확인해 주세요."))
        self.assertNotIn("외 ", body)
        title2, body2 = umd.build_push_notification([a, make_alert("a2")])
        self.assertIn("외 1건 —", body2)
        long_title = "가" * 80
        _, body3 = umd.build_push_notification([make_alert("a3", title=long_title)])
        self.assertLessEqual(len(body3.split(" — ")[0]), umd.PUSH_BODY_TITLE_LIMIT + 1)
        self.assertTrue(body3.split(" — ")[0].endswith("…"))

    def test_select_new_alerts(self):
        alerts = [make_alert("a1"), make_alert("a2"), make_alert("a3")]
        self.assertEqual([a["id"] for a in umd.select_new_alerts(alerts, ["a1", "a2"])], ["a3"])
        self.assertEqual(umd.select_new_alerts(alerts, ["a1", "a2", "a3"]), [])

    def test_cap_notified_ids(self):
        ids = [f"x{i}" for i in range(10)] + ["x1", "x2"]
        capped = umd.cap_notified_ids(ids, limit=5)
        self.assertEqual(capped, ["x5", "x6", "x7", "x8", "x9"])


class RefreshTest(unittest.TestCase):
    def setUp(self):
        self.db = FakeDB()
        self.pushes = []
        self.sent = []
        self.orig_send = umd.send_major_disaster_push

        def fake_push(db, messaging, new_alerts, dry_run=False):
            self.pushes.append([a["id"] for a in new_alerts])
            return {"fcm": 0, "web": 0, "targets": {"fcm": 0, "web": 0}}

        self.push_fn = fake_push

    def tearDown(self):
        umd.send_major_disaster_push = self.orig_send

    def _run(self, alerts, dry_run=False, force_bootstrap=False, now=NOW):
        return umd.refresh_major_disaster_alerts(
            self.db, FakeFirestoreModule, None, now_kst=now, dry_run=dry_run,
            force_bootstrap=force_bootstrap, alerts_fetcher=lambda now_k: alerts, push_sender=self.push_fn,
        )

    def test_bootstrap_never_pushes(self):
        alerts = [make_alert("a1", ts=3), make_alert("a2", ts=2), make_alert("a3", ts=1)]
        ok = self._run(alerts)
        self.assertTrue(ok)
        doc = self.db.get("system_config", "major_disaster_alerts")
        self.assertTrue(doc["bootstrapDone"])
        self.assertEqual([a["id"] for a in doc["alerts"]], ["a1", "a2", "a3"])
        self.assertEqual(doc["latestAlertId"], "a1")
        self.assertEqual(doc["updatedAt"], int(NOW.timestamp() * 1000))
        self.assertIsInstance(doc["updatedAt"], int)
        # 초기 적재분 전체가 alertNotifiedIds 에 채워지고 푸시는 0건
        self.assertEqual(set(doc["alertNotifiedIds"]), {"a1", "a2", "a3"})
        self.assertEqual(self.pushes, [])

    def test_existing_doc_without_bootstrap_flag_is_bootstrapped(self):
        self.db.put("system_config", "major_disaster_alerts", {"alerts": [], "alertNotifiedIds": []})
        self._run([make_alert("a1"), make_alert("a2")])
        self.assertEqual(self.pushes, [])
        doc = self.db.get("system_config", "major_disaster_alerts")
        self.assertTrue(doc["bootstrapDone"])
        self.assertEqual(set(doc["alertNotifiedIds"]), {"a1", "a2"})

    def test_same_alerts_again_no_push(self):
        alerts = [make_alert("a1", ts=3), make_alert("a2", ts=2)]
        self._run(alerts, now=NOW)
        later = NOW.replace(hour=23)
        self._run(alerts, now=later)
        self.assertEqual(self.pushes, [])
        doc = self.db.get("system_config", "major_disaster_alerts")
        self.assertEqual(doc["updatedAt"], int(later.timestamp() * 1000))

    def test_new_alert_pushes_once_only(self):
        self._run([make_alert("a1", ts=3), make_alert("a2", ts=2)], now=NOW)
        alerts = [make_alert("a9", ts=9, title="여주 물류센터 타워크레인서 작업자 추락…2명 숨져"), make_alert("a1", ts=3), make_alert("a2", ts=2)]
        self._run(alerts, now=NOW)
        self.assertEqual(self.pushes, [["a9"]])
        doc = self.db.get("system_config", "major_disaster_alerts")
        self.assertEqual(set(doc["alertNotifiedIds"]), {"a1", "a2", "a9"})
        self.assertEqual(doc["latestAlertId"], "a9")
        # 다음 실행에서 같은 글 → 다시 푸시하지 않음
        self._run(alerts, now=NOW)
        self.assertEqual(self.pushes, [["a9"]])

    def test_multiple_new_alerts_one_push(self):
        self._run([make_alert("a1", ts=3)], now=NOW)
        alerts = [make_alert("a3", ts=5), make_alert("a2", ts=4), make_alert("a1", ts=3)]
        self._run(alerts, now=NOW)
        self.assertEqual(self.pushes, [["a3", "a2"]])
        doc = self.db.get("system_config", "major_disaster_alerts")
        self.assertEqual(set(doc["alertNotifiedIds"]), {"a1", "a2", "a3"})

    def test_dry_run_does_not_write_or_send(self):
        ok = self._run([make_alert("a1")], dry_run=True)
        self.assertFalse(ok)
        self.assertIsNone(self.db.get("system_config", "major_disaster_alerts"))
        self.assertEqual(self.pushes, [])

    def test_empty_fetch_keeps_existing(self):
        self._run([make_alert("a1")], now=NOW)
        before = dict(self.db.get("system_config", "major_disaster_alerts"))
        ok = self._run([], now=NOW.replace(hour=22))
        self.assertFalse(ok)
        self.assertEqual(self.db.get("system_config", "major_disaster_alerts"), before)
        self.assertEqual(self.pushes, [])


class PushTargetTest(unittest.TestCase):
    def _seed(self):
        db = FakeDB()
        db.put("vehicles", "v_ok", {"active": True, "fcmToken": "tok-v1", "notificationPermission": "granted"})
        db.put("vehicles", "v_denied", {"active": True, "fcmToken": "tok-v2", "notificationPermission": "denied"})
        db.put("vehicles", "v_notoken", {"active": True, "notificationPermission": "granted"})
        db.put("vehicles", "v_dead", {"active": False, "fcmToken": "tok-v4", "notificationPermission": "granted"})
        db.put("branches", "b_ok", {"managerActive": True, "approvalStatus": "APPROVED", "managerFcmToken": "tok-m1"})
        db.put("branches", "b_pending", {"managerActive": True, "approvalStatus": "PENDING", "managerFcmToken": "tok-m2"})
        db.put("branches", "b_notoken", {"managerActive": True, "approvalStatus": "APPROVED"})
        db.put("hq_admins", "01000000001", {"approvalStatus": "APPROVED", "fcmToken": "tok-h1"})
        db.put("hq_admins", "01000000002", {"approvalStatus": "REJECTED", "fcmToken": "tok-h2"})
        db.put("web_push_subscriptions", "u_vehicle", {"active": True, "role": "vehicle", "vehicleId": "v_ok", "endpoint": "e1", "p256dh": "p", "auth": "a"})
        db.put("web_push_subscriptions", "u_dead_vehicle", {"active": True, "role": "vehicle", "vehicleId": "v_dead", "endpoint": "e2", "p256dh": "p", "auth": "a"})
        db.put("web_push_subscriptions", "u_manager", {"active": True, "role": "branch_manager", "branchId": "b_ok", "endpoint": "e3", "p256dh": "p", "auth": "a"})
        db.put("web_push_subscriptions", "u_off", {"active": False, "role": "master", "endpoint": "e4", "p256dh": "p", "auth": "a"})
        return db

    def test_targets_filter(self):
        db = self._seed()
        t = umd.collect_push_targets(db)
        keys = sorted(k for k, _ in t["fcm"])
        self.assertEqual(keys, ["hq:01000000001", "manager:b_ok", "vehicle:v_ok"])
        web_ids = sorted(s["_id"] for s in t["web"])
        self.assertEqual(web_ids, ["u_manager", "u_vehicle"])

    def test_send_push_payload_and_web_url(self):
        db = self._seed()
        calls = {"fcm": None, "web": None}
        import dispatch_pushes as dp
        orig_fcm, orig_web = dp.send_to_tokens, dp.send_web_pushes

        def fake_fcm(messaging, tokens, title, body, data, channel_id=None):
            calls["fcm"] = {"tokens": tokens, "title": title, "body": body, "data": data, "channel": channel_id}
            return len(tokens), 0, []

        def fake_web(subs, title, body, data, tag, url=None):
            calls["web"] = {"ids": sorted(s["_id"] for s in subs), "title": title, "body": body, "data": data, "tag": tag, "url": url}
            return len(subs), 0, []

        dp.send_to_tokens, dp.send_web_pushes = fake_fcm, fake_web
        try:
            alerts = [make_alert("md_x", title="여주 물류센터 타워크레인서 작업자 추락…2명 숨져", accident_type="추락")]
            res = umd.send_major_disaster_push(db, object(), alerts)
        finally:
            dp.send_to_tokens, dp.send_web_pushes = orig_fcm, orig_web
        self.assertEqual(calls["fcm"]["title"], "⚠️ 중대재해 알림 · 추락")
        self.assertEqual(calls["fcm"]["data"]["type"], "major_disaster")
        self.assertEqual(calls["fcm"]["data"]["go"], "disaster")
        self.assertEqual(calls["fcm"]["data"]["url"], "https://honam-safety-on.web.app/app/?go=disaster")
        self.assertEqual(calls["fcm"]["channel"], "honam_safety_urgent_v2")
        self.assertEqual(len(calls["fcm"]["tokens"]), 3)
        self.assertEqual(calls["web"]["ids"], ["u_manager", "u_vehicle"])
        self.assertEqual(calls["web"]["url"], "https://honam-safety-on.web.app/app/?go=disaster")
        self.assertEqual(calls["web"]["tag"], "major_disaster_md_x")
        self.assertEqual(res["fcm"], 3)
        self.assertEqual(res["web"], 2)

    def test_dry_run_push_only_prints_targets(self):
        db = self._seed()
        alerts = [make_alert("md_x")]
        res = umd.send_major_disaster_push(db, None, alerts, dry_run=True)
        self.assertEqual(res["fcm"], 0)
        self.assertEqual(res["targets"], {"fcm": 3, "web": 2})


class SourceFixtureTest(unittest.TestCase):
    def test_parse_google_news_rss_and_moel(self):
        xml_text = (
            '<?xml version="1.0" encoding="UTF-8"?><rss version="2.0"><channel>'
            '<item><title>인천 공장서 근로자 추락 사고 - KBS 뉴스</title>'
            '<link>https://news.google.com/rss/articles/abc</link>'
            '<pubDate>Thu, 31 Dec 2026 09:00:00 GMT</pubDate>'
            '<source url="https://news.kbs.co.kr">KBS 뉴스</source></item>'
            '</channel></rss>'
        )
        xml = xml_text.encode("utf-8")
        parsed = umd.parse_google_news_rss(xml)
        self.assertEqual(len(parsed), 1)
        self.assertEqual(parsed[0]["title"], "인천 공장서 근로자 추락 사고")
        self.assertEqual(parsed[0]["source"], "KBS 뉴스")
        self.assertEqual(parsed[0]["date"], "2026-12-31")

        html_list = '<a href="enewsView.do?news_seq=20403" title="HD현대중공업 특별감독 등 결과 발표">x</a><td aria-label="등록일">2026.12.14</td>'
        rows = umd.parse_moel_list(html_list)
        self.assertEqual(rows[0]["seq"], "20403")
        self.assertEqual(rows[0]["date"], "2026-12-14")
        self.assertTrue(umd.moel_title_relevant(rows[0]["title"]))
        self.assertFalse(umd.moel_title_relevant("국민의 눈으로 중대재해를 예방합니다 안전일터 포상금 행정예고"))

        detail = '<dt>제목</dt><dd>특별감독 결과</dd><dt>등록일</dt><dd>2026-12-14&nbsp;</dd><div class="b_content news_content">- 총 798건 위반, 493건 사법처리<br />추락, 끼임 사고 위험</div></div>'
        t, d, body = umd.parse_moel_detail(detail)
        self.assertEqual(t, "특별감독 결과")
        self.assertEqual(d, "2026-12-14")
        self.assertIn("798건 위반", body)
        self.assertTrue(umd.summarize_moel_body(body).startswith("총 798건 위반, 493건 사법처리"))
        self.assertNotIn("\n", umd.summarize_moel_body(body))


class IntervalGateTest(unittest.TestCase):
    def test_two_hour_gate(self):
        now_ms = int(NOW.timestamp() * 1000)
        self.assertTrue(umd.major_disaster_refresh_due(None, now_ms, umd.MAJOR_DISASTER_INTERVAL_MS))
        self.assertTrue(umd.major_disaster_refresh_due({"bootstrapDone": False, "updatedAt": now_ms}, now_ms, umd.MAJOR_DISASTER_INTERVAL_MS))
        self.assertFalse(umd.major_disaster_refresh_due({"bootstrapDone": True, "updatedAt": now_ms - 60 * 60 * 1000}, now_ms, umd.MAJOR_DISASTER_INTERVAL_MS))
        self.assertTrue(umd.major_disaster_refresh_due({"bootstrapDone": True, "updatedAt": now_ms - 111 * 60 * 1000}, now_ms, umd.MAJOR_DISASTER_INTERVAL_MS))
        self.assertTrue(umd.major_disaster_refresh_due({"bootstrapDone": True, "updatedAt": now_ms - 1000}, now_ms, 0))

    def test_refresh_skips_when_not_due(self):
        db = FakeDB()
        db.put("system_config", "major_disaster_alerts", {
            "alerts": [], "bootstrapDone": True, "updatedAt": int(NOW.timestamp() * 1000) - 30 * 60 * 1000, "alertNotifiedIds": [],
        })
        called = []
        ok = umd.refresh_major_disaster_alerts(
            db, FakeFirestoreModule, None, now_kst=NOW, min_interval_ms=umd.MAJOR_DISASTER_INTERVAL_MS,
            alerts_fetcher=lambda n: called.append(1) or [make_alert("a1")], push_sender=lambda *a, **k: None,
        )
        self.assertFalse(ok)
        self.assertEqual(called, [])  # 주기 전에는 수집조차 하지 않음


class DispatchHookTest(unittest.TestCase):
    """기존 5분 스케줄러(dispatch_pushes.main)가 110분 주기로 중대재해 갱신을 부르는지 확인."""

    def test_dispatch_main_calls_major_disaster_refresh(self):
        import dispatch_pushes as dp
        import update_safety_news as usn

        calls = []
        orig_init, orig_refresh, orig_news = dp.init_firebase, umd.refresh_major_disaster_alerts, usn.refresh_safety_news

        class _FS:
            SERVER_TIMESTAMP = "__TS__"

        dp.init_firebase = lambda: (FakeDB(), _FS, object())
        umd.refresh_major_disaster_alerts = lambda *a, **k: calls.append(k) or False
        usn.refresh_safety_news = lambda *a, **k: False
        try:
            rc = dp.main(["--date", "2027-01-01", "--now", "21:00"])
        finally:
            dp.init_firebase, umd.refresh_major_disaster_alerts, usn.refresh_safety_news = orig_init, orig_refresh, orig_news
        self.assertEqual(rc, 0)
        self.assertEqual(len(calls), 1)
        self.assertEqual(calls[0]["min_interval_ms"], umd.MAJOR_DISASTER_INTERVAL_MS)
        # --now 는 날짜를 바꾸지 않으므로 실행일(오늘 KST) 기준 21:00 이 그대로 전달된다
        from datetime import datetime
        from zoneinfo import ZoneInfo
        today_kst = datetime.now(ZoneInfo("Asia/Seoul")).strftime("%Y-%m-%d")
        self.assertEqual(calls[0]["now_kst"].strftime("%Y-%m-%d %H:%M"), f"{today_kst} 21:00")

    def test_dispatch_main_respects_no_major_disaster(self):
        import dispatch_pushes as dp
        import update_safety_news as usn

        calls = []
        orig_init, orig_refresh, orig_news = dp.init_firebase, umd.refresh_major_disaster_alerts, usn.refresh_safety_news

        class _FS:
            SERVER_TIMESTAMP = "__TS__"

        dp.init_firebase = lambda: (FakeDB(), _FS, object())
        umd.refresh_major_disaster_alerts = lambda *a, **k: calls.append(k) or False
        usn.refresh_safety_news = lambda *a, **k: False
        try:
            rc = dp.main(["--date", "2027-01-01", "--now", "21:00", "--no-major-disaster"])
        finally:
            dp.init_firebase, umd.refresh_major_disaster_alerts, usn.refresh_safety_news = orig_init, orig_refresh, orig_news
        self.assertEqual(rc, 0)
        self.assertEqual(calls, [])


if __name__ == "__main__":
    unittest.main(verbosity=1)
