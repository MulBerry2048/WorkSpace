# 全组两条工程规范（建议 eng-a-core 合并进 `commit-lock.md` / `build-lock.md`）

> 起草：`eng-lead/eng-b-domain`（依据总组长 2026-12-14 10:36 指示）
> **说明**：`临时/契约/commit-lock.md` 的文件头写明「本文件只有 eng-a-core 能改」，
> 我不越权修改，故在此起草两份可直接粘贴的条款，由 eng-a-core 合并。

---

# 规范一：同类错误全搜规则

## 来历（真实事故，不是理论推演）

我在修 `ReminderScheduler.kt` 的 `FIRE` 悬空引用时，编译器报了 **1 处**：

```
e: system/reminder/ReminderScheduler.kt:96:65  Unresolved reference 'FIRE'.
```

我改了 96 行那处就提交了。下一次编译又冒出 **1 处**：

```
e: system/reminder/ReminderScheduler.kt:54:60  Unresolved reference 'FIRE'.
```

**同一符号、同一文件、同一个错，编译器一次只报了一处。**

## 为什么会这样（不是运气问题）

Kotlin 编译器的**同类错误抑制**：一处 unresolved reference 会破坏后续表达式的不完整类型推断链，
后面的同类错误被**归并或吞掉**。所以：

> **「编译器报了 N 处」≠「代码里只有 N 处」。**

这解释了一个此前大家都在困惑的现象：
**为什么「错误数从 80 降到 3」之后又会冒出 22 条？** —— 因为每次「降」都可能是**「被抑制」**而不是**「被修好」**。

## 规范（修任何一个编译错误，三步缺一步不许提交）

```powershell
# ① 搜全文件：这个文件里还有几处同样的错
grep -n "<出错符号>" <该文件>

# ② 搜全工程：别的文件有没有同样问题
grep -rn "<出错符号>" <源码根>

# ③ 搜旧名残留：如果这个符号是改名/重构过的，确认旧名没有残留引用
grep -rn "<旧符号名>" <源码根>
```

**判定**：三步都为 0 才能说「这个错误修完了」。只有 ① 通过 = 只能说「这一处修完了」。

## 正确执行范例（我自己那次补救）

修完 54 行之后，我没有只信编译器，而是全包搜了该符号的**所有用法**：

```
SnoozeAction. 的全部 8 处用法：
  ReminderNotifications.kt:194     SNOOZE          ✓ 已定义
  ReminderScheduler.kt:116/135     SNOOZE_RESEND   ✓ 已定义
  ReminderScheduler.kt:187         SNOOZE          ✓ 已定义
  ReminderSnoozeReceiver.kt:43/44/91/94  SNOOZE / SNOOZE_RESEND  ✓ 已定义
SnoozeAction 实际定义：只有 SNOOZE + SNOOZE_RESEND
ACTION_FIRE 定义：ReminderScheduler.kt:220（伴生对象），与 54/96 两处调用匹配
→ 无其他悬空引用
```

---

# 规范二：验证分级 L1–L4

## 为什么需要（抢锁困难的真正根因）

总组长的判断：抢不到锁不是运气问题，是**9 个代理抢 1 把锁**，串行化在 9 个使用者时排队必然很长。
**真正的解法是减少占锁次数，不是让人等得更久。**

## 四级（能用低一级就不用高一级）

| 级 | 名称 | 需要锁 | 成本 | 能证明什么 |
|---|---|---|---|---|
| **L1** | 静态核对 | **不需要** | 秒级 | 符号存在、调用点数对、import 齐全、DAO 方法命中、架构约束 |
| **L2** | 单文件编译 | 不需要（但 Gradle 可能仍要锁） | 中 | 该文件的语法与类型 |
| **L3** | 全量 `compileDebugKotlin` | **要锁** | 高（~1 分钟 + 抢锁等待） | 跨文件类型、KSP、Hilt 绑定 |
| **L4** | `assembleDebug` | **要锁** | 最高 | 资源合并、Manifest 合并、dex、打包 —— **唯一能产出 APK 的** |

## 规则

```
改完代码 → 先做 L1（全过才往下）
L1 全过 → 再排队做 L3
L3 过了 → 才做 L4
```

**目的**：让 90% 的改动在 L1 就自查掉，只有「真要产出」时才占锁。

## L1 的具体手段（本工程已固化，随时可跑，不占锁）

```powershell
# 架构三断言（ui 不得碰 DAO / domain 除 impl 外不得碰 DAO / 7 对 Repository 配对）
powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\arch-check.ps1"

# DAO 调用交叉核对（调了不存在的 DAO 方法会立刻报出文件名与行号）
powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\dao-call-check.ps1"
```

外加两条**手工但必须做**的 L1：
```powershell
# ① 我 import 的每个符号，确认它在工程里有定义（防「引用了自己还没写的类型」）
# ② 未使用 import 的清理（防 lint 失败与噪音）
```

## 反面教材（都是本工程真实发生过的）

| 事故 | 跳过的那一级 | 后果 |
|---|---|---|
| `ReminderRepository` 构造器引用 25 个未交付类型 | L1（没查符号是否存在） | **KSP 阶段就崩，`compileDebugKotlin` 根本没执行 → 全组盲修** |
| `ReminderScheduler` 的 `FIRE` 只修一半 | L1（没搜全文件） | 白跑一次 L3（~1 分钟 + 抢锁时间） |
| `exit 4` 分支没测就交付 | L1（没跑自己的脚本） | 交付物是「报错栈 + 退出码 1」，不是约定的 4 |

## 一条判定标准

> **凡是我说「已完成」的东西，必须能在不占锁的前提下先证明它「不是明显错的」；
> 若连 L1 都过不了，就不要占用 L3 的窗口。**
