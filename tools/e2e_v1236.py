#!/usr/bin/env python3
"""호남안전ON v1.2.36 390px 실브라우저 E2E (배포본 https://honam-safety-on.web.app).
사전: 임시 지사 시드(zz_v1236_branch) · 끝나면 cleanup(CHECK_LEFT 0 CLEAN).
실행: E2E_OUT=/path python3 tools/e2e_v1236.py
"""
import asyncio, os, re, sys
from playwright.async_api import async_playwright

OUT = os.environ.get("E2E_OUT", "/tmp/e2e_v1236")
os.makedirs(OUT, exist_ok=True)
BASE = os.environ.get("E2E_BASE", "https://honam-safety-on.web.app")
ADM_URL = BASE + "/app/?mode=admin"
VEH_URL = BASE + "/app/?mode=vehicle"
UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
MGR = ("검증BP소팀", "검증소팀장", "010-0000-0181")
VEH = ("검증BP소팀", "981호", "010-0000-0182")
REPLY1 = "사다리 점검 사진 확인했습니다. 이상 없습니다."
REPLY2 = "사다리 점검 사진 확인했습니다. 다음 점검도 잘 부탁드립니다."
REPLY_FINAL = "사다리 점검 사진 확인했습니다. 다음 점검도 잘 부탁드립니다. 안전운행하세요!"

results = []
def log(label, ok, extra=""):
    results.append((label, bool(ok), extra))
    print(f"[{'PASS' if ok else 'FAIL'}] {label} {extra}", flush=True)

def norm(s): return " ".join((s or "").split())

class Collector:
    def __init__(self, page, name):
        self.name = name; self.pageerrors = []; self.console_errors = []; self.http_errors = []
        page.on("pageerror", lambda e: self.pageerrors.append(str(e)))
        page.on("console", lambda m: self.console_errors.append(m.text) if m.type == "error" else None)
        page.on("response", self._resp)
    def _resp(self, resp):
        try:
            u = resp.url
            if resp.status >= 400 and ("honam-safety-on" in u or "googleapis.com" in u or "firestore" in u) and "favicon" not in u:
                self.http_errors.append(f"{resp.status} {u[:110]}")
        except Exception: pass
    def report(self):
        log(f"{self.name}: pageerror 0건", len(self.pageerrors) == 0, str(self.pageerrors[:2]))
        log(f"{self.name}: console.error 0건", len(self.console_errors) == 0, str(self.console_errors[:2]))
        log(f"{self.name}: 4xx·5xx 0건", len(self.http_errors) == 0, str(self.http_errors[:4]))

async def shot(page, name, full=False):
    p = os.path.join(OUT, name)
    await page.screenshot(path=p, full_page=full)
    print("  screenshot:", p, flush=True)
    return p

async def wait_text(page, selector, needle, timeout=12000):
    try:
        await page.wait_for_function(
            "([sel, t]) => [...document.querySelectorAll(sel)].some(e => (e.textContent || '').includes(t))",
            arg=[selector, needle], timeout=timeout)
        return True
    except Exception:
        return False

