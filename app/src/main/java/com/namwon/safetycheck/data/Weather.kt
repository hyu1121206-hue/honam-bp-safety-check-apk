package com.namwon.safetycheck.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume

/**
 * v1.2.12: GPS 위치 기반 오늘의 날씨 (Open-Meteo 무료·무인증 공개 API · API 키 없음)
 *  - 현재 기온 · 체감온도 · 날씨 상태(WMO weather_code) · 오늘 최저/최고 · 강수확률 · 현재 강수량
 *  - 위치: 마지막 알림 권한(ACCESS_FINE/COARSE_LOCATION) 재사용 → 현재 위치(LocationManager) 성공 시 "현재 위치 · GPS",
 *          권한 거부·실패·위치 꺼짐 시 남원(35.4164, 127.3904) "남원(기본)" 폴백
 *  - SharedPreferences 20분 로컬 캐시 + [↻] 새로고침
 *  - 개인정보: 좌표는 기기 안(캐시)과 Open-Meteo 조회에만 사용하며 어디에도 저장·전송하지 않음 (Firestore 미사용)
 */
data class WeatherSnapshot(
    val lat: Double,
    val lon: Double,
    val sourceLabel: String,
    val fetchedAt: Long,
    val tempC: Double?,
    val feelsC: Double?,
    val code: Int?,
    val precipMm: Double?,
    val maxC: Double?,
    val minC: Double?,
    val precipProb: Int?,
    val currentTime: String = "",
    val date: String = "",
) {
    val isFallback: Boolean get() = sourceLabel == WeatherRepo.FALLBACK_LABEL
    val locationDisplay: String get() = sourceLabel
}

data class WeatherDesc(val emoji: String, val label: String, val group: String)

object WeatherRepo {
    const val FALLBACK_LABEL = "남원(기본)"
    const val GPS_LABEL = "현재 위치 · GPS"
    const val FALLBACK_LAT = 35.4164
    const val FALLBACK_LON = 127.3904
    const val CACHE_TTL_MS = 20 * 60 * 1000L
    const val API = "https://api.open-meteo.com/v1/forecast"
    const val KMA_HOME_URL = "https://www.weather.go.kr/"
    const val KMA_WARNING_URL = "https://www.weather.go.kr/w/weather/warning/now.do"
    private const val PREFS = "honam_weather_prefs"
    private const val KEY_CACHE = "weather_cache_v1212"

    fun info(code: Int?): WeatherDesc = when (code) {
        0 -> WeatherDesc("☀️", "맑음", "clear")
        1 -> WeatherDesc("🌤️", "대체로 맑음", "clear")
        2 -> WeatherDesc("⛅", "구름 조금", "cloud")
        3 -> WeatherDesc("☁️", "흐림", "cloud")
        45 -> WeatherDesc("🌫️", "안개", "fog")
        48 -> WeatherDesc("🌫️", "짙은 안개(착빙)", "fog")
        51 -> WeatherDesc("🌦️", "약한 이슬비", "drizzle")
        53 -> WeatherDesc("🌦️", "이슬비", "drizzle")
        55 -> WeatherDesc("🌦️", "강한 이슬비", "drizzle")
        56 -> WeatherDesc("🌧️", "어는 이슬비", "snow")
        57 -> WeatherDesc("🌧️", "강한 어는 이슬비", "snow")
        61 -> WeatherDesc("🌧️", "약한 비", "rain")
        63 -> WeatherDesc("🌧️", "비", "rain")
        65 -> WeatherDesc("🌧️", "강한 비", "rain")
        66 -> WeatherDesc("🌧️", "어는 비", "snow")
        67 -> WeatherDesc("🌧️", "강한 어는 비", "snow")
        71 -> WeatherDesc("🌨️", "약한 눈", "snow")
        73 -> WeatherDesc("❄️", "눈", "snow")
        75 -> WeatherDesc("❄️", "폭설", "snow")
        77 -> WeatherDesc("🌨️", "눈 알갱이", "snow")
        80 -> WeatherDesc("🌦️", "약한 소나기", "shower")
        81 -> WeatherDesc("🌦️", "소나기", "shower")
        82 -> WeatherDesc("⛈️", "강한 소나기", "shower")
        85 -> WeatherDesc("🌨️", "약한 눈 소나기", "snow")
        86 -> WeatherDesc("🌨️", "눈 소나기", "snow")
        95 -> WeatherDesc("⛈️", "뇌우", "thunder")
        96 -> WeatherDesc("⛈️", "뇌우(우박)", "thunder")
        99 -> WeatherDesc("⛈️", "강한 뇌우(우박)", "thunder")
        else -> WeatherDesc("🌡️", "날씨 정보 없음", "cloud")
    }

