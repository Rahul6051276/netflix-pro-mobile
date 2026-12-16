package com.example.data.remote

import com.example.data.model.GistProviderBundle
import com.example.data.model.StalkerPortalConfig
import com.example.data.model.StremioAddonConfig
import com.example.data.model.XtreamAccountConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Universal / Any-Format Gist Provider Parser.
 * Recursively extracts Xtream IPTV accounts, Stalker Portals (with MAC + Device ID / Serial),
 * and Stremio Addons from ANY JSON structure (top-level object, array, list of maps, nested blocks,
 * plain string URLs, query-string Xtream links, or varied key names).
 */
class GistSourceClient(
    private val httpClient: OkHttpClient = NetworkClients.withTimeouts(connectSeconds = 8, readSeconds = 10)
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
        val trimmed = raw.trim().removePrefix("\uFEFF")
        if (trimmed.isBlank()) {
            return GistProviderBundle(gistUrl = gistUrl, error = "Empty response from Gist")
        }

        val xtreamList = mutableListOf<XtreamAccountConfig>()
        val stalkerList = mutableListOf<StalkerPortalConfig>()
        val stremioList = mutableListOf<StremioAddonConfig>()
        val cloudUrls = mutableListOf<String>()

        val parsedAsJson = runCatching {
            val rootNode: Any = when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> JSONObject(trimmed)
                else -> error("Not JSON")
            }
            walkJsonNode(
                node = rootNode,
                parentHint = "",
                depth = 0,
                xtreamOut = xtreamList,
                stalkerOut = stalkerList,
                stremioOut = stremioList,
                cloudOut = cloudUrls
            )
            true
        }.getOrDefault(false)

        if (!parsedAsJson) {
            // Fallback: extract plain line-based URLs (Stremio manifests or Xtream get.php links)
            trimmed.lineSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .forEach { line ->
                    parseStringCandidate(
                        rawValue = line,
                        parentHint = "",
                        xtreamOut = xtreamList,
                        stremioOut = stremioList,
                        cloudOut = cloudUrls
                    )
                }
            if (xtreamList.isEmpty() && stalkerList.isEmpty() && stremioList.isEmpty() && cloudUrls.isEmpty()) {
                return GistProviderBundle(
                    gistUrl = gistUrl,
                    error = "Unsupported Gist format (no Xtream, Stalker, or Stremio entries found)"
                )
            }
        }

        return GistProviderBundle(
            gistUrl = gistUrl,
            xtreamAccounts = xtreamList.distinctBy { "${it.baseUrl.lowercase()}|${it.username}" },
            stalkerPortals = stalkerList.distinctBy { "${it.portalUrl.lowercase()}|${it.macAddress}|${it.deviceId}" },
            stremioAddons = stremioList.distinctBy { it.manifestUrl.lowercase().trimEnd('/') },
            directCloudUrls = cloudUrls.distinct()
        )
    }

    private fun walkJsonNode(
        node: Any?,
        parentHint: String,
        depth: Int,
        xtreamOut: MutableList<XtreamAccountConfig>,
        stalkerOut: MutableList<StalkerPortalConfig>,
        stremioOut: MutableList<StremioAddonConfig>,
        cloudOut: MutableList<String>
    ) {
        if (node == null || node == JSONObject.NULL || depth > 8) return

        when (node) {
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    walkJsonNode(
                        node = node.opt(i),
                        parentHint = parentHint,
                        depth = depth + 1,
                        xtreamOut = xtreamOut,
                        stalkerOut = stalkerOut,
                        stremioOut = stremioOut,
                        cloudOut = cloudOut
                    )
                }
            }

            is String -> {
                parseStringCandidate(node, parentHint, xtreamOut, stremioOut, cloudOut)
            }

            is JSONObject -> {
                if (isExplicitlyDisabled(node)) return

                val consumedAsProvider = tryExtractProviderObject(
                    obj = node,
                    parentHint = parentHint,
                    xtreamOut = xtreamOut,
                    stalkerOut = stalkerOut,
                    stremioOut = stremioOut,
                    cloudOut = cloudOut
                )

                // Always recurse into nested objects/arrays (handles wrapper blocks, grouped maps,
                // e.g. {"providers": {...}}, {"data": {"xtream": [...]}}, {"serverA": {...}}, etc.)
                if (!consumedAsProvider) {
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val child = node.opt(key)
                        if (child is JSONObject || child is JSONArray || child is String) {
                            val nextHint = key.lowercase()
                            walkJsonNode(
                                node = child,
                                parentHint = nextHint,
                                depth = depth + 1,
                                xtreamOut = xtreamOut,
                                stalkerOut = stalkerOut,
                                stremioOut = stremioOut,
                                cloudOut = cloudOut
                            )
                        }
                    }
                }
            }
        }
    }

    private fun tryExtractProviderObject(
        obj: JSONObject,
        parentHint: String,
        xtreamOut: MutableList<XtreamAccountConfig>,
        stalkerOut: MutableList<StalkerPortalConfig>,
        stremioOut: MutableList<StremioAddonConfig>,
        cloudOut: MutableList<String>
    ): Boolean {
        val typeHint = firstNonBlank(obj, "type", "engine", "kind", "protocol", "provider_type", "source_type")
            .lowercase()
        val combinedHint = "$typeHint $parentHint"

        val name = firstNonBlank(obj, "name", "label", "title", "provider", "alias", "server_name", "id")

        // 1. Check Stalker Portal fields (Portal URL + MAC + optional Device ID / Device ID 2 / Serial)
        val mac = firstNonBlank(obj, "mac", "macAddress", "mac_address", "stb_mac", "mac_addr", "macaddress")
        val stalkerUrl = firstNonBlank(
            obj,
            "portal_url", "portalUrl", "portal", "portal_link",
            "url", "server", "server_url", "host", "dns", "domain", "base_url", "baseUrl"
        )
        val deviceId = firstNonBlank(obj, "device_id", "deviceId", "deviceid", "did", "uid", "device")
        val deviceId2 = firstNonBlank(obj, "device_id2", "deviceId2", "deviceid2", "did2")
        val serial = firstNonBlank(obj, "serial", "serial_number", "serialNumber", "sn")

        if (mac.isNotBlank() && stalkerUrl.isNotBlank()) {
            val cleanUrl = normalizeBaseUrl(stalkerUrl)
            stalkerOut.add(
                StalkerPortalConfig(
                    id = "gist_stalker_${stalkerOut.size}_${cleanUrl.hashCode()}_${mac.hashCode()}",
                    name = name.ifBlank { deriveHostLabel("Stalker", cleanUrl, stalkerOut.size + 1) },
                    portalUrl = cleanUrl,
                    macAddress = mac.trim().uppercase(),
                    deviceId = deviceId.trim(),
                    deviceId2 = deviceId2.trim(),
                    serialNumber = serial.trim(),
                    fromGist = true,
                    enabled = true
                )
            )
            return true
        }

        // 2. Check Xtream IPTV fields (URL/Host + Username + Password, or embedded query params)
        val xtreamUrl = firstNonBlank(
            obj,
            "base_url", "baseUrl", "server_url", "serverUrl", "url",
            "host", "server", "dns", "domain", "api", "portal", "m3u", "m3u_url"
        )
        val user = firstNonBlank(obj, "username", "user", "login", "u", "user_name")
        val pass = firstNonBlank(obj, "password", "pass", "pwd", "p", "pass_word")

        if (xtreamUrl.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) {
            val cleanUrl = XtreamClient.normalizeBaseUrl(xtreamUrl)
            xtreamOut.add(
                XtreamAccountConfig(
                    id = "gist_xtream_${xtreamOut.size}_${cleanUrl.hashCode()}_${user.hashCode()}",
                    name = name.ifBlank { deriveHostLabel("Xtream", cleanUrl, xtreamOut.size + 1) },
                    baseUrl = cleanUrl,
                    username = user.trim(),
                    password = pass.trim(),
                    fromGist = true,
                    enabled = true
                )
            )
            return true
        }

        // Also detect Xtream encoded inside a single URL field (e.g. get.php?username=...&password=...)
        if (xtreamUrl.contains("username=", ignoreCase = true) &&
            xtreamUrl.contains("password=", ignoreCase = true)
        ) {
            extractXtreamFromQueryUrl(xtreamUrl, name, xtreamOut)?.let { return true }
        }

        // 3. Check Stremio Addon fields (manifest_url / addon_url / transportUrl / url)
        val stremioExplicitUrl = firstNonBlank(
            obj,
            "manifest_url", "manifestUrl", "addon_url", "addonUrl",
            "transportUrl", "transport_url", "endpoint"
        )
        val genericUrl = firstNonBlank(obj, "url", "link", "href")
        val stremioHostUrl = if (combinedHint.contains("stremio") || combinedHint.contains("addon")) {
            firstNonBlank(obj, "host", "server", "server_url", "serverUrl", "base_url", "baseUrl")
        } else {
            ""
        }
        val candidateStremioUrl = stremioExplicitUrl.ifBlank { genericUrl }.ifBlank { stremioHostUrl }

        val looksLikeStremio = stremioExplicitUrl.isNotBlank() ||
            combinedHint.contains("stremio") ||
            combinedHint.contains("addon") ||
            candidateStremioUrl.contains("manifest.json", ignoreCase = true) ||
            candidateStremioUrl.startsWith("stremio://", ignoreCase = true)

        if (looksLikeStremio && candidateStremioUrl.isNotBlank()) {
            val normalizedStremio = normalizeStremioUrl(candidateStremioUrl, allowBareDomain = true)
            if (normalizedStremio != null) {
                stremioOut.add(
                    StremioAddonConfig(
                        id = "gist_stremio_${stremioOut.size}_${normalizedStremio.hashCode()}",
                        name = name.ifBlank { deriveAddonName(normalizedStremio, stremioOut.size + 1) },
                        manifestUrl = normalizedStremio,
                        fromGist = true,
                        enabled = true
                    )
                )
                return true
            }
        }

        // 4. Optional direct cloud media URL
        if (combinedHint.contains("cloud") && genericUrl.startsWith("http", ignoreCase = true)) {
            cloudOut.add(genericUrl.trim())
            return true
        }

        return false
    }

    private fun parseStringCandidate(
        rawValue: String,
        parentHint: String,
        xtreamOut: MutableList<XtreamAccountConfig>,
        stremioOut: MutableList<StremioAddonConfig>,
        cloudOut: MutableList<String>
    ) {
        val value = rawValue.trim()
        if (value.isBlank()) return

        // Xtream link with query parameters
        if (value.contains("username=", ignoreCase = true) &&
            value.contains("password=", ignoreCase = true)
        ) {
            if (extractXtreamFromQueryUrl(value, "", xtreamOut) != null) return
        }

        // Stremio addon manifest URL or stremio:// link
        val isStremioContext = parentHint.contains("stremio") || parentHint.contains("addon")
        if (isStremioContext ||
            value.contains("manifest.json", ignoreCase = true) ||
            value.startsWith("stremio://", ignoreCase = true)
        ) {
            normalizeStremioUrl(value)?.let { url ->
                stremioOut.add(
                    StremioAddonConfig(
                        id = "gist_stremio_${stremioOut.size}_${url.hashCode()}",
                        name = deriveAddonName(url, stremioOut.size + 1),
                        manifestUrl = url,
                        fromGist = true,
                        enabled = true
                    )
                )
                return
            }
        }

        if (parentHint.contains("cloud") && value.startsWith("http", ignoreCase = true)) {
            cloudOut.add(value)
        }
    }

    private fun extractXtreamFromQueryUrl(
        rawUrl: String,
        explicitName: String,
        xtreamOut: MutableList<XtreamAccountConfig>
    ): XtreamAccountConfig? {
        val normalized = normalizeBaseUrl(rawUrl)
        val parsed = normalized.toHttpUrlOrNull() ?: return null
        val user = parsed.queryParameter("username")?.trim().orEmpty()
        val pass = parsed.queryParameter("password")?.trim().orEmpty()
        if (user.isBlank() || pass.isBlank()) return null

        val portPart = if ((parsed.scheme == "http" && parsed.port == 80) ||
            (parsed.scheme == "https" && parsed.port == 443)
        ) "" else ":${parsed.port}"
        val baseUrl = "${parsed.scheme}://${parsed.host}$portPart"

        val cfg = XtreamAccountConfig(
            id = "gist_xtream_${xtreamOut.size}_${baseUrl.hashCode()}_${user.hashCode()}",
            name = explicitName.ifBlank { deriveHostLabel("Xtream", baseUrl, xtreamOut.size + 1) },
            baseUrl = baseUrl,
            username = user,
            password = pass,
            fromGist = true,
            enabled = true
        )
        xtreamOut.add(cfg)
        return cfg
    }

    private fun isExplicitlyDisabled(obj: JSONObject): Boolean {
        if (obj.has("enabled") && !obj.optBoolean("enabled", true)) return true
        if (obj.has("active") && !obj.optBoolean("active", true)) return true
        val status = obj.optString("status", "").trim().lowercase()
        return status == "disabled" || status == "inactive" || status == "off"
    }

    private fun firstNonBlank(obj: JSONObject, vararg keys: String): String {
        for (k in keys) {
            if (!obj.has(k)) continue
            val raw = obj.opt(k)
            if (raw == null || raw == JSONObject.NULL || raw is JSONObject || raw is JSONArray) continue
            val v = raw.toString().trim()
            if (v.isNotBlank() && !v.equals("null", ignoreCase = true)) return v
        }
        return ""
    }

    private fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    private fun normalizeStremioUrl(raw: String, allowBareDomain: Boolean = false): String? {
        val trimmed = raw.trim()
        val httpUrl = when {
            trimmed.startsWith("stremio://", ignoreCase = true) ->
                "https://" + trimmed.substringAfter("://")
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            allowBareDomain && trimmed.contains('.') && !trimmed.contains(' ') ->
                "https://$trimmed"
            else -> return null
        }
        return httpUrl.trimEnd('/')
    }

    private fun deriveHostLabel(prefix: String, url: String, index: Int): String {
        val host = runCatching {
            url.removePrefix("https://").removePrefix("http://").substringBefore("/").substringBefore(":")
        }.getOrDefault("")
        return if (host.isNotBlank()) "$prefix • $host" else "$prefix $index"
    }

    private fun deriveAddonName(url: String, index: Int): String =
        deriveHostLabel("Stremio", url, index)
}
