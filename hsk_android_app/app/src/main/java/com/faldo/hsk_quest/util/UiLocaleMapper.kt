package com.faldo.hsk_quest.util

import android.content.Context
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.PetItem
import com.faldo.hsk_quest.data.model.TranslatorLanguage
import com.faldo.hsk_quest.engine.PetBuffCatalog

/**
 * Client-side localization mapper for backend-provided identifiers (leagues, rarities,
 * pet species/buffs, shop items/categories, daily quests, and realms).
 * Keeps HSK quiz content untouched while presenting native UI chrome in Simplified Chinese.
 */
object UiLocaleMapper {

    fun isChineseUi(context: Context): Boolean {
        val locale = context.resources.configuration.locales.get(0) ?: return false
        return locale.language.equals("zh", ignoreCase = true)
    }

    fun leagueLabel(context: Context, rawLeague: String): String {
        val normalized = rawLeague.trim().lowercase()
        if (!isChineseUi(context)) {
            return normalized.replaceFirstChar { it.uppercase() }
        }
        return when (normalized) {
            "bronze" -> "青铜"
            "silver" -> "白银"
            "gold" -> "黄金"
            "radiant" -> "璀璨"
            else -> rawLeague.replaceFirstChar { it.uppercase() }
        }
    }

    fun rarityLabel(context: Context, rawRarity: String): String {
        val normalized = rawRarity.trim().lowercase()
        if (!isChineseUi(context)) {
            return normalized.uppercase()
        }
        return when (normalized) {
            "common" -> "普通"
            "rare" -> "稀有"
            "epic" -> "史诗"
            "legendary" -> "传说"
            "mythic" -> "神话"
            "secret" -> "隐藏"
            else -> rawRarity.uppercase()
        }
    }

    fun petSpeciesName(context: Context, petType: String?, fallbackName: String): String {
        if (!isChineseUi(context)) return fallbackName
        return when (petType?.trim()?.lowercase()) {
            "wood_rat" -> "木灵鼠"
            "stone_rabbit" -> "石玉兔"
            "bamboo_panda" -> "青竹熊猫"
            "golden_koi" -> "金鳞锦鲤"
            "cloud_fox" -> "云纹狐"
            "jade_frog" -> "翡翠蛙"
            "fu_dog" -> "镇庙瑞犬"
            "plum_deer" -> "梅花灵鹿"
            "thunder_tiger" -> "雷霆白虎"
            "jade_tortoise" -> "玄玉灵龟"
            "fire_crane" -> "赤焰仙鹤"
            "moon_kitsune" -> "月影天狐"
            "shadow_panther" -> "暗影玄豹"
            "azure_dragon" -> "青龙尊者"
            "qilin" -> "祥瑞麒麟"
            "vermilion_phoenix" -> "朱雀神凰"
            else -> fallbackName
        }
    }

    fun petBuffTitle(context: Context, petType: String?, legacyBuffType: String? = null): String {
        val spec = PetBuffCatalog.resolveSpec(petType, legacyBuffType)
        if (!isChineseUi(context)) return spec.title
        return when (spec.petType) {
            "wood_rat" -> "灵嗅探宝"
            "stone_rabbit" -> "厚土守护"
            "bamboo_panda" -> "翠竹生机"
            "golden_koi" -> "祥鳞聚财"
            "cloud_fox" -> "清风疾行"
            "jade_frog" -> "书斋蛙鸣"
            "fu_dog" -> "瑞犬护印"
            "plum_deer" -> "梅露芳华"
            "thunder_tiger" -> "雷爪破军"
            "jade_tortoise" -> "渊甲固守"
            "fire_crane" -> "赤焰焚天"
            "moon_kitsune" -> "月华幻境"
            "shadow_panther" -> "暗影奇袭"
            "azure_dragon" -> "苍龙雷威"
            "qilin" -> "祥瑞天命"
            "vermilion_phoenix" -> "涅槃重生"
            else -> spec.title
        }
    }

