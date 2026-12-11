package com.juliaemanuelep.tella

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal data class TellaCustomList(
    val id: Long,
    val name: String,
    val titleIds: List<Int>
)

internal fun loadCustomLists(context: Context): List<TellaCustomList> {
    val raw = context.getSharedPreferences("tella_custom_lists", Context.MODE_PRIVATE)
        .getString("lists", null) ?: return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val ids = item.optJSONArray("titleIds") ?: JSONArray()
                add(TellaCustomList(
                    id = item.optLong("id"),
                    name = item.optString("name"),
                    titleIds = buildList { for (j in 0 until ids.length()) add(ids.optInt(j)) }
                ))
            }
        }
    }.getOrDefault(emptyList())
}

internal fun saveCustomLists(context: Context, lists: List<TellaCustomList>) {
    val array = JSONArray()
    lists.forEach { list ->
        array.put(JSONObject().apply {
            put("id", list.id)
            put("name", list.name)
            put("titleIds", JSONArray().apply { list.titleIds.forEach { put(it) } })
        })
    }
    context.getSharedPreferences("tella_custom_lists", Context.MODE_PRIVATE)
        .edit().putString("lists", array.toString()).apply()
}
