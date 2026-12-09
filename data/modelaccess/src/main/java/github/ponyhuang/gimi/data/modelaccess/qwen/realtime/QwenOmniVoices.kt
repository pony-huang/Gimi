package github.ponyhuang.gimi.data.modelaccess.qwen.realtime

import github.ponyhuang.gimi.domain.voice.model.TtsVoice
import github.ponyhuang.gimi.domain.voice.model.VoiceCategory

/**
 * 千问 `Qwen-Omni-Realtime`（3.8 与 3.5 代际）内置系统音色目录。
 *
 * 数据来源：千问 AI 平台《Omni 音色列表》（`https://platform.qianwenai.com/docs/developer-guides/speech/omni-voice-list`）。
 * 3.8 与 3.5 代际默认音色均为 `Tina`（甜甜），支持中文及 28 种外语，但存在少量代际专属音色：
 * - 仅 `Qwen3.8-Omni` 支持：`Zane`、`Cici`、`longanlingxin`
 * - 仅 `Qwen3.5-Omni` 支持：`Sunnybobi`、`Ethan`、`Harvey`
 */
object QwenOmniVoices {
    /** `Qwen3.8-Omni` 与 `Qwen3.5-Omni` 系列共用的官方默认音色。 */
    const val DEFAULT_VOICE = "Tina"

    private const val MANDARIN_28 = "中文（普通话）及 28 种外语"
    private const val TAIWAN_28 = "中文（台湾口音）及 28 种外语"

    private data class OmniVoiceEntry(
        val voice: TtsVoice,
        val supports38: Boolean = true,
        val supports35: Boolean = true,
    )

