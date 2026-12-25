# 多版本映射

Devil Project 由 QuickLinkX Team 维护，映射以 [CC0](../LICENSE.md) 提供。原项目说明为「For non-commercial use/study only」。

桌面 1.13.3、1.14 和 1.15 使用同一套规则生成映射。先按职责确认类，再在该类内确认方法，最后沿读写、调用参数和 JVM 槽位确认变量。类用 PascalCase，方法用动词开头的 lowerCamelCase，变量用表示用途的 lowerCamelCase。带单位的值保留 `Nanos` 或 `Millis` 后缀。部分名称按用途补充，不保证与原始源码拼写一致。

| 类名 | 在两个版本中可复核的行为 |
| --- | --- |
| `DesktopLauncher` | JVM 入口传入参数数组。`startDesktop` 解析参数、创建 Slick 容器并启动线程。`readConsoleCommands` 读取标准输入，在异常分支递增 `stdinErrorCount` |
| `SlickRenderer` | 设置 Slick 绘制模式、装载字体字形。`getOrCreateFont` 先遍历 `fontCache`，命中时直接返回，未命中时创建字体并加入同一集合。该字段在 1.14 中为 `n`，在 1.15 中为 `u` |
| `FontKey` | 原版 `toString` 输出字号、粗体和回退标志。字号传给 `Font.deriveFont`，两个布尔值分别控制粗体和回退字体文件，装载结果写回 `font` |
| `GameTiming` | 1.14 中为 `gameFramework.bj`，1.15 中为 `gameFramework.br`。`nowNanos` 返回 `System.nanoTime()`。`millisBetween` 将结束值减去起始值，再除以一百万 |

## 覆盖范围

下列覆盖数字对应当前提交的三版桌面及 Android 映射；各批次的语义依据单独记录，重新生成后的结果以输入摘要与产物为准。

映射包含游戏引擎、单位、AI、地图、配置、渲染、网络、存档和回放等模块。生成器检查 `com/corrodinggames/` 与 `a/a/` 下的 JVM 类，游戏与 RUDP 分开统计。

| 原版桌面样本 | 游戏类 | 游戏方法 | 游戏字段 |
| --- | ---: | ---: | ---: |
| 1.15 | 1,421 / 1,453（97.80%） | 10,499 / 10,602（99.03%） | 8,273 / 8,795（94.06%） |
| 1.14 | 971 / 1,004（96.71%） | 8,368 / 8,515（98.27%） | 6,781 / 7,257（93.44%） |
| 1.13.3 | 862 / 893（96.53%） | 7,415 / 7,603（97.53%） | 6,014 / 6,453（93.20%） |

三个原版桌面样本运行默认规则后，三项整体可读率均超过 90%。这些比例只适用于表中的样本；其他版本或改动过方法体、继承关系的输入需要重新验证，无法确认的成员保留原名。

桥接方法按参数槽位转发到具体实现的关系，可用来确认类型化的 `compare`、`compareTo`、集合操作和单位类型查询。三个版本也都能识别 `UnitTeamVisibility`、地图图块集的位图缓存字段，以及建造预览的世界坐标和科技等级。

启动与配置批次把结构规则从 37,030 条补到 37,090 条，并给配置读取器补充五条字符串锚点规则。行为依据包括：

- 启动与回调：`startMainLooperThread` 创建守护线程后等待信号量；`MainLooperRunnable.run` 准备 Looper、释放 `looperReadySemaphore`，再进入消息循环。`slickGameThread` 则运行 Slick 容器。`uncaughtException` 经 `onGameCrash` 转给桌面弹窗处理；`crashAlreadyProcessed` 在可选上报和回调前置位，用于阻止重复处理。`shouldKeepRunningAfterCrash` 只在具有相应退出分支的 1.14/1.15 中命名。
- 配置：布尔、短整数、整数、浮点数和时间读取器由签名、诊断字符串与实际解析调用确认。三版原先的 `getInteger(String,String,Integer)` 实际调用 `android.graphics.Color` 的字符串解析器，现纠正为 `getColor`；普通整数读取仍为 `getInt`。旧版 `maxAttackRange` 由同名配置读取、缩放及炮塔范围合并确认，单位访问器返回同一字段。
- 图像与单位：`CrystalResource.loadImages` 把 `R.drawable.crystal` 加载到 `bodyImage`，随后由 `getBodyImage` 返回。`JavaImageData` 的 `imageData` 提供尺寸与深度，`imageBufferData` 直接返回构造器接收的缓冲区。`currentHp` 是生命值比例中除以 `maxHp` 的分子；`customTagTags` 经单位访问器传给连接标签筛选。

此外，1.14 的 `throwable` 改为 `lastUncaughtException`，依据是异常处理器把传入的 `Throwable` 保存到该静态字段。1.13.3 的服务器启动、结束、地图列表和按槽位查找队伍，也分别由状态检查、网络断开、`maps/skirmish` 路径和槽位边界检查确认。名称纠正会改变命名 JAR 的符号，使用旧名称的调用方需要同步更新。

路径与编辑批次继续补到 37,162 条结构规则，三版合计新增可读类 3 个、方法 54 个、字段 32 个。新增名称依据如下：

- 路径点：`UnitPathNode` 是 `OrderableUnit.pathNodes` 的元素。`setPathNode` 分别写入两个浮点参数，`applyPendingPath` 传入地图格中心或目标世界坐标，移动逻辑再读取为目标位置，因此命名为 `worldX`、`worldY`。`read`/`write` 按相同顺序读取和写入两个浮点数。
- 调试脚本：`addDebugScriptFile` 保存文件路径，`runDebugScripts` 启动 `DebugScriptFileRunner`，后者忽略空行和注释并交给 `executeCommand`。`DebugFunctionRunnable` 执行 `processArg`、保存 `result`，并在 `finally` 恢复调试状态。`debugActive` 同时由脚本文件和 socket 开启；1.15 的 `allowDebugScriptServerJoin` 由 `enableFeatures` 置位，并控制调试脚本调用 `joinServer` 的入口。
- 桌面界面：`Root` 的调用点确认键盘、日志和页面最小尺寸回调；桌面实现把分辨率和退出操作转给启动器。`queueSettingsSave` 设置 `settingsSaveQueued`，渲染循环递增 `settingsSaveDelayFrames`，超过两帧后清零并调用 `SettingsEngine.save`。
- 地形编辑（1.15）：`computeNeighborMask` 编码八邻域，`transitionTileLookup` 用有符号掩码加 128 索引 256 项过渡表。`setTerrainType` 写入地面和细节层，`updateDetailLayers` 合并两层细节；上次绘制位置及图块用于抑制重复操作。创建编辑图层失败后设置 `terrainEditingFailed`，后续编辑据此提前返回。

仅清零、只返回默认值且没有调用方用途证据的声明继续保留原名。两个调试 runnable 原来已作为匿名类计入可读率，本次具名不重复增加覆盖数。

上下文批次在上述基线上增加 17 条关系规则，结构规则增至 37,165 条。三版合计新增字段 15 个、方法 3 个，类名和既有可读名称不变：

- `ChatMessages`：配置读取结果先保存到局部槽，经过多个空值分支后再写入动作对象。调用的精确键参数和写入来源确认 1.14 的六个消息字段、1.13.3 的四个多语言消息字段；消费端分别经过玩家／敌方判断、战争日志与网络消息入口。1.15 的六个字段已有名称，但同一规则可以在方法体扰动后重新证明它们。
- `Building.techLevel`：`SeaFactory` 与 `Fabricator` 的 `getTechLevel` 返回父类字段。规则沿字段解析顺序定位真实声明，补上 1.15 的名称。
- `Zone.zoneId`：`AI.getZoneId` 对空对象返回 `-1`，否则读取区域编号字段，补上 1.15／1.14 的名称。
- `GameEngine.loadingMessage`：`setLoadingMessage` 将第一个参数写入字段，随后按开关通知回调，补上 1.14／1.13.3 的名称。
- 旧版多语言读取器：1.14 的 `parseLocaleString` 转发至 `UnitConfig.getLocaleString`，1.13.3 的 `parseLocaleString` 自身包含解析逻辑；据实际方法体补充三个结构名称。

上一批扫描到的包装值配置直接赋值候选在三版分别有 465／413／345 条，全部已有名称。复核发现该扫描未覆盖返回基本类型的 `getFloatStrict`；本批将这类遗漏纳入规则，不能把原扫描结果解释为所有直接赋值都已命名。

调用与乘法批次将上下文规则由 17 条增加到 25 条，结构规则仍为 37,165 条。相对 `392b6f8`，1.15／1.14／1.13.3 分别新增 7／8／6 个字段，合计 21 个，类名、方法名和既有字段名不变：

- `LegTemplate.restOffsetX/restOffsetY`：`parse` 精确读取 `x/y`，腿部更新将这两个局部坐标叠加腿状态偏移后旋转为目标位置；与已有的连接点 `attachX/attachY` 区分。
- `UnitAttachmentsAttachmentSlot.lateralOffset/forwardOffset`：`parseSlot` 读取 `x/y`；更新公式为 `worldX=parentX+cos(angle)*forwardOffset-sin(angle)*lateralOffset`、`worldY=parentY+sin(angle)*forwardOffset+cos(angle)*lateralOffset`，据此确认局部方向。
- `GameSaver.plainTextDebugSave`：同名调试方法将布尔参数写入开关，存档方法据此选择二进制或文本输出流。
- `GameObject.objectId`、`Connection.connectionId`：对应序列化方法的非空分支读取字段后，分别直接传给 `DataOutputStream.writeLong` 与 `writeInt`；空分支写入 `-1L`／`0`。1.15／1.14 新增这两个名称，1.13.3 仅补充独立证明。
- 旧版 `CustomUnitMetadata.moveSpeed`：配置读取器将 `moveSpeed` 乘全局缩放写入此字段；`CustomUnit.getMoveSpeed` 再返回该字段乘已确认的 `speedMultiplier`。1.15 字段位于 `DynamicMetadata` 且已具名，本条旧版规则不命中它。