async def main():
    async with async_playwright() as p:
        browser = await p.chromium.launch()
        # ---- 소팀장 (390px · KST) ----
        ctx = await browser.new_context(
            viewport={"width": 390, "height": 844}, user_agent=UA, device_scale_factor=2,
            is_mobile=True, has_touch=True, timezone_id="Asia/Seoul",
            geolocation={"latitude": 35.4164, "longitude": 127.3904}, permissions=["geolocation"],
        )
        await ctx.add_init_script("""
            try { Object.defineProperty(Notification, 'permission', { get: () => 'granted' }); } catch (e) {}
            try {
              const origQ = navigator.permissions.query.bind(navigator.permissions);
              navigator.permissions.query = (d) => (d && d.name === 'geolocation') ? Promise.resolve({ state: 'granted', onchange: null }) : origQ(d);
            } catch (e) {}
        """)
        mpage = await ctx.new_page(); mc = Collector(mpage, "소팀장")
        await mpage.goto(ADM_URL, wait_until="domcontentloaded")
        await mpage.wait_for_selector("input", timeout=30000)
        inputs = mpage.locator(".card input.input")
        await inputs.nth(0).fill(MGR[0]); await inputs.nth(1).fill(MGR[1]); await inputs.nth(2).fill(MGR[2])
        await mpage.get_by_role("button", name="관리자 로그인").last.click()
        await mpage.wait_for_selector(".bottom-nav", timeout=40000)
        await mpage.wait_for_selector(".kpi-row", timeout=40000)
        await mpage.wait_for_timeout(1500)

        # ===== 1) 관리자 현황 > 요약 =====
        nav_txt = norm(await mpage.locator(".bottom-nav").inner_text())
        log("관리자 하단 5탭 현황·알림·점검·뉴스·관리", all(x in nav_txt for x in ["현황", "알림", "점검", "뉴스", "관리"]), nav_txt)
        subs = norm(await mpage.locator(".subtabs").inner_text())
        log("현황 세부 탭 = 요약 · 안전체크 · 오늘안전다짐 (3탭)", all(x in subs for x in ["요약", "안전체크", "오늘안전다짐"]), subs)
        log("첫 화면은 요약 탭", "요약" in norm(await mpage.locator(".subtabs .tab.active").inner_text()), norm(await mpage.locator(".subtabs .tab.active").inner_text()))
        kpi = norm(await mpage.locator(".kpi-row").inner_text())
        log("요약 KPI 3칸 = 안전체크 1/2 · 안전다짐 1/2 · 정기점검 1/2", "안전체크 1/2" in kpi and "안전다짐 1/2" in kpi and "정기점검 1/2" in kpi, kpi)
        log("KPI 3칸에 구버전 칸 없음(구버전은 조건부 배너)", await mpage.locator('[data-kpi="update"]').count() == 0 and await mpage.locator('[data-kpi="check"]').count() == 1 and await mpage.locator('[data-kpi="pledge"]').count() == 1 and await mpage.locator('[data-kpi="inspect"]').count() == 1)
        log("요약 첫 화면 차량 카드 0장", await mpage.locator(".v-card").count() == 0, str(await mpage.locator(".v-card").count()))
        ob = mpage.locator("[data-outdated-banner]")
        log("구버전 1대(982호 v1.2.35) → KPI 아래 얇은 1줄 배너 + 알림 보내기", await ob.count() == 1 and "구버전 1대" in norm(await ob.inner_text()) and "알림 보내기" in norm(await ob.inner_text()), norm(await ob.inner_text()) if await ob.count() else "")
        # 날씨 1줄 (기존 GPS 날씨 모듈 재사용)
        try:
            await mpage.wait_for_selector("[data-admin-weather] .weather-line-card", timeout=15000)
            await mpage.wait_for_function("() => { const e = document.querySelector('[data-admin-weather]'); return e && !(e.textContent || '').includes('불러오는 중'); }", timeout=20000)
        except Exception as e:
            print("weather wait:", str(e)[:100])
        wl = norm(await mpage.locator("[data-admin-weather]").inner_text()) if await mpage.locator("[data-admin-weather]").count() else ""
        log("요약 오늘 날씨 1줄 카드 표시(°C)", await mpage.locator("[data-admin-weather] .weather-line-card").count() == 1 and "°C" in wl, wl[:70])
        sc = norm(await mpage.locator("[data-safety-culture]").first.inner_text())
        log("요약 오늘의 안전문화 컴팩트 카드(주간·야간·이달 정기점검)", all(x in sc for x in ["주간근무자", "07:00 ~ 10:00", "야간근무자", "19:00 ~ 21:00", "이달 정기점검"]), sc[:100])
        log("요약 오늘의 안전문화 — 확정 기준 문구(분기 점검 1·4·7·10월·게이지 녹색)", "분기 점검 (1·4·7·10월)" in sc and "게이지 녹색" in sc, sc[:180])
        log("요약 오늘의 안전문화 — 안전의식 문구", "오늘의 안전확인은 꼼꼼히!" in sc and "규칙적으로 수시로 안전앱을 확인하고 안전의식을 기억해 주세요." in sc)
        log("요약 오늘의 알림 1줄 접힘 아코디언", await mpage.locator(".noti-card .noti-card-head").count() >= 1)
        await shot(mpage, "v1236-01-manager-summary-390.png", full=True)

        # KPI 탭 이동: 안전체크 + 미제출 필터 자동 선택
        await mpage.locator('[data-kpi="check"]').click(); await mpage.wait_for_timeout(2200)
        act = norm(await mpage.locator(".subtabs .tab.active").inner_text())
        log("KPI 안전체크 탭 → 안전체크 탭 이동", "안전체크" in act, act)
        sel_chip = await mpage.locator('[data-check-filter="unsubmitted"]').get_attribute("class")
        log("KPI 안전체크 탭 → [미제출] 필터 자동 선택", "selected" in (sel_chip or ""), str(sel_chip))
        chips_txt = norm(await mpage.locator('[data-check-filter="unsubmitted"]').inner_text()) + " / " + norm(await mpage.locator('[data-check-filter="done"]').inner_text()) + " / " + norm(await mpage.locator('[data-check-filter="all"]').inner_text())
        log("안전체크 필터 칩 = 미제출 1 · 완료 1 · 전체 2", all(x in chips_txt for x in ["미제출 1", "완료 1", "전체 2"]), chips_txt)
        cards = mpage.locator(".v-card")
        log("미제출 필터 → 차량 카드 1장(982호)", await cards.count() == 1 and "982호" in norm(await cards.first.inner_text()), str(await cards.count()) + " " + (norm(await cards.first.inner_text())[:40] if await cards.count() else ""))
        log("접힘 카드엔 차량명+상태 점+회차만 — 보조 칩 숨김", await mpage.locator(".v-card .v-c-chips").first.get_attribute("hidden") is not None)
        rl = norm(await mpage.locator(".v-card .v-round-line").first.inner_text()) if await mpage.locator(".v-card .v-round-line").count() else ""
        log("982호 회차별 표시 '08:00 ✕ · 20:00 ✕'", "08:00 ✕" in rl and "20:00 ✕" in rl, rl)
        await mpage.locator('[data-check-filter="done"]').click(); await mpage.wait_for_timeout(800)
        log("완료 필터 → 981호 1장 · 회차 '08:00 ✓ · 20:00 ✓'", await cards.count() == 1 and "981호" in norm(await cards.first.inner_text()) and "08:00 ✓" in norm(await cards.first.inner_text()) and "20:00 ✓" in norm(await cards.first.inner_text()), norm(await cards.first.inner_text())[:80] if await cards.count() else "")
        await mpage.locator('[data-check-filter="all"]').click(); await mpage.wait_for_timeout(800)
        log("전체 필터 → 2대", await cards.count() == 2, str(await cards.count()))
        # 펼치면 보조 칩 표시
        if await cards.first.locator(".v-toggle").count():
            await cards.first.locator(".v-toggle").click()
        await mpage.wait_for_timeout(700)
        if await mpage.locator(".v-card .v-c-chips").count():
            hidden_attr = await mpage.locator(".v-card .v-c-chips").first.get_attribute("hidden")
            log("카드 펼치면 보조 칩 표시(뉴스·정기점검·로그인)", hidden_attr is None)
        await shot(mpage, "v1236-02-manager-check-390.png", full=True)

        # 오늘안전다짐 탭
        await mpage.locator(".subtabs .tab", has_text="오늘안전다짐").click(); await mpage.wait_for_timeout(1500)
        log("오늘안전다짐 탭 표시", "오늘안전다짐" in norm(await mpage.locator(".page").inner_text()))

        # KPI pledge → 오늘안전다짐 탭
        await mpage.locator(".subtabs .tab", has_text="요약").click(); await mpage.wait_for_timeout(1800)
        await mpage.locator('[data-kpi="pledge"]').click(); await mpage.wait_for_timeout(1500)
        log("KPI 안전다짐 탭 → 오늘안전다짐 탭 이동", "오늘안전다짐" in norm(await mpage.locator(".subtabs .tab.active").inner_text()))

        # KPI inspect → 점검 탭(사다리 점검) + 탭 순서
        await mpage.locator(".subtabs .tab", has_text="요약").click(); await mpage.wait_for_timeout(1800)
        await mpage.locator('[data-kpi="inspect"]').click(); await mpage.wait_for_timeout(2200)
        inav = norm(await mpage.locator(".bottom-nav-btn.active").inner_text())
        isubs = norm(await mpage.locator(".subtabs").inner_text())
        log("KPI 정기점검 탭 → 점검 탭 이동", "점검" in inav and "사다리 점검" in isubs, inav + " / " + isubs)
        order = [norm(await mpage.locator(".subtabs .tab").nth(i).inner_text()) for i in range(await mpage.locator(".subtabs .tab").count())]
        log("정기점검 탭 순서 = 사다리 → 블랙박스 → 소화기", order[:3] == ["사다리 점검", "블랙박스 점검", "차량용 소화기 점검"], str(order))
        iptxt = norm(await mpage.locator(".page").inner_text())
        log("정기점검 확정 기준 안내(사다리 월 1회 · 소화기 분기 1·4·7·10월)", "사다리" in iptxt and "월 1회" in iptxt, iptxt[:120])
        await mpage.locator(".subtabs .tab", has_text="차량용 소화기 점검").click(); await mpage.wait_for_timeout(1600)
        extxt = norm(await mpage.locator(".page").inner_text())
        log("소화기 점검 탭 — 분기 점검 (1·4·7·10월) · 내용연한+게이지 녹색 기준", "분기 점검 (1·4·7·10월)" in extxt and "게이지 녹색" in extxt and "1~10일" in extxt, extxt[:160])

        # ===== 2) 알림 > 발송 내역 2탭 =====
        await mpage.locator(".bottom-nav-btn", has_text="알림").click(); await mpage.wait_for_timeout(800)
        await mpage.locator(".subtabs .tab", has_text="발송 내역").click(); await mpage.wait_for_timeout(2000)
        seg = norm(await mpage.locator(".seg-tabs").inner_text())
        log("발송 내역 2탭 = 스케줄 발송 | 긴급 발송 (전체 제거)", "스케줄 발송" in seg and "긴급 발송" in seg and "전체" not in seg and "점검 요청" not in seg, seg)
        ur_badge = norm(await mpage.locator(".seg-tab .seg-badge").inner_text()) if await mpage.locator(".seg-tab .seg-badge").count() else ""
        log("긴급 발송 옆 미확인 건수 배지 2", ur_badge == "2", ur_badge)
        info = norm(await mpage.locator(".page .small.muted").first.inner_text())
        log("발송 내역 상단 안내 1줄로 축소", "스케줄 발송 내역" in info and len(info) < 90, info[:90])
        await shot(mpage, "v1236-03-manager-dispatch-history-390.png", full=False)
        await mpage.locator(".seg-tab", has_text="긴급 발송").click(); await mpage.wait_for_timeout(2000)
        urtxt = norm(await mpage.locator(".page").inner_text())
        log("긴급 발송 탭 → 긴급 메시지·차량 확인 상태 표시", "긴급" in urtxt and ("981호" in urtxt or "확인" in urtxt), urtxt[:120])
        await mpage.locator(".seg-tab", has_text="스케줄 발송").click(); await mpage.wait_for_timeout(1200)

        # ===== 3) 대원 화면 준비 (981호) =====
        vctx = await browser.new_context(
            viewport={"width": 390, "height": 844}, user_agent=UA, device_scale_factor=2,
            is_mobile=True, has_touch=True, timezone_id="Asia/Seoul",
            geolocation={"latitude": 35.4164, "longitude": 127.3904}, permissions=["geolocation", "notifications"],
        )
        await vctx.add_init_script("""
            try { Object.defineProperty(Notification, 'permission', { get: () => 'granted' }); } catch (e) {}
            try {
              const origQ = navigator.permissions.query.bind(navigator.permissions);
              navigator.permissions.query = (d) => (d && d.name === 'geolocation') ? Promise.resolve({ state: 'granted', onchange: null }) : origQ(d);
            } catch (e) {}
        """)
        vpage = await vctx.new_page(); vc = Collector(vpage, "대원")
        await vpage.goto(VEH_URL, wait_until="domcontentloaded")
        await vpage.wait_for_selector("input", timeout=30000)
        # 차량 로그인: 소팀명(선택), 호출부호, 핸드폰번호, PIN
        vinputs = vpage.locator(".card input.input")
        await vinputs.nth(0).fill(VEH[0]); await vinputs.nth(1).fill(VEH[1]); await vinputs.nth(2).fill(VEH[2])
        await vpage.get_by_role("button", name="가입 / 입장").last.click()
        await vpage.wait_for_timeout(4000)
        # 오늘안전다짐 필수 팝업이 뜨면 제출(시드에 야간 다짐 있으나 안전하게 처리)
        for _ in range(3):
            if await vpage.locator(".pledge-gate").count():
                await vpage.locator(".pledge-name-input").fill("김야간")
                await vpage.locator(".pledge-text-input").fill("야간에도 서두르지 않고 안전운전 하겠습니다")
                await vpage.wait_for_timeout(400)
                await vpage.locator(".pledge-submit").click()
                await vpage.wait_for_timeout(3500)
            else:
                break
        log("대원 오늘안전다짐 팝업 없음/제출 완료", await vpage.locator(".pledge-gate").count() == 0)
        try:
            await vpage.wait_for_selector(".bottom-nav", timeout=20000)
        except Exception as e:
            print("vehicle nav wait:", str(e)[:100])
        vbody = norm(await vpage.locator("body").inner_text())
        log("대원 로그인 후 홈 진입", "지금 할 일" in vbody or "오늘의 안전문화" in vbody, vbody[:100])
        await vpage.wait_for_timeout(1200)
        vsc = norm(await vpage.locator("[data-safety-culture]").inner_text()) if await vpage.locator("[data-safety-culture]").count() else ""
        log("대원 홈 오늘의 안전문화 — 안전의식 문구", "오늘의 안전확인은 꼼꼼히!" in vsc and "규칙적으로 수시로 안전앱을 확인하고 안전의식을 기억해 주세요." in vsc, vsc[:120])
        log("대원 홈 안전의식 문구 박스(.sc-awareness)", await vpage.locator(".sc-awareness").count() >= 1 and "오늘의 안전확인은 꼼꼼히!" in norm(await vpage.locator(".sc-awareness").first.inner_text()))
        log("대원 홈 오늘의 안전문화 — 확정 기준 문구", "분기 점검 (1·4·7·10월)" in vsc or "월 1회" in vsc, vsc[:160])

        # 시드 긴급 메시지 팝업이 뜨면 확인 문구 입력 후 [확인 완료] (닫기 불가 팝업)
        if await vpage.locator(".urgent-ack-input").count():
            await vpage.locator(".urgent-ack-input").fill("확인했습니다 안전하게 근무하겠습니다")
            await vpage.wait_for_timeout(300)
            await vpage.locator(".modal button", has_text="확인 완료").click()
            await vpage.wait_for_timeout(2500)
        log("대원 긴급 메시지 팝업 확인 완료(닫힘)", await vpage.locator(".urgent-ack-input").count() == 0)

        # 대원 정기점검 > 사다리 탭 — 답변 없음 확인 (실시간 반영 검증 시작)
        await vpage.locator(".bottom-nav-btn", has_text="정기점검").click(); await vpage.wait_for_timeout(2000)
        vorder = [norm(await vpage.locator(".subtabs .tab").nth(i).inner_text()) for i in range(await vpage.locator(".subtabs .tab").count())]
        log("대원 정기점검 탭 순서 = 사다리 → 블랙박스 → 소화기", vorder[:3] == ["사다리 점검", "블랙박스 점검", "차량용 소화기 점검"], str(vorder))
        if await vpage.locator(".subtabs .tab", has_text="사다리 점검").count():
            if "사다리" not in norm(await vpage.locator(".subtabs .tab.active").inner_text()):
                await vpage.locator(".subtabs .tab", has_text="사다리 점검").click(); await vpage.wait_for_timeout(1500)
        await vpage.wait_for_timeout(1200)
        log("대원 사다리 점검 카드 표시", "981호" in norm(await vpage.locator(".page").inner_text()) or "사다리" in norm(await vpage.locator(".page").inner_text()))
        log("답변 작성 전 — 대원 화면에 관리자 답변 말풍선 없음", await vpage.locator("[data-admin-reply]").count() == 0)

        # ===== 4) 관리자 답변 작성·수정·삭제 → 대원 실시간 반영 =====
        # 관리자: 점검 > 사다리 점검 탭
        await mpage.locator(".bottom-nav-btn", has_text="점검").click(); await mpage.wait_for_timeout(900)
        await mpage.locator(".subtabs .tab", has_text="사다리 점검").click(); await mpage.wait_for_timeout(2200)
        mpage_card = mpage.locator(".card", has_text="981호").first
        log("관리자 사다리 점검 카드(981호) + [답변 작성] 버튼", await mpage_card.count() == 1 and await mpage_card.locator(".insp-reply-btn").count() >= 1, norm(await mpage_card.inner_text())[:120] if await mpage_card.count() else "")

        async def admin_open_reply_modal():
            await mpage_card.locator(".insp-reply-btn").first.click()
            await mpage.wait_for_selector(".modal textarea", timeout=8000)
        async def admin_save_reply(text):
            await mpage.locator(".modal textarea").fill(text)
            await mpage.locator(".modal-actions button", has_text="저장").click()
            await mpage.wait_for_selector(".modal", state="detached", timeout=10000)

        await admin_open_reply_modal()
        await admin_save_reply(REPLY1)
        log("관리자 답변 작성 저장 → 관리자 화면 말풍선 표시", await wait_text(mpage, '[data-admin-reply]', REPLY1, 12000), norm(await mpage.locator("[data-admin-reply]").first.inner_text())[:100] if await mpage.locator("[data-admin-reply]").count() else "")
        log("관리자 답변 저장 → 대원 화면 새로고침 없이 실시간 반영", await wait_text(vpage, "[data-admin-reply]", REPLY1, 12000), norm(await vpage.locator("[data-admin-reply]").first.inner_text())[:100] if await vpage.locator("[data-admin-reply]").count() else "")

        await admin_open_reply_modal()
        await admin_save_reply(REPLY2)
        log("관리자 답변 수정 → 대원 화면 실시간 반영", await wait_text(vpage, "[data-admin-reply]", REPLY2, 12000), norm(await vpage.locator("[data-admin-reply]").first.inner_text())[:100] if await vpage.locator("[data-admin-reply]").count() else "")

        await admin_open_reply_modal()
        await mpage.locator(".modal button", has_text="답변 삭제").click()
        await mpage.wait_for_selector(".modal-overlay:last-child .modal-actions button", timeout=5000)
        await mpage.locator(".modal-overlay").last.locator(".modal-actions button", has_text="삭제").click()
        await mpage.wait_for_timeout(1500)
        log("관리자 답변 삭제 → 관리자 말풍선 사라짐", await mpage.locator(".card", has_text="981호").first.locator("[data-admin-reply]").count() == 0)
        try:
            await vpage.wait_for_function("() => document.querySelectorAll('[data-admin-reply]').length === 0", timeout=10000)
            v_gone = True
        except Exception:
            v_gone = False
        log("관리자 답변 삭제 → 대원 화면 말풍선 사라짐 실시간 반영", v_gone)

        # 최종 답변 작성 (스크린샷 ④ 대원 실시간 표시용)
        await admin_open_reply_modal()
        await admin_save_reply(REPLY_FINAL)
        v_final = await wait_text(vpage, "[data-admin-reply]", REPLY_FINAL, 12000)
        log("최종 답변 작성 → 대원 화면 실시간 표시", v_final, norm(await vpage.locator("[data-admin-reply]").first.inner_text())[:100] if await vpage.locator("[data-admin-reply]").count() else "")
        await vpage.wait_for_timeout(800)
        await shot(vpage, "v1236-04-vehicle-inspection-reply-390.png", full=True)

        mc.report(); vc.report()
        await browser.close()

    passed = sum(1 for _, ok, _ in results if ok); total = len(results)
    print(f"\nRESULT {passed}/{total} PASS", flush=True)
    with open(os.path.join(OUT, "e2e_v1236_summary.txt"), "w", encoding="utf-8") as f:
        f.write(f"RESULT {passed}/{total} PASS\n")
        for label, ok, extra in results:
            f.write(f"[{'PASS' if ok else 'FAIL'}] {label} {extra}\n")
    if passed != total: sys.exit(1)

asyncio.run(main())
