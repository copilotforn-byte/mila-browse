package com.milagrobrowser.app

import androidx.core.content.edit
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A profile-local, lightweight userscript record. WebExtension APIs are not implied. */
data class UserScript(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val matches: List<String>,
    val excludes: List<String> = emptyList(),
    val code: String,
    val enabled: Boolean = true,
    val description: String = "",
    val runAt: String = "document-end"
)

object UserScriptStore {
    private const val PREFS = "mila_userscripts"

    private fun key(profileId: String) = "scripts_$profileId"

    fun all(context: Context, profileId: String): List<UserScript> {
        val raw = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).getString(key(profileId), "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val o = array.optJSONObject(index) ?: return@mapNotNull null
                UserScript(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = o.optString("name", "Untitled script"),
                    matches = o.optJSONArray("matches").toStringList(),
                    excludes = o.optJSONArray("excludes").toStringList(),
                    code = o.optString("code"),
                    enabled = o.optBoolean("enabled", true),
                    description = o.optString("description"),
                    runAt = normalizeRunAt(o.optString("runAt", "document-end"))
                )
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, profileId: String, script: UserScript) {
        val list = all(context, profileId).toMutableList()
        val index = list.indexOfFirst { it.id == script.id }
        if (index >= 0) list[index] = script else list.add(script)
        saveAll(context, profileId, list)
    }

    fun remove(context: Context, profileId: String, id: String) {
        saveAll(context, profileId, all(context, profileId).filterNot { it.id == id })
    }