上下文关系尚不支持动态拼接键。规则不按候选数量凑覆盖，也不把已有名称的重复证明计入新增数。

协议与状态批次复用结构编写器，把结构规则从 37,165 条补到 37,217 条。三版各新增 13 个 RUDP 字段与 26 个方法，游戏侧分别新增 4／5／1 个字段，共 127 个成员；类名与既有成员名保持。证据包括：

- `Segment.getSequenceNumber/getLength/getAck` 分别对应序号、实际发送长度和带 ACK 标志的确认号；`DatagramPacket` 使用 `getLength`，DAT 的 override 加上载荷长度。`retransmissionCount` 由重传路径加一并与 Profile 的 `maxRetrans` 比较，访问器与 setter 操作同一字段。
- `DATSegment.data/getData` 在构造时复制发送缓冲区切片，收发均使用头部偏移 6。`EAKSegment.ackedSequences/getAckedSequences` 从偏移 4 编解码无符号序号，接收方逐项移除对应的发送队列成员。
- `ReliableSocketProfile` 的九个参数 getter 读取已有具名字段；`ReliableSocket.connect` 依次将它们传入 SYN 构造器，接收路径再用 SYN getter 重建 Profile。SYN 的 `maxOutstandingSegs` 位于偏移 5，`maxSegmentSize/retransmissionTimeout/cumulativeAckTimeout/nullSegmentTimeout` 位于偏移 8／10／12／14 的双字节值，四个最大计数位于偏移 16–19；`protocolVersion` 对应偏移 4 的高四位并受版本错误检查约束。
- `GameObject.positionX/positionY` 由 `Debug.createUnit` 与 `createCustomUnitFromTypeId` 的两个浮点实参写入，路径判断将它们作为起点；`Zone.positionX/positionY` 由构造参数写入，`containsPoint` 和 `distanceSquaredToUnit` 使用它们计算距离。沿继承链解析字段声明后，补全 1.15／1.14 并沿用 1.13.3 的既有名称。
- 1.14／1.13.3 的 `MiscChanges.setBodyRotation` 读取前缀拼接的同名配置键，以 `Integer.MIN_VALUE` 表示未设置，执行动作时转为浮点数并传给继承的 `setAngle`。本批通过已核对的结构种子识别它，不增加动态字符串求值能力；1.15 的表达式字段已有名称。

这些新增名称由 `desktop.tsv` 加载的结构规则提供；独立 `rudp.tsv` 和 `android.tsv` 不包含桌面结构种子。

后续逐模块补全批次把结构规则增至 38,516 条，核对 1,879 项名称变更，其中新增映射条目 1,834 条。新增名称覆盖协议定时器与收发状态、AI 分组、地图寻路、单位与编辑器、配置和资源消费链。1.15 的 `FileLoader` 两个已有错误名称分别纠正为 `getBackendName` 与 `addPrimaryPathTag`；使用旧名称的调用方需要更新。

桌面后续批次新增 22 个名称（1.15／1.14／1.13.3 分别为 6／6／10），结构规则增至 38,535 条。三版 `BuildResult` 的新建单位、已有单位与资源不足重试标志沿建造分支确认；纹理的 `thumbnail` 与 `usesSharedPlaceholderImage` 分别由路径前缀和销毁分支确认。旧版另补 `NetworkedPlayer` 和包含单位半径的矩形过滤器，1.15 补 `DummyNonUnitWithTeam.createForTeam`。

当前 1.15 游戏部分仍有 32 个类、103 个方法、522 个字段未达到可读命名标准。桌面三版 RUDP 的统计范围内声明均已有映射；覆盖表仍排除 `PendingClientSocket`、`pendingClients`、`sendPendingAcks` 和 `in`，因为保守筛选会剔除含 `pending` 或过短的名称。空实现、仅序列化或写入而没有可区分消费的状态、缺少来源的碰撞类型和反射依赖的名称继续保留。以上统计不是对已具名成员语义准确性的保证。

**四版弹体字段迁移**。桌面 1.13.3、1.14、1.15 和 Android 1.15 的调用方需将 `Projectile.reloadTime` 改为 `Projectile.directDamage`，将 `Projectile.onlyHitTags` 改为 `Projectile.tags`。各版原始字节码中，模板的 `directDamage` 配置值转为浮点数写入弹体，命中时经过伤害修正后作用于目标。模板的 `tags` 写入弹体自身，防御逻辑用它和拦截条件做交集判断。两处纠正均保留原字段类型和覆盖率。

Android 1.15 使用独立入口，游戏类、方法、字段分别覆盖 1,578 / 1,609（98.07%）、9,292 / 9,355（99.33%）、10,227 / 10,787（94.81%）。校验来源为 SHA-256 `3f2da87c881ea0dd62d536066e62003fa14d434d265f47c6ba6d80ff5bb83d9e` 的原版 APK；本批映射产物使用经验证的恢复 JAR，具体摘要见下文。Android 数值读取器不保留桌面的类型标签，改以解析错误消息和精确签名识别。时间读取使用两个平台共有的错误消息。

航点、统计与集合批次因原 APK 缺失，曾使用经独立原始 ASM 核验的逆映射恢复 JAR。文件、资源与文本批次重新取得摘要完全相同的原 APK，直接转换并逐字节复现此前的 2,241 条结构规则。枚举批次复核了 APK 和转换 JAR 的摘要，重新导出的 2,136 类、13,811 字段、15,292 方法的 ASM 记录与原始记录逐字节相同。本批映射实际使用经验证的 `validated-original.jar`，SHA-256 为 `d98862dc24007f789fd2299db8f848c892d34c66b6c163ee816ed9b42bf1a968`，类内容摘要为 `701a2ae216cafe92d39480bc5f8bcef673f6a6d6724016755916d26ce7dd54c8`，均已写入产物首行。ASM 比较覆盖声明、指令与异常表，完整 APK 资源与游戏运行仍需单独验收。

三版桌面与 Android 的游戏类、方法、字段可读率均超过 90%。Android 不加载桌面结构规则。优化后的空方法可能同构，例如桌面规则会把 `showLeaderboardSettingsWindow()` 误认为 `pong`。内联或职责合并也曾导致统计历史类与统计管理器误匹配。跨平台候选需要在各自的原版输入上核对。

协议补全批次在共享 `RudpNames.kt` 中补充 Android 的 18 个名称（15 个字段、3 个方法），包括 SYN 协商参数、协议版本与选项字节、DAT/EAK 载荷、重传计数、长度与 ACK 读取及默认 Profile。SYN 参数核对了 Profile 构造实参和线上偏移，版本取偏移 4 的高四位，`optionFlags` 沿用上游 RUDP 对偏移 6 的命名。Android 的 23 个相关访问器已被优化删除，只给实际存在的声明命名。RUDP 方法可读率增至 85 / 149（57.05%），字段增至 30 / 112（26.79%）；游戏侧覆盖率与三版桌面既有语义名称不变。

Android 定时器与流批次另增 46 个名称（7 类、12 方法、27 字段），由完整 Android 样本校准的 189 条独立结构规则识别。Timer 按调度状态和线程生命周期确认，流按缓存填充、消费和刷新行为确认；四个定时任务沿 Socket 构造绑定到各自用途。RUDP 可读类、方法、字段分别为 17 / 28、97 / 149、56 / 112；`in` 虽有名称但不计入覆盖数。独立编写入口只接受显式种子，未命名声明仍参与歧义阻断，桌面结构表保持独立。

Android 后续批次新增 1,535 个名称（72 类、576 方法、887 字段），独立结构规则增至 1,723 条；既有名称没有变化。主要依据包括：

- 配置：359 个字段以 ASM 栈来源确认配置调用的第二真实参数、直接赋值或精确 JDK 拆箱，并要求配置解析方法之外存在字段读取。动态拼接键、多来源或名称碰撞不纳入。
- 枚举与渲染：枚举常量沿构造器名称和静态赋值配对；Canvas 方法按实际平台 API 调用确认，并同步真实接口实现。音频、音乐与 GLES 名称核对 SoundPool、MediaPlayer 和 OpenGL 调用。
- 网络与单位：流按原始读写布局、压缩块及版本分支确认；`Packet.sendDelayMillis` 直接传给 `Thread.sleep`，`sendTwice` 控制 RUDP 额外发送。单位和地图名称核对配置及实际消费，图块步长为 `tileStrideX/tileStrideY`。
- 对象引用：原始日志分别标明 `dead` 与 `deleted`，对象移除后设置后者；`writeAliveUnit` 同时过滤两种状态，`writeExistingUnit` 只过滤已删除对象，二进制与调试输出的真实 override 同步命名。`GameObject` 和 `writeExistingGameObject` 另有原始日志直接支持。
- RUDP：Socket 状态、收发队列、ACK、重传与监听器按生产消费链确认。当前可读类、方法、字段分别为 26 / 28、148 / 149、107 / 112；其中保守覆盖筛选仍会排除已命名的 `PendingClientSocket`、`pendingClients` 和 `in`。

