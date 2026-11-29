package github.ponyhuang.gimi.feature.plugin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginWebCallbackParametersTest {
    private val scriptedLogin = mapOf(
        "authorize_url" to "https://www.example.com/explore",
        "completion_script" to "document.querySelector('.user') !== null",
        "capture_cookies_for_url" to "https://www.example.com",
    )

    @Test
    fun acceptsScriptedLoginWithoutRedirect() {
        assertTrue(isValidWebCallbackParameters(scriptedLogin))
    }

    @Test
    fun rejectsMissingCompletionMechanism() {
        assertFalse(isValidWebCallbackParameters(scriptedLogin - "completion_script"))
    }

    @Test
    fun rejectsCrossOriginCookieTargetForScriptedLogin() {
        assertFalse(
            isValidWebCallbackParameters(
                scriptedLogin + ("capture_cookies_for_url" to "https://other.example.com"),
            ),
        )
    }

    @Test
    fun acceptsLoopbackRedirectAndRejectsNonLoopbackHttpRedirect() {
        val authorization = mapOf("authorize_url" to "https://www.example.com/authorize")
        assertTrue(
            isValidWebCallbackParameters(
                authorization + ("redirect_base" to "http://127.0.0.1:8080/callback"),
            ),
        )
        assertFalse(
            isValidWebCallbackParameters(
                scriptedLogin + ("redirect_base" to "http://other.example.com/callback"),
            ),
        )
    }
}