    fun petBuffSummary(context: Context, petType: String?, legacyBuffType: String? = null): String {
        val spec = PetBuffCatalog.resolveSpec(petType, legacyBuffType)
        if (!isChineseUi(context)) return spec.summary
        return when (spec.petType) {
            "wood_rat" -> "受到怪物伤害 -2%"
            "stone_rabbit" -> "暴击时回复 +1 生命"
            "bamboo_panda" -> "暴击伤害 +4%"
            "golden_koi" -> "战斗金币 +3%"
            "cloud_fox" -> "答题时限 +1 秒"
            "jade_frog" -> "战斗经验 +2%"
            "fu_dog" -> "1 次免错护盾，怪物伤害 -5%"
            "plum_deer" -> "暴击窗口 +2 秒，暴击回复 +5 生命"
            "thunder_tiger" -> "攻击伤害 +8%，暴击伤害 +5%"
            "jade_tortoise" -> "战斗金币 +5%，战斗经验 +5%"
            "fire_crane" -> "伤害 +12%，暴击 +10%，窗口 +1 秒，暴击回血 +10"
            "moon_kitsune" -> "时限 +3 秒，敌伤 -10%，经验/金币 +15%"
            "shadow_panther" -> "伤害 +18%，时限 +1 秒，1 次护盾，命中回血 +5"
            "azure_dragon" -> "伤害 +25%，暴击窗口 +6 秒，时限 +5 秒，敌伤 -10%，经验 +25%"
            "qilin" -> "伤害 +15%，命中回血 +5（暴击 +10），经验/金币 +40%"
            "vermilion_phoenix" -> "2 次护盾，伤害 +20%，时限 +3 秒，敌伤 -5%，30% 复活"
            else -> spec.summary
        }
    }

    fun petBuffShortBadge(context: Context, petType: String?, legacyBuffType: String? = null): String {
        val spec = PetBuffCatalog.resolveSpec(petType, legacyBuffType)
        if (!isChineseUi(context)) return spec.shortBadge
        return when (spec.petType) {
            "wood_rat" -> "敌伤 -2%"
            "stone_rabbit" -> "暴击 +1 血"
            "bamboo_panda" -> "暴伤 +4%"
            "golden_koi" -> "金币 +3%"
            "cloud_fox" -> "时限 +1秒"
            "jade_frog" -> "经验 +2%"
            "fu_dog" -> "1x 护盾 · 敌伤 -5%"
            "plum_deer" -> "暴击 +2秒 · +5 血"
            "thunder_tiger" -> "攻击 +8% · 暴伤 +5%"
            "jade_tortoise" -> "金币 +5% · 经验 +5%"
            "fire_crane" -> "攻击 +12% · 暴伤 +10% · +10 血"
            "moon_kitsune" -> "+3秒 · 敌伤 -10% · 收益 +15%"
            "shadow_panther" -> "攻击 +18% · 1x 护盾 · +5 血"
            "azure_dragon" -> "攻击 +25% · 暴击 +6秒 · 敌伤 -10%"
            "qilin" -> "攻击 +15% · 回血 · 收益 +40%"
            "vermilion_phoenix" -> "2x 护盾 · 攻击 +20% · 复活"
            else -> spec.shortBadge
        }
    }

    fun formatPetBattleBanner(context: Context, pet: PetItem?): String {
        if (pet == null) return ""
        val displayName = petSpeciesName(context, pet.petType, pet.name)
        if (pet.isSleeping) {
            return context.getString(R.string.pet_resting_banner, displayName)
        }
        return "${petBuffTitle(context, pet.petType, pet.buffType)} • ${petBuffShortBadge(context, pet.petType, pet.buffType)}"
    }