对象与回放批次再补充 308 个名称（27 类、181 方法、100 字段），独立结构规则增至 2,028 条；相对 `327feee` 的既有名称保持，候选外新增、缺失和旧名变化均为零：

- 对象：`Unit`、`OrderableUnit`、`Team` 由原始日志、读写入口及实际队伍、路径和生命值消费确认；`read/write` 沿真实继承关系同步到声明，避免拆分虚方法名称。
- 配置：补全逻辑表达式、标签集合、普通与动态多语言文本、动作列表和配置异常。`getRequiredRawString` 允许动态表达式；`isSubsetOf(first, second)` 检查第一个集合是否为第二个集合的子集。标签归一化、去重、集合方向、增删、非法单标签及网络序列化均有真实运行断言。
- 连接与回放：收发线程分别设置 `receiveEnded/sendEnded`，两者都结束才关闭 socket；队列按生产和消费路径命名。回放 writer 的 `lastWrittenCommandFrame` 只在命令块写完后更新，校验块不更新；回放模式、命令计数与存档入口也核对实际调用。

航点、统计与集合批次新增 213 个名称（32 类、75 方法、106 字段），独立结构规则增至 2,241 条；相对 `e12399e`，候选外新增、缺失和旧名变化均为零：

- 航点与路径：`Waypoint` 的命令类型由枚举构造字符串及实际 setter 确认；目标单位与编号沿读写、查找和坐标消费核对。`UnitPathNode.worldX/worldY` 由路径数组写入及单位坐标消费确认，`PathOpenListNode.tileX/tileY/score` 另有原始日志与排序依据。
- 统计与排行榜：六类击杀／损失计数与界面标签及递增路径对应，历史采样保存时间和值。`getValueAtTime` 空列表返回零，早于首项时返回首值；排行榜组编号 `allyTeamId` 来自 `Team.allyTeam`，抽象行方法沿实际继承关系同步。
- 集合：数组、游标、修改计数、延迟操作及回收字段按真实读写确认。`UnitList.addWithoutModCount` 仍会扩容，只省略修改计数更新；列表、环形队列、字节缓冲区、对象池和统计历史已通过运行断言。

文件、资源与文本批次在原 APK 转换件上新增 113 个名称（17 类、66 方法、30 字段），其中 19 个方法来自实际重写关系。独立结构规则增至 2,349 条；相对 `b67ed77`，旧名变化、候选缺失和候选外新增均为零：

- 文件与 ZIP：`FileReaderManager` 按 rwmod／SAF 路径选择后端；`RwmodFileReader` 缓存归档读取器并延迟关闭。`ZipFileReader` 的归档路径、单根目录、条目缓存、字符集打开与输入流名称由 JDK 调用和消费链确认。尚未命名的公共文件访问重写族保留原名。
- 资源与价格：五种内置资源按构造字符串、单位／玩家余额读写确认；`StoredResources` 按资源身份保存数量，`setAmount` 覆盖、`addAmount` 累加，并拒绝锁定后的写入。静态及动态价格的 `canAfford`、`pay` 和 `payIfCanAfford` 沿真实继承关系同步；Android 的 `isBuiltIn`、`isGlobal` 分别返回不同标志，未照搬桌面混淆名对应关系。
- 文本与数学：平方根、距离平方、绝对值、向上取整和插值按公式及调用方确认；换行计数、单个尾部换行移除、五种 XML 实体还原、引号解析和反斜杠处理按实际状态机确认。负整数时仍减一的方法未命名为 `floor`。

SAF 文件访问族、资源预测分支和文件后端边界已按原 APK 的完整 ASM 与 `javap` 结果核对；资源价格中的 `applyFlagChanges` 与 `checkFlagRequirements` 分别沿支付和可支付性检查路径确认。`FileLoader.o/p/r` 及 `FileLoaderBackend.k/l/m` 仅为空串、显示名或恒等包装，未取得足以支持语义改名的消费证据，因此保留原名。相对上一批 `e5a324c`，本轮产物新增 269 个映射声明（15 类、198 方法、56 字段），独立结构规则增至 2,563 条。尚未逐项核验全部剩余 Android 声明，不能把本批收口解释为已证明没有更多可补名称。无消费状态、缺失访问器、空实现和跨平台职责合并继续保留。

枚举、单位类型与画布录制批次相对 `402c530` 新增 1,336 个映射声明（331 类、763 方法、242 字段），独立结构规则增至 3,706 条。旧名变化、候选缺失和候选外新增均为零。

- 枚举实现类按静态初始化中的实际构造类型、首个字符串参数和写入的枚举字段配对。228 个实现类以所属枚举和常量命名。例如 `TriggerType$Event_move` 对应字段 `event_move`，地图解析器接受的字符串是 `move`。这些类名用于表达语义，原始源码中的匿名类编号未知。
- 52 个 `UnitType` 工厂对应 46 个实体类。逐一对照工厂构造目标和实体的类型查询结果，保留炮塔变体、边界与区域标记共享实现的关系。`UnitTypeInterface` 的 29 个方法沿真实继承关系同步，建造速度、资源点限制和建造者选项另由配置读取路径确认。
- 两套画布命令分别传给 Android `Canvas` 和 `CanvasRenderer`。录制器与加载提示都实现 `drawToCanvas`。参数对象池按构造类型、复制操作和游标复位确认。三个缺少资源读取证据的实体静态方法保留原名。

图像与绘制批次相对 `9eb2a0a` 新增 989 个映射声明（24 类、637 方法、328 字段），独立结构规则增至 4,572 条。既有名称全部保留，实际新增与核对清单一致。

- `BitmapOrTexture` 的宽高、整数与浮点中心由像素寻址和矩形计算确认。延迟着色构造器从原图复制尺寸，三种队伍着色模式分别缓存。生成阴影时保留透明度、清零 RGB 并写入带 `shadow:` 前缀的名称。`isGeneratedShadow` 只在此处置为真，转换样本中没有发现读取方。
- `GraphicsEngine` 的接口方法沿实际实现核对画布调用、像素写回与着色器提交。居中绘制先减去图像的浮点半宽高，左上角绘制直接使用传入坐标。着色器参数按名称和 GLES 调用区分颜色、纹理与纹理尺寸。
- 48 个资源加载入口中，43 个来自实体，5 个来自图标基类。沿 `R.drawable`、队伍图像数组与阴影生成路径核对字段，再由 `OrderableUnit.refreshCachedImages` 的赋值和独立绘制路径区分本体与阴影。

单位动作与建造队列批次相对 `a7a30a0` 新增 1,112 个映射声明（96 类、793 方法、223 字段），独立结构规则增至 5,516 条。旧名全部保留，新增声明与清单逐项一致。

- `Action` 的名称和说明由 `gui.actions.guardUnit`、`gui.actions.guardUnit.description` 等本地化键和提示框调用区分。两种无参文本方法各有 71 个重写。动作类型决定交互方式，显示类型决定按钮类别，分别对应 `ActionType` 和 `SpecialActionCategory`。
- 自定义动作按配置键、局部变量来源和消费分支区分锁定条件、可见性、图标及效果。按钮显示的数字可能来自建造队列或剩余库存，通用方法命名为 `getDisplayedCount`。
- `BuildQueueItem` 分开记录价格、持续消耗、进度和已经支付的比例。入队、取消、退款和存档读写共同确认各字段。工厂接口的开始和完成回调分别由建造开始时触发的动作和完成后生成单位的路径确认。

界面、触控与 EGL 批次相对 `996b1e8` 新增 878 个映射声明（262 类、110 方法、506 字段），独立结构规则增至 6,321 条。两个 synthetic 方法不计入可读率，实际新增覆盖 108 个方法。

- 通过页面注册位置、控件 ID、按钮文本及回调动作区分监听器。多人房间的多个下拉框类型相同，沿 `showPlayerEditPopup` 的局部变量槽和构造器赋值区分难度、开局单位、颜色、出生点和同盟组。
- `MultiTouchController` 从 `MotionEvent` 读取坐标与压力。`TouchPoint` 保留本次事件和游戏读取的触点状态，`syncTouchState` 将当前按下状态和触点数同步给游戏。
- `GLSurfaceViewShared` 注册 EGL 工厂和绘制线程。由 `surfaceChanged`、`requestRender`、`onPause` 与 `onResume` 核对就绪条件和线程状态，由 EGL10 调用区分上下文和绘制表面。

CanvasGL 批次相对 `91a9545` 新增 507 个映射声明（39 类、214 方法、254 字段），独立结构规则增至 6,826 条。新增方法中有一个 synthetic 日志标签访问器，覆盖数增加 213。原有名称全部保留。

- `BasicTexture` 分开保存图像尺寸和分配尺寸。正宽高向上取整到 2 的幂，`SubTexture` 将像素坐标乘以图集分配尺寸的倒数，再加上图集中的归一化偏移。`UploadedTexture.ensureContent` 在内容已有效时也会递增 `useCount`，清理时结合 `keepInGpuMemory` 判断是否释放。
- `GLCanvasRenderer` 和 `TextureManager` 的调用与 `GLES20Canvas` 对照，确认了裁剪、变换、渲染目标切换和批次提交。`TextureBatch` 的顶点步长为 32 字节，位置、纹理坐标和预乘颜色分别从偏移 0、8、16 开始。
- `GLText` 按字符高低字节索引字形，按字体度量和边距计算单元格大小。`GlyphBatch` 在切换纹理页或达到 24 个字形时提交，每个字形对应四个顶点和六个索引。缺少调用证据的空接口与未消费的临时数组保留原名。

