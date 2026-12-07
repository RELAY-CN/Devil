# Java-Doc

Devil 的源码 API 手册，使用 Dokka 聚合根项目，并包含 `internal` 类型，便于维护映射规则、上下文分析和证据输出。

[项目概览](../README.md) · [生成说明](../docs/java-doc.md) · [映射与验证](../docs/mappings.md)

![Devil 从原版字节码生成映射和核验证据](../docs/images/mapping-pipeline.svg)

## 生成与阅读

使用项目规定的 JDK 25 和 Gradle 9.2.1，从仓库根目录执行。

```bash
gradle :Java-Doc:dokkaGenerateHtml
```

浏览器打开 `Java-Doc/pages/snapshot/index.html`，在 `kim.der.relaycn.devil` 包下查看类型和函数。`MappingsKt` 是命令行入口，规则格式和样本核验步骤见映射文档。

聚合范围、可见性和输出目录由本目录 `build.gradle.kts` 定义。生成文档读取源码注释，映射生成及游戏样本验证由各自任务执行。
