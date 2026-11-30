<div align="center">
<h1>Devil Project</h1>

----
Devil is a set of open, unencumbered Rusted Warfare mappings, free for everyone to use under the Creative Commons Zero license. The intention is to let 
everyone mod Rusted Warfare freely and openly, while also being able to innovate and process the mappings as they see fit.

To see the current version being targeted, check the branch name!

_**QuickLinkX Team, For non-commercial use/study only**_
</div>

## Desktop mappings

桌面 1.14 和 1.15 的命名依据来自各自的游戏字节码。先按职责确认类，再在该类内确认方法，最后沿读写、调用参数和 JVM 槽位确认变量。类用 PascalCase，方法用动词开头的 lowerCamelCase，变量用表示用途的 lowerCamelCase。带单位的值保留 `Nanos` 或 `Millis` 后缀。

| 类名 | 在两个版本中可复核的行为 |
| --- | --- |
| `DesktopLauncher` | JVM 入口传入参数数组。`startDesktop` 解析参数、创建 Slick 容器并启动线程。`readConsoleCommands` 读取标准输入，在异常分支递增 `stdinErrorCount` |
| `SlickRenderer` | 设置 Slick 绘制模式、装载字体字形。`getOrCreateFont` 先遍历 `fontCache`，命中时直接返回，未命中时创建字体并加入同一集合。该字段在 1.14 中为 `n`，在 1.15 中为 `u` |
| `FontKey` | 原版 `toString` 输出字号、粗体和回退标志。字号传给 `Font.deriveFont`，两个布尔值分别控制粗体和回退字体文件，装载结果写回 `font` |
| `GameTiming` | 1.14 中为 `gameFramework.bj`，1.15 中为 `gameFramework.br`。`nowNanos` 返回 `System.nanoTime()`。`millisBetween` 将结束值减去起始值，再除以一百万 |

`mappings/<版本>.tiny` 是 Tiny v2 格式，包含 4 个已核对的类、7 个方法、6 个字段和 5 个参数。普通局部变量缺乏作用域证据时保留原状。`mappings/<版本>.tsv` 同时列出 `fingerprint` 候选，供后续对读。同一指纹需在至少两个版本中分别唯一；加入缺少该指纹的版本会保留已有的跨版本对应。指纹候选只进入 TSV。类或具名方法匹配不唯一时，生成器报告规则名并停止。

使用 JDK 25、Gradle 9.2.1，输入原版 JAR 的路径可自行指定。

```shell
gradle run --args="rules/desktop.tsv mappings 1.14=/games/1.14/game-lib.jar 1.15=/games/1.15/game-lib.jar"
gradle verifyMappings -Pgame114=/games/1.14/game-lib.jar -Pgame115=/games/1.15/game-lib.jar
```

使用 Tiny Remapper 0.14.1 在本地生成供阅读和编译参考的命名 JAR。命名来自本仓库的 Tiny 文件。原版启动器和运行时 hook 仍使用原版名字。

```shell
java -jar tiny-remapper-0.14.1-fat.jar /games/1.15/game-lib.jar game-1.15-named.jar mappings/1.15.tiny official named
javap -p -classpath game-1.15-named.jar com.corrodinggames.rts.gameFramework.GameTiming
```

两个输入 JAR 的 SHA-256 记录在各自 TSV 首行。1.14 取自 Tape 的固定修订，1.15 取自桌面发行包。Tiny Remapper 工具 JAR 的 SHA-256 为 `3d54d68fc747e0799f1080833aad2196fae8007ee9d588e5663dbc1258ff544b`。[1.14 输入](https://github.com/TapeRTS/Tape/blob/06364e57848caeb7122b7923d9040976e1932959/1.14/game-lib.jar) · [Tiny Remapper 工具](https://maven.fabricmc.net/net/fabricmc/tiny-remapper/0.14.1/tiny-remapper-0.14.1-fat.jar)