    fun clear(context: Context, profileId: String) {
        MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            remove(key(profileId)).remove("revision_$profileId")}
    }

    fun toggle(context: Context, profileId: String, id: String, enabled: Boolean) {
        all(context, profileId).firstOrNull { it.id == id }?.let { save(context, profileId, it.copy(enabled = enabled)) }
    }

    private fun saveAll(context: Context, profileId: String, scripts: List<UserScript>) {
        val array = JSONArray()
        scripts.forEach { s ->
            array.put(JSONObject().apply {
                put("id", s.id); put("name", s.name); put("matches", JSONArray(s.matches));
                put("excludes", JSONArray(s.excludes)); put("code", s.code); put("enabled", s.enabled)
                put("description", s.description); put("runAt", normalizeRunAt(s.runAt))
            })
        }
        val prefs = MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE)
        prefs.edit(commit = true) {putString(key(profileId), array.toString())
            .putLong("revision_$profileId", prefs.getLong("revision_$profileId", 0L) + 1L)}
    }

    fun revision(context: Context, profileId: String): Long =
        MilaPreferences.get(context, PREFS, Context.MODE_PRIVATE).getLong("revision_$profileId", 0L)

    fun parse(source: String): UserScript {
        val normalized = source.removePrefix("\uFEFF")
        fun values(tag: String): List<String> = Regex("(?im)^\\s*//\\s*@${Regex.escape(tag)}\\s+(.+)$")
            .findAll(normalized).map { it.groupValues[1].trim() }.filter { it.isNotBlank() }.toList()
        val name = values("name").firstOrNull().orEmpty()
        val description = values("description").firstOrNull().orEmpty()
        // @include is a common Tampermonkey alias for a URL match pattern.
        val matches = (values("match") + values("include")).distinct()
        val excludes = values("exclude")
        val runAt = normalizeRunAt(values("run-at").firstOrNull() ?: "document-idle")
        val code = normalized.replace(
            Regex("(?s)^\\s*// ==UserScript==.*?// ==/UserScript==\\s*"), ""
        ).trim()
        return UserScript(
            name = name.ifBlank { "Imported userscript" },
            matches = matches,
            excludes = excludes,
            code = code,
            description = description,
            runAt = runAt
        )
    }

    fun normalizeRunAt(value: String): String = when (value.trim().lowercase()) {
        "document-start" -> "document-start"
        "document-idle" -> "document-idle"
        else -> "document-end"
    }

    fun metadataWarnings(source: String): List<String> = buildList {
        val unsupported = listOf(
            "@require" to "External @require libraries are not loaded.",
            "@resource" to "@resource files are not loaded.",
            "@connect" to "Cross-origin @connect permissions are not implemented.",
        )
        unsupported.forEach { (tag, message) ->
            if (Regex("(?m)^\\s*//\\s*${Regex.escape(tag)}\\b").containsMatchIn(source)) add(message)
        }
        Regex("(?m)^\\s*//\\s*@run-at\\s+(.+)$").find(source.removePrefix("\uFEFF"))?.groupValues?.get(1)?.trim()?.let { runAt ->
            if (runAt !in setOf("document-start", "document-end", "document-idle")) add("@run-at $runAt is not supported; document-end will be used.")
        }
        val grants = Regex("(?m)^\\s*//\\s*@grant\\s+(.+)$").findAll(source).map { it.groupValues[1].trim() }.toList()
        val supported = setOf("none", "GM_addStyle", "GM_getValue", "GM_setValue", "GM_deleteValue", "GM_listValues", "GM_openInTab", "unsafeWindow")
        grants.flatMap { it.split(Regex("\\s+")) }.filter { it !in supported }.distinct().forEach { add("$it is not supported by Mila Browse.") }
    }

    fun validMatch(pattern: String): Boolean {
        val value = pattern.trim()
        if (value == "<all_urls>") return true
        // Tampermonkey/Greasemonkey @include can also be slash-delimited regex.
        if (value.length in 3..1024 && value.startsWith('/') && value.lastIndexOf('/') > 0) {
            val body = value.substring(1, value.lastIndexOf('/'))
            return runCatching { Regex(body, RegexOption.IGNORE_CASE) }.isSuccess
        }
        val matchPattern = Regex("^(\\*|[A-Za-z][A-Za-z0-9+.*-]*)://(\\*|\\*\\.[A-Za-z0-9.-]+|[A-Za-z0-9.-]+)(:[0-9]+)?(/.*)?$")
        if (matchPattern.matches(value)) return true
        // Legacy @include patterns may be URL-wide globs without a scheme.
        return !value.contains("://") && value.length <= 1024 &&
            value.contains('*') && Regex("^[A-Za-z0-9*._:/?&=#%+~-]+$").matches(value)
    }

    fun matchesUrl(pattern: String, url: String): Boolean = runCatching {
        Regex(wildcardRegex(pattern), RegexOption.IGNORE_CASE).containsMatchIn(url)
    }.getOrDefault(false)

    fun originRules(patterns: List<String>): Set<String> = buildSet {
        patterns.filter(::validMatch).forEach { pattern ->
            if (pattern == "<all_urls>" || !pattern.contains("://") ||
                pattern.substringBefore("://").contains('*') ||
                (pattern.startsWith('/') && pattern.lastIndexOf('/') > 0)) {
                add("*")
            } else {
                val scheme = pattern.substringBefore("://")
                val authority = pattern.substringAfter("://").substringBefore('/')
                val port = authority.substringAfterLast(':', "").takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                val host = if (port != null) authority.substringBeforeLast(':') else authority
                if (host == "*") {
                    add("*")
                } else {
                    val hosts = if (host.startsWith("*.")) listOf(host.removePrefix("*."), host) else listOf(host)
                    val portSuffix = port?.let { ":$it" } ?: ""
                    hosts.forEach { allowedHost ->
                        if (scheme == "*" || scheme == "http") add("http://$allowedHost$portSuffix")
                        if (scheme == "*" || scheme == "https") add("https://$allowedHost$portSuffix")
                    }
                }
            }
        }
    }

    fun documentStartWrapper(script: UserScript): String {
        val include = JSONArray().apply { script.matches.forEach { put(wildcardRegex(it)) } }
        val exclude = JSONArray().apply { script.excludes.forEach { put(wildcardRegex(it)) } }
        val scriptId = JSONObject.quote(script.id)
        val scriptName = JSONObject.quote(script.name)
        val grantHelpers = """
            const __milaStore='__mila_gm_${script.id}_';
            const GM_addStyle=(css)=>{const s=document.createElement('style');s.textContent=String(css);const attach=()=>{const target=document.head||document.documentElement;if(target)target.appendChild(s);else document.addEventListener('readystatechange',attach,{once:true});};attach();return s;};
            const GM_getValue=(k,d)=>{try{const v=localStorage.getItem(__milaStore+k);return v===null?d:JSON.parse(v)}catch(e){return d}};
            const GM_setValue=(k,v)=>{try{localStorage.setItem(__milaStore+k,JSON.stringify(v))}catch(e){}};
            const GM_deleteValue=(k)=>{try{localStorage.removeItem(__milaStore+k)}catch(e){}};
            const GM_listValues=()=>{try{return Object.keys(localStorage).filter(k=>k.startsWith(__milaStore)).map(k=>k.slice(__milaStore.length))}catch(e){return []}};
            const GM_openInTab=(url)=>window.open(url,'_blank');
            const unsafeWindow=window;
            const GM_info={script:{name:$scriptName,version:'',namespace:''},scriptHandler:'Mila Browse'};
        """.trimIndent()
        return """
            (function(){
              const __milaId=$scriptId;
              const __milaName=$scriptName;
              const __milaState=window.__milaUserScripts||(window.__milaUserScripts={});
              try {
                const u=String(location.href);
                const inc=$include;
                const exc=$exclude;
                const test=(list)=>list.some(p=>{try{return new RegExp(p,'i').test(u)}catch(e){return false}});
                if(!test(inc)||test(exc)){__milaState[__milaId]={status:'not-matched',url:u};return;}
                try {
                  (function(){
$grantHelpers
${script.code}
                  }).call(window);
                  __milaState[__milaId]={status:'ok',name:__milaName,url:u};
                } catch(e) {
                  __milaState[__milaId]={status:'error',name:__milaName,url:u,error:String(e&&e.stack||e)};
                  console.error('Mila userscript failed: '+__milaName,e);
                }
              } catch(e) {
                console.error('Mila userscript wrapper failed: '+__milaName,e);
              }
            })();
        """.trimIndent()
    }

    private fun wildcardRegex(pattern: String): String {
        if (pattern == "<all_urls>") return "^https?://.*$"
        val trimmed = pattern.trim()
        if (trimmed.startsWith('/') && trimmed.lastIndexOf('/') > 0) {
            return trimmed.substring(1, trimmed.lastIndexOf('/'))
        }
        fun glob(value: String): String = buildString {
            value.forEach { c ->
                when (c) {
                    '*' -> append(".*")
                    else -> {
                        if (c in "\\^$.*+?()[]{}|") append('\\')
                        append(c)
                    }
                }
            }
        }
        val scheme = trimmed.substringBefore("://", "https")
        if (!trimmed.contains("://")) return "^${glob(trimmed)}$"
        val authorityAndPath = trimmed.substringAfter("://", trimmed)
        val authority = authorityAndPath.substringBefore('/')
        val path = if ('/' in authorityAndPath) "/${authorityAndPath.substringAfter('/')}" else "/*"
        val port = authority.substringAfterLast(':', "").takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
        val host = if (port != null) authority.substringBeforeLast(':') else authority
        val hostRegex = when {
            host == "*" -> "[^/:]+"
            host.startsWith("*.") -> "(?:[^./:]+\\.)*" + glob(host.removePrefix("*."))
            else -> glob(host)
        }
        val schemeRegex = if (scheme == "*") "https?://" else glob(scheme) + "://"
        val portRegex = port?.let { ":$it" } ?: ""
        return "^$schemeRegex$hostRegex$portRegex${glob(path)}$"
    }

    private fun JSONArray?.toStringList(): List<String> =
        this?.let { (0 until it.length()).mapNotNull { i -> it.optString(i).takeIf(String::isNotBlank) } } ?: emptyList()
}