    fun shopCategoryLabel(context: Context, category: String): String {
        val norm = category.trim().lowercase()
        return when (norm) {
            "elixir", "elixirs", "potions" -> context.getString(R.string.shop_cat_elixirs)
            "food", "meals" -> context.getString(R.string.shop_cat_food)
            "pet_food", "treats" -> context.getString(R.string.shop_cat_treats)
            "all" -> context.getString(R.string.shop_cat_all)
            else -> category.replaceFirstChar { it.uppercase() }
        }
    }

    fun shopItemName(context: Context, itemId: String?, fallbackName: String, nameZh: String? = null): String {
        if (!isChineseUi(context)) return fallbackName
        if (!nameZh.isNullOrBlank()) return nameZh
        return when (itemId?.trim()?.lowercase()) {
            "minor_healing_potion", "salve_elixir" -> "小治疗药水"
            "healing_potion", "vitality_elixir" -> "中治疗药水"
            "greater_healing_potion" -> "大治疗药水"
            "supreme_healing_potion" -> "极品灵药"
            "rice_ball_hsk1" -> "饭团"
            "dumpling_hsk2" -> "水饺"
            "noodle_hsk3" -> "牛肉面"
            "hotpot_hsk4" -> "麻辣火锅"
            "roast_duck_hsk5" -> "北京烤鸭"
            "pet_bone_snack" -> "灵骨棒"
            "pet_honey_cookie" -> "蜜爪饼干"
            "pet_dried_koi" -> "黄金鱼干"
            "pet_jade_bamboo" -> "翠竹笋"
            "mooncake_hsk5" -> "仙桃酥"
            else -> fallbackName
        }
    }

    fun shopItemDesc(context: Context, itemId: String?, fallbackDesc: String): String {
        if (!isChineseUi(context)) return fallbackDesc
        return when (itemId?.trim()?.lowercase()) {
            "minor_healing_potion", "salve_elixir" -> "小型赤红药瓶，战斗中立即回复 25% 最大生命值。"
            "healing_potion", "vitality_elixir" -> "精炼灵药，战斗中立即回复 50% 最大生命值。"
            "greater_healing_potion" -> "浓缩赤红药剂，战斗中立即回复 75% 最大生命值。"
            "supreme_healing_potion" -> "御用炼丹珍品，立即回复 100% 最大生命值！"
            "rice_ball_hsk1" -> "温热海苔饭团，战后回复 +60 生命（4.0 HP/金币）。"
            "dumpling_hsk2" -> "清香草本水饺，战后回复 +175 生命（5.0 HP/金币）。"
            "noodle_hsk3" -> "香浓兰州牛肉面，战后回复 +455 生命（6.5 HP/金币）。"
            "hotpot_hsk4" -> "麻辣鲜香御用火锅，战后回复 +1040 生命（8.0 HP/金币）。"
            "roast_duck_hsk5" -> "酥脆北京烤鸭盛宴，战后回复 +2200 生命（10.0 HP/金币，超值！）。"
            "pet_bone_snack" -> "香脆灵骨零食，回复灵宠 +12 亲密度。"
            "pet_honey_cookie" -> "蜂蜜爪印饼干，回复灵宠 +30 亲密度。"
            "pet_dried_koi" -> "日光晒制灵鲤鱼干，回复灵宠 +60 亲密度。"
            "pet_jade_bamboo" -> "云雾峰嫩翠竹笋，直接回复灵宠 +100 亲密度（超值！）。"
            "mooncake_hsk5" -> "仙界灵桃酥点，回复灵宠 +100 亲密度并回复 +500 角色生命！"
            else -> fallbackDesc
        }
    }

    fun realmTitle(context: Context, areaId: Int, fallbackTitle: String): String {
        if (!isChineseUi(context)) return fallbackTitle
        return when (areaId) {
            1 -> "竹影村落"
            2 -> "迷雾茶园"
            3 -> "玉河古镇"
            4 -> "赤灯市集"
            5 -> "云端学府"
            6 -> "青岚山隘"
            7 -> "紫禁外城"
            8 -> "星辰书阁"
            9 -> "天穹龙殿"
            else -> fallbackTitle
        }
    }

