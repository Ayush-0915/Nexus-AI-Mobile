package com.nexusai.mobile.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Live real-time information helpers (strictly independent of Gemini TTS):
 * 1) Keyless Open-Meteo live weather for any Indian or global city.
 * 2) Optional live web search via Tavily (if user provides a key in Settings)
 *    with keyless DuckDuckGo Instant Answer + Wikipedia summary fallback.
 */
class LiveInfoClient(private val prefs: SecurePrefs) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    sealed interface LiveQuery {
        data class Weather(val city: String, val raw: String) : LiveQuery
        data class WebSearch(val query: String, val raw: String) : LiveQuery
    }

    sealed interface LiveResult {
        /** Ready-to-speak concise answer (e.g., weather). */
        data class DirectAnswer(val text: String, val sourceLabel: String) : LiveResult
        /** Grounded web snippets to synthesize through Groq/active chat provider. */
        data class SearchContext(val contextBlock: String, val fallbackSummary: String, val sourceLabel: String) : LiveResult
        data class Failed(val message: String) : LiveResult
    }

    suspend fun fetch(query: LiveQuery): LiveResult = withContext(Dispatchers.IO) {
        when (query) {
            is LiveQuery.Weather -> fetchWeather(query.city, query.raw)
            is LiveQuery.WebSearch -> fetchWebSearch(query.query)
        }
    }

    private fun fetchWeather(cityInput: String, raw: String): LiveResult {
        val city = cityInput.trim().ifBlank { prefs.defaultWeatherCity.ifBlank { "New Delhi" } }
        return runCatching {
            val encoded = URLEncoder.encode(city, "UTF-8")
            val geoReq = Request.Builder()
                .url("https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en&format=json")
                .get()
                .build()

            val (lat, lon, displayCity) = http.newCall(geoReq).execute().use { resp ->
                if (!resp.isSuccessful) return LiveResult.Failed("Weather lookup failed (HTTP ${resp.code}).")
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("results")
                    ?: return LiveResult.Failed("Couldn't find weather location for \"$city\".")
                if (arr.length() == 0) return LiveResult.Failed("Couldn't find weather location for \"$city\".")
                val first = arr.getJSONObject(0)
                val name = first.optString("name", city)
                val state = first.optString("admin1", "")
                val label = if (state.isNotBlank() && !state.equals(name, true)) "$name" else name
                Triple(first.getDouble("latitude"), first.getDouble("longitude"), label)
            }

            val wxReq = Request.Builder()
                .url(
                    "https://api.open-meteo.com/v1/forecast" +
                        "?latitude=$lat&longitude=$lon" +
                        "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m" +
                        "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                        "&timezone=Asia%2FKolkata&forecast_days=1"
                )
                .get()
                .build()

            http.newCall(wxReq).execute().use { resp ->
                if (!resp.isSuccessful) return LiveResult.Failed("Weather forecast unavailable (HTTP ${resp.code}).")
                val root = JSONObject(resp.body?.string().orEmpty())
                val cur = root.optJSONObject("current")
                    ?: return LiveResult.Failed("No current weather data for $displayCity.")
                val daily = root.optJSONObject("daily")
                val temp = Math.round(cur.optDouble("temperature_2m", 0.0))
                val feels = Math.round(cur.optDouble("apparent_temperature", temp.toDouble()))
                val humidity = cur.optInt("relative_humidity_2m", 0)
                val code = cur.optInt("weather_code", 0)
                val cond = wmoDescription(code)
                val hi = daily?.optJSONArray("temperature_2m_max")?.optDouble(0)?.let { Math.round(it) }
                val lo = daily?.optJSONArray("temperature_2m_min")?.optDouble(0)?.let { Math.round(it) }
                val rain = daily?.optJSONArray("precipitation_probability_max")?.optInt(0)

                val isDevanagari = raw.any { it.code in 0x0900..0x097F }
                val summary = if (isDevanagari) {
                    buildString {
                        append("$displayCity में अभी तापमान $temp°C है (महसूस $feels°C)। ")
                        if (hi != null && lo != null) append("आज अधिकतम $hi°C और न्यूनतम $lo°C")
                        if (rain != null && rain > 0) append(", बारिश की संभावना $rain%")
                        append("।")
                    }
                } else {
                    buildString {
                        append("In $displayCity right now, it's ${temp}°C and $cond (feels like ${feels}°C).")
                        if (hi != null && lo != null) append(" High ${hi}°C, low ${lo}°C")
                        if (rain != null && rain > 0) append(", rain chance $rain%")
                        append(", humidity $humidity%.")
                    }
                }
                LiveResult.DirectAnswer(summary, "Open-Meteo · Live")
            }
        }.getOrElse { err ->
            LiveResult.Failed("Weather error: ${err.message ?: "check connection"}")
        }
    }

    private fun fetchWebSearch(query: String): LiveResult {
        val tavilyKey = prefs.tavilyApiKey
        if (tavilyKey.isNotEmpty()) {
            val tavilyRes = runCatching { searchTavily(tavilyKey, query) }.getOrNull()
            if (tavilyRes != null) return tavilyRes
        }
        if (isNewsQuery(query)) {
            val newsRes = runCatching { searchGoogleNewsRss(query) }.getOrNull()
            if (newsRes != null) return newsRes
        }
        val ddgRes = runCatching { searchDuckDuckGo(query) }.getOrNull()
        if (ddgRes != null) return ddgRes
        // Skip Wikipedia for live-only queries (scores, prices, breaking news) to avoid 404s
        if (!isLiveOnlyTopic(query)) {
            val wikiRes = runCatching { searchWikipedia(query) }.getOrNull()
            if (wikiRes != null) return wikiRes
        }
        return LiveResult.Failed(
            if (tavilyKey.isEmpty()) "Live scores & prices need a free Tavily API key (Settings → Live Weather & Web Search)."
            else "No live web results found for \"$query\"."
        )
    }

    private fun searchGoogleNewsRss(query: String): LiveResult? {
        val cleaned = query.replace(Regex("(?i)\\b(latest|today'?s|breaking|news|headlines|india)\\b"), "").trim()
        val url = if (cleaned.length >= 2) {
            "https://news.google.com/rss/search?q=${URLEncoder.encode(cleaned, "UTF-8")}&hl=en-IN&gl=IN&ceid=IN:en"
        } else {
            "https://news.google.com/rss?hl=en-IN&gl=IN&ceid=IN:en"
        }
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "NexusAI-Mobile/1.0")
            .get()
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val xml = resp.body?.string().orEmpty()
            val titles = Regex("<item>.*?<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</title>", setOf(RegexOption.DOT_MATCHES_ALL))
                .findAll(xml)
                .map { it.groupValues[1].replace("&amp;", "&").replace("&apos;", "'").replace("&#39;", "'").replace("&quot;", "\"").trim() }
                .filter { it.isNotBlank() && !it.equals("Google News", true) }
                .take(4)
                .toList()
            if (titles.isEmpty()) return@use null
            val block = titles.joinToString("\n") { "- $it" }
            LiveResult.SearchContext(
                contextBlock = "Latest Google News (India) headlines:\n$block",
                fallbackSummary = "Top headlines: ${titles.take(3).joinToString(" • ")}",
                sourceLabel = "Google News · Live"
            )
        }
    }

    private fun searchTavily(apiKey: String, query: String): LiveResult? {
        val payload = JSONObject()
            .put("api_key", apiKey)
            .put("query", query)
            .put("search_depth", "basic")
            .put("max_results", 4)
            .put("include_answer", true)
            .toString()
        val req = Request.Builder()
            .url("https://api.tavily.com/search")
            .post(payload.toRequestBody(jsonType))
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val root = JSONObject(resp.body?.string().orEmpty())
            val answer = root.optString("answer", "").trim()
            val results = root.optJSONArray("results")
            val snippets = buildList {
                if (answer.isNotEmpty()) add("Summary: $answer")
                if (results != null) {
                    for (i in 0 until results.length().coerceAtMost(4)) {
                        val item = results.optJSONObject(i) ?: continue
                        val title = item.optString("title", "").trim()
                        val content = item.optString("content", "").replace(Regex("\\s+"), " ").trim().take(240)
                        if (content.isNotEmpty()) add("- $title: $content")
                    }
                }
            }
            if (snippets.isEmpty()) return@use null
            val fallback = answer.ifBlank { snippets.first().removePrefix("- ").take(260) }
            LiveResult.SearchContext(
                contextBlock = snippets.joinToString("\n"),
                fallbackSummary = fallback,
                sourceLabel = "Tavily · Live Search"
            )
        }
    }

    private fun searchDuckDuckGo(query: String): LiveResult? {
        val q = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://api.duckduckgo.com/?q=$q&format=json&no_html=1&skip_disambig=1")
            .header("User-Agent", "NexusAI-Mobile/1.0")
            .get()
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val root = JSONObject(resp.body?.string().orEmpty())
            val abstract = root.optString("AbstractText", "").trim()
            val answer = root.optString("Answer", "").trim()
            val heading = root.optString("Heading", "").trim()
            val best = answer.ifBlank { abstract }
            if (best.isEmpty()) return@use null
            LiveResult.SearchContext(
                contextBlock = if (heading.isNotBlank()) "$heading: $best" else best,
                fallbackSummary = best.take(280),
                sourceLabel = "DuckDuckGo · Instant"
            )
        }
    }

    private fun searchWikipedia(query: String): LiveResult? {
        val clean = query
            .replace(Regex("(?i)^(who is|what is|tell me about|search for|search)\\s+"), "")
            .trim()
        if (clean.length < 2) return null
        val slug = URLEncoder.encode(clean.replace(' ', '_'), "UTF-8")
        val req = Request.Builder()
            .url("https://en.wikipedia.org/api/rest_v1/page/summary/$slug")
            .header("User-Agent", "NexusAI-Mobile/1.0")
            .get()
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val root = JSONObject(resp.body?.string().orEmpty())
            if (root.optString("type") == "disambiguation") return@use null
            val extract = root.optString("extract", "").trim()
            if (extract.isEmpty()) return@use null
            val short = extract.take(400)
            LiveResult.SearchContext(
                contextBlock = "${root.optString("title", clean)}: $short",
                fallbackSummary = short.take(260),
                sourceLabel = "Wikipedia · Live"
            )
        }
    }

    companion object {
        fun detect(raw: String, defaultCity: String = "New Delhi"): LiveQuery? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val lower = trimmed.lowercase(Locale.US)
                .replace(Regex("[?!.,।]+$"), "")
                .replace(Regex("\\s+"), " ")
                .trim()

            // 1. Live Weather (English, Hindi & Hinglish)
            extractWeatherCity(lower, trimmed, defaultCity)?.let { city ->
                return LiveQuery.Weather(city, trimmed)
            }

            // 2. Explicit Live Web Search / real-time facts (news, cricket scores, prices)
            extractSearchQuery(lower, trimmed)?.let { q ->
                return LiveQuery.WebSearch(q, trimmed)
            }
            return null
        }

        private fun extractWeatherCity(lower: String, raw: String, defaultCity: String): String? {
            val hasWeatherWord = Regex("\\b(weather|temperature|temp|forecast|mausam|barish|rain|raining|humidity)\\b")
                .containsMatchIn(lower) || raw.contains("मौसम") || raw.contains("बारिश") || raw.contains("तापमान")
            if (!hasWeatherWord) return null

            // Hindi/Hinglish: "delhi ka mausam", "mumbai mein barish", "jaipur ka temp"
            Regex("^([a-z][a-z ]{1,26}?)\\s+(?:ka|ki|ke|mein|me)\\s+(?:weather|temperature|temp|forecast|mausam|barish)\\b")
                .find(lower)?.let { m ->
                    val c = m.groupValues[1].trim()
                    if (c !in setOf("aaj", "abhi", "kal", "today", "now", "tomorrow")) return titleCase(c)
                }

            // English: "weather in delhi", "will it rain in mumbai", "temperature at pune"
            Regex("\\b(?:weather|temperature|temp|forecast|rain|raining|humidity)\\b.*?\\b(?:in|at|for|of)\\s+([a-z][a-z ]{1,28})$")
                .find(lower)?.let { m ->
                    val c = m.groupValues[1]
                        .replace(Regex("\\s+(today|tomorrow|now|right now|please|tonight)$"), "")
                        .trim()
                    if (c.isNotBlank()) return titleCase(c)
                }

            // Leading city: "delhi weather", "pune forecast"
            Regex("^([a-z][a-z ]{1,24}?)\\s+(?:weather|temperature|temp|forecast)$")
                .find(lower)?.let { m ->
                    val c = m.groupValues[1].replace(Regex("^(today|tomorrow|current|live|aaj|abhi)\\s+"), "").trim()
                    if (c.isNotBlank() && c !in setOf("what", "whats", "what's", "how", "is", "the", "aaj", "abhi", "kal")) {
                        return titleCase(c)
                    }
                }

            return defaultCity.ifBlank { "New Delhi" }
        }

        private fun extractSearchQuery(lower: String, raw: String): String? {
            val prefixMatch = Regex("^(?:search(?: the web)?(?: for)?|google|look up|web search|find online)\\s+(.+)$")
                .find(lower)
            if (prefixMatch != null) return prefixMatch.groupValues[1].trim()

            val isLiveTopic = Regex("\\b(latest news|today'?s news|breaking news|cricket score|ipl score|live score|match score|stock price|share price|gold price|silver price|bitcoin price|btc price|petrol price|diesel price|usd to inr|dollar rate|who won|election result)\\b")
                .containsMatchIn(lower)
            if (isLiveTopic) return raw.trimEnd('?', '.', '!')

            return null
        }

        private fun titleCase(city: String): String =
            city.split(' ').filter { it.isNotBlank() }
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }

        fun isNewsQuery(raw: String): Boolean =
            Regex("\\b(news|headlines|breaking news|latest news|today'?s news)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(raw)

        fun isLiveOnlyTopic(raw: String): Boolean =
            Regex("\\b(latest news|today'?s news|breaking news|news|headlines|cricket score|ipl score|live score|match score|stock price|share price|gold price|silver price|bitcoin price|btc price|petrol price|diesel price|usd to inr|dollar rate|who won|election result)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(raw)

        fun wmoDescription(code: Int): String = when (code) {
            0 -> "clear sky"
            1 -> "mainly clear"
            2 -> "partly cloudy"
            3 -> "overcast"
            45, 48 -> "foggy"
            51, 53, 55 -> "light drizzle"
            56, 57 -> "freezing drizzle"
            61, 63 -> "rain"
            65 -> "heavy rain"
            66, 67 -> "freezing rain"
            71, 73, 75 -> "snow"
            77 -> "snow grains"
            80, 81 -> "rain showers"
            82 -> "heavy rain showers"
            85, 86 -> "snow showers"
            95 -> "thunderstorm"
            96, 99 -> "thunderstorm with hail"
            else -> "clear"
        }
    }
}
