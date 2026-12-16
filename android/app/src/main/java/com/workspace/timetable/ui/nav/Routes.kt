package com.workspace.timetable.ui.nav

import kotlinx.serialization.Serializable

/**
 * 全应用 23 个类型安全路由定义。
 *
 * 唯一真相：文档 `02_信息架构与导航.md` §3（42 行参数表 = 38 条参数 + 4 个无参路由）。
 * 字段名、类型、默认值逐条照抄该表，一个不多、一个不少、一个不改名。
 *
 * **唯一的例外（D38）**：[ImportRoute.pickedSchoolKey] / [ImportRoute.pickedSchoolName]。
 * 文档 02 §3 没有这两个参数，但选校回填在本工程里只能靠路由参数承载（新工程没有
 * `savedStateHandle` 通道），所以按组长裁决在此新增。两者都有默认值（空串），
 * 不影响任何既有构造点，且是**有真实消费点**的参数——不属于下面那 13 个。
 *
 * ## 三条硬约定（02 §3.1）
 *
 * 1. **所有参数都有默认值**，所以构造路由对象时任何一个都可以不传。默认值本身
 *    **不表达「调用方给过值」**——框架在构建返回栈条目时会把默认值一并写进条目，
 *    所以「读出来不是空」恒成立。页面侧必须按「空串 / 0 视为没给」再判一次，
 *    不得把默认值当成用户意图（02 §7.1 那条硬规则）。
 * 2. 路由标识是**类的全限定名**，不是短类名。`startDestination` 与出栈目标必须传
 *    路由**对象**，传字符串会报「destination 不是本图的直接子节点」（02 §9 第 2 条）。
 * 3. 每个 `@Serializable` 都不能漏。漏了编译期完全不报错，运行期构建导航图时抛
 *    序列化异常，表现为「一启动就闪退」（02 §9 第 1 条）。
 *
 * ## 「声明保留但不消费」的 13 个参数
 *
 * [CourseEditRoute.from]、[ImportRoute.defaultSource]、[ImportRoute.returnTo]、
 * [PlanRoute.filter]、[PlanEditRoute.anchorDate]、[PlanEditRoute.mode]、
 * [ProjectListRoute.mode]、[SettingsHomeRoute.group]、[DataManageRoute.tab]、
 * [HolidayListRoute.year]、[TodoSettingsRoute.from]、[AppearanceSettingsRoute.from]、
 * [PlanSettingsRoute.from] 在原实现里没有任何读取点，或读了也不影响显示。
 * 重建时照样声明并保留它们的默认值，但**不得**为它们编造「按参数分栏 / 分组直达」
 * 之类的行为（00 §8、01 §3.1）。这类参数只表达入口语义。
 *
 * 目录顺序即 02 §3 参数表的行序（主标签页 1~4、二级页 5~23）。
 */

// ═══════════════════════════════════════════════════════════════════════════
// 一、主标签页（4 个，底栏四个页签的页签根）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 课表页 — 主标签页（底栏第 1 个页签「课程表」，图标 `DateRange`，可被页签开关关掉）。
 *
 * 应用启动的默认落点。页面内容见 `10/11/12_课表页-*.md`。
 *
 * @param courseId 进来后要定位并高亮的课程 id；**0 = 不定位**（否 / 可选）。
 *   深链 `workspace://course` 与通知回流会用到它。
 * @param weekNumber 进来后要跳到第几周；**0 = 用当前周**（否 / 可选）。
 *   导入页预览面板的「查看」会带 `weekNumber = 1`。
 */
@Serializable
data class CourseTableRoute(
    val courseId: Long = 0L,
    val weekNumber: Int = 0,
) : NavRoute

/**
 * 计划页 — 主标签页（底栏第 2 个页签「计划」，图标 `List`，可被页签开关关掉）。
 *
 * 上区重复计划日程 + 下区新建工程与长期工程卡，见 `20_计划页.md`。
 *
 * @param filter 预设的分组筛选。**声明保留但不消费**：页面侧无读取点，进页恒显示
 *   全部计划，不生效（01 §3.1、00 §8）。不得据此实现「只看某个分组」的直达。
 */
@Serializable
data class PlanRoute(
    val filter: String = "ALL",
) : NavRoute

/**
 * 待办页 — 主标签页（底栏第 3 个页签「待办」，图标 `CheckCircle`，可被页签开关关掉）。
 *
 * 唯一带角标的页签。页面内容见 `30_待办页.md`。
 *
 * @param viewDate 视图日期，格式 `yyyy-MM-dd`；**空串 = 沿用会话记忆或今天**（否 / 可选）。
 *   视图日期有三层来源，顺序是「路由带的日期 → 进程内会话记忆 → 今天」；
 *   格式非法按「没给」处理，绝不抛解析异常（02 §7.2）。
 */
