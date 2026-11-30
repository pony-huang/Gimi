package github.ponyhuang.gimi.plugin.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapsPluginTest {
    private val plugin = MapsPlugin()

    @Test
    fun providersAreOffByDefaultAndRequireTheirOwnKeys() {
        plugin.configure(mapOf("baidu_key" to "one", "amap_enabled" to "true", "amap_key" to " "))
        assertTrue(plugin.activeMcpEndpoints().isEmpty())
    }

    @Test
    fun enabledProvidersUseTheirOfficialEndpointsIndependently() {
        plugin.configure(
            mapOf(
                "baidu_enabled" to "true", "baidu_key" to "baidu&ak",
                "amap_enabled" to "true", "amap_key" to "amap+key",
                "tencent_enabled" to "true", "tencent_key" to "tencent?key",
            ),
        )

        assertEquals(
            mapOf(
                "baidu" to "https://mcp.map.baidu.com/mcp?ak=baidu%26ak",
                "amap" to "https://mcp.amap.com/mcp?key=amap%2Bkey",
                "tencent" to "https://mcp.map.qq.com/mcp?key=tencent%3Fkey&format=0",
            ),
            plugin.activeMcpEndpoints().associate { it.id to it.url },
        )
    }

    @Test
    fun testUsesDraftWhileDisabledAndLeavesSavedStateIntact() {
        plugin.configure(mapOf("tencent_key" to "saved", "tencent_enabled" to "true"))

        val probe = plugin.mcpTestEndpoint("test_tencent", mapOf("tencent_key" to "draft", "tencent_enabled" to "false"))

        assertEquals("https://mcp.map.qq.com/mcp?key=draft&format=0", probe?.url)
        assertEquals("https://mcp.map.qq.com/mcp?key=saved&format=0", plugin.activeMcpEndpoints().single().url)
        assertNull(plugin.mcpTestEndpoint("test_amap", mapOf("tencent_key" to "draft")))
    }
}
