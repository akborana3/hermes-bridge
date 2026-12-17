package ai.hermes.bridge

/** Limit even chunked or compressed JSON before converting it to a String. */
internal fun okhttp3.Response.boundedJson(limit:Long=4L*1024*1024):String {
    val bytes=peekBody(limit+1).bytes()
    require(bytes.size.toLong()<=limit) { "Provider response exceeds the size limit." }
    return bytes.toString(Charsets.UTF_8)
}
