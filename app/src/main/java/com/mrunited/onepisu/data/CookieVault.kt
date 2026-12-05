package com.mrunited.onepisu.data

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import com.mrunited.onepisu.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import kotlin.coroutines.resume

class CookieVault(private val context: Context) {

    private val stateFile = File(context.filesDir, "onepisu_state.json")

    private val commonAuthOrigins = listOf(
        "https://accounts.google.com",
        "https://www.google.com",
        "https://myaccount.google.com",
        "https://mail.google.com",
        "https://m.facebook.com",
        "https://www.facebook.com"
    )

    fun loadState(): AppState {
        if (!stateFile.exists()) {
            val initial = DefaultCatalog.createInitialState()
            saveState(initial)
            return initial
        }
        return try {
            val root = JSONObject(stateFile.readText())
            parseStateJson(root)
        } catch (e: Exception) {
            DefaultCatalog.createInitialState()
        }
    }

    fun saveState(state: AppState) {
        val json = serializeStateJson(state)
        stateFile.writeText(json.toString(2))
    }

    fun exportSyncJson(state: AppState): String = serializeStateJson(state).toString(2)

    fun importSyncJson(rawJson: String, current: AppState): AppState {
        val imported = parseStateJson(JSONObject(rawJson))
        val mergedServices = (current.services + imported.services).distinctBy { it.id }

        val currentById = current.accounts.associateBy { it.id }.toMutableMap()
        for (acc in imported.accounts) {
            val existing = currentById[acc.id]
            if (existing == null) {
                currentById[acc.id] = acc
            } else {
                val mergedCookies = mergeCookieLists(existing.cookies, acc.cookies)
                val mergedOrigins = (existing.visitedOrigins + acc.visitedOrigins).distinct()
                currentById[acc.id] = existing.copy(
                    isFavorite = existing.isFavorite || acc.isFavorite,
                    cookies = mergedCookies,
                    visitedOrigins = mergedOrigins
                )
            }
        }
        val next = current.copy(
            services = mergedServices,
            accounts = currentById.values.toList()
        )
        saveState(next)
        return next
    }

    fun exportAccountCookiesJson(account: AccountSlot): String {
        val arr = JSONArray()
        for (c in account.cookies) {
            arr.put(JSONObject().apply {
                put("url", c.url)
                put("domain", c.domain)
                put("name", c.name)
                put("value", c.value)
                put("path", c.path)
            })
        }
        return arr.toString(2)
    }

