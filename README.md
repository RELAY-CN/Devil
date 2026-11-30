<div align="center">
<h1>Devil Project</h1>

----
Devil is a set of open, unencumbered Rusted Warfare mappings, free for everyone to use under the Creative Commons Zero license. The intention is to let 
everyone mod Rusted Warfare freely and openly, while also being able to innovate and process the mappings as they see fit.

To see the current version being targeted, check the branch name!

_**QuickLinkX Team, For non-commercial use/study only**_
</div>

## Desktop mappings

每条 TSV 记录包含稳定名、原类名、原方法名、JVM 描述符和匹配依据。具名规则在 `rules/desktop.tsv` 中维护，使用 `DesktopRenderer.loadFont` 这样的名称。同一条规则的字符串必须同时出现在每个输入版本的唯一方法里。未命名的方法可按指令序列、描述符、常量和外部 API 调用获得 `method_<指纹>` 名称。重复指纹不进入跨版本表。

使用 JDK 25、Gradle 9.2.1，输入原版 JAR 的路径可自行指定。

```shell
gradle run --args="rules/desktop.tsv mappings 1.14=/games/1.14/game-lib.jar 1.15=/games/1.15/game-lib.jar"
```

1.14 的比对样本来自 Tape 的固定修订，1.15 使用桌面发行包的 `game-lib.jar`。两个样本的 SHA-256 记录在各自 TSV 首行。仓库只分发映射。指纹用于定位候选方法，玩法行为或签名改变时，优先补经核实的具名规则。[1.14 样本](https://github.com/TapeRTS/Tape/blob/06364e57848caeb7122b7923d9040976e1932959/1.14/game-lib.jar)