@Serializable
data class TodoRoute(
    val viewDate: String = "",
) : NavRoute

/**
 * 用户页 — 主标签页（底栏第 4 个页签「用户」，图标 `Person`）。
 *
 * 无参数，故用 **object 单例**而不是带默认值的空 data class（02 §3.1 第 4 条）。
 * 页面标题、底栏文案、路由名三处必须是同一个词「用户」，不得出现「我的」。
 *
 * 该页签是**唯一锁定**的页签：不受「三个页签显示开关」影响，恒显示在底栏上；
 * 锁定只表示「不能被隐藏」，不表示「点了没反应」（02 §1、§2.5）。
 */
@Serializable
data object ProfileRoute : NavRoute

// ═══════════════════════════════════════════════════════════════════════════
// 二、二级页（19 个，压在主标签页之上、占满整屏、滑入时连续遮住底栏）
//
// 二级页没有「归属页签」这种持久属性：它压在**当时那个页签的栈**上，
// 所以返回就回到压它上来的那一屏（02 §1 层级规则）。
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 课程编辑页 — 二级页。
 *
 * 页面内容见 `13_课程编辑.md`。入口：课表页顶栏 ＋ / 详情浮层「编辑」/「复制」、
 * 课程清单页添加与点行、导入页「手动添加」。
 *
 * 编辑态判定（02 §7.2）：`courseId > 0` 与 `mode == "edit"` **任一成立**即视为编辑态；
 * 两者矛盾（`mode = edit` 但 `courseId = 0`）时按**新建**处理，不加载任何已有记录。
 *
 * @param timetableId 目标时间表 id；**0 = 当前时间表**（否 / 可选）。
 * @param courseId 要编辑的课程 id；**> 0 = 编辑态，0 = 新建**（编辑态必须 > 0）。
 * @param mode `create` / `edit` 两态；不在白名单的取值落回 `create`（02 §7.2）。
 * @param sourceCourseId 复制来源课程 id：照它的样子新建一门（保存走新增），
 *   且**清空星期与节次**；0 = 不复制（否 / 可选）。
 * @param from 来源标记，调用方写 `P-01`。**声明保留但不消费**：页面侧无读取点，
 *   缺失不产生可见错误，页面不得依赖它做布局或校验（01 §3.1）。
 * @param scope 保存作用范围 `thisWeek` / `allWeeks`；**空串按 `allWeeks`**。
 *   非编辑态给了值也忽略，新建没有「本周」这个概念（02 §7.2）。
 * @param weekOfContext 「本周」指的是第几周，由调起方在打开详情那一刻定下；
 *   **0 = 用课表当前周**（否 / 可选）。
 */
@Serializable
data class CourseEditRoute(
    val timetableId: Long = 0L,
    val courseId: Long = 0L,
    val mode: String = "create",
    val sourceCourseId: Long = 0L,
    val from: String = "",
    val scope: String = "",
    val weekOfContext: Int = 0,
) : NavRoute

/**
 * 导入页 — 二级页。
 *
 * 五个来源一屏可见（手动添加 / 从 CSV 导入 / 从备份导入 / 从教务系统添加 / 分享解析），
 * 见 `17_导入.md`。入口：课表页顶栏「导入」。
 *
 * @param defaultSource 预设展开的来源。**声明保留但不消费**：页面侧无读取点，
 *   每次进页都停在「五个来源全部收起」的初始态（01 §3.1）。
 * @param returnTo 导入完成后返回的目标。**声明保留但不消费**：页面侧无读取点（同上）。
 * @param pickedSchoolKey 学校列表页选完学校后回填的学校键（D38）：
 *   空串 = 没有刚选过的学校。**这是有真实消费点的参数**——页面据此展开教务行并
 *   把校名显示出来（选校链路 `导入页 → 学校列表 → 点某学校 → 回导入页`）。
 * @param pickedSchoolName 同上的校名。键与名必须**成对出现**，只有名能显示、
 *   只有键能发起登录，两者缺一链路就是断的。
 */
@Serializable
data class ImportRoute(
    val defaultSource: String = "FILE",
    val returnTo: String = "course",
    val pickedSchoolKey: String = "",
    val pickedSchoolName: String = "",
) : NavRoute

/**
 * 课表设置页 — 二级页。
 *
 * 见 `14_课表设置.md`。入口：课表页顶栏 ⚙ / 抽屉齿轮、设置首页「课程设置」行、
 * 外观设置页「课程表外观设置」入口。
 *
 * @param scheduleId 要配置哪张课表（课表行的 id）；**0 = 当前课表**（否 / 可选）。
 * @param anchor 进页后的定位锚点；`appearance` = 滚到「课程表外观」那一组；
 *   空串 = 不定位。非法值落回空串（02 §7.2）。**这是少数有真实消费点的参数**。
 */
