package com.vikash.vaultcalls

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

data class Contact(val name: String, val number: String)

class MainActivity : AppCompatActivity() {
    private var all = listOf<Contact>()
    private var shown = listOf<Contact>()
    private lateinit var list: RecyclerView
    private var pendingCall: Contact? = null

    private val perms = buildList {
        add(Manifest.permission.READ_CONTACTS); add(Manifest.permission.CALL_PHONE); add(Manifest.permission.READ_PHONE_STATE)
        add(Manifest.permission.READ_CALL_LOG); add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 0) }
        val search = EditText(this).apply { hint = "Contact search karein"; setSingleLine() }
        val settings = Button(this).apply { text = "⚙ Server settings"; setOnClickListener { settingsDialog() } }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(search, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)); top.addView(settings)
        list = RecyclerView(this).apply { layoutManager = LinearLayoutManager(this@MainActivity) }
        val on = Button(this).apply { text = "● Auto-record ON"; setOnClickListener {
            ContextCompat.startForegroundService(this@MainActivity, Intent(this@MainActivity, RecorderService::class.java))
            Toast.makeText(this@MainActivity, "Ab har call record hogi", Toast.LENGTH_LONG).show() } }
        val off = Button(this).apply { text = "■ OFF"; setOnClickListener {
            startService(Intent(this@MainActivity, RecorderService::class.java).putExtra("stop", true)) } }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bar.addView(on, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f)); bar.addView(off, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(top); root.addView(bar); root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(e: Editable?) { filter(e.toString()) }
            override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
        })
        if (Prefs.server(this).isEmpty() || Prefs.token(this).isEmpty()) settingsDialog()
        if (perms.any { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }) requestPermissions(perms, 1)
        else loadContacts()
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) loadContacts()
        else Toast.makeText(this, "Contacts permission chahiye", Toast.LENGTH_LONG).show()
    }

    private fun settingsDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 0) }
        val u = EditText(this).apply { hint = "http://140.238.243.24"; setText(Prefs.server(this@MainActivity)); setSingleLine() }
        val t = EditText(this).apply { hint = "App token (Vault > Profile se)"; setText(Prefs.token(this@MainActivity)); setSingleLine() }
        box.addView(u); box.addView(t)
        AlertDialog.Builder(this).setTitle("Server settings").setView(box)
            .setPositiveButton("Save") { _, _ -> Prefs.save(this, u.text.toString(), t.text.toString()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun loadContacts() {
        Thread {
            val out = ArrayList<Contact>()
            contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC")?.use {
                while (it.moveToNext()) out.add(Contact(it.getString(0) ?: "", it.getString(1) ?: ""))
            }
            runOnUiThread { all = out; filter("") }
        }.start()
    }

    private fun filter(q: String) {
        val k = q.trim().lowercase()
        shown = if (k.isEmpty()) all else all.filter { it.name.lowercase().contains(k) || it.number.contains(k) }
        list.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = shown.size
            override fun onCreateViewHolder(p: ViewGroup, t: Int): RecyclerView.ViewHolder {
                val tv = TextView(p.context).apply { setPadding(8, 28, 8, 28); textSize = 16f; layoutParams = ViewGroup.LayoutParams(-1, -2) }
                return object : RecyclerView.ViewHolder(tv) {}
            }
            override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
                val c = shown[i]
                (h.itemView as TextView).text = "📞  ${c.name}\n      ${c.number}"
                h.itemView.setOnClickListener { confirmCall(c) }
            }
        }
    }

    private fun confirmCall(c: Contact) {
        AlertDialog.Builder(this).setTitle("Call ${c.name}?")
            .setMessage("Call record hogi (speaker on rakhein taaki dono awaaz aayein). Call ke baad recording server par upload hokar phone se hat jayegi.\n\nSirf us vyakti ki sahmati se record karein.")
            .setPositiveButton("Call") { _, _ -> placeCall(c) }.setNegativeButton("Cancel", null).show()
    }

    private fun placeCall(c: Contact) {
        if (Prefs.server(this).isEmpty() || Prefs.token(this).isEmpty()) { settingsDialog(); return }
        Prefs.setPending(this, c.name, c.number)
        ContextCompat.startForegroundService(this, Intent(this, RecorderService::class.java))
        startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(c.number))))
    }
}