单位、输入与寻路批次相对 `2fe1ff3` 新增 1,393 个声明（48 类、1,086 方法、259 字段）。其中四个合成访问器不计入方法覆盖数。独立结构规则增至 8,039 条，保留全部已有名称。

- `CustomUnit.B()F` 和 `C()F` 分别读取经全局缩放的 `moveAccelerationSpeed` 和 `moveDecelerationSpeed`。移动循环在当前速度低于目标时使用前者，高于目标时使用后者。同签名重写沿实际继承关系命名。
- `DynamicMetadata` 按注册键关联 19 个字段实现。生命、护盾和能量直接读写单位，另 16 项参与模板差异同步。首次修改共享模板时，单位先复制动态数据。
- `InputController` 与引擎初始化分别注册公开和隐藏动作。通过注册字符串、字段写入及设置文件读写，区分按键的显示名称、配置键和绑定状态。
- `PathOpenList.poll` 取出最低分节点并在返回前将其放回对象池。流场的方向与关闭标志使用独立数组，按 `x * height + y` 索引。路径请求按剩余时限调度，求解器完成后清除代价表引用并通知等待方。

地图和引擎批次相对 `732e2c6` 新增 1,135 个声明（78 类、370 方法、687 字段）。两个 `id` 字段因名称过短不计入可读率。独立结构规则增至 9,172 条，原有名称全部保留。

- `MapTriggerParser` 从地图对象读取激活条件、延时和单位筛选项。`TriggerLinks` 至少需要一个激活的关联项，开启 `requireAll` 后还要求所有关联项都激活。`repeatCount` 对应同名配置键，未确认原版会依此限制重复次数。
- `worldToTile` 和 `tileToWorld` 都将结果写入 `convertedX/Y`。`snapToTileOrigin` 依次调用两者，`tileToWorldCenter` 另加半格。地图加载时按相同顺序填充原尺寸和半尺寸图集，核对两个索引是否一致。
- `EffectTemplate.spawn` 将模板属性写入效果实例，更新和绘制分别消费寿命、动画和图像帧。音效沿 `R.raw`、工厂加载和字段写入确认 29 个资源。界面的九宫格绘制分别按纹理比例和目标位置计算两个矩形。

运行期与自定义单位批次相对 `5337d6e` 新增 3,640 个声明（247 类、1,472 方法、1,921 字段），独立结构规则增至 12,747 条。旧名变化、候选缺失和清单外新增均为零。

- 从原版 Android 的常量、外部 API、字段读写与调用位置核对桌面候选。按实际声明追踪继承字段，沿可见的虚方法重写关系保持名称一致。启动日志区分三层安全模式，后两层分别影响外置目录加载与模组读取。
- `RunnableQueue.runAll` 顺序执行并保留任务，`runAndClear` 执行后清空。帧更新调用前后两个保留队列和一个一次性队列。回放的两个字符串入口仅记录日志。
- 自定义单位的 `drawComponents` 参与绘制和选中提示。空军工厂、补给站和资源抽取器分别保存独立的 `upgradeLevel`，与建筑基类字段区分。

界面绘制与动画关键帧批次相对 `ac5c064` 新增 994 个声明（2 类、187 方法、805 字段），独立结构规则增至 13,742 条。保留全部已有名称。`findDecal` 是合成方法，`victoryPending` 含有 `pending`，`gl` 过短，按原有口径计入可读率的增量为 2 类、186 方法、803 字段。

- `AnimationKeyFrameSet.compile` 排序后记录相邻帧的时间差倒数和数值差。`sampleValue` 用这两个量线性插值，区间外取首帧或末帧的值。
- `CustomUnit.attachmentActions` 保存根据挂载槽生成的 `UnitBoundAction` 列表，实际挂载的单位保存在 `attachedUnits`。
- `worldToMinimap` 与 `minimapToWorld` 分别按地图宽高和小地图偏移换算，并复用同一个 `Point`。GL 绘制路径通过 `glVertexPointer`、`glTexCoordPointer` 和 `glDrawElements` 区分顶点、纹理坐标和索引缓冲区。

资源运算和界面指令批次相对 `a5ad5d8` 新增 221 个声明（195 方法、26 字段），独立结构规则增至 13,956 条。新增清单与生成结果逐项一致，已有名称和参数保持不变。

- `StoredResources.scaledCopy` 返回独立副本。`subtractAllWithinRange` 按待扣除项的数值筛选，包含上下界。`CustomPrice.isFlagSet` 接受位号，`containsAllBits` 和 `containsAnyBits` 接受掩码，零掩码分别返回真和假。
- `issueRallyCommand` 写入 `Command.rallyPoint`，执行命令时交给 `Factory.setRallyPoint`。`isActionTargetInvalid` 返回假才下达目标指令。直线路径检查遇阻时记录图块并返回假。
- AI 的两项选址检查分别控制 `ResourceOutpost` 和 `ForwardOutpost` 的创建。模组扫描保留目录项原名 `entryName`，加载自定义单位时用它查找关联模组。

多人大厅与 RUDP 批次相对 `7a25ace` 新增 307 个声明（35 类、121 方法、151 字段），独立结构规则增至 14,263 条。既有名称和参数保持不变，`NewConnectionFilter.accept` 的证据标签随所属类更新。

- `NetworkEngine` 的视野、AI 难度、初始单位和资金选项由房间界面与开局路径确认。初始资金索引 0 对应 4,000，索引 1 对应 0，越界返回 999。
- 服务器列表按请求批次清除过期项。并行请求分别交给 `onResponse`，剩余请求数归零后调用 `onComplete`。`MasterServerConnector` 的两个同构 `List` 方法保留原名。
- RUDP 按来源地址选择 `ClientDatagramHandler`，收发与重传路径遍历 `socketListeners`。超时或拒绝连接时进入 `fireConnectionAttemptFailed`，Android 原版在这里仅遍历状态监听器，没有调用监听器方法。RUDP 可读类、方法、字段分别为 27 / 28、149 / 149、110 / 112。已映射的 `PendingClientSocket`、`pendingClients` 和 `in` 仍由覆盖筛选排除。
- 六个字段仅观察到写入。`stateAtClose` 保存关闭前的非零状态，`lastSeenTimeMillis` 记录发现或刷新时间，`connecting` 在线程启动前置真并在退出时清除。`errorCode` 来自错误回调参数，另外两个字段保存构造时传入的引擎和连接工作对象。

文件、字符串与队伍批次相对 `6998f52` 新增 85 个声明（59 方法、26 字段），独立结构规则增至 14,348 条。保留此前的名称与参数，两个既有方法的证据标签补上了重载签名。

- 结合双后端的实际分派重新核对了此前保留的包装方法。`getDisplayNameIfSecondaryPath` 命中次路径标签才返回两个后端的组合显示名，其他路径返回空串。`getBackendName` 返回所选后端的名称。`renameFileWithMap` 在主文件改名成功后才按需处理附带的 `.map`，其返回值只反映主文件结果。
- `splitOutsideBrackets` 保留末尾空项，目录缓存的 `splitEscaped` 会丢弃末尾空项。`indexOfFirstComparisonOutsideParentheses` 只检查传入数组的前六项，与配置解析器提供的比较符对应。
- `declareRemainingTeamsVictorious` 跳过观察者和已出局的队伍，对尚未宣布获胜的剩余队伍设置 `victorious` 并发送消息。`truncateAndDecrementNegative` 在负整数输入时也会减一。

回放、联机帧和弹体批次相对 `e1de638` 新增 132 个声明（40 方法、92 字段），独立结构规则增至 14,480 条。既有名称与参数保持不变，`reportDesync` 和 `resetNetworkState` 的证据标签补上重载签名。`getPendingIntentFlags` 含 `pending`，按既有规则排除，方法覆盖数增加 39。

- `ReplayEngineSavedCommand` 的 `resyncGameFrame` 与 `resyncGameTimeMillis` 按存档写入顺序、回放读取和引擎赋值区分。`stopUnlessAutoSaveDone` 仅在自动保存标志为假时停止回放。
- 就绪消息依次传递 `playerReady` 和 `gameLoopActive`。服务端用后者检查就绪，超时也会设置 `readyWaitComplete`。追帧时按落后幅度区分 `catchingUp` 和 `fastForwarding`。两个发送方法日志相同，只有新增的 `sendPacketToNonRelayClients` 会排除中继。
- `configureProjectile` 从模板复制直接伤害、范围伤害、标签和推力。`applyDamageMutators` 分开遍历直击与范围修正，逐个累乘符合条件的倍率。推力带来的速度增量取 `pushVelocity + pushForce / mass`。
- 八个字段在样本中只有写入。回放帧取自读入命令，地图加载的两个标志来自成功与失败分支，连接的 `playerReady` 取自就绪消息的第一项。`ProjectileSpawnCallback` 的四个字段按生成点传入的新弹体、来源单位、父弹体和目标单位区分。

