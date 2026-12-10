package com.vikash.vaultcalls

import android.content.Context

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("vault", Context.MODE_PRIVATE)
    fun server(c: Context) = sp(c).getString("server", "")!!
    fun token(c: Context) = sp(c).getString("token", "")!!
    fun save(c: Context, server: String, token: String) =
        sp(c).edit().putString("server", server.trim().trimEnd('/')).putString("token", token.trim()).apply()
    /** 4 = VOICE_CALL (both sides), 3 = VOICE_DOWNLINK, 2 = VOICE_UPLINK, 1 = MIC */
    fun source(c: Context) = sp(c).getInt("source", 4)
    fun setSource(c: Context, v: Int) = sp(c).edit().putInt("source", v).apply()
    fun auto(c: Context) = sp(c).getBoolean("auto", false)
    fun setAuto(c: Context, v: Boolean) = sp(c).edit().putBoolean("auto", v).apply()
    fun setPending(c: Context, name: String, number: String) =
        sp(c).edit().putString("p_name", name).putString("p_num", number).apply()
    fun pending(c: Context) = sp(c).getString("p_name", "")!! to sp(c).getString("p_num", "")!!
    fun stored(c: Context, path: String) = sp(c).getString("st_$path", null)
    fun setStored(c: Context, path: String, id: String) = sp(c).edit().putString("st_$path", id).apply()
    fun clearStored(c: Context, path: String) = sp(c).edit().remove("st_$path").apply()
}
