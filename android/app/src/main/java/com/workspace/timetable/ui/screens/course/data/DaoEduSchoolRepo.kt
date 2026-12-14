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
     * 【第 2 轮要读】`SettingsStore.getString("edu.enabled.<key>")` 合并到 [BUILTIN]。
     *
     * 【本轮】只返回 [BUILTIN] 的默认启用态（尚未合并设置键，写也是 no-op，二者自洽）。
     */
    override suspend fun load(from: String): EduSchoolListState {
        val mode = com.workspace.timetable.ui.screens.course.EduSchoolMode.normalize(from)
        return EduSchoolListState(mode = mode, loading = false, all = BUILTIN)
    }

    /**
     * 启用 / 移除某学校。
     *
     * 【第 2 轮要写】
     * - 移除：`SettingsStore.put("edu.enabled.<key>", "false")`
     * - 加入：`SettingsStore.remove("edu.enabled.<key>")`（回落为启用）
     *
     * 【本轮】no-op，返回 false。
     */
    override suspend fun setEnabled(key: String, enabled: Boolean): Boolean = false

    private companion object {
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
