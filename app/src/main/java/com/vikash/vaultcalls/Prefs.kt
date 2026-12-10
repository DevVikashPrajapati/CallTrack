package com.vikash.vaultcalls

import android.content.Context

object Prefs {
    const val DEFAULT_SERVER = "http://140.238.243.24"   // not a secret; the token is never stored in the code

    private fun sp(c: Context) = c.getSharedPreferences("vault", Context.MODE_PRIVATE)
    fun server(c: Context) = sp(c).getString("server", DEFAULT_SERVER)!!
    fun token(c: Context) = sp(c).getString("token", "")!!
    fun save(c: Context, server: String, token: String) =
        sp(c).edit().putString("server", server.trim().trimEnd('/')).putString("token", token.trim()).apply()
    /** 4 = VOICE_CALL (both sides), 3 = VOICE_DOWNLINK, 2 = VOICE_UPLINK, 1 = MIC */
    fun source(c: Context) = sp(c).getInt("source", 4)
    fun setSource(c: Context, v: Int) = sp(c).edit().putInt("source", v).apply()
    fun paired(c: Context) = sp(c).getBoolean("paired", false)
    fun setPaired(c: Context, v: Boolean) = sp(c).edit().putBoolean("paired", v).apply()
    /** shared secret between the app and its shell helper process */
    fun secret(c: Context): String {
        var s = sp(c).getString("secret", null)
        if (s == null) { s = java.util.UUID.randomUUID().toString().replace("-", ""); sp(c).edit().putString("secret", s).apply() }
        return s
    }
    fun auto(c: Context) = sp(c).getBoolean("auto", false)
    fun setAuto(c: Context, v: Boolean) = sp(c).edit().putBoolean("auto", v).apply()
    fun setPending(c: Context, name: String, number: String) =
        sp(c).edit().putString("p_name", name).putString("p_num", number).apply()
    fun pending(c: Context) = sp(c).getString("p_name", "")!! to sp(c).getString("p_num", "")!!
    fun stored(c: Context, path: String) = sp(c).getString("st_$path", null)
    fun setStored(c: Context, path: String, id: String) = sp(c).edit().putString("st_$path", id).apply()
    fun clearStored(c: Context, path: String) = sp(c).edit().remove("st_$path").apply()
}
