# 多版本映射

Devil Project 由 QuickLinkX Team 维护，映射以 [CC0](../LICENSE.md) 提供。原项目说明为「For non-commercial use/study only」。

桌面 1.14 和 1.15 的命名依据来自各自的游戏字节码。先按职责确认类，再在该类内确认方法，最后沿读写、调用参数和 JVM 槽位确认变量。类用 PascalCase，方法用动词开头的 lowerCamelCase，变量用表示用途的 lowerCamelCase。带单位的值保留 `Nanos` 或 `Millis` 后缀。

| 类名 | 在两个版本中可复核的行为 |
| --- | --- |
| `DesktopLauncher` | JVM 入口传入参数数组。`startDesktop` 解析参数、创建 Slick 容器并启动线程。`readConsoleCommands` 读取标准输入，在异常分支递增 `stdinErrorCount` |
| `SlickRenderer` | 设置 Slick 绘制模式、装载字体字形。`getOrCreateFont` 先遍历 `fontCache`，命中时直接返回，未命中时创建字体并加入同一集合。该字段在 1.14 中为 `n`，在 1.15 中为 `u` |
| `FontKey` | 原版 `toString` 输出字号、粗体和回退标志。字号传给 `Font.deriveFont`，两个布尔值分别控制粗体和回退字体文件，装载结果写回 `font` |
| `GameTiming` | 1.14 中为 `gameFramework.bj`，1.15 中为 `gameFramework.br`。`nowNanos` 返回 `System.nanoTime()`。`millisBetween` 将结束值减去起始值，再除以一百万 |

## 覆盖范围

映射包含游戏引擎、单位、AI、地图、配置、渲染、网络、存档和回放等模块。生成器检查 `com/corrodinggames/` 与 `a/a/` 下的 JVM 类，游戏与 RUDP 分开统计。

| 原版桌面样本 | 游戏类 | 游戏方法 | 游戏字段 |
| --- | ---: | ---: | ---: |
| 1.15 | 1,418 / 1,453（97.59%） | 10,024 / 10,602（94.55%） | 8,033 / 8,795（91.34%） |
| 1.14 | 960 / 1,004（95.62%） | 7,671 / 8,515（90.09%） | 6,347 / 7,257（87.46%） |
| 1.13.3 | 838 / 893（93.84%） | 6,438 / 7,603（84.68%） | 5,355 / 6,453（82.98%） |

1.15 三项均超过 90%；1.14 的字段、1.13.3 的方法和字段尚未达到目标。旧版存在签名、继承和字段用途变化，无法唯一确认的成员保留原名。

统计分母包含全部游戏类（含内部类），方法排除构造器、类初始化器、synthetic 和 bridge，字段排除 synthetic。覆盖数包含新增语义名与原本保留的可读名称；短混淆名、编号名、指纹名和 `PENDING` 名不计入。匿名类仅在所属类已具名时随外部类计入。重写方法沿真实继承关系同步名称，静态和私有方法不会因此计入。

`mappings/<版本>.coverage.tsv` 分别列出总数、改名数、原名保留数、覆盖数和百分比，RUDP 单独列出。该统计衡量名称覆盖，不代表逐项人工审阅或完整游戏运行验收。

`mappings/<版本>.tiny` 是 Tiny v2，命名空间为 `official` → `named`。这是部分语义映射，尚未覆盖全部游戏类和局部变量。参数使用 JVM 局部变量槽位；没有作用域证据的普通局部变量保留原状。覆盖范围随输入和规则变化，请以本次生成的产物为准，不把候选数量当成已确认的语义覆盖率。

`mappings/<版本>.tsv` 记录原始签名与匹配方式。指纹只输出为候选，不写入 Tiny。候选必须在至少两个输入中分别唯一；加入缺少指纹的输入会保留已有对应。单输入生成不会产生跨版本指纹候选。

## 规则文件

- `desktop.tsv` 包含 `common.tsv`、`rudp.tsv`、`desktop-network.tsv`，并加载原有桌面启动器与渲染规则。
- `android.tsv` 包含 `common.tsv` 与 `rudp.tsv`；`rudp.tsv` 也可单独作为入口使用。
- `@include` 相对所在规则文件解析；检测 include 循环。列以真实 Tab 分隔，字符串锚点精确匹配。锚点中的 `\u0020` 表示一个空格，用于显式保留有意义的行尾空格；其他内容按字面匹配。

