package com.roc.data

import com.roc.ui.L

import android.content.Context
import android.net.Uri
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Writer
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Dışa aktarma (CSV/GPX) ve içe aktarma. İçe aktarma şunları tanır:
 *  - Bu uygulamanın CSV yedeği
 *  - GPX (Strava, OsmAnd, GPSLogger…)
 *  - Google Zaman Çizelgesi: telefondan dışa aktarılan Timeline.json (Android/iOS)
 *    ve eski Takeout Records.json
 * Aynı zaman damgalı kayıtlar atlanır, yani aynı dosyayı iki kez yüklemek sorun olmaz.
 */
object DataIO {
    data class Result(val read: Int, val added: Int)

    /** Yedek biçim sürümü. Biçim değişirse artar; eski sürümler okunmaya devam eder. */
    const val BACKUP_VERSION = 1

    fun writeCsv(db: LocationDb, w: Writer) {
        w.write("# roc-backup v$BACKUP_VERSION\n")
        w.write("time,lat,lon,accuracy_m,speed_ms,altitude_m\n")
        db.forEach(0, Long.MAX_VALUE) { p, alt ->
            w.write("${Instant.ofEpochMilli(p.t)},${p.lat},${p.lon},${p.acc},${p.speed},${alt ?: ""}\n")
        }
    }

    fun writeGpx(db: LocationDb, w: Writer) {
        val zone = ZoneId.systemDefault()
        w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        w.write("<gpx version=\"1.1\" creator=\"Roc\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n<trk><name>Roc</name>\n")
        var day = ""
        db.forEach(0, Long.MAX_VALUE) { p, alt ->
            val d = Instant.ofEpochMilli(p.t).atZone(zone).toLocalDate().toString()
            if (d != day) {
                if (day.isNotEmpty()) w.write("</trkseg>\n")
                w.write("<trkseg>\n"); day = d
            }
            w.write("<trkpt lat=\"${p.lat}\" lon=\"${p.lon}\">")
            if (alt != null) w.write("<ele>${"%.1f".format(Locale.US, alt)}</ele>")
            w.write("<time>${Instant.ofEpochMilli(p.t)}</time><hdop>${"%.1f".format(Locale.US, p.acc / 5f)}</hdop></trkpt>\n")
        }
        if (day.isNotEmpty()) w.write("</trkseg>\n")
        w.write("</trk>\n</gpx>\n")
    }

    class WrongPassword : Exception()

    /** Yedek dosyası yaz; parola verilirse AES-256 ile şifreli (.roc) olur. */
    fun writeBackup(ctx: Context, uri: Uri, db: LocationDb, password: String?) {
        ctx.contentResolver.openOutputStream(uri)!!.use { raw ->
            if (password.isNullOrEmpty()) raw.bufferedWriter().use { writeCsv(db, it) }
            else {
                val enc = Crypto.encryptingStream(raw.buffered(), password)
                java.util.zip.GZIPOutputStream(enc).bufferedWriter().use { writeCsv(db, it) }
            }
        }
    }

    fun isEncrypted(ctx: Context, uri: Uri): Boolean = try {
        ctx.contentResolver.openInputStream(uri)?.use { s ->
            val b = ByteArray(Crypto.MAGIC.size); Crypto.readFully(s, b); b.contentEquals(Crypto.MAGIC)
        } ?: false
    } catch (_: Exception) { false }