单位指令与动作批次相对 `d895994` 新增 265 个声明（201 方法、64 字段），独立结构规则增至 14,741 条。既有名称和参数保持不变，`Base.buildUnit` 的证据标签补上重载签名。`applyPendingNetworkUnits` 和 `PromptResult.NO` 分别因包含 `pending` 和名称过短而排除，实际覆盖数增加 200 个方法和 63 个字段。

- 巡逻时的 `lowPriorityPath` 经移动更新和路径请求传到 `Path.lowPriority`。编队先选领队并收集队员，再用 `assignFormationSlots` 分配相对位置，`optimizeFormationSlots` 交换位置后重算距离。
- `canAnyTurretAttackIgnoringRange` 跳过射程检查，仍保留自定义炮塔的角度与标签限制。`isOverTransportCapacity` 在上限为正且占用量严格超过上限时才返回真，此时已到满进度的生产队列也会暂停。
- `Action.hideQueueButtonsInTooltip` 为真时跳过队列数量按钮。自定义动作直接返回旧字段 `showAddRemoveButtons` 的值。这个旧名与实际显示方向相反，读取时应以按钮分支为准。
- 图像与声音加载都可复用缓存，声音还会优先查找内置资源。`hasLaserDefence` 和 `hasAngleLimitedTurret` 只观察到解析器按耗能与角度限制写入，`textureId` 只观察到绘制时读取并绑定纹理。

统计分母包含全部游戏类（含内部类），方法排除构造器、类初始化器、synthetic 和 bridge，字段排除 synthetic。覆盖数包含新增语义名与原本保留的可读名称；短混淆名（含 `a_` 等形式）、编号名、指纹名和 `PENDING` 名不计入。匿名类仅在所属类已具名时随外部类计入。重写方法沿真实继承关系同步名称，静态和私有方法不会因此计入。

`mappings/<版本>.coverage.tsv` 分别列出总数、改名数、原名保留数、覆盖数和百分比，RUDP 单独列出。该统计衡量名称覆盖，不代表逐项人工审阅或完整游戏运行验收。

`mappings/<版本>.tiny` 是 Tiny v2，命名空间为 `official` → `named`。这是部分语义映射，尚未覆盖全部游戏类和局部变量。参数使用 JVM 局部变量槽位；没有作用域证据的普通局部变量保留原状。覆盖范围随输入和规则变化，请以本次生成的产物为准，不把候选数量当成已确认的语义覆盖率。

`mappings/<版本>.tsv` 记录原始签名与匹配方式，`structure` 表示命中结构规则。另有 `fingerprint` 标记的跨输入候选，它们不写入 Tiny，也不计入可读率。候选必须在至少两个输入中分别唯一；加入缺少指纹的输入会保留已有对应。单输入生成不会产生跨版本指纹候选。

`mappings/<版本>.context.tsv` 记录上下文证明：目标语义字段、原始声明、关系种类、作用方法及调用／参数／倍率条件。直接 `return-field` 没有额外选择参数，末列以 `-` 表示不适用。同一字段可以由多个访问器独立证明；证据条数不等于新增名称数量。

## 规则文件

- `desktop.tsv` 包含 `common.tsv`、`rudp.tsv`、`desktop-network.tsv`、`context-seeds.tsv`，加载桌面启动器、渲染规则、`structures.tsv` 与 `contexts.tsv`。
- `android.tsv` 包含 `common.tsv`、`rudp.tsv` 与独立的 `android-structures.tsv`；`rudp.tsv` 也可单独作为入口使用。
- `@include` 相对所在规则文件解析；检测 include 循环。列以真实 Tab 分隔，字符串锚点精确匹配。锚点中的 `\u0020` 表示一个空格，用于显式保留有意义的行尾空格；其他内容按字面匹配。

| 行格式 | 匹配约束 |
| --- | --- |
| `c, Alias, named/internal/Class, anchor1, anchor2, ...` | 同一类至少包含两个不同的字符串锚点 |
| `m, Alias, methodName, descriptor, anchor, ...` | 在已确认的类内按签名与全部锚点唯一定位 |
| `f, Alias, fieldName, descriptor` | 在已确认的类内按字段类型唯一定位；`L@Alias;` 引用已确认类 |
| `@rudp` | 用继承、协议类型常量、参数槽位与字段赋值恢复 RUDP 成员 |
| `@structure, structures.tsv` | 按归一化字节码、类型、调用、字段读写和继承关系识别名称 |
| `@context, contexts.tsv` | 在已确认的语义类和方法内，按调用结果、实参、参数或返回值来源识别字段 |
| `@exact, classesSha256, names/版本.tiny` | 兼容旧的摘要绑定映射；默认桌面入口不使用 |

表中的逗号表示列边界，不是 TSV 字面内容。方法签名把游戏对象归一为 `Lgame;`、RUDP 对象归一为 `Lrudp;`。已验证的签名变体用 `|` 分隔，例如 `GameSaver.saveToFile` 的 `(Ljava/lang/String;)V|(Ljava/lang/String;Z)V`；所有变体合计必须只匹配一个方法，禁止按顺序挑选命中项。

RUDP 的七种段按 `ACK/DAT/EAK/FIN/NUL/RST/SYN` 常量和 Segment 继承链识别；`getBytes`、`parseBytes` 同步命名真实存在的 override。头字段沿初始化参数赋值确认，Profile 的 11 个字段同时检查错误消息、参数槽位和 `PUTFIELD`。规则不依赖混淆字段名或声明序号。

必选的 `c`／`m`／`f` 规则缺失或歧义、目标名冲突、非法签名、重复命名都会停止生成。生成器同时检查重写族名称一致、内部类跟随外部类，以及成员访问在改名前后仍解析到同一声明。全部输入检查通过后才写产物；规则失败不会覆盖已有输出。

结构规则文件只保存声明种类、关联轮次、特征摘要和目标名称。内部类名、成员名只用于连接待识别输入中的声明与引用，不参与特征摘要；方法指令、操作数、常量、外部 API、类型、调用和读写位置参与匹配。编写器计算三轮关联特征，选择已知样本中没有名称歧义的最浅一轮，且至少包含一层关联。未确认的同构声明也会阻止规则产生。

运行时只读取规则和待识别 JAR，不读取 `rules/names/` 中的参考 Tiny，也不按整包摘要挑选映射。更换混淆标识、重排声明或重新打包不影响已有结构条件；修改方法体或关联结构可能使条件失效。规则间冲突会停止生成，无法匹配的声明保留原名。目前结构匹配不支持 `invokedynamic`、LDC 方法句柄和 `ConstantDynamic`，遇到时明确报错。

### 上下文数据流规则

上下文文件首行为 `context<Tab>1`，后续每行用真实 Tab 分列；`#` 开头的行是注释。以下逗号仅表示列边界：

| 行格式 | 证明条件 |
| --- | --- |
| `call-field, targetClass, fieldName, fieldDesc, scopeClass, scopeMethod, scopeDesc, calleeClass, calleeMethod, calleeDesc, keyArgumentIndex, key` | 指定调用的键参数等于字面字符串，且该调用结果流入目标字段 |
| `parameter-field, targetClass, fieldName, fieldDesc, scopeClass, scopeMethod, scopeDesc, argumentIndex` | 指定方法参数的值流入目标字段 |
| `return-field, targetClass, fieldName, fieldDesc, scopeClass, scopeMethod, scopeDesc` | 所有可达返回值均来自同一字段或字面常量哨兵，且至少有一次字段返回 |
| `argument-field, targetClass, fieldName, fieldDesc, scopeClass, scopeMethod, scopeDesc, calleeClass, calleeMethod, calleeDesc, invocationKind, argumentIndex` | 每个可达的匹配调用，其指定实参均来自同一字段或字面哨兵，至少一次来自字段 |
| `return-product-field, targetClass, fieldName, F, scopeClass, scopeMethod, scopeDesc, factorClass, factorField, F` | 所有可达返回均为单层 `FMUL` 或字面哨兵；乘法的一侧为已确认倍率字段，另一侧为同一目标字段 |

类名使用完整语义内名，描述符沿用 `Lgame;`／`Lrudp;` 归一化。参数编号从 0 开始，不包含接收者；`long`／`double` 的 JVM 双槽由分析器处理。类与普通方法名必须存在于已确认的命名表，不能凭原始标识恰好可读而命中。仅 `calleeMethod` 支持显式 `*`，表示在指定语义类内按签名选择唯一方法；多个候选立即失败，不按次序挑选。

`argument-field` 的 `invocationKind` 必须为 `virtual`、`static` 或 `interface`，与实际 opcode 精确一致。内部 callee 仍需语义种子；外部接口必须显式写为 `external:java/io/DataOutputStream` 这样的内名，同时精确匹配原始方法名和描述符，禁止 `*`、游戏/RUDP 内名与归一化占位类型。缺少内部种子时不会转为外部匹配。当前只接受调用指令上相同的 owner，不搜索方法继承或动态分派目标。

`return-product-field` 只接受浮点字段和浮点返回值，倍率必须在本上下文文件开始前已经命名，不能由本文件前一行临时推导成种子。左右操作数可交换；重复乘同一倍率、常量倍率、加法、额外运算或未知调用均不构成证明。

ASM 分析栈、局部变量、分支、循环及异常边。复制、类型转换 `CHECKCAST` 和精确 JDK 包装类型拆箱保留来源；运算与未知调用产生新来源。两个返回关系核对每个可达出口，实参关系核对每个可达匹配调用；任一非哨兵路径来源未知，整条规则弃权。同一栈值合流为多个源指令时也弃权，包括两个字段或两个乘积。不同调用或返回指令各自具有单一来源、却指向不同目标字段时，才报歧义；另一条未知路径不会隐藏这类冲突。不可达指令不参与证明。

