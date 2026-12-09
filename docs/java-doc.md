# Java-Doc

[项目概览](../README.md) · [映射与验证](mappings.md)

在仓库根目录运行 `gradle :Java-Doc:dokkaGenerateHtml`，然后用浏览器打开 `Java-Doc/pages/snapshot/index.html`。在包索引中选择 `kim.der.relaycn.devil` 查看映射工具的类型与函数。

使用项目规定的 JDK 25 和 Gradle 9.2.1。文档包含根项目的 `internal` 类型，`MappingsKt` 是命令行入口。聚合范围、可见性和输出目录由 [Java-Doc/build.gradle.kts](../Java-Doc/build.gradle.kts) 定义；正文来自源码注释，生成页面不纳入版本控制。映射生成和游戏样本验证由各自任务执行。
