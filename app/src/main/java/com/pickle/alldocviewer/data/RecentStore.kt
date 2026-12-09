package com.pickle.alldocviewer.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class RecentItem(
    val uri: String,
    val name: String,
    val size: Long,
    val openedAt: Long,
    val label: String
)

/** Persists the last opened documents in SharedPreferences as JSON. */
class RecentStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(): List<RecentItem> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    val uri = o.optString("uri", "")
                    if (uri.isBlank()) continue
                    add(
                        RecentItem(
                            uri = uri,
                            name = o.optString("name", "문서"),
                            size = o.optLong("size", 0L),
                            openedAt = o.optLong("openedAt", 0L),
                            label = o.optString("label", "")
                        )
                    )
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun add(item: RecentItem) {
        val current = load().filterNot { it.uri == item.uri }
        val updated = (listOf(item) + current).take(MAX_ITEMS)
        save(updated)
    }

    fun remove(uri: String) {
        save(load().filterNot { it.uri == uri })
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private fun save(items: List<RecentItem>) {
        val array = JSONArray()
        for (item in items) {
            array.put(
                JSONObject().apply {
                    put("uri", item.uri)
                    put("name", item.name)
                    put("size", item.size)
                    put("openedAt", item.openedAt)
                    put("label", item.label)
                }
            )
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    companion object {
        private const val PREFS = "all_doc_viewer"
        private const val KEY = "recent_documents"
        private const val MAX_ITEMS = 30
    }
}