    fun fmtTemp(v: Double?): String {
        if (v == null || v.isNaN()) return "-"
        val r = Math.round(v)
        return "${if (r == 0L) 0 else r}°C"
    }

    fun tipShort(w: WeatherSnapshot?): String {
        if (w == null) return "날씨 정보를 불러오면 오늘의 도로 안전 안내를 보여 드립니다."
        val g = info(w.code).group
        if (g == "snow") return "❄️ 눈·빙판길 감속 운행 — 급제동 금지, 안전거리 2배"
        if (g == "thunder") return "⛈️ 뇌우·돌풍 주의 — 실외 작업 자제, 안전한 곳 대피"
        if (g == "fog") return "🌫️ 안개 시 저속 운행 — 안개등 켜고 안전거리 확보"
        if (g == "rain" || g == "drizzle" || g == "shower") return "🌧️ 빗길 감속 운행 — 전조등 켜고 안전거리 1.5배"
        if (w.minC != null && w.minC <= -5.0) return "🥶 한파 주의 — 방한 장비 착용, 빙판길 감속"
        if (w.maxC != null && w.maxC >= 33.0) return "🥵 폭염 주의 — 수분 섭취, 한낮 실외 작업 자제"
        if (w.precipProb != null && w.precipProb >= 50) return "☔ 강수 확률 ${w.precipProb}% — 우산·우비 챙기기"
        return "🚗 시야 양호 — 제한속도 준수, 교차로·보행자 확인 철저"
    }

    /** 오늘의 날씨에 맞는 핵심 운전·현장 안전 수칙 4줄 */
    fun tips(w: WeatherSnapshot): List<String> {
        val g = info(w.code).group
        val list = when {
            g == "snow" -> listOf(
                "눈·빙판길 감속 운행 — 급제동·급회전 금지, 안전거리 평소의 2배",
                "출발 전 창문·전조등·타이어 상태 확인, 충분히 워밍업",
                "계단·사다리 발판 얼음 제거 — 현장 미끄럼 사고 주의",
                "폭설·결빙 시 현장 사진 첨부는 필수입니다.",
            )
            g == "thunder" -> listOf(
                "뇌우·돌풍 주의 — 실외 작업 자제, 안전한 곳으로 대피",
                "차량은 지붕·가로수·전신주에서 떨어진 곳에 정차",
                "우박·강한 소나기 시 시야 확보 — 감속·전조등 켜기",
                "현수막·시설물 등 느슨한 물체 점검",
            )
            g == "fog" -> listOf(
                "안개 시 저속 운행 — 안개등·비상등 켜고 앞차와 충분한 거리",
                "무리한 추월·차선 변경 금지, 신호·표지판 확인 철저",
                "현장 작업 시 형광 조끼 착용 — 차량·동료에게 잘 보이게",
                "출발 전 교통 상황·기상 특보 확인",
            )
            g == "rain" || g == "drizzle" || g == "shower" -> listOf(
                "빗길 감속 운행 — 안전거리 평소보다 1.5배, 급제동 금지",
                "전조등·와이퍼 점검, 수막 현상 주의",
                "우산·방수 장비 챙기고 현장 미끄럼 주의",
                if (w.minC != null && w.minC <= 0.0) "기온이 낮아 빙판(블랙아이스)으로 바뀔 수 있습니다." else "출발 전 교통 상황·기상 특보 확인",
            )
            w.minC != null && w.minC <= -5.0 -> listOf(
                "한파 주의 — 방한 장비 착용, 장시간 실외 작업 자제",
                "차량 배터리·부동액·워밍업 확인",
                "빙판(블랙아이스) 위험 — 교량·그늘진 커브 감속",
                "안전은 무엇보다 중요합니다. 출발 전 주변 상황을 확인하세요.",
            )
            w.maxC != null && w.maxC >= 33.0 -> listOf(
                "폭염 주의 — 물 자주 마시기, 한낮 실외 작업 자제",
                "차량 실내 온도·차량용 소화기 확인",
                "졸음운전 주의 — 규정대로 휴식",
                "안전은 무엇보다 중요합니다. 출발 전 주변 상황을 확인하세요.",
            )
            else -> listOf(
                "시야 양호 — 제한속도 준수, 교차로·보행자 확인 철저",
                "출발 전 차량 상태(타이어·전조등·블랙박스) 점검",
                "장시간 운행 시 졸음운전 주의 — 규정대로 휴식",
                "안전은 무엇보다 중요합니다. 오늘도 안전 운행하세요.",
            )
        }.toMutableList()
        val p = w.precipProb
        if (p != null && p >= 50 && g != "snow" && g != "rain" && g != "drizzle" && g != "shower" && g != "thunder") {
            list[3] = "강수 확률 $p% — 우산·방수 장비를 챙기세요."
        }
        return list.take(4)
    }

