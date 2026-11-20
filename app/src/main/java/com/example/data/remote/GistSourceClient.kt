package com.example.data.remote

import com.example.data.model.GistProviderBundle
import com.example.data.model.StalkerPortalConfig
import com.example.data.model.StremioAddonConfig
import com.example.data.model.XtreamAccountConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Fetches and parses the remote Gist JSON provider bundle supporting flexible schemas
 * for Xtream IPTV accounts, Stalker Portals, and Stremio Addons.
 */
class GistSourceClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    suspend fun fetchBundle(gistUrl: String): GistProviderBundle = withContext(Dispatchers.IO) {
        val normalizedUrl = gistUrl.trim()
        if (normalizedUrl.isBlank()) {
            return@withContext GistProviderBundle(gistUrl = normalizedUrl, error = "Gist URL is empty")
        }

        val responseBody = runCatching {
            val request = Request.Builder()
                .url(normalizedUrl)
                .header("Accept", "application/json, text/plain, */*")
                .header("Cache-Control", "no-cache")
                .header("User-Agent", "NetflixProMobile/1.0")
                .build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext GistProviderBundle(
                        gistUrl = normalizedUrl,
                        error = "HTTP ${resp.code} fetching Gist"
                    )
                }
                resp.body?.string().orEmpty()
            }
        }.getOrElse { err ->
            return@withContext GistProviderBundle(
                gistUrl = normalizedUrl,
                error = err.message ?: "Unable to connect to Gist URL"
            )
        }

        parseProviderJson(normalizedUrl, responseBody)
    }

    internal fun parseProviderJson(gistUrl: String, raw: String): GistProviderBundle {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) {
            return GistProviderBundle(gistUrl = gistUrl, error = "Empty response from Gist")
        }

        return runCatching {
            val root = if (trimmed.startsWith("[")) {
                JSONObject().put("items", JSONArray(trimmed))
            } else {
                JSONObject(trimmed)
            }

            val xtreamList = mutableListOf<XtreamAccountConfig>()
            val stalkerList = mutableListOf<StalkerPortalConfig>()
            val stremioList = mutableListOf<StremioAddonConfig>()
            val cloudUrls = mutableListOf<String>()

            // Parse Xtream accounts from any common key
            val xtreamKeys = listOf("xtream", "xtream_accounts", "xtreamAccounts", "iptv", "xtream_servers")
            for (key in xtreamKeys) {
                val arr = root.optJSONArray(key) ?: continue
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    if (obj.has("enabled") && !obj.optBoolean("enabled", true)) continue
                    val baseUrl = firstNonBlank(obj, "url", "baseUrl", "base_url", "host", "server", "server_url")
                    val user = firstNonBlank(obj, "username", "user", "login")
                    val pass = firstNonBlank(obj, "password", "pass", "pwd")
                    if (baseUrl.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) {
                        val name = firstNonBlank(obj, "name", "label", "title").ifBlank { "Gist Xtream ${xtreamList.size + 1}" }
                        xtreamList.add(
                            XtreamAccountConfig(
                                id = "gist_xtream_${xtreamList.size}_${baseUrl.hashCode()}",
                                name = name,
                                baseUrl = normalizeBaseUrl(baseUrl),
                                username = user,
                                password = pass,
                                fromGist = true,
                                enabled = true
                            )
                        )
                    }
                }
            }

            // Parse Stalker portals from any common key
            val stalkerKeys = listOf("stalker", "stalker_portals", "stalkerPortals", "portals", "mag_portals")
            for (key in stalkerKeys) {
                val arr = root.optJSONArray(key) ?: continue
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    if (obj.has("enabled") && !obj.optBoolean("enabled", true)) continue
                    val portalUrl = firstNonBlank(obj, "url", "portalUrl", "portal_url", "portal", "host")
                    val mac = firstNonBlank(obj, "mac", "macAddress", "mac_address")
                    val deviceId = firstNonBlank(obj, "deviceId", "device_id", "did", "uid")
                    val deviceId2 = firstNonBlank(obj, "deviceId2", "device_id2", "did2")
                    val serial = firstNonBlank(obj, "serial", "serialNumber", "serial_number", "sn")
                    if (portalUrl.isNotBlank() && mac.isNotBlank()) {
                        val name = firstNonBlank(obj, "name", "label", "title").ifBlank { "Gist Stalker ${stalkerList.size + 1}" }
                        stalkerList.add(
                            StalkerPortalConfig(
                                id = "gist_stalker_${stalkerList.size}_${portalUrl.hashCode()}",
                                name = name,
                                portalUrl = normalizeBaseUrl(portalUrl),
                                macAddress = mac.trim().uppercase(),
                                deviceId = deviceId.trim(),
                                deviceId2 = deviceId2.trim(),
                                serialNumber = serial.trim(),
                                fromGist = true,
                                enabled = true
                            )
                        )
                    }
                }
            }

            // Parse Stremio addons (strings OR objects)
            val stremioKeys = listOf("stremio", "stremio_addons", "stremioAddons", "addons")
            for (key in stremioKeys) {
                val arr = root.optJSONArray(key) ?: continue
                for (i in 0 until arr.length()) {
                    val entry = arr.opt(i) ?: continue
                    when (entry) {
                        is String -> {
                            val clean = entry.trim()
                            if (clean.startsWith("http")) {
                                stremioList.add(
                                    StremioAddonConfig(
                                        id = "gist_stremio_${stremioList.size}_${clean.hashCode()}",
                                        name = deriveAddonName(clean, stremioList.size + 1),
                                        manifestUrl = clean,
                                        fromGist = true,
                                        enabled = true
                                    )
                                )
                            }
                        }
                        is JSONObject -> {
                            if (entry.has("enabled") && !entry.optBoolean("enabled", true)) continue
                            val url = firstNonBlank(entry, "url", "manifestUrl", "manifest_url", "addonUrl", "endpoint")
                            if (url.startsWith("http")) {
                                val name = firstNonBlank(entry, "name", "label", "title")
                                    .ifBlank { deriveAddonName(url, stremioList.size + 1) }
                                stremioList.add(
                                    StremioAddonConfig(
                                        id = "gist_stremio_${stremioList.size}_${url.hashCode()}",
                                        name = name,
                                        manifestUrl = url.trim(),
                                        fromGist = true,
                                        enabled = true
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Parse unified "providers" / "sources" / "items" mixed arrays if present
            val mixedKeys = listOf("providers", "sources", "items")
            for (key in mixedKeys) {
                val arr = root.optJSONArray(key) ?: continue
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    if (obj.has("enabled") && !obj.optBoolean("enabled", true)) continue
                    val type = firstNonBlank(obj, "type", "engine", "kind").lowercase()
                    val url = firstNonBlank(obj, "url", "portalUrl", "portal_url", "baseUrl", "base_url", "manifestUrl", "host")
                    val mac = firstNonBlank(obj, "mac", "macAddress", "mac_address")
                    val deviceId = firstNonBlank(obj, "deviceId", "device_id", "did", "uid")
                    val deviceId2 = firstNonBlank(obj, "deviceId2", "device_id2", "did2")
                    val serial = firstNonBlank(obj, "serial", "serialNumber", "serial_number", "sn")
                    val user = firstNonBlank(obj, "username", "user")
                    val pass = firstNonBlank(obj, "password", "pass")
                    val name = firstNonBlank(obj, "name", "label", "title")

                    when {
                        type.contains("stalker") || (mac.isNotBlank() && url.isNotBlank()) -> {
                            stalkerList.add(
                                StalkerPortalConfig(
                                    id = "gist_m_stalker_${stalkerList.size}_${url.hashCode()}",
                                    name = name.ifBlank { "Stalker ${stalkerList.size + 1}" },
                                    portalUrl = normalizeBaseUrl(url),
                                    macAddress = mac.trim().uppercase(),
                                    deviceId = deviceId.trim(),
                                    deviceId2 = deviceId2.trim(),
                                    serialNumber = serial.trim(),
                                    fromGist = true
                                )
                            )
                        }
                        type.contains("xtream") || (user.isNotBlank() && pass.isNotBlank() && url.isNotBlank()) -> {
                            xtreamList.add(
                                XtreamAccountConfig(
                                    id = "gist_m_xtream_${xtreamList.size}_${url.hashCode()}",
                                    name = name.ifBlank { "Xtream ${xtreamList.size + 1}" },
                                    baseUrl = normalizeBaseUrl(url),
                                    username = user,
                                    password = pass,
                                    fromGist = true
                                )
                            )
                        }
                        type.contains("stremio") || url.contains("manifest.json") -> {
                            if (url.startsWith("http")) {
                                stremioList.add(
                                    StremioAddonConfig(
                                        id = "gist_m_stremio_${stremioList.size}_${url.hashCode()}",
                                        name = name.ifBlank { deriveAddonName(url, stremioList.size + 1) },
                                        manifestUrl = url.trim(),
                                        fromGist = true
                                    )
                                )
                            }
                        }
                        type.contains("cloud") && url.startsWith("http") -> cloudUrls.add(url.trim())
                    }
                }
            }

            GistProviderBundle(
                gistUrl = gistUrl,
                xtreamAccounts = xtreamList.distinctBy { "${it.baseUrl}|${it.username}" },
                stalkerPortals = stalkerList.distinctBy { "${it.portalUrl}|${it.macAddress}" },
                stremioAddons = stremioList.distinctBy { it.manifestUrl },
                directCloudUrls = cloudUrls.distinct()
            )
        }.getOrElse { err ->
            GistProviderBundle(
                gistUrl = gistUrl,
                error = "Invalid JSON format: ${err.message}"
            )
        }
    }

    private fun firstNonBlank(obj: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val v = obj.optString(k, "").trim()
            if (v.isNotBlank() && !v.equals("null", ignoreCase = true)) return v
        }
        return ""
    }

    private fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    private fun deriveAddonName(url: String, index: Int): String {
        val host = runCatching {
            url.removePrefix("https://").removePrefix("http://").substringBefore("/").substringBefore(":")
        }.getOrDefault("")
        return if (host.isNotBlank()) "Stremio • $host" else "Stremio Addon $index"
    }
}
