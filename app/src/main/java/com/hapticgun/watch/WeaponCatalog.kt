package com.hapticgun.watch

/**
 * 枪械目录（UI-SPEC 定稿层级）：
 *   无畏契约 → 步枪 / 刀 → （刀直接列表；步枪分 幻象/暴徒）→ 具体枪（皮肤）→ 射击页
 *
 * 目录来源 = /sdcard/hapticgun_skins 的皮肤文件夹名：
 *   暴徒/幻象关键字 → 步枪分类；其余 → 刀分类。
 */
object WeaponCatalog {

    data class Weapon(val name: String, val skin: SkinRepo.Skin?)

    /** @param group "vandal" | "phantom" | "melee" */
    fun weapons(ctx: android.content.Context, group: String): List<Weapon> {
        val skins = SkinRepo.listSkins(ctx)
        return when (group) {
            "vandal" -> skins.filter { it.name.contains("暴徒") }.map { Weapon(it.name, it) }
            "phantom" -> skins.filter { it.name.contains("幻象") }.map { Weapon(it.name, it) }
            else -> skins.filter { !it.name.contains("暴徒") && !it.name.contains("幻象") }
                .map { Weapon(it.name, it) }
        }
    }

    /** 步枪分类是否可用（有幻象或暴徒才显示该入口） */
    fun hasRifleSplit(ctx: android.content.Context): Boolean =
        SkinRepo.listSkins(ctx).any { it.name.contains("暴徒") || it.name.contains("幻象") }

    fun count(ctx: android.content.Context, group: String): Int = weapons(ctx, group).size
}
