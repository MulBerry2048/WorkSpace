package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.ui.screens.course.EduSchoolListData
import com.workspace.timetable.ui.screens.course.state.EduSchoolListState
import com.workspace.timetable.ui.screens.course.state.EduSchoolRowUi

/**
 * 17 学校列表页的**真库实现**（`EduSchoolListRoute` → 选择学校 / 管理学校）。
 *
 * ## 数据来源说明
 * 学校清单是**内置适配清单**（17 §1.2 的「v1 内置」标签即指此），不是用户数据；
 * 只有「启用 / 移除」这一个用户态存在设置键 `edu.enabled.<key>` 里。
 * 因此本类**读**内置清单 + 合并设置键，**写**只动该设置键。
 *
 * ## 第 1 轮（骨架轮）
 * 读：返回内置清单（真实数据，是常量不是伪造的用户数据）+ 默认启用态；
 * 写：no-op。
 *
 * 路由参数 `from` **真实消费**：`import` 选校 / `manage` 管理，非法值落回 `import`。
 */
class DaoEduSchoolRepo(
    timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
    configRepo: com.workspace.timetable.domain.repository.TimetableConfigRepository,
    settingsStore: com.workspace.timetable.data.settings.SettingsStore,
    settingsRepo: com.workspace.timetable.domain.repository.SettingsRepository,
) : CourseSecDaoBase(timetableRepo, configRepo, settingsStore, settingsRepo), EduSchoolListData {

    /**
     * 读学校列表。
     *
     * 内置清单 + 合并设置键 `edu.enabled.<key>`（D60 从骨架轮填实）：
     * 键值为 `"false"` 表示**已移除**，其它情况（键不存在 / 空串 / 其它值）一律按启用。
     *
     * 为什么「键不存在 = 启用」而不是「不存在 = 移除」：
     * 默认全部可用是本页的产品前提（17 §1.2），移除是用户主动产生的例外态；
     * 用「例外才落键」可以让新增内置学校时不必为它补一行默认设置。
     *
     * 路由参数 `from` **真实消费**：`import` 选校 / `manage` 管理，
     * 非法值由 `EduSchoolMode.normalize` 落回 `import`。
     */
    override suspend fun load(from: String): EduSchoolListState {
        val mode = com.workspace.timetable.ui.screens.course.EduSchoolMode.normalize(from)

        // 一次性取回所有 `edu.enabled.` 前缀的设置，避免每所学校各查一次库。
        val overrides = runCatching { settingsStore.snapshotPrefix(EDU_ENABLED_PREFIX) }
            .getOrDefault(emptyMap())

        val merged = BUILTIN.map { row ->
            val stored = overrides[EDU_ENABLED_PREFIX + row.key]
            // 只有明确写了 "false" 才算移除；其它一律启用
            row.copy(enabled = stored != "false")
        }
        return EduSchoolListState(mode = mode, loading = false, all = merged)
    }

    /**
     * 启用 / 移除某学校（D60 从骨架轮填实）。
     *
     * - 移除：`put("edu.enabled.<key>", "false")`
     * - 加入：`remove("edu.enabled.<key>")`（回落为「键不存在 = 启用」）
     *
     * 用 `remove` 而不是 `put(..., "true")`：状态是二值的，
     * 「启用」是默认态，不该在库里留一条冗余记录 —— 否则用户把清单改回来之后
     * 库里会长期堆着一批和默认值相同的键。
     *
     * 返回值是「写库是否成功」，不是「状态是否变化」：重复启用已启用的学校
     * 也应该返回 true（幂等），不该让 UI 误报失败。
     */
    override suspend fun setEnabled(key: String, enabled: Boolean): Boolean {
        // 不在内置清单里的 key 直接拒绝：设置键只对已知学校有意义，
        // 否则任何 key 都能往库里写垃圾。
        if (BUILTIN.none { it.key == key }) return false

        return runCatching {
            if (enabled) {
                settingsStore.remove(EDU_ENABLED_PREFIX + key)
                // `remove` 没有返回值，用「查一次确认键没了」当成功判据
                settingsStore.getString(EDU_ENABLED_PREFIX + key) == null
            } else {
                settingsStore.put(EDU_ENABLED_PREFIX + key, "false")
            }
        }.getOrDefault(false)
    }

    private companion object {
        /** 学校启用态设置键前缀（17 §1.2）。 */
        const val EDU_ENABLED_PREFIX: String = "edu.enabled."

        /**
         * v1 内置学校适配清单（17 §1.2）。
         *
         * 这是**产品内置常量**，不是用户数据，所以不属于「假数据」；
         * 骨架轮直接返回它与「清库后应有内置清单」的预期一致。
         */
        val BUILTIN: List<EduSchoolRowUi> = listOf(
            EduSchoolRowUi("gdut", "广东工业大学", "guangdonggongye", needCaptcha = true, enabled = true),
            EduSchoolRowUi("gzvtc", "广州职业技术大学", "guangzhouzhiye", needCaptcha = true, enabled = true),
            EduSchoolRowUi("pku", "北京大学", "beijingdaxue", needCaptcha = false, enabled = true),
            EduSchoolRowUi("thu", "清华大学", "qinghua", needCaptcha = false, enabled = true),
            EduSchoolRowUi("fudan", "复旦大学", "fudan", needCaptcha = true, enabled = true),
            EduSchoolRowUi("sjtu", "上海交通大学", "shanghaijiaotong", needCaptcha = false, enabled = true),
            EduSchoolRowUi("zju", "浙江大学", "zhejiang", needCaptcha = false, enabled = true),
            EduSchoolRowUi("nju", "南京大学", "nanjing", needCaptcha = false, enabled = true),
            EduSchoolRowUi("whu", "武汉大学", "wuhan", needCaptcha = false, enabled = true),
            EduSchoolRowUi("hust", "华中科技大学", "huazhong", needCaptcha = true, enabled = true),
        )
    }
}
