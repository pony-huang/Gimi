package github.ponyhuang.gimi.feature.plugin

import java.net.URI
import java.net.URISyntaxException

/** 网页授权可通过重定向完成，也可在同源页面登录后返回 Cookie。 */
internal fun isValidWebCallbackParameters(parameters: Map<String, String>): Boolean {
    val authorize = parseCallbackUri(parameters[PARAM_AUTHORIZE_URL]) ?: return false
    if (authorize.scheme != "https" || authorize.host.isNullOrBlank()) return false

    val redirectBase = parameters[PARAM_REDIRECT_BASE]
    if (!redirectBase.isNullOrEmpty()) {
        val redirect = parseCallbackUri(redirectBase) ?: return false
        if (redirect.host.isNullOrBlank()) return false
        return redirect.scheme == "https" ||
            (redirect.scheme == "http" && redirect.host.lowercase() in LOOPBACK_HOSTS)
    }

    if (parameters[PARAM_COMPLETION_SCRIPT].isNullOrBlank()) return false
    val cookieTarget = parseCallbackUri(parameters[PARAM_CAPTURE_COOKIES_FOR_URL]) ?: return false
    return cookieTarget.scheme == "https" &&
        authorize.host.equals(cookieTarget.host, ignoreCase = true) &&
        (authorize.port.takeUnless { it == -1 } ?: 443) ==
        (cookieTarget.port.takeUnless { it == -1 } ?: 443)
}

private fun parseCallbackUri(value: String?): URI? = try {
    value?.let { URI(it) }
} catch (_: URISyntaxException) {
    null
}

internal const val PARAM_AUTHORIZE_URL = "authorize_url"
internal const val PARAM_REDIRECT_BASE = "redirect_base"
internal const val PARAM_COMPLETION_SCRIPT = "completion_script"
internal const val PARAM_CAPTURE_COOKIES_FOR_URL = "capture_cookies_for_url"

private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "[::1]")
