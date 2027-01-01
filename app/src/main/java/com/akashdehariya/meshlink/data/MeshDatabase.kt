package com.akashdehariya.meshlink.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.akashdehariya.meshlink.model.CallRecord
import com.akashdehariya.meshlink.model.ChatMessage

class MeshDatabase(context: Context) : SQLiteOpenHelper(context, "meshlink.db", null, 2) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS messages (
                id TEXT PRIMARY KEY,
                chat_id TEXT NOT NULL,
                sender_id TEXT NOT NULL,
                sender_name TEXT NOT NULL,
                sender_color TEXT NOT NULL,
                mine INTEGER NOT NULL,
                kind TEXT NOT NULL,
                body TEXT NOT NULL,
                media_path TEXT,
                media_name TEXT,
                media_mime TEXT,
                media_size INTEGER NOT NULL DEFAULT 0,
                duration_sec INTEGER NOT NULL DEFAULT 0,
                ts INTEGER NOT NULL,
                hops INTEGER NOT NULL DEFAULT 1,
                transport TEXT NOT NULL,
                encrypted INTEGER NOT NULL DEFAULT 0,
                acked INTEGER NOT NULL DEFAULT 0,
                queued INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_msg_chat_ts ON messages(chat_id, ts)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS calls (
                id TEXT PRIMARY KEY,
                peer_id TEXT NOT NULL,
                peer_name TEXT NOT NULL,
                video INTEGER NOT NULL,
                outgoing INTEGER NOT NULL,
                duration_sec INTEGER NOT NULL,
                route TEXT NOT NULL,
                ts INTEGER NOT NULL,
                avg_rtt_ms INTEGER NOT NULL DEFAULT 0,
                loss_pct REAL NOT NULL DEFAULT 0,
                avg_fps INTEGER NOT NULL DEFAULT 0,
                health_grade TEXT NOT NULL DEFAULT 'A'
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            try { db.execSQL("ALTER TABLE calls ADD COLUMN avg_rtt_ms INTEGER NOT NULL DEFAULT 0") } catch (_: Exception) {}
            try { db.execSQL("ALTER TABLE calls ADD COLUMN loss_pct REAL NOT NULL DEFAULT 0") } catch (_: Exception) {}
            try { db.execSQL("ALTER TABLE calls ADD COLUMN avg_fps INTEGER NOT NULL DEFAULT 0") } catch (_: Exception) {}
            try { db.execSQL("ALTER TABLE calls ADD COLUMN health_grade TEXT NOT NULL DEFAULT 'A'") } catch (_: Exception) {}
        }
    }

    @Synchronized
    fun insertMessage(m: ChatMessage) {
        val cv = ContentValues().apply {
            put("id", m.id)
            put("chat_id", m.chatId)
            put("sender_id", m.from)
            put("sender_name", m.fromName)
            put("sender_color", m.fromColor)
            put("mine", if (m.mine) 1 else 0)
            put("kind", m.kind)
            put("body", m.text)
            put("media_path", m.mediaPath)
            put("media_name", m.mediaName)
            put("media_mime", m.mediaMime)
            put("media_size", m.mediaSize)
            put("duration_sec", m.durationSec)
            put("ts", m.ts)
            put("hops", m.hops)
            put("transport", m.transport)
            put("encrypted", if (m.encrypted) 1 else 0)
            put("acked", if (m.acked) 1 else 0)
            put("queued", if (m.queued) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("messages", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
    }

    @Synchronized
    fun markAcked(messageId: String, hops: Int) {
        val cv = ContentValues().apply {
            put("acked", 1)
            put("queued", 0)
            put("hops", hops.coerceAtLeast(1))
        }
        writableDatabase.update("messages", cv, "id = ?", arrayOf(messageId))
    }

    @Synchronized
    fun loadMessages(limit: Int = 400): List<ChatMessage> {
        val out = ArrayList<ChatMessage>()
        val c = readableDatabase.rawQuery(
            "SELECT * FROM messages ORDER BY ts ASC LIMIT ?",
            arrayOf(limit.toString())
        )
        c.use {
            while (it.moveToNext()) {
                out.add(
                    ChatMessage(
                        id = it.getString(it.getColumnIndexOrThrow("id")),
                        chatId = it.getString(it.getColumnIndexOrThrow("chat_id")),
                        from = it.getString(it.getColumnIndexOrThrow("sender_id")),
                        fromName = it.getString(it.getColumnIndexOrThrow("sender_name")),
                        fromColor = it.getString(it.getColumnIndexOrThrow("sender_color")),
                        mine = it.getInt(it.getColumnIndexOrThrow("mine")) == 1,
                        kind = it.getString(it.getColumnIndexOrThrow("kind")),
                        text = it.getString(it.getColumnIndexOrThrow("body")),
                        mediaPath = it.getString(it.getColumnIndexOrThrow("media_path")),
                        mediaName = it.getString(it.getColumnIndexOrThrow("media_name")),
                        mediaMime = it.getString(it.getColumnIndexOrThrow("media_mime")),
                        mediaSize = it.getLong(it.getColumnIndexOrThrow("media_size")),
                        durationSec = it.getInt(it.getColumnIndexOrThrow("duration_sec")),
                        ts = it.getLong(it.getColumnIndexOrThrow("ts")),
                        hops = it.getInt(it.getColumnIndexOrThrow("hops")),
                        transport = it.getString(it.getColumnIndexOrThrow("transport")),
                        encrypted = it.getInt(it.getColumnIndexOrThrow("encrypted")) == 1,
                        acked = it.getInt(it.getColumnIndexOrThrow("acked")) == 1,
                        queued = it.getInt(it.getColumnIndexOrThrow("queued")) == 1
                    )
                )
            }
        }
        return out
    }

    @Synchronized
    fun insertCall(r: CallRecord) {
        val cv = ContentValues().apply {
            put("id", r.id)
            put("peer_id", r.peerId)
            put("peer_name", r.peerName)
            put("video", if (r.video) 1 else 0)
            put("outgoing", if (r.outgoing) 1 else 0)
            put("duration_sec", r.durationSec)
            put("route", r.route)
            put("ts", r.ts)
            put("avg_rtt_ms", r.avgRttMs)
            put("loss_pct", r.lossPct)
            put("avg_fps", r.avgFps)
            put("health_grade", r.healthGrade)
        }
        writableDatabase.insertWithOnConflict("calls", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    fun loadCalls(limit: Int = 80): List<CallRecord> {
        val out = ArrayList<CallRecord>()
        val c = readableDatabase.rawQuery(
            "SELECT * FROM calls ORDER BY ts DESC LIMIT ?",
            arrayOf(limit.toString())
        )
        c.use {
            while (it.moveToNext()) {
                out.add(
                    CallRecord(
                        id = it.getString(it.getColumnIndexOrThrow("id")),
                        peerId = it.getString(it.getColumnIndexOrThrow("peer_id")),
                        peerName = it.getString(it.getColumnIndexOrThrow("peer_name")),
                        video = it.getInt(it.getColumnIndexOrThrow("video")) == 1,
                        outgoing = it.getInt(it.getColumnIndexOrThrow("outgoing")) == 1,
                        durationSec = it.getInt(it.getColumnIndexOrThrow("duration_sec")),
                        route = it.getString(it.getColumnIndexOrThrow("route")),
                        ts = it.getLong(it.getColumnIndexOrThrow("ts")),
                        avgRttMs = it.getLong(it.getColumnIndexOrThrow("avg_rtt_ms")),
                        lossPct = it.getFloat(it.getColumnIndexOrThrow("loss_pct")),
                        avgFps = it.getInt(it.getColumnIndexOrThrow("avg_fps")),
                        healthGrade = it.getString(it.getColumnIndexOrThrow("health_grade")) ?: "A"
                    )
                )
            }
        }
        return out
    }

    @Synchronized
    fun clearMessages() {
        writableDatabase.delete("messages", null, null)
    }

    @Synchronized
    fun clearCalls() {
        writableDatabase.delete("calls", null, null)
    }
}