| 行格式 | 匹配约束 |
| --- | --- |
| `c, Alias, named/internal/Class, anchor1, anchor2, ...` | 同一类至少包含两个不同的字符串锚点 |
| `m, Alias, methodName, descriptor, anchor, ...` | 在已确认的类内按签名与全部锚点唯一定位 |
| `f, Alias, fieldName, descriptor` | 在已确认的类内按字段类型唯一定位；`L@Alias;` 引用已确认类 |
| `@rudp` | 用继承、协议类型常量、参数槽位与字段赋值恢复 RUDP 成员 |
| `@exact, classesSha256, names/版本.tiny` | 仅在输入类内容摘要完全一致时加载显式映射，逐项核对类、成员与签名 |

表中的逗号表示列边界，不是 TSV 字面内容。方法签名把游戏对象归一为 `Lgame;`、RUDP 对象归一为 `Lrudp;`。已验证的签名变体用 `|` 分隔，例如 `GameSaver.saveToFile` 的 `(Ljava/lang/String;)V|(Ljava/lang/String;Z)V`；所有变体合计必须只匹配一个方法，禁止按顺序挑选命中项。

RUDP 的七种段按 `ACK/DAT/EAK/FIN/NUL/RST/SYN` 常量和 Segment 继承链识别；`getBytes`、`parseBytes` 同步命名真实存在的 override。头字段沿初始化参数赋值确认，Profile 的 11 个字段同时检查错误消息、参数槽位和 `PUTFIELD`。规则不依赖混淆字段名或声明序号。

类、方法、字段缺失或歧义、目标名冲突、非法签名、重复命名都会停止生成。生成器同时检查重写族名称一致、内部类跟随外部类，以及成员访问在改名前后仍解析到同一声明。全部输入检查通过后才写产物；规则失败不会覆盖已有输出。

`@exact` 使用类内容摘要识别原版，重新打包不影响匹配。未知或改过字节码的输入仅使用通用职责规则；显式映射与职责规则冲突时停止生成。

## 生成与验证

使用 JDK 25、Gradle 9.2.1，输入原版 JAR 的路径可自行指定。

```shell
gradle run --args="rules/desktop.tsv mappings 1.14=/games/1.14/game-lib.jar 1.15=/games/1.15/game-lib.jar"
gradle verifyMappings -Pgame114=/games/1.14/game-lib.jar -Pgame115=/games/1.15/game-lib.jar
gradle run --args="rules/desktop.tsv mappings 1.13.3=/games/1.13.3/game-lib.jar"
```

APK 先使用 dex2jar 2.4 转为 JVM JAR，生成器不直接读取 DEX。以下假定 dex-tools 已解压到本地；输入与产物路径可自行替换。

```shell
java -cp "dex-tools-v2.4/lib/*" com.googlecode.dex2jar.tools.Dex2jarCmd -o android-1.15.jar RustedWarfare-1.15.apk
gradle run --args="rules/android.tsv build/android-mappings android-1.15=android-1.15.jar"
gradle verifyMappings -Pgame114=/games/1.14/game-lib.jar -Pgame115=/games/1.15/game-lib.jar -Pgame113=/games/1.13.3/game-lib.jar
```

`game113` 是可选输入，提供时验证对应提交产物。常规验证包括规则 include、单输入、缺失/歧义/重复命名、签名合法性、失败时保留输出、RUDP 类型与参数来源损坏、桌面产物复现以及稀疏第三版本；新增摘要匹配、修改字节码后拒用显式映射、重写传播、内部类迁移、成员引用改变和覆盖分母检查。

TSV 首行记录输入 JAR 的 `sha256` 和类内容的 `classesSha256`；后者不受 ZIP 时间戳影响。

使用 Tiny Remapper 0.14.1 在本地生成供阅读和编译参考的命名 JAR。部分类移到语义包名后涉及包级或 protected 访问，须使用访问检查及修复参数。原版启动器和运行时 hook 仍使用原版名字。

```shell
java -jar tiny-remapper-0.14.1-fat.jar /games/1.15/game-lib.jar game-1.15-named.jar mappings/1.15.tiny official named --checkPackageAccess --fixPackageAccess
javap -p -classpath game-1.15-named.jar com.corrodinggames.rts.gameFramework.GameTiming
java src/verification/java/RudpSmoke.java game-1.15-named.jar
```

更新映射后，对每个待支持的输入重新执行 Tiny Remapper 和 `RudpSmoke`。后者检查七种段的解析/序列化往返、类型分派、四个头字段、ACK 更新、短包失败和 Profile 的 11 个配置字段。测试不启动游戏或网络连接，不代表完整游戏运行兼容性。

本次三个原版样本均通过 `verifyMappings`、Tiny Remapper 和 `RudpSmoke`。命名 JAR 还原名称后，1.15 的 12,798 个、1.14 的 10,057 个、1.13.3 的 8,996 个方法体在指令与操作数上均无差异。此检查不覆盖反射字符串、游戏资源或完整启动流程。
