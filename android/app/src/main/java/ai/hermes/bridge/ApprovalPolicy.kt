package ai.hermes.bridge

/** Risk is classified on the phone. Never accept a model-supplied risk flag. */
internal object ApprovalPolicy {
    enum class Risk { ROUTINE, REVIEW, ALWAYS, BLOCK }
    private val protectedApps = setOf("android","com.android.settings","com.android.systemui",
        "com.android.permissioncontroller","com.google.android.permissioncontroller",
        "com.android.packageinstaller","com.google.android.packageinstaller","com.android.vending",
        "com.android.intentresolver","com.google.android.gms","com.android.credentials")
    private val sensitivePackage = Regex("""(?:^|[.])(?:[^.]*bank[^.]*|wallet[^.]*|authenticator[^.]*|password[^.]*|upi|paytm|phonepe|gpay|paisa|bitwarden|onepassword)(?:[.]|$)""")
    fun protectedPackage(pkg: String, self: String): Boolean = pkg.isBlank() || pkg==self ||
        pkg.lowercase() in protectedApps || sensitivePackage.containsMatchIn(pkg.lowercase())

    private val critical = Regex("""\b(pay|payment|checkout|purchase|buy|transfer|withdraw|upi|otp|pin|passcode|password|verify|approve|allow|permission|sign in|log in|install|uninstall|delete|erase|remove|wipe|reset|subscribe|unlock|security|bank|confirm order)\b|भुगतान|हटाएँ|मिटाएँ|अनुमति|पासवर्ड|पिन""")
    private val commit = Regex("""\b(send|post|publish|submit|call|dial|reply|share|forward|upload|invite|confirm|accept|join|leave|block|report|save|follow|like|order|done|ok|apply|book|schedule|sendmessage|sendbutton)\b|भेज|कॉल|साझा|पोस्ट""")
    private val normal = setOf("health","device_info","timer","alarm","open_app","volume","media",
        "torch","observe","find_nodes","current_app","wait","map_search","calendar_draft",
        "social_draft","telegram_draft","dial","whatsapp_draft","terminal")
    private val independent = setOf("ai_call","file_delete","file_put","schedule_delete","schedule_create",
        "schedule_run","schedule_resume","schedule_pause","sms_list","call_log","notifications",
        "clipboard_read","file_get","screenshot","location")
    fun gesture(label: String, editable: Boolean, password: Boolean, recognized: Boolean): Risk {
        if (password) return Risk.BLOCK
        val value = label.replace(Regex("([a-z])([A-Z])"),"$1 $2").lowercase()
            .replace(Regex("[_./:-]+")," ").trim()
        return when {
            critical.containsMatchIn(value) -> Risk.ALWAYS
            !editable && commit.containsMatchIn(value) -> Risk.REVIEW
            editable || (recognized && value.isNotBlank()) -> Risk.ROUTINE
            else -> Risk.REVIEW
        }
    }
    fun risk(action:String, kind:String="", target:Risk?=null):Risk = when {
        action in independent -> Risk.ALWAYS
        action in normal -> Risk.ROUTINE
        action=="scroll" -> Risk.ROUTINE
        action=="act" && kind in setOf("home","back","recents") -> Risk.ROUTINE
        action=="press_key" && kind in setOf("home","back","recents") -> Risk.ROUTINE
        action=="tap_node" || action=="tap_text" || action=="act" -> target ?: Risk.REVIEW
        else -> Risk.REVIEW
    }
    fun needsReview(risk:Risk,remote:Boolean,session:Boolean): Boolean =
        remote || risk==Risk.ALWAYS || risk==Risk.BLOCK || (risk==Risk.REVIEW && !session)
}

internal data class ApprovalSession(val thread: String,val until:Long) {
    fun active(id:String, now:Long) = id==thread && now<until
}
