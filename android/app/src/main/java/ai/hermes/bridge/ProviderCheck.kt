package ai.hermes.bridge

import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.*
import java.util.concurrent.TimeUnit

/** Owner-started checks use a synthetic request only. No responses are ever dispatched. */
internal object ProviderCheck {
    private val client=OkHttpClient.Builder().callTimeout(18,TimeUnit.SECONDS)
        .followRedirects(false).retryOnConnectionFailure(false).build()
    fun probe(p:AiProviders.Provider,model:String,kind:String):String {
        val t=android.os.SystemClock.elapsedRealtime()
        return runCatching {
            val base=requireNotNull(PrivacyRules.providerBase(p.baseUrl))
            require(base.startsWith("https://"))
            val url=if(base.endsWith("/chat/completions")) base else base+"/chat/completions"
            val msg=JSONObject().put("role","user").put("content","Answer OK.")
            val body=JSONObject().put("model",model).put("messages",JSONArray().put(msg))
            val answer=if(java.security.SecureRandom().nextBoolean()) "blue" else "red"
            when(kind) {
                "Tools" -> {
                    msg.put("content","Call check_connection once using no arguments.")
                    val fn=JSONObject().put("name","check_connection").put("description","Test only")
                        .put("parameters",JSONObject().put("type","object").put("properties",JSONObject()))
                    body.put("tools",JSONArray().put(JSONObject().put("type","function").put("function",fn)))
                }
                "Streaming" -> body.put("stream",true)
                "Vision" -> {
                    val image=android.graphics.Bitmap.createBitmap(128,128,android.graphics.Bitmap.Config.ARGB_8888)
                    image.eraseColor(if(answer=="blue") android.graphics.Color.BLUE else android.graphics.Color.RED)
                    val buffer=java.io.ByteArrayOutputStream()
                    image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,buffer)
                    image.recycle()
                    val data="data:image/png;base64,"+android.util.Base64.encodeToString(buffer.toByteArray(),android.util.Base64.NO_WRAP)
                    msg.put("content",JSONArray().put(JSONObject().put("type","text").put("text","Name the solid color in one English word."))
                        .put(JSONObject().put("type","image_url").put("image_url",JSONObject().put("url",data))))
                }
            }
            val req=Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType()))
            if(p.apiKey.isNotBlank()) req.header("Authorization","Bearer "+p.apiKey)
            client.newCall(req.build()).execute().use { res ->
                if(!res.isSuccessful) return@use "HTTP "+res.code
                val raw=res.peekBody(131072).string()
                val valid=if(kind=="Streaming") raw.lineSequence().any {
                    it.startsWith("data:") && it.contains("\"delta\"") && it.contains("\"content\"")
                } else {
                    val reply=JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
                    when(kind) {
                        "Tools" -> reply.optJSONArray("tool_calls")?.optJSONObject(0)?.optJSONObject("function")?.optString("name")=="check_connection"
                        "Vision" -> reply.optString("content").trim().trimEnd('.').equals(answer,true)
                        else -> !reply.isNull("content") && reply.optString("content").isNotBlank()
                    }
                }
                if(valid) "Passed" else "Inconclusive"
            }
        }.getOrDefault("Cannot verify")+" · "+(android.os.SystemClock.elapsedRealtime()-t)+" ms"
    }
}
