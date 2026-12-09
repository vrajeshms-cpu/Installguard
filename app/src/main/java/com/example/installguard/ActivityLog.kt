package com.example.installguard

import android.app.AppOpsManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Process

class LogDb(c: Context) : SQLiteOpenHelper(c, "log.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE ev(ts INTEGER, pkg TEXT, kind INTEGER)")
        db.execSQL("CREATE INDEX ev_ts ON ev(ts)")
    }
    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {}
}

/** Records which apps were opened and for how long. Keeps 7 days. */
object ActivityLog {
    private const val WEEK = 7L * 24 * 3600 * 1000
    private const val JOB_ID = 42

    class Session(val pkg: String, val start: Long, var end: Long)

    @Suppress("DEPRECATION")
    fun hasAccess(c: Context): Boolean {
        val ops = c.getSystemService(AppOpsManager::class.java)
        val mode = ops.checkOpNoThrow("android:get_usage_stats", Process.myUid(), c.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Copies new foreground/background events into our own database and prunes old ones. */
    @Suppress("DEPRECATION")
    @Synchronized
    fun collect(c: Context) {
        if (!hasAccess(c)) return
        val prefs = c.getSharedPreferences("log", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val from = maxOf(prefs.getLong("last", 0L) + 1, now - WEEK)
        val events = c.getSystemService(UsageStatsManager::class.java).queryEvents(from, now)
        val e = UsageEvents.Event()
        val db = LogDb(c).writableDatabase
        db.beginTransaction()
        try {
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                    e.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND) {
                    db.execSQL("INSERT INTO ev VALUES(?,?,?)",
                        arrayOf<Any?>(e.timeStamp, e.packageName, e.eventType))
                }
            }
            db.delete("ev", "ts < ?", arrayOf((now - WEEK).toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        prefs.edit().putLong("last", now).apply()
    }

    /** Turns raw events into sessions: one row per stretch of using the same app. */
    fun sessions(c: Context): List<Session> {
        val out = ArrayList<Session>()
        var cur: Session? = null
        val since = (System.currentTimeMillis() - WEEK).toString()
        LogDb(c).readableDatabase
            .rawQuery("SELECT ts,pkg,kind FROM ev WHERE ts >= ? ORDER BY ts", arrayOf(since))
            .use {
                while (it.moveToNext()) {
                    val ts = it.getLong(0); val pkg = it.getString(1); val kind = it.getInt(2)
                    if (pkg == c.packageName) continue
                    val s = cur
                    if (kind == 1) {
                        if (s != null && s.pkg == pkg && ts - s.end < 60_000) {
                            s.end = ts
                        } else {
                            if (s != null) out.add(s)
                            cur = Session(pkg, ts, ts)
                        }
                    } else if (s != null && s.pkg == pkg) {
                        s.end = ts
                    }
                }
            }
        cur?.let { out.add(it) }
        return out
    }

    /** Collect every 15 minutes in the background, also after a reboot. */
    fun schedule(c: Context) {
        val js = c.getSystemService(JobScheduler::class.java)
        if (js.getPendingJob(JOB_ID) != null) return
        js.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(c, CollectJobService::class.java))
                .setPeriodic(15 * 60 * 1000L)
                .setPersisted(true)
                .build()
        )
    }
}

class CollectJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            try { ActivityLog.collect(this) } finally { jobFinished(params, false) }
        }.start()
        return true
    }
    override fun onStopJob(params: JobParameters) = false
}
