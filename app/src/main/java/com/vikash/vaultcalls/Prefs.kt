package com.vikash.vaultcalls

import android.content.Context

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("vault", Context.MODE_PRIVATE)
    fun server(c: Context) = sp(c).getString("server", "")!!
    fun token(c: Context) = sp(c).getString("token", "")!!
    fun save(c: Context, server: String, token: String) =
        sp(c).edit().putString("server", server.trim().trimEnd('/')).putString("token", token.trim()).apply()
    // the call we placed from the app (name/number/start) so the recorder knows who was called
    fun setPending(c: Context, name: String, number: String) =
        sp(c).edit().putString("p_name", name).putString("p_num", number).putLong("p_at", System.currentTimeMillis()).apply()
    fun pending(c: Context): Triple<String, String, Long> =
        Triple(sp(c).getString("p_name", "")!!, sp(c).getString("p_num", "")!!, sp(c).getLong("p_at", 0))
    fun stored(c: Context, path: String) = sp(c).getString("st_$path", null)
    fun setStored(c: Context, path: String, id: String) = sp(c).edit().putString("st_$path", id).apply()
    fun clearStored(c: Context, path: String) = sp(c).edit().remove("st_$path").apply()
}