@Serializable
data class CourseSettingsRoute(
    val scheduleId: Long = 0L,
    val anchor: String = "",
) : NavRoute

/**
 * 课程清单页 — 二级页。
 *
 * 见 `16_课程列表与假期.md`（第一部分）。入口：课表页周数卡「已添课程」、
 * 课表设置页「管理已添加课程」行。
 *
 * @param weekDay 初始星期筛选（1~7）；**0 = 不筛**（否 / 可选）。
 *   负数按 0 处理（02 §7.2）。
 */
@Serializable
data class CourseListRoute(
    val weekDay: Int = 0,
) : NavRoute

/**
 * 节假日列表页 — 二级页。
 *
 * 见 `16_课程列表与假期.md`（第二部分）。入口：课表设置页「节假日」行。
 *
 * @param year 要看的年份。**声明保留但不消费**：页面侧无读取点，进页恒按当前时间
 *   决定年份分组，不生效（01 §3.1）。
 */
@Serializable
data class HolidayListRoute(
    val year: Int = 0,
) : NavRoute

/**
 * 计划编辑页 — 二级页。**转场为纯淡入淡出，不做位移**（02 §8）。
 *
 * 见 `21_计划编辑.md`。入口：计划页点一行 / 顶栏 ＋、待办页点重复日程行或时间轴
 * 日程块、工程详情页新建或打开计划。
 *
 * @param planId 要编辑的重复规则 id；**> 0 = 编辑态，0 = 新建**（编辑态必须 > 0）。
 *   编辑态只由它是否大于 0 决定（`mode` 不参与）。
 * @param mode `create` / `edit` 两态。**声明保留但不消费**：全工程无读取点（00 §8）。
 * @param occurrenceDate 从哪一次发生的日期进来，进入「单次实例」编辑；
 *   空串 = 整条规则（否 / 可选）。格式错按「没给」处理。
 * @param anchorDate 进来先定位到哪一天。**声明保留但不消费**：页面侧无读取点，
 *   调用方无法指定「进来先定位到哪一天」（01 §3.1）。
 * @param ownerProjectId 新建时自动挂到这个工程下；0 = 不挂工程（否 / 可选）。
 */
@Serializable
data class PlanEditRoute(
    val planId: Long = 0L,
    val mode: String = "create",
    val occurrenceDate: String = "",
    val anchorDate: String = "",
    val ownerProjectId: Long = 0L,
) : NavRoute

/**
 * 待办编辑页 — 二级页。
 *
 * 见 `31_待办编辑.md`。入口：待办页 ＋ / 点议程行 / 时间轴块、工程详情页新建或
 * 打开待办、待办提醒通知回流（深链 `workspace://todo`）。
 *
 * @param todoId 要编辑的待办 id；**> 0 = 编辑态，0 = 新建**（编辑态必须 > 0）。
 * @param mode `create` / `edit` 两态；深链回流时固定写 `edit`。
 * @param defaultDate 新建时的归属日期，格式 `yyyy-MM-dd`；**空串或解析失败 = 今天**
 *   （否 / 可选）。
 * @param ownerProjectId 新建时自动挂到这个工程下；0 = 不挂工程（否 / 可选）。
 */
@Serializable
data class TodoEditRoute(
    val todoId: Long = 0L,
    val mode: String = "create",
    val defaultDate: String = "",
    val ownerProjectId: Long = 0L,
) : NavRoute

/**
 * 工程详情页 — 二级页。**转场为纯淡入淡出，不做位移**（02 §8）。
 *
 * 见 `23_工程详情.md`。入口：计划页下区点长期工程卡。
 * 本应用**没有**独立的工程列表页，工程列表由计划页下区承担，不得另建列表形态的工程页。
 *
 * @param projectId 要看的工程 id；**0 = 无可看工程，页面进空态**（否 / 0 = 空态）。
 * @param mode `list` / `detail` 两态。**声明保留但不消费**：页面侧无读取点，
 *   恒按详情态渲染，写 `list` 不会变成列表（01 §3.1）。
 */
@Serializable
data class ProjectListRoute(
    val projectId: Long = 0L,
    val mode: String = "list",
) : NavRoute

/**
 * 设置首页 — 二级页。
 *
 * 见 `41_设置首页.md`。入口：课表页抽屉里的设置、用户页菜单组「设置」。
 *
 * @param group 进来要定位到哪一组。**声明保留但不消费**：页面侧无读取点，
 *   进页恒停在入口卡顶部，不得写成支持按分组定位（01 §3.1、00 §8）。
 */
@Serializable
data class SettingsHomeRoute(
    val group: String = "",
) : NavRoute

