package com.roc.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteOpenHelper
import java.io.File

/** Şifreli (SQLCipher, AES-256) veritabanı. Parola Android Keystore ile korunur. */
class LocationDb private constructor(ctx: Context, pass: String) :
    SQLiteOpenHelper(ctx.applicationContext, DB_NAME, pass.toByteArray(Charsets.US_ASCII), null, 5, 0, null, null, true) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE points(id INTEGER PRIMARY KEY AUTOINCREMENT, t INTEGER NOT NULL, " +
                "lat REAL NOT NULL, lon REAL NOT NULL, acc REAL NOT NULL, speed REAL NOT NULL DEFAULT 0, alt REAL)"
        )
        db.execSQL("CREATE UNIQUE INDEX idx_points_t ON points(t)")
        createPlaces(db)
        createNotes(db)
        createV4(db)
        createV5(db)
    }

    /** v4: kayıt olayları, günlük adımlar, il/ilçe önbelleği, zaman kapsülü alanları. */
    /** Mesai defteri: gün başına kullanıcının düzelttiği/girdiği mesai */
    private fun createV5(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS shifts(day INTEGER PRIMARY KEY, start INTEGER, end INTEGER, breakMin INTEGER NOT NULL DEFAULT 0, " +
            "reason TEXT NOT NULL DEFAULT '', note TEXT NOT NULL DEFAULT '', confirmed INTEGER NOT NULL DEFAULT 0, manual INTEGER NOT NULL DEFAULT 0)")
    }

    // ---------- Mesai ----------
    fun shift(day: Long): Shift? = shiftsBetween(day, day + 1)[day]

    fun shiftsBetween(fromDay: Long, toDayExcl: Long): Map<Long, Shift> =
        readableDatabase.rawQuery("SELECT day,start,end,breakMin,reason,note,confirmed,manual FROM shifts WHERE day>=? AND day<?",
            arrayOf(fromDay.toString(), toDayExcl.toString())).use { c ->
            val m = HashMap<Long, Shift>()
            while (c.moveToNext()) m[c.getLong(0)] = Shift(c.getLong(0), if (c.isNull(1)) null else c.getLong(1), if (c.isNull(2)) null else c.getLong(2),
                c.getInt(3), c.getString(4), c.getString(5), c.getInt(6) == 1, c.getInt(7) == 1)
            m
        }

    fun putShift(s: Shift) {
        writableDatabase.execSQL("INSERT OR REPLACE INTO shifts(day,start,end,breakMin,reason,note,confirmed,manual) VALUES(?,?,?,?,?,?,?,?)",
            arrayOf<Any?>(s.day, s.start, s.end, s.breakMin, s.reason, s.note, if (s.confirmed) 1 else 0, if (s.manual) 1 else 0))
    }

    fun deleteShift(day: Long) { writableDatabase.execSQL("DELETE FROM shifts WHERE day=$day") }

    fun recentReasons(limit: Int = 6): List<String> =
        readableDatabase.rawQuery("SELECT reason FROM shifts WHERE reason<>'' GROUP BY reason ORDER BY MAX(day) DESC LIMIT $limit", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun createV4(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS events(t INTEGER NOT NULL, type TEXT NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_events_t ON events(t)")
        db.execSQL("CREATE TABLE IF NOT EXISTS steps(day INTEGER PRIMARY KEY, count INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS geo(cell INTEGER PRIMARY KEY, il TEXT, ilce TEXT)")
        val cols = db.rawQuery("PRAGMA table_info(notes)", arrayOf<String>()).use { c ->
            val l = ArrayList<String>(); while (c.moveToNext()) l.add(c.getString(1)); l
        }
        if ("capsule" !in cols) db.execSQL("ALTER TABLE notes ADD COLUMN capsule INTEGER NOT NULL DEFAULT 0")
        if ("delivered" !in cols) db.execSQL("ALTER TABLE notes ADD COLUMN delivered INTEGER NOT NULL DEFAULT 0")
        if ("created" !in cols) db.execSQL("ALTER TABLE notes ADD COLUMN created INTEGER NOT NULL DEFAULT 0")
    }

    private fun createNotes(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS notes(id INTEGER PRIMARY KEY AUTOINCREMENT, t_start INTEGER NOT NULL, " +
                "t_end INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, label TEXT, text TEXT NOT NULL)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_notes_t ON notes(t_start)")
    }

    private fun createPlaces(db: SQLiteDatabase) = db.execSQL(
        "CREATE TABLE IF NOT EXISTS places(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, " +
            "lat REAL NOT NULL, lon REAL NOT NULL, radius REAL NOT NULL DEFAULT 150)"
    )

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // Aynı zaman damgalı kayıtları tekilleştir (içe aktarmada çift kayıt olmasın)
            db.execSQL("DELETE FROM points WHERE id NOT IN (SELECT MIN(id) FROM points GROUP BY t)")
            db.execSQL("DROP INDEX IF EXISTS idx_points_t")
            db.execSQL("CREATE UNIQUE INDEX idx_points_t ON points(t)")
            createPlaces(db)
        }
        if (oldVersion < 3) createNotes(db)
        if (oldVersion < 4) createV4(db)
        if (oldVersion < 5) createV5(db)
    }

    fun insert(p: Pt, alt: Double?) {
        val cv = ContentValues().apply {
            put("t", p.t); put("lat", p.lat); put("lon", p.lon)
            put("acc", p.acc); put("speed", p.speed)
            if (alt != null) put("alt", alt)
        }
        writableDatabase.insertWithOnConflict("points", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
    }

    /** Toplu ekleme; zaten olan zaman damgaları atlanır. Eklenen sayıyı döndürür. */
    fun insertBatch(list: List<Pair<Pt, Double?>>): Int {
        val db = writableDatabase
        var added = 0
        db.beginTransaction()
        try {
            val st = db.compileStatement("INSERT OR IGNORE INTO points(t,lat,lon,acc,speed,alt) VALUES(?,?,?,?,?,?)")
            for ((p, alt) in list) {
                st.bindLong(1, p.t); st.bindDouble(2, p.lat); st.bindDouble(3, p.lon)
                st.bindDouble(4, p.acc.toDouble()); st.bindDouble(5, p.speed.toDouble())
                if (alt != null) st.bindDouble(6, alt) else st.bindNull(6)
                if (st.executeInsert() != -1L) added++
                st.clearBindings()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return added
    }

    /** Bir noktanın radius metre yakınındaki tüm kayıtlar (zamana göre). */
    fun near(lat: Double, lon: Double, radius: Double): List<Pt> {
        val dLat = radius / 111_320.0
        val dLon = radius / (111_320.0 * Math.cos(Math.toRadians(lat)))
        val out = ArrayList<Pt>()
        readableDatabase.rawQuery(
            "SELECT t,lat,lon,acc,speed FROM points WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? AND acc<=100 ORDER BY t",
            arrayOf((lat - dLat).toString(), (lat + dLat).toString(), (lon - dLon).toString(), (lon + dLon).toString())
        ).use { c ->
            while (c.moveToNext()) {
                val p = c.pt()
                if (Geo.dist(lat, lon, p.lat, p.lon) <= radius) out.add(p)
            }
        }
        return out
    }

    fun places(): List<Place> {
        val out = ArrayList<Place>()
        readableDatabase.rawQuery("SELECT id,name,lat,lon,radius FROM places ORDER BY name", arrayOf<String>()).use { c ->
            while (c.moveToNext()) out.add(Place(c.getLong(0), c.getString(1), c.getDouble(2), c.getDouble(3), c.getFloat(4)))
        }
        return out
    }

    fun addPlace(name: String, lat: Double, lon: Double, radius: Float = 150f): Long =
        writableDatabase.insert("places", null, ContentValues().apply {
            put("name", name); put("lat", lat); put("lon", lon); put("radius", radius)
        })

    fun renamePlace(id: Long, name: String) {
        writableDatabase.update("places", ContentValues().apply { put("name", name) }, "id=?", arrayOf(id.toString()))
    }

    fun deletePlace(id: Long) {
        writableDatabase.delete("places", "id=?", arrayOf(id.toString()))
    }

    private fun Cursor.pt() = Pt(getLong(0), getDouble(1), getDouble(2), getFloat(3), getFloat(4))

    fun between(from: Long, to: Long): List<Pt> {
        val out = ArrayList<Pt>()
        readableDatabase.rawQuery(
            "SELECT t,lat,lon,acc,speed FROM points WHERE t>=? AND t<? ORDER BY t",
            arrayOf(from.toString(), to.toString())
        ).use { c -> while (c.moveToNext()) out.add(c.pt()) }
        return out
    }

    /** Büyük aralıklarda belleği şişirmeden gezinmek için. */
    fun forEach(from: Long, to: Long, block: (Pt, Double?) -> Unit) {
        readableDatabase.rawQuery(
            "SELECT t,lat,lon,acc,speed,alt FROM points WHERE t>=? AND t<? ORDER BY t",
            arrayOf(from.toString(), to.toString())
        ).use { c ->
            while (c.moveToNext()) block(c.pt(), if (c.isNull(5)) null else c.getDouble(5))
        }
    }

    fun heatCells(from: Long, to: Long): List<HeatCell> {
        val list = ArrayList<Pt>()
        forEach(from, to) { p, _ -> list.add(p) }
        return Stats.heatCells(list.asSequence())
    }

    fun last(): Pt? = readableDatabase.rawQuery(
        "SELECT t,lat,lon,acc,speed FROM points WHERE acc<=100 ORDER BY t DESC LIMIT 1", arrayOf<String>()
    ).use { c -> if (c.moveToFirst()) c.pt() else null }

    fun count(): Long = readableDatabase.rawQuery("SELECT COUNT(*) FROM points", arrayOf<String>())
        .use { c -> if (c.moveToFirst()) c.getLong(0) else 0 }

    fun firstTime(): Long? = readableDatabase.rawQuery("SELECT MIN(t) FROM points", arrayOf<String>())
        .use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }

    private val cellExpr = "CAST(ROUND(lat*400) AS INTEGER), CAST(ROUND(lon*400) AS INTEGER)"

    /**
     * Bu aralıkta ilk kez durulan (~280 m'lik) yer sayısı. Yalnızca dururken alınan
     * kayıtlar sayılır; arabayla içinden geçilen bölgeler "yer" sayılmaz.
     */
    fun newPlaces(from: Long, to: Long): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM (SELECT MIN(t) m FROM points WHERE acc<=100 AND speed<1.5 GROUP BY $cellExpr) " +
            "WHERE m>=CAST(? AS INTEGER) AND m<CAST(? AS INTEGER)",
        arrayOf(from.toString(), to.toString())
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** Bu aralıkta durulan farklı yer sayısı. */
    fun distinctPlaces(from: Long, to: Long): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM (SELECT 1 FROM points WHERE acc<=100 AND speed<1.5 AND t>=CAST(? AS INTEGER) AND t<CAST(? AS INTEGER) GROUP BY $cellExpr)",
        arrayOf(from.toString(), to.toString())
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    // ---------- Notlar ----------
    fun notesBetween(from: Long, to: Long): List<Note> = queryNotes(
        "SELECT id,t_start,t_end,lat,lon,label,text,capsule,delivered,created FROM notes WHERE t_end>=? AND t_start<? ORDER BY t_start",
        arrayOf(from.toString(), to.toString())
    )

    fun searchNotes(q: String): List<Note> = queryNotes(
        "SELECT id,t_start,t_end,lat,lon,label,text,capsule,delivered,created FROM notes WHERE text LIKE ? OR label LIKE ? ORDER BY t_start DESC LIMIT 500",
        arrayOf("%$q%", "%$q%")
    )

    private fun queryNotes(sql: String, args: Array<String>): List<Note> {
        val out = ArrayList<Note>()
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) out.add(
                Note(c.getLong(0), c.getLong(1), c.getLong(2), c.getDouble(3), c.getDouble(4), c.getString(5), c.getString(6),
                    c.getInt(7) == 1, c.getInt(8) == 1, c.getLong(9))
            )
        }
        return out
    }

    fun saveNote(n: Note) {
        val cv = ContentValues().apply {
            put("t_start", n.start); put("t_end", n.end); put("lat", n.lat); put("lon", n.lon)
            put("label", n.label); put("text", n.text)
            put("capsule", if (n.capsule) 1 else 0); put("delivered", if (n.delivered) 1 else 0)
            put("created", if (n.created > 0) n.created else System.currentTimeMillis())
        }
        if (n.id > 0) writableDatabase.update("notes", cv, "id=?", arrayOf(n.id.toString()))
        else writableDatabase.insert("notes", null, cv)
    }

    /** Bir yerin yakınındaki teslim edilmemiş zaman kapsülleri. */
    fun capsulesNear(lat: Double, lon: Double, radius: Double): List<Note> =
        queryNotes(
            "SELECT id,t_start,t_end,lat,lon,label,text,capsule,delivered,created FROM notes WHERE capsule=1 AND delivered=0",
            arrayOf()
        ).filter { Geo.dist(lat, lon, it.lat, it.lon) <= radius }

    fun notesNear(lat: Double, lon: Double, radius: Double): List<Note> {
        val d = radius / 111_320.0
        return queryNotes(
            "SELECT id,t_start,t_end,lat,lon,label,text,capsule,delivered,created FROM notes WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? ORDER BY t_start DESC",
            arrayOf((lat - d).toString(), (lat + d).toString(), (lon - d * 1.4).toString(), (lon + d * 1.4).toString())
        ).filter { Geo.dist(lat, lon, it.lat, it.lon) <= radius }
    }

    fun markDelivered(id: Long) {
        writableDatabase.execSQL("UPDATE notes SET delivered=1 WHERE id=$id")
    }

    // ---------- Düzeltme: aralık silme ----------
    fun deleteBetween(from: Long, to: Long): Int =
        writableDatabase.delete("points", "t>=? AND t<=?", arrayOf(from.toString(), to.toString()))

    // ---------- Olaylar (kayıt sağlığı) ----------
    fun logEvent(type: String, t: Long = System.currentTimeMillis()) {
        writableDatabase.insert("events", null, ContentValues().apply { put("t", t); put("type", type) })
    }

    fun events(from: Long, to: Long): List<Pair<Long, String>> {
        val out = ArrayList<Pair<Long, String>>()
        readableDatabase.rawQuery("SELECT t,type FROM events WHERE t>=? AND t<? ORDER BY t", arrayOf(from.toString(), to.toString())).use { c ->
            while (c.moveToNext()) out.add(c.getLong(0) to c.getString(1))
        }
        return out
    }

    // ---------- Adımlar ----------
    fun addSteps(day: Long, delta: Int) {
        writableDatabase.execSQL("INSERT INTO steps(day,count) VALUES($day,$delta) ON CONFLICT(day) DO UPDATE SET count=count+$delta")
    }

    fun steps(day: Long): Int = readableDatabase.rawQuery("SELECT count FROM steps WHERE day=?", arrayOf(day.toString()))
        .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    fun stepsBetween(fromDay: Long, toDayExcl: Long): Int = readableDatabase.rawQuery(
        "SELECT COALESCE(SUM(count),0) FROM steps WHERE day>=? AND day<?", arrayOf(fromDay.toString(), toDayExcl.toString())
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    // ---------- İl/ilçe önbelleği ----------
    fun geo(cell: Long): Pair<String?, String?>? = readableDatabase.rawQuery("SELECT il,ilce FROM geo WHERE cell=?", arrayOf(cell.toString()))
        .use { c -> if (c.moveToFirst()) (c.getString(0) to c.getString(1)) else null }

    fun putGeo(cell: Long, il: String?, ilce: String?) {
        writableDatabase.insertWithOnConflict("geo", null, ContentValues().apply { put("cell", cell); put("il", il); put("ilce", ilce) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteNote(id: Long) {
        writableDatabase.delete("notes", "id=?", arrayOf(id.toString()))
    }

    fun deleteAll() {
        writableDatabase.execSQL("DELETE FROM points")
        writableDatabase.execSQL("DELETE FROM notes")
        writableDatabase.execSQL("DELETE FROM places")
        writableDatabase.execSQL("VACUUM")
    }

    companion object {
        private const val DB_NAME = "konum.db"
        @Volatile private var inst: LocationDb? = null

        fun get(ctx: Context): LocationDb =
            inst ?: synchronized(this) { inst ?: open(ctx.applicationContext).also { inst = it } }

        /**
         * Şifreli veritabanını açar. Eski verinin aktarımı ya da açılış başarısız olursa
         * çökmek yerine eski dosyaları "konum-bozuk-*.db" adıyla kenara alıp temiz başlar.
         */
        private fun open(app: Context): LocationDb {
            System.loadLibrary("sqlcipher")
            val pass = try {
                Crypto.dbPassphrase(app)
            } catch (e: Exception) {
                com.roc.CrashLog.record(app, "Keystore kullanılamadı, yedek anahtar kullanılıyor", e)
                Crypto.fallbackPassphrase(app)
            }
            try {
                migrateToEncrypted(app, pass)
                return LocationDb(app, pass).also { it.writableDatabase.rawQuery("SELECT COUNT(*) FROM points", arrayOf<String>()).use { c -> c.moveToFirst() } }
            } catch (e: Exception) {
                com.roc.CrashLog.record(app, "Veritabanı açılamadı, eski veri kenara alındı", e)
            }
            val stamp = System.currentTimeMillis()
            for (name in listOf(DB_NAME, "konum-enc.db")) {
                val f = app.getDatabasePath(name)
                if (f.exists()) f.renameTo(app.getDatabasePath("konum-bozuk-$stamp-$name"))
                for (suffix in listOf("-wal", "-shm", "-journal")) File(f.path + suffix).delete()
            }
            return LocationDb(app, pass).also { it.writableDatabase }
        }

        private fun isPlaintext(f: File): Boolean = f.exists() && f.length() >= 16 &&
            f.inputStream().use { s -> val b = ByteArray(16); s.read(b); String(b, Charsets.US_ASCII) == "SQLite format 3\u0000" }

        /**
         * 1.3 ve öncesindeki düz veritabanını bir kez şifreli olana aktarır.
         * Aktarım tamamlanmadan eski dosya silinmez; yarıda kalırsa bir sonraki açılışta tekrar dener.
         */
        private fun migrateToEncrypted(ctx: Context, pass: String) {
            val plain = ctx.getDatabasePath(DB_NAME)
            if (!isPlaintext(plain)) return
            val enc = ctx.getDatabasePath("konum-enc.db")
            enc.delete()
            File(enc.path + "-journal").delete()
            val db = SQLiteDatabase.openDatabase(plain.path, "", null, SQLiteDatabase.OPEN_READWRITE, null, null)
            try {
                db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", arrayOf<String>()).use { it.moveToFirst() }
                val version = db.rawQuery("PRAGMA user_version", arrayOf<String>()).use { if (it.moveToFirst()) it.getInt(0) else 0 }
                db.execSQL("ATTACH DATABASE '${enc.path}' AS enc KEY '$pass'")
                db.rawQuery("SELECT sqlcipher_export('enc')", arrayOf<String>()).use { it.moveToFirst() }
                db.execSQL("PRAGMA enc.user_version = $version")
                db.execSQL("DETACH DATABASE enc")
            } finally {
                db.close()
            }
            for (suffix in listOf("", "-wal", "-shm", "-journal")) File(plain.path + suffix).delete()
            if (!enc.renameTo(plain)) throw IllegalStateException("Şifreli veritabanı yerine konamadı")
        }
    }
}
