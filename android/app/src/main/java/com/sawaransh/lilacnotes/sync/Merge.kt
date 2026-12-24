package com.sawaransh.lilacnotes.sync

import org.json.JSONArray
import org.json.JSONObject

// The same rules run on Mac. Match edits against the last common text, never the device clock.
internal data class Alternative(val title: String, val body: String) {
    fun json(): JSONObject = JSONObject().put("title", title).put("body", body)
}
internal fun JSONObject.textVersion() = Alternative(getString("title"), getString("body"))
internal fun JSONArray.alternatives() = (0 until length()).map { getJSONObject(it).textVersion() }
internal fun List<Alternative>.encode() = JSONArray().also { out -> forEach { out.put(it.json()) } }
private fun JSONObject.options() = optJSONArray("reviews")?.alternatives().orEmpty()

private data class Edit(val from: Int, val end: Int, val rows: List<String>)
private fun edit(a: List<String>, b: List<String>): Edit {
    var start = 0
    var tail = 0
    val limit = minOf(a.size, b.size)
    while (start < limit && a[start] == b[start]) start++
    while (tail < limit-start && a[a.lastIndex-tail] == b[b.lastIndex-tail]) tail++
    return Edit(start, a.size-tail, b.subList(start,b.size-tail))
}

internal fun mergeLines(base: String, local: String, remote: String): String? {
    val a = base.replace("\r\n", "\n").split('\n')
    val l = local.replace("\r\n", "\n").split('\n')
    val r = remote.replace("\r\n", "\n").split('\n')
    if (l.size == a.size && r.size == a.size) {
        return a.indices.map { i ->
            when {
                l[i] == a[i] || l[i] == r[i] -> r[i]
                r[i] == a[i] -> l[i]
                else -> return null
            }
        }.joinToString("\n")
    }
    val (first,second) = listOf(edit(a,l),edit(a,r)).sortedBy { it.from }
    if (first.from == second.from) {
        // Pure insertions at the exact same boundary (e.g. both devices append new list items).
        if (first.from == first.end && second.from == second.end) {
            val combined = if (first.rows == second.rows) first.rows else first.rows + second.rows
            return (a.take(first.from) + combined + a.drop(first.from)).joinToString("\n")
        }
        return null
    }
    if (first.end > second.from) return null
    return (a.take(first.from) + first.rows + a.subList(first.end,second.from) +
        second.rows + a.drop(second.end)).joinToString("\n")
}

internal fun reconcile(old: JSONObject, row: JSONObject, base: JSONObject?): JSONObject {
    val stale = old.getInt("rev") != row.getInt("rev")
    val oldMod = old.optLong("modified").takeIf { it > 0L } ?: old.optLong("created")
    val incMod = row.optLong("modified").takeIf { it > 0L } ?: row.optLong("created")
    val incomingNewer = incMod > oldMod || (incMod == oldMod && row.optString("body") > old.optString("body"))

    if (row.getBoolean("deleted")) {
        return if (stale && !incomingNewer) old else JSONObject(row.toString()).put("reviews", JSONArray())
    }
    if (old.getBoolean("deleted")) {
        return if (stale && !incomingNewer) old else JSONObject(row.toString()).put("reviews", JSONArray())
    }
    if (!stale) {
        return JSONObject(row.toString()).put("reviews", JSONArray())
    }
    val result = JSONObject(old.toString())
    for (key in listOf("title","body","pinned","rank")) {
        val before = base?.opt(key)
        val incoming = row.opt(key) ?: continue
        val current = old.opt(key)
        if (incoming == current || incoming == before) continue
        if (current == before) {
            result.put(key, incoming)
            continue
        }
        if (key == "body" && before is String) {
            val merged = mergeLines(before, incoming as String, current as String)
            if (merged != null) {
                result.put(key, merged)
                continue
            }
        }
        // True same-line / same-field concurrent edit: pick the newer edit seamlessly.
        if (incomingNewer) result.put(key, incoming)
    }
    return result.put("reviews", JSONArray())
        .put("modified", maxOf(oldMod, incMod))
}

internal fun sameContent(a: JSONObject, b: JSONObject): Boolean {
    if (a.getBoolean("deleted") || b.getBoolean("deleted")) return a.getBoolean("deleted") == b.getBoolean("deleted")
    return a.optLong("rank") == b.optLong("rank") && a.options() == b.options() &&
        listOf("title","body","pinned","created").all { a.get(it) == b.get(it) }
}

internal fun noteFingerprint(title: String, body: String, created: Long): Triple<String, String, Long>? {
    val t = title.trim()
    val b = body.replace("\r\n", "\n").trim()
    if (t.isEmpty() && b.isEmpty()) return null
    return Triple(t, b, created)
}

internal fun mergeChanges(notes: JSONArray, changes: JSONArray): Boolean {
    val indices = (0 until notes.length()).associateBy { notes.getJSONObject(it).getString("id") }.toMutableMap()
    require(indices.size == notes.length())
    // Index active remote notes by content fingerprint to prevent duplicates on re-pair or provider switch.
    val byFingerprint = mutableMapOf<Triple<String, String, Long>, String>()
    for (i in 0 until notes.length()) {
        val n = notes.getJSONObject(i)
        if (!n.optBoolean("deleted")) {
            noteFingerprint(n.optString("title"), n.optString("body"), n.optLong("created"))?.let { fp ->
                byFingerprint.putIfAbsent(fp, n.getString("id"))
            }
        }
    }
    var changed = false
    for (i in 0 until changes.length()) {
        val row = JSONObject(changes.getJSONObject(i).toString())
        val id = row.getString("id")
        val index = indices[id]
        if (index == null && !row.optBoolean("deleted")) {
            val fp = noteFingerprint(row.optString("title"), row.optString("body"), row.optLong("created"))
            if (fp != null && byFingerprint.containsKey(fp)) continue
        }
        val old = index?.let { notes.getJSONObject(it) }
        val rev = old?.getInt("rev") ?: 0
        row.remove("op")
        val base = row.remove("base") as? JSONObject
        val resolved = if (old == null) row.put("reviews", JSONArray()) else reconcile(old,row,base)
        if (old != null && sameContent(old,resolved)) continue
        val next = if (resolved.getBoolean("deleted")) JSONObject().put("id",id).put("deleted",true).put("modified", resolved.optLong("modified")) else resolved
        next.put("rev", rev + 1)
        indices[id] = index ?: notes.length()
        notes.put(index ?: notes.length(),next)
        changed = true
    }
    return changed
}
