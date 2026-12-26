package com.ares.anaekran

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import java.util.Locale

/** Rehber komutları. Kişi bilgileri cihazdan dışarı gönderilmez. */
object AresContacts {
    private val tr = Locale("tr", "TR")
    private val pattern = Regex("^(.+?) (whatsapp\\S*(?: mesaj)? (?:yaz|gönder|at)|mesaj (?:yaz|gönder|at)|arayabilir misin|arar mısın|arasana|ara)(?: (.+))?$")

    fun matches(said: String) = pattern.matches(clean(said))

    private fun clean(s: String) = s.lowercase(tr).replace("’", "'").replace("'tan", "tan")
        .removePrefix("ares ").trim()
        .replace(Regex("^rehber(den|imden|deki|imdeki) "), "")

    private fun sameName(spoken: String, name: String): Boolean {
        if (name.length < 2) return false
        val soft = mapOf('t' to 'd', 'k' to 'ğ', 'p' to 'b', 'ç' to 'c')[name.last()]
        val forms = listOfNotNull(name, soft?.let { name.dropLast(1) + it })
        return forms.any { spoken.startsWith(it) && spoken.length - it.length <= 3 }
    }

    fun run(context: Context, said: String, open: (Intent) -> Boolean, say: (String) -> Unit) {
        val m = pattern.find(clean(said)) ?: return
        val spoken = m.groupValues[1].substringBefore("'").trim()
        val action = m.groupValues[2]
        val body = m.groupValues[3]
        val found = mutableListOf<Pair<String, String>>()
        context.contentResolver.query(Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, Phone.DISPLAY_NAME)?.use {
            while (it.moveToNext()) {
                val name = it.getString(0) ?: continue
                val number = it.getString(1)?.filter { c -> c.isDigit() || c == '+' } ?: continue
                val low = name.lowercase(tr)
                if (sameName(spoken, low) || sameName(spoken, low.substringBefore(' ')))
                    found.add(name to number)
            }
        }
        val people = found.distinctBy { it.first to it.second.takeLast(10) }

        fun act(number: String) {
            val intent = when {
                action.startsWith("whatsapp") -> {
                    var d = number.filter { it.isDigit() }
                    if (d.startsWith("00")) d = d.drop(2)
                    else if (d.startsWith("0")) d = "9$d"
                    else if (d.length == 10 && d.startsWith("5")) d = "90$d"
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$d?text=" + Uri.encode(body)))
                        .setPackage("com.whatsapp")
                }
                action.startsWith("mesaj") ->
                    Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).putExtra("sms_body", body)
                else -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))
            }
            if (open(intent)) say("Hazırladım, onaylamak için dokunun")
        }

        when (people.size) {
            0 -> say("Rehberde $spoken bulunamadı")
            1 -> act(people[0].second)
            else -> {
                say("Hangisi?")
                AlertDialog.Builder(context)
                    .setItems(people.map { "${it.first}  ${it.second}" }.toTypedArray()) { _, i ->
                        act(people[i].second)
                    }.show()
            }
        }
    }
}