    fun import(ctx: Context, uri: Uri, db: LocationDb, password: String? = null): Result {
        if (isEncrypted(ctx, uri)) {
            val sink = Sink(db)
            try {
                ctx.contentResolver.openInputStream(uri)!!.use { raw ->
                    Crypto.readFully(raw, ByteArray(Crypto.MAGIC.size))
                    val plain = Crypto.decryptingStream(raw.buffered(), password ?: "")
                    java.util.zip.GZIPInputStream(plain).use { csv(it, sink) }
                }
            } catch (e: java.io.IOException) {
                if (sink.read == 0) throw WrongPassword()
                throw e
            }
            sink.flush()
            return Result(sink.read, sink.added)
        }
        val cr = ctx.contentResolver
        val first = cr.openInputStream(uri)?.buffered()?.use { s ->
            var c: Int
            do { c = s.read() } while (c != -1 && (c.toChar().isWhitespace() || c == 0xEF || c == 0xBB || c == 0xBF))
            c
        } ?: -1
        val sink = Sink(db)
        cr.openInputStream(uri)?.use { ins ->
            when (first.toChar()) {
                '{', '[' -> google(ins, sink)
                '<' -> gpx(ins, sink)
                else -> csv(ins, sink)
            }
        }
        sink.flush()
        return Result(sink.read, sink.added)
    }

    internal class Sink(private val insert: (List<Pair<Pt, Double?>>) -> Int) {
        constructor(db: LocationDb) : this({ db.insertBatch(it) })
        val buf = ArrayList<Pair<Pt, Double?>>()
        var read = 0
        var added = 0
        fun add(p: Pt, alt: Double? = null) {
            buf.add(p to alt); read++
            if (buf.size >= 2000) flush()
        }
        fun flush() {
            if (buf.isNotEmpty()) { added += insert(buf.toList()); buf.clear() }
        }
    }