    fun parseImportedCookies(raw: String, fallbackUrl: String): List<CookieEntry> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val list = mutableListOf<CookieEntry>()

        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            val arr = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                JSONObject(trimmed).optJSONArray("cookies") ?: JSONArray()
            }
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name")
                val value = obj.optString("value")
                if (name.isBlank()) continue
                val domain = obj.optString("domain").ifBlank { extractHost(fallbackUrl) }
                val cleanHost = domain.trimStart('.')
                val url = obj.optString("url").ifBlank { "https://$cleanHost" }
                val path = obj.optString("path", "/")
                list.add(CookieEntry(url = url, domain = domain, name = name, value = value, path = path))
            }
        } else {
            trimmed.lines().forEach { line ->
                val l = line.trim()
                if (l.isNotEmpty() && !l.startsWith("#")) {
                    val parts = l.split("\t")
                    if (parts.size >= 7) {
                        val domain = parts[0].trim()
                        val path = parts[2].trim().ifBlank { "/" }
                        val name = parts[5].trim()
                        val value = parts[6].trim()
                        if (name.isNotEmpty()) {
                            val cleanHost = domain.trimStart('.')
                            list.add(
                                CookieEntry(
                                    url = "https://$cleanHost",
                                    domain = domain,
                                    name = name,
                                    value = value,
                                    path = path
                                )
                            )
                        }
                    }
                }
            }
        }
        return list
    }

    fun mergeCookieLists(oldList: List<CookieEntry>, newList: List<CookieEntry>): List<CookieEntry> {
        val map = LinkedHashMap<String, CookieEntry>()
        for (c in oldList) map["${c.domain}|${c.name}"] = c
        for (c in newList) map["${c.domain}|${c.name}"] = c
        return map.values.toList()
    }

    suspend fun snapshotActiveCookiesToAccount(accountId: String, extraOrigins: Collection<String>) {
        val state = loadState()
        val target = state.accounts.find { it.id == accountId } ?: return
        val svc = state.services.find { it.id == target.serviceId }

        val origins = LinkedHashSet<String>().apply {
            svc?.url?.let { add(normalizeOrigin(it)) }
            target.visitedOrigins.forEach { add(normalizeOrigin(it)) }
            extraOrigins.forEach { add(normalizeOrigin(it)) }
            commonAuthOrigins.forEach { add(it) }
        }

        val captured = withContext(Dispatchers.Main) {
            val cm = CookieManager.getInstance()
            cm.flush()
            val out = mutableListOf<CookieEntry>()
            val seen = HashSet<String>()
            for (origin in origins) {
                val raw = cm.getCookie(origin) ?: continue
                val host = extractHost(origin)
                raw.split(";").forEach { pair ->
                    val idx = pair.indexOf('=')
                    if (idx > 0) {
                        val name = pair.substring(0, idx).trim()
                        val value = pair.substring(idx + 1).trim()
                        val key = "$host|$name"
                        if (name.isNotEmpty() && seen.add(key)) {
                            out.add(CookieEntry(url = origin, domain = host, name = name, value = value, path = "/"))
                        }
                    }
                }
            }
            out
        }

        val merged = mergeCookieLists(target.cookies, captured)
        val updatedAccounts = state.accounts.map {
            if (it.id == accountId) {
                it.copy(cookies = merged, visitedOrigins = origins.toList().takeLast(30))
            } else it
        }
        saveState(state.copy(accounts = updatedAccounts))
    }

    suspend fun prepareWebViewForAccount(targetAccountId: String, extraOriginsBeforeSwitch: Collection<String>) {
        val state = loadState()
        val previousId = state.activeAccountId
        if (previousId != null && previousId != targetAccountId) {
            snapshotActiveCookiesToAccount(previousId, extraOriginsBeforeSwitch)
        }

        val freshState = loadState()
        val targetAccount = freshState.accounts.find { it.id == targetAccountId } ?: return

        if (previousId != targetAccountId) {
            clearWebViewSession()
            injectCookies(targetAccount.cookies)
            saveState(freshState.copy(activeAccountId = targetAccountId))
        }
    }

    suspend fun clearWebViewSession() {
        withContext(Dispatchers.Main) {
            val cm = CookieManager.getInstance()
            suspendCancellableCoroutine<Unit> { cont ->
                cm.removeAllCookies {
                    cm.flush()
                    if (cont.isActive) cont.resume(Unit)
                }
            }
            WebStorage.getInstance().deleteAllData()
        }
    }

    private suspend fun injectCookies(cookies: List<CookieEntry>) {
        if (cookies.isEmpty()) return
        withContext(Dispatchers.Main) {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            for (c in cookies) {
                val cleanHost = c.domain.trimStart('.').ifBlank { extractHost(c.url) }
                val targetUrl = "https://$cleanHost"
                val domainAttr = if (c.domain.startsWith(".")) "; Domain=${c.domain}" else ""
                val cookieStr = "${c.name}=${c.value}; Path=${c.path.ifBlank { "/" }}$domainAttr"
                cm.setCookie(targetUrl, cookieStr)
            }
            cm.flush()
        }
    }

    fun normalizeOrigin(url: String): String {
        return try {
            val u = URI(url)
            val scheme = u.scheme ?: "https"
            val host = u.host ?: return url
            val port = if (u.port > 0) ":${u.port}" else ""
            "$scheme://$host$port"
        } catch (e: Exception) {
            url
        }
    }

    fun extractHost(url: String): String {
        return try {
            URI(url).host ?: url.removePrefix("https://").removePrefix("http://").substringBefore("/")
        } catch (e: Exception) {
            url
        }
    }

    private fun serializeStateJson(state: AppState): JSONObject {
        val root = JSONObject()
        root.put("activeAccountId", state.activeAccountId ?: JSONObject.NULL)

        val svcArr = JSONArray()
        for (s in state.services) {
            svcArr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("url", s.url)
                put("category", s.category.name)
                put("badgeColorHex", s.badgeColorHex)
                put("isCustom", s.isCustom)
            })
        }
        root.put("services", svcArr)

        val accArr = JSONArray()
        for (a in state.accounts) {
            accArr.put(JSONObject().apply {
                put("id", a.id)
                put("serviceId", a.serviceId)
                put("label", a.label)
                put("isFavorite", a.isFavorite)
                put("visitedOrigins", JSONArray(a.visitedOrigins))
                val cArr = JSONArray()
                for (c in a.cookies) {
                    cArr.put(JSONObject().apply {
                        put("url", c.url)
                        put("domain", c.domain)
                        put("name", c.name)
                        put("value", c.value)
                        put("path", c.path)
                    })
                }
                put("cookies", cArr)
            })
        }
        root.put("accounts", accArr)
        return root
    }

    private fun parseStateJson(root: JSONObject): AppState {
        val activeId = if (root.isNull("activeAccountId")) null else root.optString("activeAccountId", "").ifBlank { null }

        val services = mutableListOf<ServiceDef>()
        val svcArr = root.optJSONArray("services") ?: JSONArray()
        for (i in 0 until svcArr.length()) {
            val o = svcArr.optJSONObject(i) ?: continue
            val cat = try { ServiceCategory.valueOf(o.optString("category", "AI")) } catch (_: Exception) { ServiceCategory.AI }
            services.add(
                ServiceDef(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    url = o.getString("url"),
                    category = cat,
                    badgeColorHex = o.optLong("badgeColorHex", 0xFF3B82F6),
                    isCustom = o.optBoolean("isCustom", false)
                )
            )
        }
        val finalServices = if (services.isEmpty()) DefaultCatalog.defaultServices else {
            (services + DefaultCatalog.defaultServices).distinctBy { it.id }
        }

        val accounts = mutableListOf<AccountSlot>()
        val accArr = root.optJSONArray("accounts") ?: JSONArray()
        for (i in 0 until accArr.length()) {
            val o = accArr.optJSONObject(i) ?: continue
            val origins = mutableListOf<String>()
            val oArr = o.optJSONArray("visitedOrigins") ?: JSONArray()
            for (j in 0 until oArr.length()) origins.add(oArr.optString(j))

            val cookies = mutableListOf<CookieEntry>()
            val cArr = o.optJSONArray("cookies") ?: JSONArray()
            for (j in 0 until cArr.length()) {
                val co = cArr.optJSONObject(j) ?: continue
                cookies.add(
                    CookieEntry(
                        url = co.optString("url"),
                        domain = co.optString("domain"),
                        name = co.optString("name"),
                        value = co.optString("value"),
                        path = co.optString("path", "/")
                    )
                )
            }
            accounts.add(
                AccountSlot(
                    id = o.getString("id"),
                    serviceId = o.getString("serviceId"),
                    label = o.getString("label"),
                    isFavorite = o.optBoolean("isFavorite", false),
                    cookies = cookies,
                    visitedOrigins = origins
                )
            )
        }
        return AppState(finalServices, accounts, activeId)
    }
}
