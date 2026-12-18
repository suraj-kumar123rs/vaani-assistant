package com.suraj.vaani

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Runs phone actions. Everything here is plain Android intents.
 * What is said back is fixed Hindi text (gender-neutral), so it never depends on the AI.
 */
object Actions {

    class Outcome(val say: String, val ok: Boolean)

    private const val YT_PKG = "com.google.android.youtube"
    private const val SPOTIFY_PKG = "com.spotify.music"

    /** Call from a background thread (the YouTube lookup uses the network). */
    fun execute(ctx: Context, a: Action, contacts: List<Contacts.Contact>, prefs: Prefs): Outcome {
        return try {
            when (a.type) {
                "call" -> call(ctx, a, contacts)
                "whatsapp_message" -> whatsapp(ctx, a, contacts)
                "play_youtube" -> youtube(ctx, a, prefs)
                "play_spotify" -> spotify(ctx, a)
                "open_app" -> openApp(ctx, a)
                "set_alarm" -> alarm(ctx, a)
                else -> Outcome("माफ़ कीजिए, यह काम अभी मुझसे नहीं हो पाएगा।", false)
            }
        } catch (e: ActivityNotFoundException) {
            Outcome("माफ़ कीजिए, यह ऐप फ़ोन में नहीं मिला।", false)
        } catch (e: SecurityException) {
            Outcome("माफ़ कीजिए, इसकी इजाज़त नहीं मिली है।", false)
        } catch (e: Exception) {
            Outcome("माफ़ कीजिए, यह नहीं हो पाया।", false)
        }
    }

    // ---------------------------------------------------------------- call

    private fun call(ctx: Context, a: Action, contacts: List<Contacts.Contact>): Outcome {
        val c = Contacts.find(contacts, a.contact)
            ?: return Outcome("माफ़ कीजिए, ${a.contact ?: "यह नाम"} मुझे संपर्कों में नहीं मिला।", false)

        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        val i = Intent(
            if (granted) Intent.ACTION_CALL else Intent.ACTION_DIAL,
            Uri.parse("tel:" + Uri.encode(c.number))
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)

        return if (granted) {
            Outcome("हो गया। ${c.name} को कॉल लगा दी है।", true)
        } else {
            Outcome("${c.name} का नंबर लगाने के लिए तैयार है। अब आप हरे रंग के फ़ोन वाले बटन को दबा दीजिए।", true)
        }
    }

    // ------------------------------------------------------------ WhatsApp

    private fun whatsapp(ctx: Context, a: Action, contacts: List<Contacts.Contact>): Outcome {
        val c = Contacts.find(contacts, a.contact)
            ?: return Outcome("माफ़ कीजिए, ${a.contact ?: "यह नाम"} मुझे संपर्कों में नहीं मिला।", false)
        val msg = a.message?.trim().orEmpty()
        if (msg.isEmpty()) return Outcome("संदेश में क्या लिखना है, यह मुझे समझ नहीं आया।", false)

        val uri = Uri.parse("https://wa.me/${waNumber(c.number)}?text=" + Uri.encode(msg))
        val i = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { installed(ctx, it) }?.let { i.setPackage(it) }
        ctx.startActivity(i)

        // Step 3 (AccessibilityService) will press Send automatically. Until then the user presses it.
        return Outcome(
            "व्हाट्सऐप में ${c.name} की चैट खुल गई है। अब आप हरे रंग के तीर वाले बटन को दबाकर संदेश भेज दीजिए।",
            true
        )
    }

    /** wa.me wants digits only, with country code. Assumes India (91) for 10-digit numbers. */
    private fun waNumber(raw: String): String {
        var d = raw.filter { it.isDigit() }
        if (d.startsWith("00")) d = d.substring(2)
        return when {
            d.length == 10 -> "91$d"
            d.length == 11 && d.startsWith("0") -> "91" + d.substring(1)
            else -> d
        }
    }