字段按 JVM 的本类、接口、父类顺序解析，只有真实声明属于目标类且类型相符时才接受。缺失的继承类型会使相关引用弃权。多个字段满足同一规则、多个方法满足同一选择器或已有名称冲突都会停止生成；重复证明同一名称保持幂等。

上下文规则在锚点与结构命名后、继承名称补全与绑定检查前执行。缺少语义种子或数据流条件不成立时不新增名称；`context-seeds.tsv` 中的必选锚点仍遵循原有失败契约，缺失或歧义会阻止整次生成。当前只分析一个方法内的值流，允许显式的单层具名倍率乘法，不进行任意跨过程传播、算术等价推导或动态字符串求值。

## 生成与验证

使用 JDK 25、Gradle 9.2.1，输入原版 JAR 的路径可自行指定。

```shell
gradle run --args="rules/desktop.tsv build/mappings 1.14=/games/1.14/game-lib.jar 1.15=/games/1.15/game-lib.jar"
gradle verifyMappings -Pgame114=/games/1.14/game-lib.jar -Pgame115=/games/1.15/game-lib.jar
gradle run --args="rules/desktop.tsv build/mappings 1.13.3=/games/1.13.3/game-lib.jar"
gradle verifyMappings -Pgame114=/games/1.14/game-lib.jar -Pgame115=/games/1.15/game-lib.jar -Pgame113=/games/1.13.3/game-lib.jar
```

上面的普通试用将结果写到 `build/mappings/`；`verifyMappings` 仍核对仓库提交的 `mappings/`。维护者确认需要更新提交产物时，再把生成命令的输出参数改为 `mappings`，检查 Tiny 与证据差异并重新验证。

修改已确认的参考名称后，用三个原版样本重编译结构规则，再重新生成映射：

```shell
gradle run --args="--compile-structures rules/structures.tsv /games/1.15/game-lib.jar rules/names/1.15.tiny /games/1.14/game-lib.jar rules/names/1.14.tiny /games/1.13.3/game-lib.jar rules/names/1.13.3.tiny"
```

`rules/names/` 用于编写规则，不是运行时的映射来源。提交的 `structures.tsv` 可由上述命令复现。

Android 使用完整转换样本校准独立种子。`--compile-seeded-structures` 仅为 Tiny 中显式列出的已确认声明编写规则，避免把样本里保留的其他名称一并纳入：

```shell
gradle run --args="--compile-seeded-structures rules/android-structures.tsv android-1.15.jar rules/names/android-1.15.tiny"
```

APK 先使用 dex2jar 2.4 转为 JVM JAR，生成器不直接读取 DEX。以下假定 dex-tools 已解压到本地；输入与产物路径可自行替换。

```shell
java -cp "dex-tools-v2.4/lib/*" com.googlecode.dex2jar.tools.Dex2jarCmd -o android-1.15.jar RustedWarfare-1.15.apk
gradle run --args="rules/android.tsv build/android-mappings android-1.15=android-1.15.jar"
```

`run` 只生成映射；`verifyMappings` 验证传入的桌面样本与桌面提交产物，不验证上面生成的 Android 映射。Tiny Remapper 和 `RudpSmoke` 也是下面单独执行的验证入口，不会因运行生成器而自动执行。

`game113` 是可选输入，提供时验证对应提交产物及三样本结构规则重编译。验证包含规则 include、单输入、缺失/歧义/重复命名、签名合法性、失败时保留输出、RUDP 类型与参数来源损坏、桌面产物复现、稀疏第三版本、重写传播、内部类迁移、成员引用改变和覆盖分母检查。每个桌面样本还会全部更换内部标识并重排声明，比较恢复名称及上下文证据；随后在真实聊天解析方法中插入无关指令、迁移局部槽，与关闭上下文规则的结果对照。三项可读率门禁直接比较声明数量，要求各自至少 90%，不使用四舍五入后的百分比判定。

`gradle verifyContexts` 可独立运行合成字节码验证，不需要游戏 JAR。它关闭结构规则，检查局部槽、宽参数、继承、错误键位置、错误调用、丢弃返回值、运算、未知来源、循环与异常合流、多出口、缺失种子、歧义及失败保留输出。真实扰动样本在 1.15／1.14／1.13.3 中分别恢复 6／5／4 个消息字段，关闭上下文规则时这组字段恢复数均为零。旧版 `debugMessage` 的普通读取器依赖结构种子，扰动后允许弃权。

新增关系的合成验证还检查宽值之间的实参索引、调用种类、错误外部接口、具名倍率缺失、乘数交换、多字段歧义，以及同一写入接口同时出现明确字段与未知来源时整条弃权。两个字段在调用前合流、两个乘积在返回前合流、乘法操作数合流时，也检查名称与证明均不产生。真实 1.14 关系测试仅投影已确认的类、作用域方法与倍率种子，不包含三个目标字段；分别为原版、局部槽迁移、未知来源变体重建这些种子。前两组各恢复两个编号与移动速度共三个字段；后者保留原有编号写入，额外加入未知算术实参，并将速度 `FMUL` 改为 `FADD`，三个名称和证明均不产生，种子仍全部存在。这是关系层验证，不代表默认结构种子能抗任意方法体扰动；默认规则另由三版原版复现与全标识重命名、证据非空检查验证。

TSV 首行记录输入 JAR 的 `sha256` 和类内容的 `classesSha256`；后者不受 ZIP 时间戳影响。

使用 Tiny Remapper 0.14.1 在本地生成供阅读和编译参考的命名 JAR。部分类移到语义包名后涉及包级或 protected 访问，须使用访问检查及修复参数。原版启动器和运行时 hook 仍使用原版名字。

```shell
java -jar tiny-remapper-0.14.1-fat.jar /games/1.15/game-lib.jar game-1.15-named.jar build/mappings/1.15.tiny official named --checkPackageAccess --fixPackageAccess
javap -p -classpath game-1.15-named.jar com.corrodinggames.rts.gameFramework.GameTiming
java src/verification/java/RudpSmoke.java game-1.15-named.jar
```

Android 重建后使用显式字段模式。此模式检查被优化删除的访问器确实不存在，并通过已命名字段执行对应协议断言；不会因漏命名而自动跳过检查。

```shell
java src/verification/java/RudpSmoke.java android-1.15-named.jar --android-fields
java src/verification/java/RudpRuntimeSmoke.java android-1.15-named.jar
java src/verification/java/AndroidTagsSmoke.java android-1.15-named.jar
java src/verification/java/AndroidCollectionsSmoke.java android-1.15-named.jar
java src/verification/java/AndroidArchiveSmoke.java android-1.15-named.jar
java src/verification/java/AndroidEnumsSmoke.java android-1.15-named.jar
java src/verification/java/AndroidImagesSmoke.java android-1.15-named.jar
java src/verification/java/AndroidActionsSmoke.java android-1.15-named.jar
java src/verification/java/AndroidFileNamesSmoke.java android-1.15-named.jar
java src/verification/java/AndroidCanvasGLSmoke.java android-1.15-named.jar
java src/verification/java/AndroidPathSmoke.java android-1.15-named.jar
java src/verification/java/AndroidUnitDataSmoke.java android-1.15-named.jar
java src/verification/java/AndroidTriggersSmoke.java android-1.15-named.jar
java src/verification/java/AndroidRunnableQueueSmoke.java android-1.15-named.jar
java src/verification/java/AndroidKeyFramesSmoke.java android-1.15-named.jar
java src/verification/java/AndroidResourceAmountsSmoke.java android-1.15-named.jar
java src/verification/java/AndroidLobbyOptionsSmoke.java android-1.15-named.jar /path/to/android-sdk/platforms/android-35/android.jar
java src/verification/java/AndroidStringUtilsSmoke.java android-1.15-named.jar
java src/verification/java/AndroidReplaySmoke.java android-1.15-named.jar
```

`RudpRuntimeSmoke` 验证 Timer 的调度状态、守护线程回调与终止，以及输入/输出流的缓存和失败路径；仅打开并关闭本地未连接 UDP socket。`AndroidCollectionsSmoke` 验证列表扩容与迭代器修改、延迟操作回收、队列环绕、字节切片与缓冲区复用、对象池容量和历史查询边界。`AndroidArchiveSmoke` 检查 rwmod 路径边界、归档内分隔符、实际 ZIP 字符集读取和缺失归档失败，并清理自己创建的临时文件。Android 规则复现和全标识改名检查入口为 `VerifyAndroidKt`，先运行 `gradle verificationClasses installDist`，再执行（Windows classpath 分隔符为 `;`，其他平台改为 `:`）：

```shell
java -cp "build/classes/kotlin/verification;build/install/Devil/lib/*" kim.der.relaycn.devil.verification.VerifyAndroidKt android-1.15.jar build/tmp/verifyAndroid
```

此前批次执行了三版桌面完整回归。对象与回放批次执行 Android 独立检查、四版协议 smoke 和逆映射；1,637 个 Android 类全部改名并重排后恢复 2,033 个具名声明，四版合计 44,377 个方法体逆映射差异为零。另实际调用具名网络流验证可空字符串与整数、长度前缀字节数组、嵌套 GZIP 块、包类型及发送延迟；Timer、缓存流与标签行为测试也通过。

