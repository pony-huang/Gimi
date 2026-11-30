package github.ponyhuang.gimi.plugin.maps

import android.content.Context
import android.content.res.Configuration
import github.ponyhuang.gimi.pluginapi.PluginConfig
import github.ponyhuang.gimi.pluginapi.PluginConfigAction
import github.ponyhuang.gimi.pluginapi.PluginConfigField
import github.ponyhuang.gimi.pluginapi.PluginMcpEndpoint
import github.ponyhuang.gimi.pluginapi.PluginMcpProvider
import java.net.URLEncoder

/** 声明三个地图服务商的配置及官方 MCP 地址，连接和工具执行由宿主管理。 */
class MapsPlugin : PluginMcpProvider {
    override val pluginId = "maps"
    override val version = 1
    override val displayName: String get() = text(R.string.maps_plugin_name, "Maps")

    private var resourcesContext: Context? = null

    @Volatile
    private var configuredValues = emptyMap<String, String>()

    override fun onAttach(context: Context) {
        // 插件 APK 仅显式声明英文限定资源。跟随宿主首选语言，避免第二语言抢占中文默认资源。
        val locale = context.resources.configuration.locales[0]
        val configuration = Configuration().apply { setLocale(locale) }
        resourcesContext = context.createPackageContext(PACKAGE_NAME, 0)
            .createConfigurationContext(configuration)
    }

    override val config: PluginConfig
        get() = PluginConfig(
            fields = Provider.entries.flatMap { provider ->
                val name = provider.localizedName()
                listOf(
                    PluginConfigField.Text(
                        key = provider.keyField,
                        label = text(provider.keyLabelRes, "$name ${provider.credentialLabel}"),
                        secret = true,
                    ),
                    PluginConfigField.Toggle(
                        key = provider.enabledField,
                        label = text(R.string.maps_enable_provider, "Enable $name", name),
                    ),
                )
            },
            actions = Provider.entries.map { provider ->
                val name = provider.localizedName()
                PluginConfigAction(provider.testAction, text(R.string.maps_test_provider, "Test $name", name))
            },
        )

    override val mcpTestActionIds: Set<String> = Provider.entries.mapTo(linkedSetOf(), Provider::testAction)

    override fun configure(values: Map<String, String>) {
        configuredValues = values.toMap()
    }

    override fun activeMcpEndpoints(): List<PluginMcpEndpoint> {
        val values = configuredValues
        return Provider.entries.mapNotNull { provider ->
            provider.endpoint(values).takeIf { values[provider.enabledField] == "true" }
        }
    }

    override fun mcpTestEndpoint(actionId: String, draft: Map<String, String>): PluginMcpEndpoint? =
        Provider.entries.firstOrNull { it.testAction == actionId }?.endpoint(draft)

    private fun Provider.endpoint(values: Map<String, String>): PluginMcpEndpoint? {
        val key = values[keyField]?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val encodedKey = URLEncoder.encode(key, Charsets.UTF_8.name())
        return PluginMcpEndpoint(id, localizedName(), "$endpointUrl?$keyParameter=$encodedKey$querySuffix")
    }

    private fun Provider.localizedName(): String = text(nameRes, englishName)

    private fun text(resId: Int, fallback: String, vararg formatArgs: String): String =
        resourcesContext?.getString(resId, *formatArgs) ?: fallback

    private enum class Provider(
        val id: String,
        val nameRes: Int,
        val englishName: String,
        val keyLabelRes: Int,
        val credentialLabel: String,
        val endpointUrl: String,
        val keyParameter: String,
        val querySuffix: String = "",
    ) {
        BAIDU("baidu", R.string.maps_baidu, "Baidu Maps", R.string.maps_baidu_key, "AK", "https://mcp.map.baidu.com/mcp", "ak"),
        AMAP("amap", R.string.maps_amap, "Amap", R.string.maps_amap_key, "Key", "https://mcp.amap.com/mcp", "key"),
        TENCENT("tencent", R.string.maps_tencent, "Tencent Maps", R.string.maps_tencent_key, "Key", "https://mcp.map.qq.com/mcp", "key", "&format=0"),
        ;

        val keyField: String get() = "${id}_key"
        val enabledField: String get() = "${id}_enabled"
        val testAction: String get() = "test_$id"
    }

    private companion object {
        const val PACKAGE_NAME = "github.ponyhuang.gimi.plugin.maps"
    }
}
