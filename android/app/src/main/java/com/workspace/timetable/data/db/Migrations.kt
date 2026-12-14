package com.workspace.timetable.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 迁移链：1→2 至 7→8 共 7 段，一段不缺、不合并、不跳版。（03 §8.1 / §11.2）
 *
 * ### 三条铁律（03 §11.7）
 * 1. **不得用破坏性重建代替迁移**：会清空用户的课程与待办且不可恢复。
 * 2. **迁移里的建表语句必须与实体生成的建表语句逐字一致**（列类型、非空、外键、级联动作、索引名），
 *    否则打开库时报「无法校验数据完整性」，应用无法启动。
 * 3. **给非空表加非空列必须带库级默认值，且实体上必须有同名默认值**。
 *    只写实体默认值不写库级默认值会让迁移与 schema 不匹配。
 *
 * ### 回填必须按表区分（03 §10.1 第 8 条）
 * 第 7 版要回填三张表的同名列，但 `todo` 在 v6 时**没有** `noRingAfterStart` 列；
 * 用一条语句扫三张表会在 todo 上直接抛错，任何从第 6 版升级的用户开机即崩。
 * 所以回填按表拆成三条独立语句，todo 单独走「一律照常」分支。
 */
object Migrations {

    /**
     * 1 → 2：`todo` 补两列（地点、所属计划），两列都可空。
     *
     * 已有行填空值，不动任何现有数据。
     */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `todo` ADD COLUMN `place` TEXT")
            db.execSQL("ALTER TABLE `todo` ADD COLUMN `planRuleId` INTEGER")
        }
    }

    /**
     * 2 → 3：新建 `holiday` 表（五列，除自增主键外全部非空），
     * 外键指向 timetable 并级联删除；建唯一索引 (timetableId, date) 与普通索引 timetableId。
     *
     * 新表为空，不回填。
     */
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `holiday` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `timetableId` INTEGER NOT NULL,
                    `date` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    FOREIGN KEY(`timetableId`) REFERENCES `timetable`(`id`)
                        ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_holiday_timetableId_date` " +
                    "ON `holiday` (`timetableId`, `date`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_holiday_timetableId` ON `holiday` (`timetableId`)",
            )
        }
    }

    /**
     * 3 → 4：新建 `period` 表（五列，除自增主键外全部非空），
     * 外键指向 timetable 并级联删除；建唯一索引 (timetableId, indexNum) 与普通索引 timetableId。
     *
     * 新表为空。老库没有节次行时，读取侧按「首节 08:00 起、45 分钟、10 分钟间隔」现算默认值，
     * **不落库**，因此不会出现空课表。
     */
    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `period` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `timetableId` INTEGER NOT NULL,
                    `indexNum` INTEGER NOT NULL,
                    `startTime` TEXT NOT NULL,
                    `endTime` TEXT NOT NULL,
                    FOREIGN KEY(`timetableId`) REFERENCES `timetable`(`id`)
                        ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_period_timetableId_indexNum` " +
                    "ON `period` (`timetableId`, `indexNum`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_period_timetableId` ON `period` (`timetableId`)",
            )
        }
    }

    /**
     * 4 → 5：**只加索引**，不加表不加列。
     *
     * 为 `todo.sortIndex` 建普通索引；为 `reminder_registry` 建 (targetType, targetId) 联合索引。
     * 排序位列在 v1 建表时就已存在，本段不重复加列。
     */
    val MIGRATION_4_5: Migration = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_todo_sortIndex` ON `todo` (`sortIndex`)")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_reminder_registry_targetType_targetId` " +
                    "ON `reminder_registry` (`targetType`, `targetId`)",
            )
        }
    }

    /**
     * 5 → 6：新建 `course_exception` 表（七列，skipped 非空默认 0），
     * 外键指向 course 并级联删除；建唯一索引 (courseId, weekIndex) 与普通索引 weekIndex。
     *
     * 新表为空；没有例外行即用主表字段。
     */
    val MIGRATION_5_6: Migration = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `course_exception` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `courseId` INTEGER NOT NULL,
                    `weekIndex` INTEGER NOT NULL,
                    `dayOfWeek` INTEGER NOT NULL,
                    `startPeriod` INTEGER NOT NULL,
                    `endPeriod` INTEGER NOT NULL,
                    `skipped` INTEGER NOT NULL DEFAULT 0,
                    FOREIGN KEY(`courseId`) REFERENCES `course`(`id`)
                        ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_course_exception_courseId_weekIndex` " +
                    "ON `course_exception` (`courseId`, `weekIndex`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_course_exception_weekIndex` " +
                    "ON `course_exception` (`weekIndex`)",
            )
        }
    }

    /**
     * 6 → 7：提醒卡从三行改五行。
     *
     * 加列（全部非空 + 库级默认值，缺一不可）：
     * - `course` / `todo` / `plan_rule` 各加 `remindVibrate`（默认 1）、`remindRing`（默认 1）、
     *   `afterStartPolicy`（默认 'VIBRATE_ONLY'）——注意实体默认是 VIBRATE_ONLY。
     * - `reminder_registry` 加 `occurrenceAt`（默认 0）、`vibrate`（默认 1）、`ring`（默认 1）、
     *   `afterStartPolicy`（默认 'CONTINUE'）。
     *
     * 回填（**按表区分**，03 §10.1 第 8 条）：
     * - `course` / `plan_rule`：`noRingAfterStart` 为真的行 → 只震动；否则 → 照常。
     * - `todo`：它从来没有 `noRingAfterStart` 列，**一律回填为照常**（CONTINUE）。
     * - `reminder_registry`：`occurrenceAt = 0` 的老行用它自己的 `fireAt` 回填，
     *   避免所有历史提醒立刻命中「已过开始时刻」分支。
     */
    val MIGRATION_6_7: Migration = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // ── 加列：course ──
            db.execSQL("ALTER TABLE `course` ADD COLUMN `remindVibrate` INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE `course` ADD COLUMN `remindRing` INTEGER NOT NULL DEFAULT 1")
            db.execSQL(
                "ALTER TABLE `course` ADD COLUMN `afterStartPolicy` TEXT NOT NULL " +
                    "DEFAULT 'VIBRATE_ONLY'",
            )

            // ── 加列：todo ──
            db.execSQL("ALTER TABLE `todo` ADD COLUMN `remindVibrate` INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE `todo` ADD COLUMN `remindRing` INTEGER NOT NULL DEFAULT 1")
            db.execSQL(
                "ALTER TABLE `todo` ADD COLUMN `afterStartPolicy` TEXT NOT NULL " +
                    "DEFAULT 'VIBRATE_ONLY'",
            )

            // ── 加列：plan_rule ──
            db.execSQL(
                "ALTER TABLE `plan_rule` ADD COLUMN `remindVibrate` INTEGER NOT NULL DEFAULT 1",
            )
            db.execSQL(
                "ALTER TABLE `plan_rule` ADD COLUMN `remindRing` INTEGER NOT NULL DEFAULT 1",
            )
            db.execSQL(
                "ALTER TABLE `plan_rule` ADD COLUMN `afterStartPolicy` TEXT NOT NULL " +
                    "DEFAULT 'VIBRATE_ONLY'",
            )

            // ── 加列：reminder_registry ──
            db.execSQL(
                "ALTER TABLE `reminder_registry` ADD COLUMN `occurrenceAt` INTEGER NOT NULL DEFAULT 0",
            )
            db.execSQL(
                "ALTER TABLE `reminder_registry` ADD COLUMN `vibrate` INTEGER NOT NULL DEFAULT 1",
            )
            db.execSQL(
                "ALTER TABLE `reminder_registry` ADD COLUMN `ring` INTEGER NOT NULL DEFAULT 1",
            )
            db.execSQL(
                "ALTER TABLE `reminder_registry` ADD COLUMN `afterStartPolicy` TEXT NOT NULL " +
                    "DEFAULT 'CONTINUE'",
            )

            // ── 回填：course（有 noRingAfterStart 列）──
            db.execSQL(
                "UPDATE `course` SET `afterStartPolicy` = 'VIBRATE_ONLY' " +
                    "WHERE `noRingAfterStart` = 1",
            )
            db.execSQL(
                "UPDATE `course` SET `afterStartPolicy` = 'CONTINUE' WHERE `noRingAfterStart` = 0",
            )

            // ── 回填：plan_rule（有 noRingAfterStart 列）──
            db.execSQL(
                "UPDATE `plan_rule` SET `afterStartPolicy` = 'VIBRATE_ONLY' " +
                    "WHERE `noRingAfterStart` = 1",
            )
            db.execSQL(
                "UPDATE `plan_rule` SET `afterStartPolicy` = 'CONTINUE' " +
                    "WHERE `noRingAfterStart` = 0",
            )

            // ── 回填：todo（**没有** noRingAfterStart 列，一律照常）──
            db.execSQL("UPDATE `todo` SET `afterStartPolicy` = 'CONTINUE'")

            // ── 回填：reminder_registry 的 occurrenceAt 用自身 fireAt 补 ──
            db.execSQL(
                "UPDATE `reminder_registry` SET `occurrenceAt` = `fireAt` WHERE `occurrenceAt` = 0",
            )
        }
    }

    /**
     * 7 → 8：`project` 加 `colorKey`（文本、非空、**库级默认 'slate'**），不建索引
     * （该列只用于渲染取色）。
     *
     * 选 slate 而不是 blue：slate 正是升级前工程卡片左侧色条写死的颜色，
     * 这样所有老工程外观不变。全部老工程落到 slate。
     */
    val MIGRATION_7_8: Migration = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE `project` ADD COLUMN `colorKey` TEXT NOT NULL DEFAULT 'slate'",
            )
        }
    }

    /**
     * 全部 7 段，按序注册。**一条都不能少**：
     * 缺哪一段，跨该版本升级的用户启动即异常，应用打不开（03 §11.7 第 1 条）。
     */
    val ALL: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
    )
}