    fun summaryShort(w: WeatherSnapshot?): String {
        if (w == null) return ""
        val i = info(w.code)
        return "${i.emoji} ${i.label} ${fmtTemp(w.tempC)} · 최저 ${fmtTemp(w.minC)} / 최고 ${fmtTemp(w.maxC)}"
    }

    fun buildUrl(lat: Double, lon: Double): String {
        val la = String.format(java.util.Locale.US, "%.4f", lat)
        val lo = String.format(java.util.Locale.US, "%.4f", lon)
        return "$API?latitude=$la&longitude=$lo" +
            "&current=temperature_2m,apparent_temperature,weather_code,precipitation" +
            "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=${URLEncoder.encode("Asia/Seoul", "UTF-8")}&forecast_days=1"
    }

    private fun jsonDouble(o: JSONObject, key: String): Double? =
        if (o.has(key) && !o.isNull(key)) runCatching { o.getDouble(key) }.getOrNull() else null

    fun parse(json: JSONObject, lat: Double, lon: Double, label: String, fetchedAt: Long): WeatherSnapshot? {
        val cur = json.optJSONObject("current") ?: JSONObject()
        val day = json.optJSONObject("daily") ?: JSONObject()
        fun firstDouble(key: String): Double? {
            val arr = day.optJSONArray(key) ?: return null
            if (arr.length() == 0 || arr.isNull(0)) return null
            return runCatching { arr.getDouble(0) }.getOrNull()
        }
        val probArr = day.optJSONArray("precipitation_probability_max")
        val prob: Int? = if (probArr != null && probArr.length() > 0 && !probArr.isNull(0)) {
            runCatching { Math.round(probArr.getDouble(0)).toInt() }.getOrNull()
        } else null
        val dateArr = day.optJSONArray("time")
        val date = if (dateArr != null && dateArr.length() > 0) dateArr.optString(0, "") else ""
        val codeD = jsonDouble(cur, "weather_code")
        val snap = WeatherSnapshot(
            lat = lat, lon = lon, sourceLabel = label, fetchedAt = fetchedAt,
            tempC = jsonDouble(cur, "temperature_2m"),
            feelsC = jsonDouble(cur, "apparent_temperature"),
            code = codeD?.let { Math.round(it).toInt() },
            precipMm = jsonDouble(cur, "precipitation"),
            maxC = firstDouble("temperature_2m_max"),
            minC = firstDouble("temperature_2m_min"),
            precipProb = prob,
            currentTime = cur.optString("time", ""),
            date = date,
        )
        return if (snap.tempC == null || snap.code == null) null else snap
    }

    private fun toJson(w: WeatherSnapshot): JSONObject = JSONObject().apply {
        put("lat", w.lat); put("lon", w.lon); put("sourceLabel", w.sourceLabel); put("fetchedAt", w.fetchedAt)
        w.tempC?.let { put("tempC", it) }; w.feelsC?.let { put("feelsC", it) }; w.code?.let { put("code", it) }
        w.precipMm?.let { put("precipMm", it) }; w.maxC?.let { put("maxC", it) }; w.minC?.let { put("minC", it) }
        w.precipProb?.let { put("precipProb", it) }
        put("currentTime", w.currentTime); put("date", w.date)
    }

