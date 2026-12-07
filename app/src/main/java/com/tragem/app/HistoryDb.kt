package com.tragem.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Entry(val id: Long, val src: String, val dst: String, val fav: Boolean, val ts: Long)

class HistoryDb private constructor(ctx: Context) :
    SQLiteOpenHelper(ctx.applicationContext, "tragem.db", null, 1) {

    companion object {
        @Volatile private var inst: HistoryDb? = null
        fun get(ctx: Context): HistoryDb =
            inst ?: synchronized(this) { inst ?: HistoryDb(ctx).also { inst = it } }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE history(id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "src TEXT NOT NULL, dst TEXT NOT NULL, fav INTEGER NOT NULL DEFAULT 0, ts INTEGER NOT NULL)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun add(src: String, dst: String): Long {
        val v = ContentValues().apply {
            put("src", src); put("dst", dst); put("fav", 0); put("ts", System.currentTimeMillis())
        }
        return writableDatabase.insert("history", null, v)
    }

    fun list(favOnly: Boolean): List<Entry> {
        val out = mutableListOf<Entry>()
        val where = if (favOnly) "fav = 1" else null
        readableDatabase.query("history", null, where, null, null, null, "ts DESC", "500").use { c ->
            while (c.moveToNext()) {
                out.add(
                    Entry(
                        c.getLong(c.getColumnIndexOrThrow("id")),
                        c.getString(c.getColumnIndexOrThrow("src")),
                        c.getString(c.getColumnIndexOrThrow("dst")),
                        c.getInt(c.getColumnIndexOrThrow("fav")) == 1,
                        c.getLong(c.getColumnIndexOrThrow("ts"))
                    )
                )
            }
        }
        return out
    }

    fun setFav(id: Long, fav: Boolean) {
        val v = ContentValues().apply { put("fav", if (fav) 1 else 0) }
        writableDatabase.update("history", v, "id = ?", arrayOf(id.toString()))
    }

    fun delete(id: Long) {
        writableDatabase.delete("history", "id = ?", arrayOf(id.toString()))
    }

    fun clear() {
        writableDatabase.delete("history", null, null)
    }
}