    // -------------------------------------------------------------- YouTube

    private fun youtube(ctx: Context, a: Action, prefs: Prefs): Outcome {
        val q = a.query?.trim().orEmpty()
        if (q.isEmpty()) return Outcome("क्या चलाना है, यह मुझे समझ नहीं आया।", false)

        val videoId = if (prefs.youtubeKey.isNotBlank()) firstYoutubeVideo(prefs.youtubeKey, q) else null
        val uri = if (videoId != null) {
            Uri.parse("https://www.youtube.com/watch?v=$videoId")
        } else {
            Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))
        }
        val i = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (installed(ctx, YT_PKG)) i.setPackage(YT_PKG)
        ctx.startActivity(i)

        return if (videoId != null) {
            Outcome("लीजिए, $q चला दिया है।", true)
        } else {
            Outcome("यूट्यूब में $q ढूंढ दिया है। अब आप सबसे ऊपर वाले वीडियो को दबा दीजिए।", true)
        }
    }

    private fun firstYoutubeVideo(key: String, query: String): String? {
        return try {
            val url = URL(
                "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&maxResults=1&q=" +
                    URLEncoder.encode(query, "UTF-8")
            )
            val conn = url.openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 10000
                conn.readTimeout = 15000
                conn.setRequestProperty("x-goog-api-key", key)
                if (conn.responseCode !in 200..299) return null
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val items = JSONObject(text).optJSONArray("items") ?: return null
                if (items.length() == 0) return null
                items.getJSONObject(0).getJSONObject("id").optString("videoId", "").ifEmpty { null }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    // -------------------------------------------------------------- Spotify

    private fun spotify(ctx: Context, a: Action): Outcome {
        val q = a.query?.trim().orEmpty()
        if (q.isEmpty()) return Outcome("क्या सुनना है, यह मुझे समझ नहीं आया।", false)

        val i = if (installed(ctx, SPOTIFY_PKG)) {
            Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(q))).setPackage(SPOTIFY_PKG)
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse("https://open.spotify.com/search/" + Uri.encode(q)))
        }
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return Outcome("स्पॉटिफ़ाई में $q ढूंढ दिया है। अब आप गाने को दबा दीजिए।", true)
    }

    // ------------------------------------------------------------- open app

    private fun openApp(ctx: Context, a: Action): Outcome {
        val wanted = a.app?.trim()?.lowercase().orEmpty()
        if (wanted.isEmpty()) return Outcome("कौन सा ऐप खोलना है, यह मुझे समझ नहीं आया।", false)

        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(main, 0)
        val match = apps.firstOrNull { it.loadLabel(pm).toString().lowercase() == wanted }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(wanted) }
            ?: return Outcome("माफ़ कीजिए, ${a.app} फ़ोन में नहीं मिला।", false)

        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?: return Outcome("माफ़ कीजिए, ${a.app} नहीं खुल पाया।", false)
        ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return Outcome("${a.app} खोल दिया है।", true)
    }

    // ---------------------------------------------------------------- alarm

    private fun alarm(ctx: Context, a: Action): Outcome {
        if (a.hour !in 0..23 || a.minute !in 0..59) {
            return Outcome("अलार्म का समय मुझे ठीक से समझ नहीं आया।", false)
        }
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, a.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, a.minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, a.label ?: "Vaani")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return Outcome("${spokenTime(a.hour, a.minute)} का अलार्म लगा दिया है।", true)
    }

    private fun spokenTime(h: Int, m: Int): String {
        val period = when (h) {
            in 4..11 -> "सुबह"
            in 12..15 -> "दोपहर"
            in 16..19 -> "शाम"
            else -> "रात"
        }
        val h12 = if (h % 12 == 0) 12 else h % 12
        return if (m == 0) "$period $h12 बजे" else "$period $h12 बजकर $m मिनट"
    }

    // --------------------------------------------------------------- helper

    private fun installed(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: Exception) {
        false
    }
}