    private val entries: List<OmniVoiceEntry> = listOf(
        OmniVoiceEntry(
            TtsVoice("Tina", "甜甜", MANDARIN_28, "女", "甜暖亲切 · 默认实时对话", VoiceCategory.Flagship),
        ),
        OmniVoiceEntry(
            TtsVoice("Liora Mira", "清欢", MANDARIN_28, "女", "温柔治愈 · 日常陪伴", VoiceCategory.Flagship),
        ),
        OmniVoiceEntry(
            TtsVoice("Raymond", "林川野", MANDARIN_28, "男", "清亮自然 · 日常对话", VoiceCategory.Flagship),
        ),
        OmniVoiceEntry(
            TtsVoice("Zane", "泽恩", MANDARIN_28, "男", "磁性沉稳 · 品质对话", VoiceCategory.Flagship),
            supports35 = false,
        ),
        OmniVoiceEntry(
            TtsVoice("Cici", "绵绵", MANDARIN_28, "女", "活泼软糯 · 邻家陪伴", VoiceCategory.Flagship),
            supports35 = false,
        ),
        OmniVoiceEntry(
            TtsVoice("longanlingxin", "龙安灵心", MANDARIN_28, "女", "知心温暖 · 社交陪伴", VoiceCategory.Flagship),
            supports35 = false,
        ),
        OmniVoiceEntry(
            TtsVoice("Ethan", "晨煦", MANDARIN_28, "男", "阳光活力 · 标准普通话", VoiceCategory.Flagship),
            supports38 = false,
        ),
        OmniVoiceEntry(
            TtsVoice("Sunnybobi", "知芝", MANDARIN_28, "女", "率真自然 · 邻家陪伴", VoiceCategory.QualityChinese),
            supports38 = false,
        ),
        OmniVoiceEntry(
            TtsVoice("Harvey", "厚", MANDARIN_28, "男", "低沉温和 · 沉稳叙述", VoiceCategory.QualityChinese),
            supports38 = false,
        ),
        OmniVoiceEntry(
            TtsVoice("Serena", "苏瑶", MANDARIN_28, "女", "温柔柔和 · 语音助手", VoiceCategory.QualityChinese),
        ),
        OmniVoiceEntry(
            TtsVoice("Maia", "四月", MANDARIN_28, "女", "知性温柔 · 知识问答", VoiceCategory.QualityChinese),
        ),
        OmniVoiceEntry(
            TtsVoice("Theo Calm", "予安", MANDARIN_28, "男", "平静舒缓 · 情绪疗愈", VoiceCategory.QualityChinese),
        ),
        OmniVoiceEntry(
            TtsVoice("Mia", "舒然", MANDARIN_28, "女", "细腻治愈 · 生活美学", VoiceCategory.QualityChinese),
        ),
        OmniVoiceEntry(
            TtsVoice("Katerina", "卡捷琳娜", MANDARIN_28, "女", "成熟御姐 · 韵律富有质感", VoiceCategory.QualityChinese),
        ),
        OmniVoiceEntry(
            TtsVoice("Ryan", "甜茶", MANDARIN_28, "男", "节奏鲜明 · 表现力强", VoiceCategory.QualityChinese),
        ),
        OmniVoiceEntry(
            TtsVoice("Evan", "江晨", MANDARIN_28, "男", "清爽少年 · 轻松聊天", VoiceCategory.QualityChinese),
        ),
        OmniVoiceEntry(
            TtsVoice("Momo", "茉兔", MANDARIN_28, "女", "灵动俏皮 · 趣味互动", VoiceCategory.QualityChinese),
        ),
        OmniVoiceEntry(
            TtsVoice("Cindy", "林欣宜", TAIWAN_28, "女", "甜美台湾腔 · 轻松陪伴", VoiceCategory.Multilingual),
        ),
        OmniVoiceEntry(
            TtsVoice("Qiao", "小乔妹", TAIWAN_28, "女", "甜美个性 · 台湾口音", VoiceCategory.Multilingual),
        ),
        OmniVoiceEntry(
            TtsVoice("Angel", "安琪", MANDARIN_28, "女", "清甜台普 · 亲切交流", VoiceCategory.Multilingual),
        ),
        OmniVoiceEntry(
            TtsVoice("Wil", "伟伦", MANDARIN_28, "男", "自然港台腔 · 轻松闲聊", VoiceCategory.Multilingual),
        ),
        OmniVoiceEntry(
            TtsVoice("Sunny", "晴儿", "中文（四川话）及 28 种外语", "女", "甜美川妹 · 方言对话", VoiceCategory.Multilingual),
        ),
        OmniVoiceEntry(
            TtsVoice("Eric", "程川", "中文（四川话）及 28 种外语", "男", "地道成都话 · 方言闲聊", VoiceCategory.Multilingual),
        ),
        OmniVoiceEntry(
            TtsVoice("Dylan", "晓东", "中文（北京话）及 28 种外语", "男", "京味少年 · 方言对话", VoiceCategory.Multilingual),
        ),
        OmniVoiceEntry(
            TtsVoice("Peter", "李彼得", "中文（天津话）及 28 种外语", "男", "幽默捧哏 · 天津方言", VoiceCategory.Multilingual),
        ),
        OmniVoiceEntry(
            TtsVoice("Marcus", "秦川", "中文（陕西话）及 28 种外语", "男", "醇厚沉稳 · 陕西方言", VoiceCategory.Multilingual),
        ),
        OmniVoiceEntry(
            TtsVoice("Li", "老李", "中文（南京话）及 28 种外语", "男", "市井直率 · 南京方言", VoiceCategory.Multilingual),
        ),
        OmniVoiceEntry(
            TtsVoice("Joseph Chen", "阿樸伯", "中文（闽南话）及 28 种外语", "男", "温厚长者 · 闽南方言", VoiceCategory.Multilingual),
        ),
        OmniVoiceEntry(
            TtsVoice("Rocky", "阿强", "中文（粤语）及 28 种外语", "男", "幽默风趣 · 粤语陪聊", VoiceCategory.Multilingual),
        ),
        OmniVoiceEntry(
            TtsVoice("Kiki", "阿清", "中文（粤语）及 28 种外语", "女", "甜美亲切 · 粤语闺蜜", VoiceCategory.Multilingual),
        ),
        OmniVoiceEntry(
            TtsVoice("Jennifer", "詹妮弗", MANDARIN_28, "女", "电影级美语女声 · 跨语种对话", VoiceCategory.QualityEnglish),
        ),
        OmniVoiceEntry(
            TtsVoice("Aiden", "艾登", MANDARIN_28, "男", "自然美语男声 · 跨语种对话", VoiceCategory.QualityEnglish),
        ),
        OmniVoiceEntry(
            TtsVoice("Mione", "敏儿", MANDARIN_28, "女", "知性英伦女声 · 跨语种对话", VoiceCategory.QualityEnglish),
        ),
        OmniVoiceEntry(
            TtsVoice("Andre", "安德雷", MANDARIN_28, "男", "磁性沉稳男声 · 多语种交流", VoiceCategory.QualityEnglish),
        ),
        OmniVoiceEntry(
            TtsVoice("Sohee", "素熙", MANDARIN_28, "女", "温柔开朗 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Ono Anna", "小野杏", MANDARIN_28, "女", "灵动清脆 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Emilien", "埃米尔安", MANDARIN_28, "男", "浪漫温和 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Lenn", "莱恩", MANDARIN_28, "男", "理性利落 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Dolce", "多尔切", MANDARIN_28, "男", "松弛慵懒 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Sonrisa", "索尼莎", MANDARIN_28, "女", "热情开朗 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Bodega", "博德加", MANDARIN_28, "男", "热情奔放 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Alek", "阿列克", MANDARIN_28, "男", "冷峻温厚 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Eliška", "艾莉卡", MANDARIN_28, "女", "温和细腻 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Arda", "阿尔达", MANDARIN_28, "男", "干净温润 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Radio Gol", "拉迪奥·戈尔", MANDARIN_28, "男", "激情解说 · 角色演绎", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Rizky", "阿力", MANDARIN_28, "男", "个性青年 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Roya", "萝雅", MANDARIN_28, "女", "明快自由 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Hana", "阿幸", MANDARIN_28, "女", "成熟柔和 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Jakub", "雅克", MANDARIN_28, "男", "磁性文艺 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Griet", "海娜（荷）", MANDARIN_28, "女", "成熟知性 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Marina", "玛丽娜", MANDARIN_28, "女", "多元亲和 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Siiri", "西芮", MANDARIN_28, "女", "内敛舒缓 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Ingrid", "林恩", MANDARIN_28, "女", "清新自然 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Sigga", "海娜（冰）", MANDARIN_28, "女", "清冷知性 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Bea", "雅娜", MANDARIN_28, "女", "甜美轻快 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Chloe", "思怡", MANDARIN_28, "女", "干练白领 · 多语种交流", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Li Cassian", "李公公", MANDARIN_28, "男", "古风戏感 · 角色演绎", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Joyner", "阿逗", MANDARIN_28, "男", "搞笑接地气 · 喜剧角色", VoiceCategory.Other),
        ),
        OmniVoiceEntry(
            TtsVoice("Gold", "金爷", MANDARIN_28, "男", "律动说唱 · 角色演绎", VoiceCategory.Other),
        ),
    )

    /** `Qwen3.8-Omni`（如 `qwen3.8-omni-flash-realtime`）支持的系统音色。 */
    val omni38: List<TtsVoice> = entries.filter { it.supports38 }.map { it.voice }

    /** `Qwen3.5-Omni`（如 `qwen3.5-omni-plus-realtime` / `qwen3.5-omni-flash-realtime`）支持的系统音色。 */
    val omni35: List<TtsVoice> = entries.filter { it.supports35 }.map { it.voice }
}