/**
 * 时间表列表页 — 二级页。
 *
 * 见 `15_课表列表与课表编辑.md`（第一部分）。入口：课表页周数卡「上课时间」、
 * 课表设置页「上课时间」行、课程编辑页「打开时间表」。
 *
 * @param timetableId 返回本页时要选中的时间表行；**> 0 = 选中该行，
 *   0 = 自动落到当前在用的行**（否 / 可选）。时间表编辑页出栈时会回写这个值。
 */
@Serializable
data class TimetableListRoute(
    val timetableId: Long = 0L,
) : NavRoute

/**
 * 时间表编辑页 — 二级页。
 *
 * 见 `15_课表列表与课表编辑.md`（第二部分）。入口：时间表列表页新建确认后、
 * 时间表列表页点一行。
 *
 * @param timetableId 要编辑的时间表 id；**0 = 新建**（编辑态必须 > 0）。
 * @param mode `create` / `edit` 两态；**`edit` 才加载已有数据**（否 / 可选）。
 * @param name 只在 `create` 有意义：新建前在列表页对话框里取好的名字，带进来
 *   不必再填一次（否 / 可选）。
 */
@Serializable
data class TimetableEditRoute(
    val timetableId: Long = 0L,
    val mode: String = "create",
    val name: String = "",
) : NavRoute

/**
 * 计划设置页 — 二级页。
 *
 * 见 `22_计划设置.md`。入口：计划页顶栏 ⚙（`from = plan-list`）、
 * 设置首页「计划日程设置」行（`from = settings`）。
 *
 * @param from 来源标记（`plan-list` / `settings`）。**读了但不消费**：源码里存进
 *   一个公开字段，全文件没有第二个地方消费它，从哪个入口进来都长一样（01 §3.1）。
 */
@Serializable
data class PlanSettingsRoute(
    val from: String = "settings",
) : NavRoute

/**
 * 待办设置页 — 二级页。
 *
 * 见 `32_待办设置.md`。入口：待办页顶栏 ⚙（`from = todo-list`）、
 * 设置首页「待办设置」行、外观设置页「待办设置」入口（`from = appearance`）。
 *
 * @param from 来源标记。**声明保留但不消费**：页面侧无读取点，来源不影响显示（01 §3.1）。
 */
@Serializable
data class TodoSettingsRoute(
    val from: String = "settings",
) : NavRoute

/**
 * 外观设置页 — 二级页。
 *
 * 见 `42_外观设置.md`。入口：设置首页「外观」行（`from = settings`）。
 * 三个页签显示开关的写入侧下限校验（至少保留两个页签）落在本页，见 [NavTabs]。
 *
 * @param from 来源标记。**声明保留但不消费**：页面侧无读取点（01 §3.1、00 §8）。
 */
@Serializable
data class AppearanceSettingsRoute(
    val from: String = "settings",
) : NavRoute

/**
 * 学校列表页 — 二级页。
 *
 * 见 `17_导入.md`（学校列表部分）。入口：导入页来源行「从教务系统添加」选校模式、
 * 设置首页「教务模块管理」行管理模式。
 *
 * @param from `import` = 选校模式（点行即选中并回导入页）；
 *   `manage` = 管理模式（行尾是「移除 / 加入」，点行留在本页）；
 *   **默认选校模式**，非法值落回 `import`（02 §7.2）。**这是有真实消费点的参数**。
 */
@Serializable
data class EduSchoolListRoute(
    val from: String = "import",
) : NavRoute

/**
 * 数据管理页 — 二级页。
 *
 * 见 `43_数据管理.md`。入口：用户页菜单组「数据导入导出」、课表页抽屉里的数据管理、
 * 设置首页「数据导入导出」行（`tab = backup`）。
 *
 * @param tab 进来要停在四组里的哪一组。**声明保留但不消费**：页面侧无读取点，
 *   恒停在第一组（备份），不得用路由直接跳到导出组或日志组（01 §3.1、00 §8）。
 */
@Serializable
data class DataManageRoute(
    val tab: String = "backup",
) : NavRoute

/**
 * 关于页 — 二级页。
 *
 * 无参数，用 **object 单例**。见 `44_关于与许可.md`（第一部分）。
 * 入口：用户页菜单组「关于」/ 版本行、设置首页「开源许可与隐私」行 / 页脚版本号。
 */
@Serializable
data object AboutRoute : NavRoute

/**
 * 开源许可页 — 二级页。
 *
 * 无参数，用 **object 单例**。见 `44_关于与许可.md`（第二部分）。
 * 入口：关于页「开源许可」入口。15 项依赖全部本地内置文本，不打开外部浏览器。
 */
@Serializable
data object LicenseRoute : NavRoute

/**
 * 隐私说明页 — 二级页。
 *
 * 无参数，用 **object 单例**。见 `44_关于与许可.md`（第三部分）。
 * 入口：关于页信息卡第 5 行「隐私说明」。
 */
@Serializable
data object PrivacyRoute : NavRoute
