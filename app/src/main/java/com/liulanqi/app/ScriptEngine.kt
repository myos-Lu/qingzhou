package com.liulanqi.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object ScriptEngine {

private const val PREFS_NAME = "scripts"
private const val KEY_SCRIPTS = "script_list"

fun getScriptList(context: Context): List<ScriptInfo> {
val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
val json = prefs.getString(KEY_SCRIPTS, null) ?: return emptyList()
val list = mutableListOf<ScriptInfo>()
try {
val arr = JSONArray(json)
for (i in 0 until arr.length()) {
val obj = arr.getJSONObject(i)
val matchesArr = obj.getJSONArray("matches")
val matches = mutableListOf<String>()
for (j in 0 until matchesArr.length()) {
matches.add(matchesArr.getString(j))
}
list.add(
ScriptInfo(
id = obj.getString("id"),
name = obj.getString("name"),
version = obj.getString("version"),
namespace = obj.optString("namespace", ""),
matches = matches,
grants = obj.getString("grants").split(",").filter { it.isNotEmpty() },
code = obj.getString("code"),
enabled = obj.getBoolean("enabled")
)
)
}
} catch (_: Exception) {}
return list
}

fun saveScript(context: Context, script: ScriptInfo) {
val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
val list = getScriptList(context).toMutableList()
val existing = list.indexOfFirst { it.id == script.id }
if (existing >= 0) {
list[existing] = script
} else {
list.add(script)
}
saveScriptList(prefs, list)
}

fun setScriptEnabled(context: Context, scriptId: String, enabled: Boolean) {
val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
val list = getScriptList(context).toMutableList()
val index = list.indexOfFirst { it.id == scriptId }
if (index >= 0) {
list[index] = list[index].copy(enabled = enabled)
saveScriptList(prefs, list)
}
}

fun deleteScript(context: Context, scriptId: String) {
val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
val list = getScriptList(context).toMutableList()
list.removeAll { it.id == scriptId }
saveScriptList(prefs, list)
}

fun parseMetadata(code: String): ScriptMetadata {
val name = StringBuilder()
val namespace = StringBuilder()
val version = StringBuilder()
val matches = mutableListOf<String>()
val grants = mutableListOf<String>()

val lines = code.lines()
var inHeader = false
for (line in lines) {
val trimmed = line.trim()
if (trimmed == "// ==UserScript==") {
inHeader = true
continue
}
if (trimmed == "// ==/UserScript==") {
break
}
if (!inHeader) continue

if (trimmed.startsWith("// @name")) {
name.append(trimmed.substringAfter("// @name").trim())
} else if (trimmed.startsWith("// @namespace")) {
namespace.append(trimmed.substringAfter("// @namespace").trim())
} else if (trimmed.startsWith("// @version")) {
version.append(trimmed.substringAfter("// @version").trim())
} else if (trimmed.startsWith("// @match")) {
matches.add(trimmed.substringAfter("// @match").trim())
} else if (trimmed.startsWith("// @grant")) {
grants.add(trimmed.substringAfter("// @grant").trim())
}
}

return ScriptMetadata(
name = name.toString().ifEmpty { "未命名脚本" },
namespace = namespace.toString().ifEmpty { "http://tampermonkey.net/" },
version = version.toString().ifEmpty { "1.0.0" },
matches = matches.ifEmpty { listOf("*://*/*") },
grants = grants.ifEmpty { listOf("none") }
)
}

fun scanCode(code: String): List<CodeWarning> {
val warnings = mutableListOf<CodeWarning>()
val suspicious = listOf("eval(", "atob(", "Function(", "setTimeout(", "setInterval(")
val lines = code.lines()
for (i in lines.indices) {
for (pattern in suspicious) {
if (lines[i].contains(pattern)) {
warnings.add(CodeWarning(i + 1, pattern, lines[i].trim()))
break
}
}
}
return warnings
}

fun installScript(context: Context, code: String): ScriptInfo {
val meta = parseMetadata(code)
val id = UUID.randomUUID().toString()
val script = ScriptInfo(
id = id,
name = meta.name,
version = meta.version,
namespace = meta.namespace,
matches = meta.matches,
grants = meta.grants,
code = code,
enabled = true
)
saveScript(context, script)
return script
}

fun getStorage(context: Context, scriptId: String, key: String): String {
return context.getSharedPreferences("${PREFS_NAME}_${scriptId}", Context.MODE_PRIVATE)
.getString(key, "") ?: ""
}

fun setStorage(context: Context, scriptId: String, key: String, value: String) {
context.getSharedPreferences("${PREFS_NAME}_${scriptId}", Context.MODE_PRIVATE)
.edit().putString(key, value).apply()
}

private fun saveScriptList(prefs: SharedPreferences, list: List<ScriptInfo>) {
val arr = JSONArray()
for (script in list) {
val obj = JSONObject()
obj.put("id", script.id)
obj.put("name", script.name)
obj.put("version", script.version)
obj.put("namespace", script.namespace)
obj.put("matches", JSONArray(script.matches))
obj.put("grants", script.grants.joinToString(","))
obj.put("code", script.code)
obj.put("enabled", script.enabled)
arr.put(obj)
}
prefs.edit().putString(KEY_SCRIPTS, arr.toString()).apply()
}
}

data class ScriptInfo(
val id: String,
val name: String,
val version: String,
val namespace: String,
val matches: List<String>,
val grants: List<String>,
val code: String,
var enabled: Boolean
)

data class ScriptMetadata(
val name: String,
val namespace: String,
val version: String,
val matches: List<String>,
val grants: List<String>
)

data class CodeWarning(
val line: Int,
val type: String,
val content: String
)