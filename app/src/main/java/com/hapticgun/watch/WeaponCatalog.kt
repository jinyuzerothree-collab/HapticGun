package com.hapticgun.watch

/**
 * 枪械目录：
 *   无畏契约 → 步枪（暴徒/幻象） / 近战刀 / 自定义 → 具体皮肤 → 射击页
 * 支持按开关隐藏/显示「不完全开发」皮肤。
 */
object WeaponCatalog {

    data class Weapon(val name: String, val skin: SkinRepo.Skin?)

    fun weapons(
        ctx: android.content.Context,
        group: String,
        includeIncomplete: Boolean = false,
    ): List<Weapon> {
        val skins = SkinRepo.listSkins(ctx).filter { includeIncomplete || !it.isIncomplete }
        return when (group) {
            "vandal" -> skins.filter { it.name.contains("暴徒") }.map { Weapon(it.name, it) }
            "phantom" -> skins.filter { it.name.contains("幻象") }.map { Weapon(it.name, it) }
            else -> skins.filter { !it.name.contains("暴徒") && !it.name.contains("幻象") }
                .map { Weapon(it.name, it) }
        }
    }

    fun hasRifleSplit(ctx: android.content.Context, includeIncomplete: Boolean = false): Boolean =
        SkinRepo.listSkins(ctx)
            .filter { includeIncomplete || !it.isIncomplete }
            .any { it.name.contains("暴徒") || it.name.contains("幻象") }

    fun count(ctx: android.content.Context, group: String, includeIncomplete: Boolean = false): Int =
        weapons(ctx, group, includeIncomplete).size

    fun incompleteCount(ctx: android.content.Context): Int =
        SkinRepo.listSkins(ctx).count { it.isIncomplete }
}
