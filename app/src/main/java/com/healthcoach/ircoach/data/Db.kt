package com.healthcoach.ircoach.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import java.time.LocalDate
import java.time.LocalDateTime

data class ChatMessage(
    val id: Long,
    val role: String,          // "user" | "assistant"
    val text: String,          // what is shown in the chat bubble
    val modelText: String,     // what is sent to the AI as history
    val imagePath: String?,
    val ts: String,
)

data class FoodItem(val name: String, val portion: String, val calories: Int)

/** Macro/micro nutrients in grams. Zero when unknown (meals logged before v2). */
data class Nutrients(
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val fibreG: Double = 0.0,
) {
    operator fun plus(o: Nutrients) = Nutrients(proteinG + o.proteinG, carbsG + o.carbsG, fatG + o.fatG, fibreG + o.fibreG)
}

data class Meal(
    val time: String,
    val mealType: String,
    val items: List<FoodItem>,
    val calories: Int,
    val healthRating: String,
    val nutrients: Nutrients = Nutrients(),
)

/** One day of data pulled from a fitness device via Health Connect. */
data class Activity(
    val day: LocalDate,
    val steps: Long,
    val activeKcal: Int,
    val sleepMinutes: Int,
    val restingHr: Int?,
    val workoutMinutes: Int,
)

data class Mood(val ts: String, val score: Int, val note: String)

