package ai.hermes.bridge

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.UUID

/**
 * Local conversation store: one row per chat thread ("bot") and one row per
 * message. Threads carry their own character identity (shape/colour) and the
 * model that answers in them, so the app behaves like Jaunty's crew roster.
 */
object ChatStore {
    data class Thread(
        val id: String, val title: String, val kind: String,
        val shape: String, val color: String, val model: String,
        val updated: Long, val unread: Int, val draft: String,
        val lastText: String, val pinned: Boolean
    )

    data class Message(
        val id: String, val thread: String, val role: String, val kind: String,
        val text: String, val detail: String, val status: String,
        val ts: Long, val extra: String
    )

    const val KIND_RELAY = "relay"
    const val KIND_BOT = "bot"

    const val ROLE_USER = "user"
    const val ROLE_BOT = "bot"
    const val ROLE_TOOL = "tool"
    const val ROLE_APPROVAL = "approval"
    const val ROLE_SYSTEM = "system"

    const val MSG_TEXT = "text"
    const val MSG_TOOL = "tool"
    const val MSG_APPROVAL = "approval"
    const val MSG_FILE = "file"
    const val MSG_ERROR = "error"

    private var helper: Db? = null
    private val relayId = "relay"

    private class Db(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "jaunty_chats.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE threads(id TEXT PRIMARY KEY,title TEXT,kind TEXT,shape TEXT,color TEXT,model TEXT,updated INTEGER,unread INTEGER,draft TEXT,last_text TEXT,pinned INTEGER)")
            db.execSQL("CREATE TABLE messages(id TEXT PRIMARY KEY,thread TEXT,role TEXT,kind TEXT,text TEXT,detail TEXT,status TEXT,ts INTEGER,extra TEXT)")
            db.execSQL("CREATE INDEX messages_thread ON messages(thread, ts)")
        }
        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {}
    }

    @Synchronized
    private fun db(ctx: Context): SQLiteDatabase {
        val h = helper ?: Db(ctx).also { helper = it }
        return h.writableDatabase
    }

    /** The single relay thread (Hermes on your machine) always exists. */
    fun ensureRelay(ctx: Context): Thread {
        thread(ctx, relayId)?.let { return it }
        val t = Thread(relayId, "Hermes", KIND_RELAY, Prefs.botShape(ctx), Prefs.botColor(ctx), "", System.currentTimeMillis(), 0, "", "Your agent on the relay", false)
        db(ctx).insertWithOnConflict("threads", null, values(t), SQLiteDatabase.CONFLICT_REPLACE)
        return t
    }

    private fun values(t: Thread) = ContentValues().apply {
        put("id", t.id); put("title", t.title); put("kind", t.kind)
        put("shape", t.shape); put("color", t.color); put("model", t.model)
        put("updated", t.updated); put("unread", t.unread); put("draft", t.draft)
        put("last_text", t.lastText); put("pinned", if (t.pinned) 1 else 0)
    }

    private fun read(c: android.database.Cursor): Thread = Thread(
        c.getString(0), c.getString(1) ?: "Chat", c.getString(2) ?: KIND_BOT,
        c.getString(3) ?: "circle", c.getString(4) ?: "#FF5A36", c.getString(5) ?: "",
        c.getLong(6), c.getInt(7), c.getString(8) ?: "", c.getString(9) ?: "", c.getInt(10) == 1
    )

    fun threads(ctx: Context): List<Thread> {
        ensureRelay(ctx)
        val out = ArrayList<Thread>()
        db(ctx).rawQuery("SELECT id,title,kind,shape,color,model,updated,unread,draft,last_text,pinned FROM threads ORDER BY pinned DESC, updated DESC", null).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        return out
    }

    fun thread(ctx: Context, id: String): Thread? {
        db(ctx).rawQuery("SELECT id,title,kind,shape,color,model,updated,unread,draft,last_text,pinned FROM threads WHERE id=?", arrayOf(id)).use { c ->
            return if (c.moveToFirst()) read(c) else null
        }
    }

    fun createThread(ctx: Context, title: String, shape: String, color: String, model: String = "", kind: String = KIND_BOT): Thread {
        val t = Thread("b-" + UUID.randomUUID().toString().take(8), title.ifBlank { "New bot" }, kind, shape, color, model, System.currentTimeMillis(), 0, "", "New conversation", false)
        db(ctx).insertWithOnConflict("threads", null, values(t), SQLiteDatabase.CONFLICT_REPLACE)
        return t
    }

    fun updateThread(ctx: Context, t: Thread) {
        db(ctx).update("threads", values(t), "id=?", arrayOf(t.id))
    }

    fun rename(ctx: Context, id: String, title: String) {
        db(ctx).execSQL("UPDATE threads SET title=? WHERE id=?", arrayOf(title, id))
    }

    fun setDraft(ctx: Context, id: String, draft: String) {
        db(ctx).execSQL("UPDATE threads SET draft=? WHERE id=?", arrayOf(draft, id))
    }

    fun markRead(ctx: Context, id: String) {
        db(ctx).execSQL("UPDATE threads SET unread=0 WHERE id=?", arrayOf(id))
    }

    fun bumpUnread(ctx: Context, id: String) {
        db(ctx).execSQL("UPDATE threads SET unread=unread+1 WHERE id=? AND id<>?", arrayOf(id, ChatState.openThread ?: ""))
    }

    fun delete(ctx: Context, id: String) {
        if(LiveBubble.active(id)) LiveBubble.close()
        PhoneAgent.clearHistory(id)
        TaskShelf.erase(ctx,id)
        Vault.prefs(ctx,"controls").edit().remove("memory:$id").remove("flows:$id").remove("chatOnly:$id").apply()
        if (id == relayId) {
            db(ctx).delete("messages", "thread=?", arrayOf(id))
            db(ctx).execSQL("UPDATE threads SET last_text='', unread=0, draft='', updated=? WHERE id=?", arrayOf(System.currentTimeMillis(), id))
            return
        }
        db(ctx).delete("messages", "thread=?", arrayOf(id))
        db(ctx).delete("threads", "id=?", arrayOf(id))
    }

    private fun msgValues(m: Message) = ContentValues().apply {
        put("id", m.id); put("thread", m.thread); put("role", m.role); put("kind", m.kind)
        put("text", m.text); put("detail", m.detail); put("status", m.status); put("ts", m.ts); put("extra", m.extra)
    }

    private fun readMsg(c: android.database.Cursor) = Message(
        c.getString(0), c.getString(1), c.getString(2), c.getString(3),
        c.getString(4) ?: "", c.getString(5) ?: "", c.getString(6) ?: "", c.getLong(7), c.getString(8) ?: ""
    )

    @Synchronized
    fun add(ctx: Context, m: Message): Message {
        db(ctx).insertWithOnConflict("messages", null, msgValues(m), SQLiteDatabase.CONFLICT_REPLACE)
        // Tool rows must not become the chat preview ("Running find_nodes").
        val preview = when (m.kind) {
            MSG_TOOL -> null
            MSG_APPROVAL -> "Needs your approval"
            else -> m.text.replace('\n', ' ').take(140)
        }
        if (preview == null) db(ctx).execSQL("UPDATE threads SET updated=? WHERE id=?", arrayOf(m.ts, m.thread))
        else db(ctx).execSQL("UPDATE threads SET updated=?, last_text=? WHERE id=?", arrayOf(m.ts, preview, m.thread))
        if (m.role != ROLE_USER) bumpUnread(ctx, m.thread)
        return m
    }

    fun message(ctx: Context, id: String): Message? {
        db(ctx).rawQuery("SELECT id,thread,role,kind,text,detail,status,ts,extra FROM messages WHERE id=?", arrayOf(id)).use { c ->
            return if (c.moveToFirst()) readMsg(c) else null
        }
    }

    fun updateMessage(ctx: Context, id: String, text: String? = null, detail: String? = null, status: String? = null) {
        val cv = ContentValues()
        text?.let { cv.put("text", it) }
        detail?.let { cv.put("detail", it) }
        status?.let { cv.put("status", it) }
        if (cv.size() > 0) db(ctx).update("messages", cv, "id=?", arrayOf(id))
    }

    fun messages(ctx: Context, thread: String, limit: Int = 200): List<Message> {
        val out = ArrayList<Message>()
        db(ctx).rawQuery(
            "SELECT id,thread,role,kind,text,detail,status,ts,extra FROM messages WHERE thread=? ORDER BY ts DESC, rowid DESC LIMIT ?",
            arrayOf(thread, limit.toString())
        ).use { c -> while (c.moveToNext()) out.add(readMsg(c)) }
        out.reverse()
        return out
    }

    fun clear(ctx: Context, thread: String) {
        PhoneAgent.clearHistory(thread)
        TaskShelf.erase(ctx,thread)
        db(ctx).delete("messages", "thread=?", arrayOf(thread))
        db(ctx).execSQL("UPDATE threads SET last_text='', unread=0, draft='', updated=? WHERE id=?", arrayOf(System.currentTimeMillis(), thread))
    }

    fun unreadTotal(ctx: Context): Int {
        db(ctx).rawQuery("SELECT SUM(unread) FROM threads", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }
}
