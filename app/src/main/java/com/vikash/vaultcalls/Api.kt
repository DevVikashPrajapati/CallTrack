package com.vikash.vaultcalls

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class CallItem(
    val id: Int, val name: String, val number: String, val direction: String, val started: Double,
    val duration: Int, val status: String, val notes: String, val recording: String?
)

object Api {
    fun request(ctx: Context, method: String, path: String): Pair<Int, String> {
        val c = URL(Prefs.server(ctx) + path).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 15000; c.readTimeout = 30000
        c.setRequestProperty("Authorization", "Bearer " + Prefs.token(ctx)); c.setRequestProperty("X-Vault", "1")
        val code = c.responseCode
        val txt = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
        c.disconnect()
        return code to txt
    }

    /** Returns (httpCode, calls). */
    fun calls(ctx: Context, limit: Int = 200): Pair<Int, List<CallItem>> {
        val (code, body) = request(ctx, "GET", "/vault/api/calls?limit=$limit")
        if (code != 200) return code to emptyList()
        val arr = JSONObject(body).getJSONArray("calls")
        return code to (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            CallItem(o.getInt("id"), o.optString("contact_name", ""), o.getString("number"), o.optString("direction", "outgoing"),
                o.getDouble("started"), o.optInt("duration", 0), o.optString("status", ""), o.optString("notes", ""),
                if (o.isNull("recording")) null else o.getString("recording"))
        }
    }
}
