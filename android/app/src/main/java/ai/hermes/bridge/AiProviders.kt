package ai.hermes.bridge

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Bearer key or OAuth access token. */
typealias TokenStr = String

/**
 * v11 shared provider/model config. SharedPreferences file "ai_config":
 *   mode               "relay" | "direct" (default)
 *   providers          JSON array [{id,name,baseUrl,apiKey,authType,refreshToken,tokenExpiry,clientId}]
 *   active_provider_id String
 *   active_model       String
 * authType: "api_key" (Bearer key; legacy "bearer" accepted) | "oauth_codex" | "oauth_nous".
 * For OAuth providers apiKey holds the current access_token; PhoneAgent reads it as Bearer unchanged.
 * Agent B reads the same prefs directly; this class is the Settings-side CRUD helper.
 */
object AiProviders {
    const val PREFS_NAME="ai_config"
    const val KEY_MODE="mode"
    const val KEY_PROVIDERS="providers"
    const val KEY_ACTIVE_PROVIDER_ID="active_provider_id"
    const val KEY_ACTIVE_MODEL="active_model"
    const val MODE_RELAY="relay"
    const val MODE_DIRECT="direct"

    const val AUTH_API_KEY="api_key"
    const val AUTH_OAUTH_CODEX="oauth_codex"
    const val AUTH_OAUTH_NOUS="oauth_nous"

    data class Provider(
        val id:String,
        val name:String,
        val baseUrl:String,
        val apiKey: TokenStr,
        val authType:String=AUTH_API_KEY,
        val refreshToken:String="",
        val tokenExpiry:Long=0L,          // epoch millis; 0 = unknown
        val clientId:String=""            // OAuth client id (Nous: user-entered "agent:{id}")
    )

    data class Preset(val id:String,val label:String,val baseUrl:String,val authType:String=AUTH_API_KEY)

    /** OpenAI-compatible presets (Bearer key) plus v11 OAuth presets. */
    val presets:List<Preset> = listOf(
        Preset("openrouter","OpenRouter","https://openrouter.ai/api/v1"),
        Preset("nous","Nous Research (API key)","https://inference.nousresearch.com/v1"),
        Preset("openai","OpenAI (API key)","https://api.openai.com/v1"),
        Preset("groq","Groq","https://api.groq.com/openai/v1"),
        Preset("together","Together","https://api.together.xyz/v1"),
        Preset("mistral","Mistral","https://api.mistral.ai/v1"),
        Preset("codex_oauth","OpenAI Codex (OAuth)",OAuthEngine.CODEX_INFERENCE_BASE,AUTH_OAUTH_CODEX),
        Preset("nous_oauth","Nous (OAuth)",OAuthEngine.NOUS_INFERENCE_BASE,AUTH_OAUTH_NOUS),
        Preset("deepseek","DeepSeek","https://api.deepseek.com/v1"),
        Preset("nvidia","NVIDIA NIM","https://integrate.api.nvidia.com/v1"),
        Preset("custom","Custom","")
    )

    fun isOAuth(authType:String):Boolean = authType==AUTH_OAUTH_CODEX || authType==AUTH_OAUTH_NOUS

    fun prefs(ctx:Context):SharedPreferences = Vault.prefs(ctx, PREFS_NAME)

    fun newId():String = UUID.randomUUID().toString()

    fun toJson(p:Provider):JSONObject = JSONObject()
        .put("id",p.id).put("name",p.name).put("baseUrl",p.baseUrl)
        .put("apiKey",p.apiKey).put("authType",p.authType)
        .put("refreshToken",p.refreshToken).put("tokenExpiry",p.tokenExpiry)
        .put("clientId",p.clientId)

    fun fromJson(o:JSONObject):Provider? = try {
        val rawType=o.optString("authType","").ifBlank { AUTH_API_KEY }
        val type=when(rawType) {
            AUTH_OAUTH_CODEX,AUTH_OAUTH_NOUS -> rawType
            else -> AUTH_API_KEY   // legacy "bearer" and anything unknown
        }
        val p=Provider(
            o.optString("id"),o.optString("name"),o.optString("baseUrl"),
            o.optString("apiKey"),type,
            o.optString("refreshToken"),o.optLong("tokenExpiry",0L),
            o.optString("clientId")
        )
        if(p.id.isBlank()) null else p
    } catch(e:Exception) { null }

    fun load(ctx:Context):List<Provider> {
        val raw=prefs(ctx).getString(KEY_PROVIDERS,null) ?: return emptyList()
        return try {
            val arr=JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { fromJson(it) } }
        } catch(e:Exception) { emptyList() }
    }

    fun save(ctx:Context,providers:List<Provider>) {
        val arr=JSONArray()
        for(p in providers) arr.put(toJson(p))
        prefs(ctx).edit().putString(KEY_PROVIDERS,arr.toString()).apply()
    }

    /** Upsert by id; auto-activates the first provider added. Returns the stored provider. */
    fun add(ctx:Context,provider:Provider):Provider {
        val p=if(provider.id.isBlank()) provider.copy(id=newId()) else provider
        val list=load(ctx).filter { it.id!=p.id } + p
        save(ctx,list)
        if(getActiveId(ctx).isBlank()) setActiveId(ctx,p.id)
        return p
    }

    fun update(ctx:Context,provider:Provider) {
        save(ctx,load(ctx).map { if(it.id==provider.id) provider else it })
    }

    fun delete(ctx:Context,id:String) {
        val settings=Vault.prefs(ctx,"controls")
        if(settings.getString("fallback",null)==id) settings.edit().remove("fallback").remove("fallbackModel").apply()
        ActionGate.endSession()
        save(ctx,load(ctx).filter { it.id!=id })
        if(getActiveId(ctx)==id) prefs(ctx).edit().remove(KEY_ACTIVE_PROVIDER_ID).remove(KEY_ACTIVE_MODEL).apply()
    }

    fun get(ctx:Context,id:String):Provider? = load(ctx).firstOrNull { it.id==id }

    fun getActiveId(ctx:Context):String = prefs(ctx).getString(KEY_ACTIVE_PROVIDER_ID,"") ?: ""
    fun setActiveId(ctx:Context,id:String) { prefs(ctx).edit().putString(KEY_ACTIVE_PROVIDER_ID,id).apply() }
    fun getActive(ctx:Context):Provider? = get(ctx,getActiveId(ctx))

    fun getMode(ctx:Context):String {
        val m=prefs(ctx).getString(KEY_MODE,MODE_DIRECT)
        return if(m==MODE_DIRECT) MODE_DIRECT else MODE_RELAY
    }
    fun setMode(ctx:Context,mode:String) {
        if(getMode(ctx)!=mode) { LiveBubble.close(); ActionGate.endSession() }
        if (mode == MODE_DIRECT && BridgeService.isRunning) ctx.stopService(android.content.Intent(ctx,BridgeService::class.java))
        prefs(ctx).edit().putString(KEY_MODE,if(mode==MODE_DIRECT) MODE_DIRECT else MODE_RELAY).apply()
    }

    fun getActiveModel(ctx:Context):String = prefs(ctx).getString(KEY_ACTIVE_MODEL,"") ?: ""
    fun setActiveModel(ctx:Context,model:String) { prefs(ctx).edit().putString(KEY_ACTIVE_MODEL,model).apply() }
}