航点、统计与集合批次通过 `verificationClasses`、Android 独立规则与提交产物复现、歧义及证据损坏门禁；1,637 个类全部更换标识并重排后恢复 2,246 个名称。Android Tiny Remapper、七种 RUDP 段的显式字段模式协议测试和 11,738 个方法体逆映射比较通过，方法体差异为零；集合与统计历史、标签、Timer 和缓存流行为测试均通过。

文件、资源与文本批次使用重新转换的原 APK 输入，2,349 条规则及提交产物复现；1,637 类全部更换标识并重排后恢复 2,359 个名称，结构歧义及 RUDP 证据损坏门禁通过。Tiny Remapper、协议测试和 11,738 方法体逆映射通过，差异为零；新增 ZIP 读取测试及集合、标签、Timer 和缓存流回归通过。本批未修改桌面规则及产物，也未重跑三版桌面完整回归。

SAF 文件访问、资源预测与文件后端批次相对 `e5a324c` 新增 269 个映射声明（15 类、198 方法、56 字段），独立结构规则增至 2,563 条；1,637 类全部更换标识并重排后恢复 2,628 个结构名称，产物重生成一致，结构歧义及 RUDP 证据损坏门禁通过。Android Tiny Remapper、七种 RUDP 段显式字段模式测试及 11,738 方法体逆映射通过，差异为零；ZIP、集合、标签、Timer 和流 smoke 均以本批命名 JAR 重新运行通过。本批新增名称由原 APK 的完整 ASM、`javap` 及真实消费链核对；未逐项穷尽剩余声明，也未重跑桌面三版完整回归。

枚举批次通过 `verificationClasses`、Android 独立规则及四项产物复现、结构歧义和 RUDP 证据损坏检查。1,637 个类全部更换标识并重排后恢复 3,964 个名称。Tiny Remapper 重建成功，11,738 个方法体逆映射差异为零。当时的六个 smoke 入口在该批具名 JAR 上通过。新增的 `AndroidEnumsSmoke` 核验 11 个地图标记的本地化键、触发器解析及拒绝内部名、地图来源顺序、地形图块、效果优先级、采集器实现类和基础及升级价格。本批未重跑桌面三版完整回归。

图像与绘制批次通过离线编译、`verifyContexts`、Android 规则与产物复现、结构歧义和 RUDP 证据损坏检查。1,637 个类全部更换标识并重排后恢复 4,953 个名称。Tiny Remapper 重建后，11,738 个方法体逆映射差异为零，七个 smoke 入口均通过。`AndroidImagesSmoke` 在旧映射下因缺少 `BitmapOrTexture` 失败，在新映射下验证了奇数尺寸的中心点、像素行跨度、像素释放、三种缓存隔离、延迟着色的尺寸和名称。测试仅使用 JVM 内存中的图像数据，未加载实际游戏资源或调用设备绘图接口。本批未重跑桌面三版完整回归。

单位动作与建造队列批次通过离线编译、`verifyContexts`、Android 规则和产物复现、歧义与证据损坏检查。1,637 类改名重排后恢复 6,065 个名称。Tiny Remapper 重建后，11,738 个方法体逆映射差异为零，八个 smoke 入口均通过。`AndroidActionsSmoke` 在旧 JAR 中因缺少 `Action` 失败，在新 JAR 上验证了聊天和地图标记的标题、说明、类型、显示类别，以及动作编号复用、更新、空值与哨兵判断。建造队列使用字节码和调用关系核验，未在游戏内运行。本批未重跑三版桌面完整回归。

界面、触控与 EGL 批次通过离线编译、`verifyContexts`、Android 规则与产物复现、歧义和证据损坏检查。1,637 类改名重排后恢复 6,943 个名称。Tiny Remapper 重建后，11,738 个方法体逆映射差异为零，九个 smoke 入口均通过。`AndroidFileNamesSmoke` 在旧 JAR 上因缺少 `SaveNameComparator` 失败。新 JAR 的存档、回放比较器均通过五种日期格式、相同时间、日期倒序、无日期优先和字典序检查，另在中文环境和上海时区复测通过。本批未执行 Android 设备界面操作或桌面三版完整回归。

CanvasGL 批次通过离线编译、`verifyContexts`、独立规则及产物复现、歧义和证据损坏检查。1,637 类改名重排后恢复 7,450 个名称，11,738 个方法体逆映射差异为零，十个 smoke 入口均通过。`AndroidCanvasGLSmoke` 在旧 JAR 上因缺少 `RawTexture` 失败。在新 JAR 上核对了 5×13 图像分配为 8×16、零宽与整幂边界、字形顶点浮点位模式，以及缓冲区复用时缩短和清空后的游标与顶点数。测试不创建 GLES 上下文，本批未重跑桌面三版完整回归。

单位、输入与寻路批次复现 Android 独立规则与四项产物。1,637 类改名重排后恢复 8,843 个名称，11,738 个方法体逆映射差异为零。旧命名 JAR 缺少 `PathOpenList` 和 `DynamicMetadata.shared`。在新 JAR 上，`AndroidPathSmoke` 直接填充原版队列分组，检查最低分、同分节点、重置回收与非方形流场的独立单元格。`AndroidUnitDataSmoke` 核对注册表、同步范围和副本修改不影响模板。完整寻路、单位移动和设备按键未在游戏内运行。

地图和引擎批次通过三版桌面 `verifyMappings`、`verifyContexts`、Android 独立规则与四项产物复现。1,637 类改名重排后恢复 9,978 个名称，11,738 个方法体逆映射差异为零，13 个 smoke 入口均通过。`AndroidTriggersSmoke` 在旧命名 JAR 上因缺少 `MapTrigger` 失败，在新 JAR 上验证空组、任一激活、全部激活和取消激活。测试直接构造关联组，未在设备中加载地图或播放音效。

运行期与自定义单位批次通过三版桌面 `verifyMappings`、`verifyContexts` 及 Android 规则与产物复现。1,637 类改名重排后恢复 13,618 个名称，11,738 个方法体逆映射差异为零。14 个 smoke 入口均通过。`AndroidRunnableQueueSmoke` 在旧 JAR 中因缺少 `RunnableQueue` 失败，在新 JAR 上验证重复执行、清空、空队列调用和重新添加任务。

界面绘制与动画关键帧批次通过三版桌面 `verifyMappings`、`verifyContexts` 和 Android 独立规则与产物复现。Android 的 1,637 类改名重排后恢复 14,612 个名称。四版均通过 Tiny Remapper 和 RUDP 验证，桌面 32,639 个、Android 11,738 个方法体逆映射差异均为零。Android 的 15 个 smoke 入口全部通过。`AndroidKeyFramesSmoke` 在旧 JAR 上缺少 `sampleValue`，在新 JAR 上验证逆序插入、自动补零帧、插值系数与区间边界。另用本地 `Point`、`Paint`、`Rect` 替身调用原版小地图方法，核对非方形地图、偏移、边缘与越界返回值，未在设备上验证实际绘制。

资源运算和界面指令批次通过三版桌面 `verifyMappings`、`verifyContexts`、Android 独立规则与产物复现。Android 的 1,637 类改名重排后恢复 14,833 个名称。Tiny Remapper 重建后，11,738 个方法体逆映射差异为零，16 个 smoke 入口均通过。`AndroidResourceAmountsSmoke` 在旧 JAR 上因缺少 `scaledCopy` 失败，在新 JAR 上用单个空键隔离 Android 内置资源初始化，验证副本独立性、闭区间、负余额及锁定写入。另在本地以 `Color.argb` 替身完成价格类初始化，核对全部 32 个位号、掩码与余额读取，并通过基类方法调用核对五个炮塔配置的升级等级。

多人大厅与 RUDP 批次通过 Android 独立规则编译与产物复现，1,637 类改名重排后恢复 15,140 个名称。Tiny Remapper 重建后，11,738 个方法体逆映射差异为零，17 个 smoke 入口均通过。`AndroidLobbyOptionsSmoke` 在旧命名 JAR 上缺少 `getFogModeName`，在新 JAR 上验证选项和边界值。第二个参数为 Android SDK 的平台 JAR，用于 JVM 校验时解析通知等类型。测试只调用本地选项方法，未连接游戏服务器。

文件、字符串与队伍批次通过 `verifyContexts`、Android 独立规则及产物复现。1,637 类改名重排后恢复 15,225 个名称。Tiny Remapper 重建后，11,738 个方法体逆映射差异为零，18 个 smoke 入口均通过。`AndroidStringUtilsSmoke` 在旧命名 JAR 上缺少 `splitOutsideBrackets`，在新 JAR 上核对嵌套括号、引号、比较符、目录项转义与空项。另在 JVM 上用 SDK 35 解析类型，以本地 `PointF`、`Rect` 和 `Log.d` 替身验证了数学与触摸边界、按键查表，并检查了地图类型、地形掩码和双后端分派。未运行缓存删除或实际文件改名。

弹体字段纠正后，按原始类、字段和描述符比对，每版种子与生成映射仅上述两处名称变化。三版桌面 `verifyMappings`、`verifyContexts` 和 Android 独立规则复现通过。四版经 Tiny Remapper 重建并用 `javap` 确认字段名及类型，44,377 个方法体逆映射差异为零。四版 RUDP 检查与 Android 的 18 个 smoke 入口均通过。