    private fun fromJson(o: JSONObject): WeatherSnapshot? = runCatching {
        WeatherSnapshot(
            lat = o.getDouble("lat"), lon = o.getDouble("lon"), sourceLabel = o.optString("sourceLabel", FALLBACK_LABEL),
            fetchedAt = o.optLong("fetchedAt", 0L),
            tempC = jsonDouble(o, "tempC"), feelsC = jsonDouble(o, "feelsC"),
            code = if (o.has("code") && !o.isNull("code")) o.getInt("code") else null,
            precipMm = jsonDouble(o, "precipMm"), maxC = jsonDouble(o, "maxC"), minC = jsonDouble(o, "minC"),
            precipProb = if (o.has("precipProb") && !o.isNull("precipProb")) o.getInt("precipProb") else null,
            currentTime = o.optString("currentTime", ""), date = o.optString("date", ""),
        )
    }.getOrNull()

    fun readCache(context: Context): WeatherSnapshot? = runCatching {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CACHE, null)
        if (raw.isNullOrBlank()) null else fromJson(JSONObject(raw))
    }.getOrNull()

    fun isFresh(w: WeatherSnapshot?): Boolean = w != null && (System.currentTimeMillis() - w.fetchedAt) < CACHE_TTL_MS

    private fun writeCache(context: Context, w: WeatherSnapshot) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_CACHE, toJson(w).toString()).apply()
        }
    }

    // ---------- 위치 (권한 없음·실패·위치 꺼짐 → null) ----------
    private fun hasLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private suspend fun currentLocationOnce(context: Context, lm: LocationManager, provider: String, timeoutMs: Long): Location? =
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Location?> { cont ->
                val signal = CancellationSignal()
                cont.invokeOnCancellation { runCatching { signal.cancel() } }
                try {
                    LocationManagerCompat.getCurrentLocation(lm, provider, signal, ContextCompat.getMainExecutor(context)) { loc ->
                        if (cont.isActive) cont.resume(loc)
                    }
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }

    /** 마지막 위치(있으면) → 현재 위치 1회 조회(6초) → 실패 시 남원(기본) */
    suspend fun locate(context: Context): Pair<Double, Double>? {
        return withContext(Dispatchers.IO) {
            if (!hasLocationPermission(context)) return@withContext null
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return@withContext null
            val providers = ArrayList<String>()
            runCatching { if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) providers.add(LocationManager.GPS_PROVIDER) }
            runCatching { if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) providers.add(LocationManager.NETWORK_PROVIDER) }
            if (providers.isEmpty()) return@withContext null
            var best: Location? = null
            for (p in providers) {
                val l = runCatching { lm.getLastKnownLocation(p) }.getOrNull()
                if (l != null && (best == null || l.time > best!!.time)) best = l
            }
            if (best != null && System.currentTimeMillis() - best!!.time < 10 * 60 * 1000L) {
                return@withContext best!!.latitude to best!!.longitude
            }
            for (p in providers) {
                val cur = currentLocationOnce(context, lm, p, 6000L)
                if (cur != null) return@withContext cur.latitude to cur.longitude
            }
            if (best != null && System.currentTimeMillis() - best!!.time < 24 * 3600 * 1000L) {
                return@withContext best!!.latitude to best!!.longitude
            }
            null
        }
    }

    private fun httpGet(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6000
            readTimeout = 8000
            setRequestProperty("Accept", "application/json")
            // 공공 날씨 조회 클라이언트 표기 (Pickle 이름 미사용)
            setRequestProperty("User-Agent", "HonamSafetyOn/1.2.12 (Android; ADT Caps Namwon safety check)")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            BufferedReader(conn.inputStream.reader(Charsets.UTF_8)).use { br -> return br.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** 신선한 캐시(20분)가 있으면 그대로, 아니면 위치 확인 → Open-Meteo 조회 → 캐시 저장. 실패 시 이전 캐시(있으면) + 오류 메시지 */
    suspend fun load(context: Context, force: Boolean = false): Pair<WeatherSnapshot?, String?> = withContext(Dispatchers.IO) {
        val cached = readCache(context)
        if (!force && isFresh(cached)) return@withContext cached to null
        val pos = locate(context)
        val lat = pos?.first ?: FALLBACK_LAT
        val lon = pos?.second ?: FALLBACK_LON
        val label = if (pos != null) GPS_LABEL else FALLBACK_LABEL
        try {
            val body = httpGet(buildUrl(lat, lon))
            val snap = parse(JSONObject(body), lat, lon, label, System.currentTimeMillis())
                ?: throw IllegalStateException("날씨 응답이 비어 있습니다.")
            writeCache(context, snap)
            snap to null
        } catch (e: Exception) {
            cached to (e.message ?: "날씨를 불러오지 못했습니다.")
        }
    }
}
