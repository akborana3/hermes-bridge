package ai.hermes.bridge

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Copy once, commit first, then clear the old private file. Never fall back to plaintext. */
object Vault {
    private val files = mutableMapOf<String, SharedPreferences>()
    @Synchronized fun prefs(context: Context, name: String): SharedPreferences = files.getOrPut(name) {
        val app = context.applicationContext
        val master = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        val secure = EncryptedSharedPreferences.create(app, "sealed_$name", master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
        val old = app.getSharedPreferences(name, Context.MODE_PRIVATE)
        if (old.all.isNotEmpty()) {
            val editor = secure.edit()
            old.all.forEach { (key, v) ->
                if (!secure.contains(key)) when (v) {
                    is String -> editor.putString(key, v)
                    is Boolean -> editor.putBoolean(key, v)
                    is Int -> editor.putInt(key, v)
                    is Long -> editor.putLong(key, v)
                    is Float -> editor.putFloat(key, v)
                    is Set<*> -> editor.putStringSet(key, v.filterIsInstance<String>().toSet())
                    else -> error("Unsupported setting")
                }
            }
            check(editor.commit())
            check(old.edit().clear().commit())
        }
        secure
    }
}
