package ai.hermes.bridge

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * v11 OAuth engine: PKCE S256 authorization-code flow for OpenAI Codex and Nous Portal.
 *
 * Flow: [startLogin] opens the system browser (ACTION_VIEW) and a loopback receiver
 * ([OAuthLoopback]) on the redirect port. On callback it verifies state, exchanges the
 * code at the token endpoint with the PKCE verifier, and stores access_token (as
 * Provider.apiKey so the existing Bearer path works), refresh_token and expiry.
 * [refreshIfNeeded] silently refreshes before use; [signOut] clears tokens.
 *
 * All network calls block — call refresh/refreshIfNeeded from a background thread.
 * startLogin delivers its result on the main thread.
 */
object OAuthEngine {
    // ---- CODEX preset (OpenAI Codex CLI public client; constants verified in V11_PLAN) ----
    const val CODEX_CLIENT_ID="app_EMoamEEZ73f0CkXaXp7hrann"
    const val CODEX_AUTHORIZE="https://auth.openai.com/oauth/authorize"
    const val CODEX_TOKEN="https://auth.openai.com/oauth/token"
    const val CODEX_REDIRECT="http://localhost:1455/auth/callback"
    const val CODEX_REDIRECT_PORT=1455
    const val CODEX_SCOPE="openid profile email offline_access"
    const val CODEX_INFERENCE_BASE="https://chatgpt.com/backend-api/codex"

    // ---- NOUS preset (Portal PKCE; client id is user-entered "agent:{instance_id}") ----
    const val NOUS_PORTAL="https://portal.nousresearch.com"
    const val NOUS_AUTHORIZE="$NOUS_PORTAL/oauth/authorize"
    const val NOUS_TOKEN="$NOUS_PORTAL/api/oauth/token"
    const val NOUS_SCOPE="agent_dashboard:access"
    const val NOUS_INFERENCE_BASE="https://inference.nousresearch.com/v1"
    const val NOUS_REFRESH_HEADER="x-nous-refresh-token"

    data class LoginResult(val ok:Boolean,val provider:AiProviders.Provider?,val error:String?)

    private data class TokenSet(val accessToken:String,val refreshToken:String?,val expiresInSec:Long)

    private data class Pending(
        val providerId:String,val state:String,val verifier:String,val redirectUri:String,
        val clientId:String,val tokenUrl:String,val nous:Boolean,val handle:OAuthLoopback.Handle
    )

    private val main=Handler(Looper.getMainLooper())
    private val random=SecureRandom()
    private val lock=Any()
    private var pending:Pending?=null

    private val client:OkHttpClient=OkHttpClient.Builder()
        .connectTimeout(20,TimeUnit.SECONDS)
        .readTimeout(30,TimeUnit.SECONDS)
        .callTimeout(60,TimeUnit.SECONDS)
        .build()