    fun realmSubtitle(context: Context, areaId: Int, fallbackSubtitle: String): String {
        if (!isChineseUi(context)) return fallbackSubtitle
        return when (areaId) {
            1 -> "HSK 1 · 初踏汉字之路"
            2 -> "HSK 2 · 日常对话与生词"
            3 -> "HSK 3 · 进阶表达与句型"
            4 -> "HSK 4 · 熟练阅读与听力"
            5 -> "HSK 5 · 深度理解与表达"
            6 -> "HSK 6 · 高阶书面语挑战"
            7 -> "HSK 7 · 博学精深之境"
            8 -> "HSK 8 · 典雅修辞与篇章"
            9 -> "HSK 9 · 汉语宗师巅峰"
            else -> fallbackSubtitle
        }
    }

    fun dailyQuestTitle(context: Context, questKey: String, target: Int, fallbackTitle: String): String {
        if (!isChineseUi(context)) return fallbackTitle
        val prefix = questKey.substringBeforeLast("_")
        return when (prefix) {
            "kill_monsters" -> "斩妖除魔（$target）"
            "boss_hunt" -> "首领讨伐（$target）"
            "arena_runs" -> "沙场历练（$target）"
            "flawless_win" -> "完美连胜（$target）"
            "deal_damage" -> "破阵重击（$target）"
            "correct_ans" -> "精准作答（$target）"
            "practice_q" -> "勤学不倦（$target）"
            "pet_care" -> "灵宠相伴（$target）"
            "pet_feed" -> "投喂灵宠（$target）"
            "treasure_dive" -> "龙窟探宝（$target）"
            "pet_bj" -> "灵宠对弈（$target）"
            "daily_bounty" -> "每日签到"
            "shop_buy" -> "集市采购（$target）"
            "use_item" -> "使用补给（$target）"
            "earn_coins" -> "聚财有道（$target）"
            else -> fallbackTitle
        }
    }

    fun dailyQuestDesc(context: Context, questKey: String, target: Int, fallbackDesc: String): String {
        if (!isChineseUi(context)) return fallbackDesc
        val prefix = questKey.substringBeforeLast("_")
        return when (prefix) {
            "kill_monsters" -> "在战斗中击败 $target 只怪物或首领。"
            "boss_hunt" -> "击败 $target 只精英或首领怪物。"
            "arena_runs" -> "今日完成 $target 场战斗。"
            "flawless_win" -> "零失误赢得 $target 场战斗。"
            "deal_damage" -> "在战斗中累计造成 $target 点伤害。"
            "correct_ans" -> "在战斗中累计答对 $target 道题目。"
            "practice_q" -> "在战斗中累计回答 $target 道题目。"
            "pet_care" -> "与灵宠喂食或互动 $target 次。"
            "pet_feed" -> "给灵宠投喂 $target 次零食。"
            "treasure_dive" -> "与灵宠完成 $target 次龙窟探宝。"
            "pet_bj" -> "与灵宠进行 $target 局 21 点对决。"
            "daily_bounty" -> "在首页领取今日每日悬赏。"
            "shop_buy" -> "在集市购买 $target 件物品。"
            "use_item" -> "使用 $target 次食物或治疗药水。"
            "earn_coins" -> "今日通过战斗或小游戏赚取 $target 金币。"
            else -> fallbackDesc
        }
    }

    fun translatorLanguageName(context: Context, lang: TranslatorLanguage): String {
        if (!isChineseUi(context)) return lang.displayName
        return when (lang.code.lowercase()) {
            "zh" -> "中文"
            "id" -> "印尼语"
            "en" -> "英语"
            "ja" -> "日语"
            "ko" -> "韩语"
            "ms" -> "马来语"
            else -> lang.displayName
        }
    }
}