回放、联机帧和弹体批次通过 `verifyContexts` 和 Android 独立规则及产物复现。1,637 类改名重排后恢复 15,357 个名称，11,738 个方法体逆映射差异为零，19 个 smoke 入口通过。旧 JAR 缺少 `stopUnlessAutoSaveDone` 和 `sanitizeNetworkText`。新 JAR 的 `AndroidReplaySmoke` 核对录制、播放、自动保存保护与重复停止，`AndroidLobbyOptionsSmoke` 增加空值、换行、控制字符与先截断再过滤的检查。另在 JVM 上以本地 `Color.argb` 替身初始化弹体模板，验证无修正、空列表、倍率累乘及负值共八例。未读写回放文件或连接游戏服务器。

单位指令与动作批次通过 `verifyContexts`、三版桌面 `verifyMappings` 和 Android 独立规则及产物复现。Android 1,637 类改名重排后恢复 15,622 个名称，19 个 smoke 入口通过。旧命名 JAR 缺少 `showInfoOnClick` 与 `setFilterBitmap`。新 JAR 上验证了聊天、单位信息和巡逻动作的四组布尔分派，以及图像过滤从关闭到开启再关闭的状态变化。四版 Tiny Remapper 和 RUDP 检查均通过，44,377 个方法体逆映射差异为零。未在游戏内执行编队、建造与卸载操作。

文件读取器失效批次相对 `894a789` 新增 4 个 Android 方法，独立结构规则增至 14,745 条。`FileReaderManager.invalidateMountFileReader` 在 `ModEngine.reloadModDataInternal(ZZ)V` 重载模组数据前被调用，检查 `mountFileReader` 非空后调用 `FileReader.invalidate`。随后补入 `NetworkEngine.getOwnClientIdHashed`、`getLocalIpAddressList` 和 `getBroadcastAddress` 三个方法，方法覆盖更新为 9,264 / 9,355（99.03%）。Android 1,637 类全标识改名重排后恢复 15,626 个名称；产物重生成、Tiny Remapper、RUDP 检查、19 个 Android smoke 入口和 11,738 个方法体逆映射均通过，方法体差异为零。剩余 Android 声明仍未逐项穷尽，SAF 真机 I/O 和完整游戏运行未执行。

本批相对 `76a4230`补入 4 个 Android 1.15 方法映射，分别是 `GameSaver.getFileInFolder(String,String)`、`NetworkEngine.generateNewServerId()`、`CustomResource.getOrCreateByName(String,boolean)` 和 `MasterServerConnector.requestFromMasterServers(List)`。前者固定调用三参数 `FileLoader.getRWFile` 的 `true` 分支，因此沿用桌面包装层的 `getFileInFolder` 语义。其余三项分别由原始 ASM 的 UUID 持久化、按名称创建资源和单参数主服务器请求转发确认。方法覆盖更新为 9,268 / 9,355（99.07%），四项均保留精确签名与结构哈希。 独立结构规则增至 14,749 条，`VerifyAndroidKt` 逐字复现结构规则及四项产物，并在 1,637 类全部改名重排后恢复 15,630 个名称。Tiny Remapper、19 个 smoke 入口和 11,738 个方法体逆映射检查通过，差异为零。新增请求重载使方法证据 TSV 的两个 `requestFromMasterServers` 条目均带签名，Tiny 中既有方法名保持不变。四个新增方法的语义依据为原始字节码，未逐项执行服务器请求、设置持久化、资源初始化和存档路径 I/O，未重跑桌面三版回归。

配置、资源显示与初始化批次相对 `09598a8` 新增 12 个方法和 1 个字段，保留所有既有 Tiny 名称。配置键与赋值证明两种移动组件、放置规则、方向动画和动态价格的解析职责，位运算证明 `containsAllBits` 与 `containsAnyBits`，非静态表达式分支证明 `hasDynamicValues`。资源金额的前后缀拼接、金币前缀覆写、初始化入口及聊天限流调用补足其余名称。聊天计数按一分钟内消息累加，并对多行消息加权，跳过 `-i ` 与 `-qc ` 前缀。Android 独立结构规则增至 14,762 条，四项产物逐字复现，1,637 类全标识改名重排后恢复 15,643 个名称。`verificationClasses`、`verifyContexts`、Tiny Remapper、19 个 smoke 入口及 11,738 方法体逆映射检查通过，差异为零。资源 smoke 在旧 JAR 上缺少新增位方法，在新 JAR 上验证空掩码和全部 32 位的包含、排除与符号位。其余新增方法依赖原字节码和调用方证据，未逐项运行配置加载、语言初始化和资源显示，未重跑桌面三版完整回归。

平台 API 与调用链批次相对 `de020ba` 新增 9 个方法。网络方法包括当前服务器编号、网卡标识摘要、本地 IP 列表和未注册连接的包过滤，其余包括应用签名摘要、排队单位标签统计、最高难度判断、动画事件触发和统计曲线画笔选择。所有名称由原版完整指令、调用方和桌面同语义名称交叉核对，既有 Tiny 名称保持不变。Android 方法覆盖为 9,289 / 9,355（99.29%），14,771 条独立结构规则与四项产物复现通过，1,637 类全标识扰动后恢复 15,652 个名称。Tiny Remapper、19 个 smoke 入口和 11,738 个方法体逆映射通过，差异为零。本批新增九项仅执行静态语义和映射回归核验，未运行真实网卡查询、签名读取、游戏联机及绘制。剩余统计会将 `AI`、`id` 和含 `Pending` 的合法名称计入，不应据此重复改名。

连接限制与调试命令批次相对 `350c3a3` 新增 3 类、3 方法和 24 字段。原始错误日志和递增分支确认缺失单位数、校验不符单位数，以及连接限制的一分钟窗口、IP 记录、允许次数和日志抑制标记。调试端口的 Socket 读写、帧队列注册和命令返回值证明三个调试类及成员职责。14,801 条 Android 规则与四项产物复现通过，1,637 类扰动后恢复 15,682 个名称。`verificationClasses`、`verifyContexts`、Tiny Remapper、19 个 smoke 及 11,738 个方法体逆映射检查通过，差异为零。

大厅 smoke 在旧 JAR 上缺少 `DebugServer`，新 JAR 上核对 `ping`、脚本占位返回和未知命令。连接检查覆盖禁用限流放行、31 和 301 次尝试拒绝、同 IP 已有 20 个连接时放行及 21 个时拒绝，并断言 `acceptedCount` 只在允许分支递增。300 次是额外日志判断的边界，测试不将它视为独立拒绝阈值。

测试预置当前窗口和日志标记以避开 Android 日志 API，使用 `Unsafe.allocateInstance` 构造连接队列所需的最少状态，绕过依赖 `PointF` 的构造过程。没有启动端口或连接游戏服务器，未验证日志输出、连接生命周期、完整限流窗口及全部阈值。本批未重跑桌面三版完整回归或真机游戏。

此前配置测试在构造 `UnitConfig` 时因缺少 `android.graphics.PointF` 失败，资源测试在内置资源初始化触发语言环境解析时因缺少 `android.content.Context` 失败，均未计为通过。这些名称由静态数据流、原始 ASM/`javap` 取证和映射回归核验。SAF 的真实设备 I/O、完整文件后端、Canvas、音频和 GLES 未在 Android 设备运行。独立审查只覆盖定向抽查，完整游戏与所有新增名称的逐项运行验收未执行。

上面的重建命令读取普通试用的 `build/mappings/1.15.tiny`。维护者若已更新提交产物，需将该参数改为本次更新的 `mappings/<版本>.tiny`，并使用匹配版本的原版 JAR；不要误读先前的试用结果。

更新桌面映射后，对每个待支持的输入重新执行 Tiny Remapper 和 `RudpSmoke`。后者检查七种段的解析/序列化往返、类型分派、头字段与访问器、ACK 哨兵及更新、短包失败、仅在本地保存的重传计数、DAT 切片复制和 EAK 无符号序号。Profile 的 11 个字段、九个 getter 和 SYN 参数通过独立的预期字节布局核验，并检查非法协议版本失败。测试不启动游戏或网络连接，不代表完整游戏运行兼容性。

协议补全批次的三个桌面样本均通过完整回归、Tiny Remapper 和上述扩展协议检查。逆映射分别比较 13,012／10,343／9,284 个方法体，共 32,639 个，差异为零。原版 Android 单独通过产物重生成、Tiny Remapper、显式字段模式的扩展协议检查，以及 11,738 个方法体的逆映射比较，差异为零。四版均检查默认 Profile、SYN 版本与选项字节分离；默认协议参数按本版本无参构造核对。Android 另行通过段类型歧义、Profile 参数错位、SYN 版本位移损坏时停止生成且保留旧输出的检查。均未验证游戏内反射字符串、游戏资源或完整游戏启动。

协议与状态批次的三个原版样本均通过 `verifyContexts`／`verifyMappings`、Tiny Remapper 和扩展后的 `RudpSmoke`，37,217 条结构规则可由三样本重编译复现，127 个新增成员没有候选外传播或既有名称回退。命名 JAR 还原名称后，比较全部游戏及 RUDP 声明的继承关系、字段、方法指令、操作数和异常处理表：1.15 检查 12,872 个方法体，1.14 检查 10,208 个，1.13.3 检查 9,149 个，共 32,229 个，差异均为零。此检查不覆盖反射字符串、游戏资源或完整启动流程。