/** Single on-device SQLite database. All calls are synchronous; call from Dispatchers.IO. */
class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "coach.db", null, 3) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE weights (day TEXT PRIMARY KEY, kg REAL NOT NULL, logged_at TEXT NOT NULL)")
        db.execSQL(
            "CREATE TABLE meals (id INTEGER PRIMARY KEY AUTOINCREMENT, day TEXT NOT NULL, logged_at TEXT NOT NULL, " +
                "meal_type TEXT NOT NULL, items TEXT NOT NULL, calories INTEGER NOT NULL, health_rating TEXT NOT NULL, " +
                "analysis TEXT NOT NULL, protein REAL NOT NULL DEFAULT 0, carbs REAL NOT NULL DEFAULT 0, " +
                "fat REAL NOT NULL DEFAULT 0, fibre REAL NOT NULL DEFAULT 0)"
        )
        createV2Tables(db)
        db.execSQL(
            "CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT, ts TEXT NOT NULL, role TEXT NOT NULL, " +
                "text TEXT NOT NULL, model_text TEXT NOT NULL, image_path TEXT)"
        )
        db.execSQL("CREATE TABLE state (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        createV3Tables(db)
    }

    private fun createV2Tables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE water (id INTEGER PRIMARY KEY AUTOINCREMENT, day TEXT NOT NULL, logged_at TEXT NOT NULL, ml INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE mood (id INTEGER PRIMARY KEY AUTOINCREMENT, ts TEXT NOT NULL, score INTEGER NOT NULL, note TEXT NOT NULL)")
        db.execSQL(
            "CREATE TABLE activity (day TEXT PRIMARY KEY, steps INTEGER NOT NULL, active_kcal INTEGER NOT NULL, " +
                "sleep_min INTEGER NOT NULL, resting_hr INTEGER, workout_min INTEGER NOT NULL)"
        )
    }

    private fun createV3Tables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE reports (id INTEGER PRIMARY KEY AUTOINCREMENT, ts TEXT NOT NULL, kind TEXT NOT NULL, summary TEXT NOT NULL, analysis TEXT NOT NULL)")
        db.execSQL("CREATE TABLE diet_plan (id INTEGER PRIMARY KEY CHECK (id = 1), created TEXT NOT NULL, plan TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            for (col in listOf("protein", "carbs", "fat", "fibre"))
                db.execSQL("ALTER TABLE meals ADD COLUMN $col REAL NOT NULL DEFAULT 0")
            createV2Tables(db)
        }
        if (oldVersion < 3) createV3Tables(db)
    }

    // ---- state ----
    fun getState(key: String, default: String = ""): String =
        readableDatabase.rawQuery("SELECT value FROM state WHERE key = ?", arrayOf(key)).use {
            if (it.moveToFirst()) it.getString(0) else default
        }

    fun setState(key: String, value: String) {
        writableDatabase.insertWithOnConflict(
            "state", null,
            ContentValues().apply { put("key", key); put("value", value) },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    // ---- chat ----
    fun addMessage(role: String, text: String, modelText: String = text, imagePath: String? = null) {
        writableDatabase.insert("messages", null, ContentValues().apply {
            put("ts", LocalDateTime.now().withNano(0).toString())
            put("role", role)
            put("text", text)
            put("model_text", modelText)
            put("image_path", imagePath)
        })
    }

    fun allMessages(): List<ChatMessage> = queryMessages("SELECT * FROM messages ORDER BY id")

    fun recentMessages(limit: Int = 30): List<ChatMessage> =
        queryMessages("SELECT * FROM (SELECT * FROM messages ORDER BY id DESC LIMIT $limit) ORDER BY id")

    private fun queryMessages(sql: String): List<ChatMessage> =
        readableDatabase.rawQuery(sql, null).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    ChatMessage(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        role = c.getString(c.getColumnIndexOrThrow("role")),
                        text = c.getString(c.getColumnIndexOrThrow("text")),
                        modelText = c.getString(c.getColumnIndexOrThrow("model_text")),
                        imagePath = c.getString(c.getColumnIndexOrThrow("image_path")),
                        ts = c.getString(c.getColumnIndexOrThrow("ts")),
                    )
                )
            }
        }

    fun clearChat() = writableDatabase.delete("messages", null, null)

    // ---- weights ----
    fun upsertWeight(day: LocalDate, kg: Double) {
        writableDatabase.insertWithOnConflict("weights", null, ContentValues().apply {
            put("day", day.toString()); put("kg", kg); put("logged_at", LocalDateTime.now().withNano(0).toString())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun weightOn(day: LocalDate): Double? =
        readableDatabase.rawQuery("SELECT kg FROM weights WHERE day = ?", arrayOf(day.toString())).use {
            if (it.moveToFirst()) it.getDouble(0) else null
        }

    fun previousWeight(before: LocalDate): Pair<LocalDate, Double>? =
        readableDatabase.rawQuery(
            "SELECT day, kg FROM weights WHERE day < ? ORDER BY day DESC LIMIT 1", arrayOf(before.toString())
        ).use { if (it.moveToFirst()) LocalDate.parse(it.getString(0)) to it.getDouble(1) else null }

    fun recentWeights(n: Int = 14): List<Pair<LocalDate, Double>> =
        readableDatabase.rawQuery("SELECT day, kg FROM weights ORDER BY day DESC LIMIT $n", null).use { c ->
            buildList { while (c.moveToNext()) add(LocalDate.parse(c.getString(0)) to c.getDouble(1)) }.reversed()
        }

    // ---- meals ----
    fun addMeal(
        day: LocalDate, mealType: String, items: List<FoodItem>, calories: Int, rating: String, analysisJson: String,
        nutrients: Nutrients = Nutrients(),
    ) {
        val arr = JSONArray()
        items.forEach { arr.put(org.json.JSONObject().put("name", it.name).put("portion", it.portion).put("calories", it.calories)) }
        writableDatabase.insert("meals", null, ContentValues().apply {
            put("day", day.toString())
            put("logged_at", LocalDateTime.now().withNano(0).toString())
            put("meal_type", mealType)
            put("items", arr.toString())
            put("calories", calories)
            put("health_rating", rating)
            put("analysis", analysisJson)
            put("protein", nutrients.proteinG); put("carbs", nutrients.carbsG)
            put("fat", nutrients.fatG); put("fibre", nutrients.fibreG)
        })
    }

    fun mealsOn(day: LocalDate): List<Meal> =
        readableDatabase.rawQuery(
            "SELECT logged_at, meal_type, items, calories, health_rating, protein, carbs, fat, fibre FROM meals WHERE day = ? ORDER BY id",
            arrayOf(day.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val arr = JSONArray(c.getString(2))
                    val items = (0 until arr.length()).map {
                        val o = arr.getJSONObject(it)
                        FoodItem(o.getString("name"), o.optString("portion"), o.optInt("calories"))
                    }
                    add(
                        Meal(
                            c.getString(0).substring(11, 16), c.getString(1), items, c.getInt(3), c.getString(4),
                            Nutrients(c.getDouble(5), c.getDouble(6), c.getDouble(7), c.getDouble(8)),
                        )
                    )
                }
            }
        }

    // ---- water ----
    fun addWater(day: LocalDate, ml: Int) {
        writableDatabase.insert("water", null, ContentValues().apply {
            put("day", day.toString()); put("logged_at", LocalDateTime.now().withNano(0).toString()); put("ml", ml)
        })
    }

    fun waterOn(day: LocalDate): Int =
        readableDatabase.rawQuery("SELECT COALESCE(SUM(ml),0) FROM water WHERE day = ?", arrayOf(day.toString())).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }

    /** Removes the most recent water entry of [day] (undo). Returns the ml removed. */
    fun undoWater(day: LocalDate): Int {
        val db = writableDatabase
        return db.rawQuery("SELECT id, ml FROM water WHERE day = ? ORDER BY id DESC LIMIT 1", arrayOf(day.toString())).use {
            if (!it.moveToFirst()) 0
            else it.getInt(1).also { _ -> db.delete("water", "id = ?", arrayOf(it.getLong(0).toString())) }
        }
    }

    /** Time ("HH:mm") of the latest water entry on [day], if any. */
    fun lastWaterTime(day: LocalDate): String? =
        readableDatabase.rawQuery("SELECT logged_at FROM water WHERE day = ? ORDER BY id DESC LIMIT 1", arrayOf(day.toString())).use {
            if (it.moveToFirst()) it.getString(0).substring(11, 16) else null
        }

    // ---- mood ----
    fun addMood(score: Int, note: String) {
        writableDatabase.insert("mood", null, ContentValues().apply {
            put("ts", LocalDateTime.now().withNano(0).toString()); put("score", score); put("note", note)
        })
    }

    fun recentMoods(n: Int = 14): List<Mood> =
        readableDatabase.rawQuery("SELECT ts, score, note FROM mood ORDER BY id DESC LIMIT $n", null).use { c ->
            buildList { while (c.moveToNext()) add(Mood(c.getString(0), c.getInt(1), c.getString(2))) }.reversed()
        }

    // ---- device activity ----
    fun upsertActivity(a: Activity) {
        writableDatabase.insertWithOnConflict("activity", null, ContentValues().apply {
            put("day", a.day.toString()); put("steps", a.steps); put("active_kcal", a.activeKcal)
            put("sleep_min", a.sleepMinutes); put("resting_hr", a.restingHr); put("workout_min", a.workoutMinutes)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun activityOn(day: LocalDate): Activity? =
        readableDatabase.rawQuery(
            "SELECT steps, active_kcal, sleep_min, resting_hr, workout_min FROM activity WHERE day = ?", arrayOf(day.toString())
        ).use {
            if (it.moveToFirst()) Activity(day, it.getLong(0), it.getInt(1), it.getInt(2), if (it.isNull(3)) null else it.getInt(3), it.getInt(4))
            else null
        }

    // ---- lab reports ----
    fun addReport(kind: String, summary: String, analysisJson: String) {
        writableDatabase.insert("reports", null, ContentValues().apply {
            put("ts", LocalDateTime.now().withNano(0).toString()); put("kind", kind); put("summary", summary); put("analysis", analysisJson)
        })
    }

    /** (date, kind, summary) of the most recent reports, oldest first. */
    fun recentReports(n: Int = 5): List<Triple<String, String, String>> =
        readableDatabase.rawQuery("SELECT ts, kind, summary FROM reports ORDER BY id DESC LIMIT $n", null).use { c ->
            buildList { while (c.moveToNext()) add(Triple(c.getString(0).take(10), c.getString(1), c.getString(2))) }.reversed()
        }

    // ---- diet plan ----
    fun saveDietPlan(json: String) {
        writableDatabase.insertWithOnConflict("diet_plan", null, ContentValues().apply {
            put("id", 1); put("created", LocalDateTime.now().withNano(0).toString()); put("plan", json)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun dietPlanJson(): String? =
        readableDatabase.rawQuery("SELECT plan FROM diet_plan WHERE id = 1", null).use { if (it.moveToFirst()) it.getString(0) else null }

    companion object {
        @Volatile private var instance: Db? = null
        fun get(ctx: Context): Db = instance ?: synchronized(this) {
            instance ?: Db(ctx.applicationContext).also { instance = it }
        }
    }
}