    // ---- PKCE helpers ----
    fun b64url(bytes:ByteArray):String=Base64.encodeToString(bytes,Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    /** verifier = b64url(random 64 bytes) */
    fun newVerifier():String=ByteArray(64).also { random.nextBytes(it) }.let { b64url(it) }
    /** challenge = b64url(sha256(verifier)) */
    fun challengeFor(verifier:String):String=b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
    fun newState():String=ByteArray(24).also { random.nextBytes(it) }.let { b64url(it) }

    fun buildAuthorizeUrl(
        authorizeUrl:String,clientId:String,redirectUri:String,scope:String,
        challenge:String,state:String,extra:Map<String,String>
    ):String {
        val b=Uri.parse(authorizeUrl).buildUpon()
            .appendQueryParameter("response_type","code")
            .appendQueryParameter("client_id",clientId)
            .appendQueryParameter("redirect_uri",redirectUri)
            .appendQueryParameter("scope",scope)
            .appendQueryParameter("state",state)
            .appendQueryParameter("code_challenge",challenge)
            .appendQueryParameter("code_challenge_method","S256")
        for((k,v) in extra) b.appendQueryParameter(k,v)
        return b.build().toString()
    }

    /**
     * Launch browser consent + loopback receiver. [onDone] is always delivered on the
     * main thread. Only one login may be in flight at a time.
     */
    fun startLogin(ctx:Context,provider:AiProviders.Provider,onDone:(LoginResult)->Unit,onLink:((String)->Unit)?=null) {
        val appCtx=ctx.applicationContext
        val codex=provider.authType==AiProviders.AUTH_OAUTH_CODEX
        val nous=provider.authType==AiProviders.AUTH_OAUTH_NOUS
        if(!codex && !nous) { deliver(onDone,LoginResult(false,null,"This provider doesn't use OAuth.")); return }
        val clientId=if(codex) CODEX_CLIENT_ID else provider.clientId.trim()
        if(clientId.isBlank()) {
            deliver(onDone,LoginResult(false,null,"Enter the Portal client ID (agent:…) in Edit first.")); return
        }
        synchronized(lock) {
            if(pending!=null) { deliver(onDone,LoginResult(false,null,"A sign-in is already in progress.")); return }
        }
        val verifier=newVerifier()
        val state=newState()
        val handle=try {
            OAuthLoopback.start(if(codex) CODEX_REDIRECT_PORT else 0) { cb -> onCallback(appCtx,cb,onDone) }
        } catch(e:Exception) {
            deliver(onDone,LoginResult(false,null,"Couldn't open the local sign-in port: ${e.message}")); return
        }
        val redirectUri=if(codex) CODEX_REDIRECT else "http://127.0.0.1:${handle.port}/auth/callback"
        val extra=if(codex) mapOf(
            "id_token_add_organizations" to "true",
            "codex_cli_simplified_flow" to "true",
            "originator" to "codex_cli_rs"
        ) else emptyMap()
        val url=buildAuthorizeUrl(
            if(codex) CODEX_AUTHORIZE else NOUS_AUTHORIZE,clientId,redirectUri,
            if(codex) CODEX_SCOPE else NOUS_SCOPE,challengeFor(verifier),state,extra
        )
        synchronized(lock) {
            pending=Pending(provider.id,state,verifier,redirectUri,clientId,if(codex) CODEX_TOKEN else NOUS_TOKEN,nous,handle)
        }
        try {
            onLink?.invoke(url)
            appCtx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch(e:Exception) {
            cancelPending()
            deliver(onDone,LoginResult(false,null,"No browser available to open the sign-in page."))
        }
    }

    /** Runs on the loopback background thread; performs the token exchange there. */
    private fun onCallback(ctx:Context,cb:OAuthLoopback.Callback,onDone:(LoginResult)->Unit) {
        val p=synchronized(lock) { val cur=pending; pending=null; cur } ?: return
        try {
            when {
                cb.error!=null -> deliver(onDone,LoginResult(false,null,"Sign-in failed: ${cb.error}"))
                cb.code.isNullOrBlank() -> deliver(onDone,LoginResult(false,null,"Sign-in returned no authorization code."))
                cb.state!=p.state -> deliver(onDone,LoginResult(false,null,"Sign-in state mismatch — aborted for safety."))
                else -> {
                    val tokens=exchangeCode(p,cb.code)
                    val stored=AiProviders.get(ctx,p.providerId)
                    if(stored==null) { deliver(onDone,LoginResult(false,null,"Provider was removed during sign-in.")); return }
                    val updated=stored.copy(
                        apiKey=tokens.accessToken,
                        refreshToken=tokens.refreshToken ?: stored.refreshToken,
                        tokenExpiry=if(tokens.expiresInSec>0) System.currentTimeMillis()+tokens.expiresInSec*1000L else 0L
                    )
                    AiProviders.update(ctx,updated)
                    deliver(onDone,LoginResult(true,updated,null))
                }
            }
        } catch(e:Exception) {
            deliver(onDone,LoginResult(false,null,e.message ?: "Token exchange failed"))
        } finally {
            p.handle.stop()
        }
    }

    private fun cancelPending() {
        val p=synchronized(lock) { val cur=pending; pending=null; cur }
        p?.handle?.stop()
    }

    private fun exchangeCode(p:Pending,code:String):TokenSet {
        val body=FormBody.Builder()
            .add("grant_type","authorization_code")
            .add("code",code)
            .add("redirect_uri",p.redirectUri)
            .add("client_id",p.clientId)
            .add("code_verifier",p.verifier)
            .build()
        return postToken(p.tokenUrl,body,null)
    }

    /** Blocking refresh_token grant. Nous additionally sends the x-nous-refresh-token header. */
    fun refresh(ctx:Context,provider:AiProviders.Provider):AiProviders.Provider {
        val codex=provider.authType==AiProviders.AUTH_OAUTH_CODEX
        val nous=provider.authType==AiProviders.AUTH_OAUTH_NOUS
        require(codex || nous) { "Not an OAuth provider" }
        require(provider.refreshToken.isNotBlank()) { "No refresh token — sign in again" }
        val clientId=if(codex) CODEX_CLIENT_ID else provider.clientId.trim().ifBlank {
            throw IllegalStateException("Missing Portal client ID")
        }
        val body=FormBody.Builder()
            .add("grant_type","refresh_token")
            .add("refresh_token",provider.refreshToken)
            .add("client_id",clientId)
            .build()
        val tokens=postToken(if(codex) CODEX_TOKEN else NOUS_TOKEN,body,if(nous) provider.refreshToken else null)
        val stored=AiProviders.get(ctx,provider.id) ?: provider
        val updated=stored.copy(
            apiKey=tokens.accessToken,
            refreshToken=tokens.refreshToken ?: stored.refreshToken,
            tokenExpiry=if(tokens.expiresInSec>0) System.currentTimeMillis()+tokens.expiresInSec*1000L else 0L
        )
        AiProviders.update(ctx,updated)
        return updated
    }

    /**
     * Blocking; call from a background thread. Returns the provider unchanged when no
     * refresh is needed, the refreshed provider on success, or null when refresh failed
     * (caller should surface "sign in again").
     */
    fun refreshIfNeeded(ctx:Context,provider:AiProviders.Provider):AiProviders.Provider? {
        if(!AiProviders.isOAuth(provider.authType)) return provider
        if(provider.refreshToken.isBlank()) return provider
        if(provider.tokenExpiry>0L && System.currentTimeMillis()<provider.tokenExpiry-60_000L) return provider
        if(provider.tokenExpiry==0L) return provider   // expiry unknown: assume valid
        return try { refresh(ctx,provider) } catch(e:Exception) { null }
    }

    private fun postToken(url:String,body:FormBody,nousRefreshToken:String?):TokenSet {
        val rb=Request.Builder().url(url).post(body).header("Accept","application/json")
        if(nousRefreshToken!=null) rb.header(NOUS_REFRESH_HEADER,nousRefreshToken)
        client.newCall(rb.build()).execute().use { resp ->
            val text=resp.body?.string() ?: ""
            if(!resp.isSuccessful) {
                val msg=try {
                    val o=JSONObject(text)
                    o.optString("error_description").ifBlank { o.optString("error") }
                } catch(e:Exception) { "" }
                throw IllegalStateException("Token endpoint HTTP ${resp.code}${if(msg.isNotBlank()) ": $msg" else ""}")
            }
            val o=JSONObject(text)
            val access=o.optString("access_token")
            if(access.isBlank()) throw IllegalStateException("Token response had no access_token")
            return TokenSet(access,o.optString("refresh_token").ifBlank { null },o.optLong("expires_in",0L))
        }
    }

    /** Clears tokens (keeps the provider + Nous client id). */
    fun signOut(ctx:Context,provider:AiProviders.Provider) {
        AiProviders.update(ctx,provider.copy(apiKey="",refreshToken="",tokenExpiry=0L))
    }

    fun isSignedIn(provider:AiProviders.Provider):Boolean=
        AiProviders.isOAuth(provider.authType) && provider.apiKey.isNotBlank()

    /** Human-readable one-line auth status for the provider card. */
    fun statusLine(provider:AiProviders.Provider):String {
        if(!AiProviders.isOAuth(provider.authType)) return "API key"
        if(provider.apiKey.isBlank()) return "Not signed in"
        val now=System.currentTimeMillis()
        return when {
            provider.tokenExpiry<=0L -> "Signed in"
            now<provider.tokenExpiry -> "Signed in · expires "+SimpleDateFormat("HH:mm",Locale.getDefault()).format(Date(provider.tokenExpiry))
            provider.refreshToken.isNotBlank() -> "Signed in · token renews automatically"
            else -> "Session expired · sign in again"
        }
    }

    private fun deliver(onDone:(LoginResult)->Unit,r:LoginResult) {
        main.post { onDone(r) }
    }
}
