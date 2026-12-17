package ai.hermes.bridge

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * GET {baseUrl}/models with Authorization: Bearer key parses data[].id, sorted.
 * Blocking — call from a background thread. Errors are returned, never thrown.
 */
object ModelFetcher {
    data class Result(val models:List<String>,val error:String?)

    private val client:OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .connectTimeout(15,TimeUnit.SECONDS)
        .readTimeout(30,TimeUnit.SECONDS)
        .callTimeout(60,TimeUnit.SECONDS)
        .build()

    /** Convenience: model ids only (empty on any error). */
    fun fetchModels(baseUrl:String,apiKey: String):List<String> = fetch(baseUrl,apiKey).models

    fun fetch(baseUrl:String,apiKey: String):Result {
        val base=PrivacyRules.providerBase(baseUrl)
            ?: return Result(emptyList(),"Check the HTTPS provider URL in Settings.")
        return try {
            val req=Request.Builder()
                .url("$base/models")
                .header("Authorization","Bearer ${apiKey.trim()}")
                .header("Accept","application/json")
                .get().build()
            client.newCall(req).execute().use { resp ->
                if(!resp.isSuccessful) {
                    val hint=when(resp.code) {
                        401,403 -> " — check the API key"
                        404 -> " — /models not found at this base URL"
                        else -> ""
                    }
                    Result(emptyList(),"HTTP ${resp.code}$hint")
                } else parseModels(resp.boundedJson())
            }
        } catch(e:Exception) {
            Result(emptyList(),"Could not load models. Check the provider URL and network.")
        }
    }

    /** Accepts {"data":[{"id":…}]} (OpenAI standard), {"models":[…]}, or a bare JSON array. */
    fun parseModels(body:String):Result {
        if(body.isBlank()) return Result(emptyList(),"Empty response")
        return try {
            val trimmed=body.trim()
            val arr:JSONArray = if(trimmed.startsWith("[")) JSONArray(trimmed)
            else {
                val obj=JSONObject(trimmed)
                obj.optJSONArray("data") ?: obj.optJSONArray("models")
                    ?: return Result(emptyList(),"No model list in response")
            }
            val ids=ArrayList<String>()
            for(i in 0 until arr.length()) {
                val id=when(val el=arr.opt(i)) {
                    is JSONObject -> el.optString("id")
                    is String -> el
                    else -> ""
                }
                if(id.isNotBlank()) ids.add(id)
            }
            if(ids.isEmpty()) Result(emptyList(),"Provider returned no models")
            else Result(ids.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER),null)
        } catch(e:Exception) {
            Result(emptyList(),"Invalid model list")
        }
    }

}