    // ---------- CSV ----------
    internal fun csv(ins: InputStream, sink: Sink) {
        ins.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (line.startsWith("# roc-backup v")) {
                    val v = line.removePrefix("# roc-backup v").trim().toIntOrNull() ?: 1
                    if (v > BACKUP_VERSION) throw IllegalStateException(L("Bu yedek Roc'un daha yeni bir sürümüyle alınmış. Uygulamayı güncelleyip tekrar dene."))
                    continue
                }
                val f = line.split(',', ';', '\t').map { it.trim().trim('"') }
                if (f.size < 3) continue
                val t = Parse.time(f[0]) ?: continue
                val lat = f[1].toDoubleOrNull() ?: continue
                val lon = f[2].toDoubleOrNull() ?: continue
                val acc = f.getOrNull(3)?.toFloatOrNull() ?: 20f
                val spd = f.getOrNull(4)?.toFloatOrNull() ?: 0f
                sink.add(Pt(t, lat, lon, acc, spd), f.getOrNull(5)?.toDoubleOrNull())
            }
        }
    }

    // ---------- GPX ----------
    private fun gpx(ins: InputStream, sink: Sink) {
        val xp = Xml.newPullParser()
        xp.setInput(ins, null)
        var lat: Double? = null
        var lon: Double? = null
        var time: Long? = null
        var ele: Double? = null
        var hdop: Float? = null
        var tag = ""
        while (true) {
            when (xp.next()) {
                XmlPullParser.END_DOCUMENT -> break
                XmlPullParser.START_TAG -> {
                    tag = xp.name
                    if (tag == "trkpt" || tag == "wpt" || tag == "rtept") {
                        lat = xp.getAttributeValue(null, "lat")?.toDoubleOrNull()
                        lon = xp.getAttributeValue(null, "lon")?.toDoubleOrNull()
                        time = null; ele = null; hdop = null
                    }
                }
                XmlPullParser.TEXT -> when (tag) {
                    "time" -> time = Parse.time(xp.text)
                    "ele" -> ele = xp.text.trim().toDoubleOrNull()
                    "hdop" -> hdop = xp.text.trim().toFloatOrNull()
                }
                XmlPullParser.END_TAG -> {
                    if (xp.name == "trkpt" || xp.name == "wpt" || xp.name == "rtept") {
                        val la = lat; val lo = lon; val t = time
                        if (la != null && lo != null && t != null) sink.add(Pt(t, la, lo, hdop?.times(5f) ?: 10f), ele)
                        lat = null
                    }
                    tag = ""
                }
            }
        }
    }

    // ---------- Google Zaman Çizelgesi ----------
    internal fun google(ins: InputStream, sink: Sink) {
        val r = JsonReader(InputStreamReader(ins, Charsets.UTF_8))
        r.isLenient = true
        readValue(r, null, sink)
    }

    private fun readValue(r: JsonReader, ctxStart: Long?, sink: Sink) {
        when (r.peek()) {
            JsonToken.BEGIN_OBJECT -> readObject(r, ctxStart, sink)
            JsonToken.BEGIN_ARRAY -> {
                r.beginArray()
                while (r.hasNext()) readValue(r, ctxStart, sink)
                r.endArray()
            }
            else -> r.skipValue()
        }
    }

    private fun readObject(r: JsonReader, ctxStart: Long?, sink: Sink): Map<String, String> {
        val m = HashMap<String, String>()
        r.beginObject()
        while (r.hasNext()) {
            val k = r.nextName()
            when (r.peek()) {
                JsonToken.STRING, JsonToken.NUMBER -> m[k] = r.nextString()
                JsonToken.BEGIN_OBJECT -> {
                    val start = m["startTime"]?.let { Parse.time(it) } ?: ctxStart
                    val child = readObject(r, start, sink)
                    when (k) {
                        "placeLocation" -> child["latLng"]?.let { m["_place"] = it }
                        "topCandidate", "visit" -> child["_place"]?.let { m["_place"] = it }
                    }
                    if (k == "visit") m["_visit"] = "1"
                }
                JsonToken.BEGIN_ARRAY -> {
                    val start = m["startTime"]?.let { Parse.time(it) } ?: ctxStart
                    readValue(r, start, sink)
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        m["placeLocation"]?.let { m["_place"] = it }
        emit(m, ctxStart, sink)
        return m
    }

    private fun emit(m: Map<String, String>, ctxStart: Long?, sink: Sink) {
        // Eski Records.json
        val e7lat = m["latitudeE7"]?.toLongOrNull()
        val e7lon = m["longitudeE7"]?.toLongOrNull()
        if (e7lat != null && e7lon != null) {
            val t = (m["timestamp"] ?: m["timestampMs"])?.let { Parse.time(it) } ?: return
            sink.add(Pt(t, e7lat / 1e7, e7lon / 1e7, m["accuracy"]?.toFloatOrNull() ?: 20f), m["altitude"]?.toDoubleOrNull())
            return
        }
        // Yeni format: timelinePath noktaları
        m["point"]?.let { pt ->
            val ll = Parse.latLng(pt) ?: return
            val t = m["time"]?.let { Parse.time(it) }
                ?: m["durationMinutesOffsetFromStartTime"]?.toLongOrNull()?.let { off -> ctxStart?.plus(off * 60_000) }
                ?: return
            sink.add(Pt(t, ll.first, ll.second, 20f))
            return
        }
        // rawSignals konum kayıtları
        val raw = m["LatLng"] ?: m["latLng"]
        val rawT = m["timestamp"]
        if (raw != null && rawT != null) {
            val ll = Parse.latLng(raw) ?: return
            val t = Parse.time(rawT) ?: return
            sink.add(Pt(t, ll.first, ll.second, m["accuracyMeters"]?.toFloatOrNull() ?: 20f), m["altitudeMeters"]?.toDoubleOrNull())
            return
        }
        // Ziyaret: başlangıç-bitiş arasında 10 dk'da bir nokta (durak ve ısı için)
        if (m["_visit"] != null) {
            val ll = m["_place"]?.let { Parse.latLng(it) } ?: return
            val s = m["startTime"]?.let { Parse.time(it) } ?: return
            val e = m["endTime"]?.let { Parse.time(it) } ?: s
            var t = s
            var n = 0
            while (t < e && n < 2000) { sink.add(Pt(t, ll.first, ll.second, 25f)); t += 10 * 60_000L; n++ }
            sink.add(Pt(e, ll.first, ll.second, 25f))
        }
    }
}
