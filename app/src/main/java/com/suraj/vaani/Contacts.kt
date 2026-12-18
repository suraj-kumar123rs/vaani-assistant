package com.suraj.vaani

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

object Contacts {

    data class Contact(val name: String, val number: String)

    fun hasPermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    /** Loads (name, number) pairs, one per name. Only names are ever sent to the AI. */
    fun load(ctx: Context, limit: Int = 400): List<Contact> {
        if (!hasPermission(ctx)) return emptyList()
        val out = LinkedHashMap<String, Contact>()
        try {
            val nameCol = ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
            val numCol = ContactsContract.CommonDataKinds.Phone.NUMBER
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(nameCol, numCol),
                null,
                null,
                "$nameCol COLLATE NOCASE ASC"
            )?.use { c ->
                val ni = c.getColumnIndex(nameCol)
                val pi = c.getColumnIndex(numCol)
                while (c.moveToNext() && out.size < limit) {
                    val name = (c.getString(ni) ?: "").trim()
                    val num = (c.getString(pi) ?: "").trim()
                    if (name.isNotEmpty() && num.isNotEmpty() && !out.containsKey(name.lowercase())) {
                        out[name.lowercase()] = Contact(name, num)
                    }
                }
            }
        } catch (_: Exception) {
            // ignore: an empty list simply means "no contacts available"
        }
        return out.values.toList()
    }

    fun find(list: List<Contact>, wanted: String?): Contact? {
        if (wanted.isNullOrBlank()) return null
        val w = norm(wanted)
        if (w.isEmpty()) return null
        list.firstOrNull { norm(it.name) == w }?.let { return it }
        list.firstOrNull { val n = norm(it.name); n.contains(w) || (n.length >= 3 && w.contains(n)) }
            ?.let { return it }
        return null
    }

    private fun norm(s: String): String =
        s.lowercase().filterNot { it.isWhitespace() || it in ".,-_()'\"" }
}
