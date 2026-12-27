# Devil

**为《铁锈战争》的桌面与 Android 字节码建立可复核的语义名称。**

不同版本中的混淆类名、方法名和字段名会变化。Devil 从字符串锚点、方法签名、继承关系和上下文数据流中确认职责，把规则匹配结果写成 Tiny v2 映射，并保留原始签名与证据，便于阅读、对照和重建命名 JAR。

[映射规则与验证](docs/mappings.md) · [发布规范](docs/releases.md) · [Java-Doc](docs/java-doc.md) · [CC0 许可证](LICENSE.md)

![Devil 跨版本映射流程：原版字节码经规则核对生成 Tiny 与证据，再重建核验](docs/images/mapping-pipeline.svg)

*映射生成与命名 JAR 重建原理图。*

## 版本与支持状态

当前 LTS 主线为《铁锈战争》1.15 正式版。下表列出已验证的游戏样本和对应的 Devil 发布情况。

| 游戏版本 | 样本平台 | 状态 | Devil 最新发布 |
| --- | --- | --- | --- |
| 1.15 | 桌面、Android | LTS | [1.15-0.0.1+31fa043](https://github.com/RELAY-CN/Devil/releases/tag/1.15-0.0.1%2B31fa043) |
| 1.14 | 桌面 | 历史映射样本 | 映射随 LTS 版提供 |
| 1.13.3 | 桌面 | 历史映射样本 | 映射随 LTS 版提供 |

## 从证据到映射

| 环节 | 输入与结果 |
| --- | --- |
| 准备版本 | 使用自行准备的原版 JAR；Android APK 先转换为 JVM JAR |
| 确认职责 | 按规则唯一定位类与成员，跟踪调用结果、实参、参数与返回值的字段来源 |
| 生成产物 | Tiny 使用 `official` → `named`；TSV 保留原始签名、匹配证据与输入摘要 |
| 独立核验 | `verifyMappings` 检查桌面规则与提交产物；Tiny Remapper 重建命名 JAR，RUDP smoke test 另行运行 |

跨输入的字节码指纹用于提出候选，不直接作为语义名称写入 Tiny。必选锚点缺失、候选歧义或命名冲突会使生成失败。结构与上下文条件不成立时保留原名；上下文规则只接受唯一、可解释的值来源。

桌面 1.13.3、1.14、1.15 的类、方法、字段可读率均超过 93%。Android 1.15 使用独立规则，游戏类、方法、字段可读率分别为 98.07%、99.70%、95.61%。近期补充了单位指令、编队、动作提示、主服务器请求、服务器标识、资源创建和存档路径相关名称。四版调用方需将 `Projectile.reloadTime` 和 `Projectile.onlyHitTags` 分别改为 `directDamage` 和 `tags`。可读率包含原本保留的名称。各批次证据、输入核验和剩余缺口见[映射规则与验证](docs/mappings.md#覆盖范围)。

映射仍在持续补充。**覆盖范围应以对应输入和规则实际生成的产物为准**；候选数量、已命名数量和完整游戏兼容性是不同指标。

## 快速开始

在项目根目录使用 JDK 25 与 Gradle 9.2.1。以下游戏路径是占位示例，请替换为自己的原版文件；输出使用 `build/`，便于先查看结果。

```sh
gradle run --args="rules/desktop.tsv build/mappings 1.14=/games/1.14/game-lib.jar 1.15=/games/1.15/game-lib.jar"
```

输出目录包含按版本命名的 `.tiny`、方法证据 `.tsv`、可读率 `.coverage.tsv` 与上下文证据 `.context.tsv`。输入 JAR 摘要与类内容摘要用于确认本次结果对应的输入，不用于挑选整包映射。

```sh
gradle verifyMappings -Pgame114=/games/1.14/game-lib.jar -Pgame115=/games/1.15/game-lib.jar
```

`run` 负责生成映射；`verifyMappings` 使用桌面样本检查规则与提交产物，可选的 `-Pgame113` 增加旧版本样本。Tiny Remapper 重建和 RUDP smoke test 是分别执行的步骤，不由上述命令自动串联。APK 转换、规则格式及各入口命令见[映射教程](docs/mappings.md)。

## 阅读与扩展

- 源码入口：[`Mappings.kt`](src/main/kotlin/kim/der/relaycn/devil/Mappings.kt) 解析命令并生成产物；[`Rules.kt`](src/main/kotlin/kim/der/relaycn/devil/Rules.kt) 加载与应用规则。验证任务在 [`build.gradle`](build.gradle) 声明，`gradle verifyContexts` 无需游戏 JAR 即可验证上下文规则。
- [`rules/`](rules/)：桌面、Android 和 RUDP 的规则入口。新增名称时，同时保留能够复核的行为依据。
- [`mappings/`](mappings/)：按版本保存的映射与证据。生成结果需要结合对应输入复现。
- [映射规则与验证](docs/mappings.md)：规则约束、失败行为和重建命令。
- [生成 Java-Doc](docs/java-doc.md)：本地 API 文档入口。

## 许可证

Devil Project 由 RELAY-CN Team 维护，许可文本见 [CC0 1.0 Universal](LICENSE.md)。游戏程序和素材的权利归其各自权利人。

感谢 [Anvil](https://github.com/RWPP-Team/Anvil)、[Tape](https://github.com/TapeRTS/Tape)、[RWPP](https://github.com/RWPP-Team/RWPP) 和 [RUDP](https://github.com/GermanCoding/RUDP) 项目。
