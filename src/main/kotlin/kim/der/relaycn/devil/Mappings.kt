package kim.der.relaycn.devil

import org.objectweb.asm.ClassReader
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.MethodInsnNode
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.jar.JarFile

private const val GAME = "com/corrodinggames/"

private val descriptorType = Regex("Lcom/corrodinggames/[^;]+;")

private fun hash(bytes: ByteArray) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

/**
 * 读取游戏与 RUDP 类，并计算不依赖 ZIP 时间戳的内容身份。
 *
 * 仅选择 com/corrodinggames/ 和 a/a/ 下的 class，按条目名排序；函数负责关闭 JAR 和条目流。
 * 解析失败直接传播，不返回不完整类集合。
 *
 * @param jar 包含 JVM class 的 JAR，APK/DEX 须先转换
 * @return 类节点与由类路径、类内容摘要组成的 SHA-256
 * @throws java.io.IOException JAR 打开或读取失败
 */
internal fun readGameClasses(jar: Path): GameClasses = JarFile(jar.toFile()).use { input ->
    val digest = MessageDigest.getInstance("SHA-256")
    val nodes = input.entries().asSequence()
        .filter { (it.name.startsWith(GAME) || it.name.startsWith("a/a/")) && it.name.endsWith(".class") }
        .sortedBy { it.name }
        .map { entry ->
            val bytes = input.getInputStream(entry).use { it.readAllBytes() }
            // dex2jar 的 ZIP 时间戳不稳定；类路径和固定长度的类摘要共同确定内容身份。
            digest.update(entry.name.encodeToByteArray())
            digest.update(0.toByte())
            digest.update(MessageDigest.getInstance("SHA-256").digest(bytes))
            val node = ClassNode()
            ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
            node
        }.toList()
    GameClasses(nodes, HexFormat.of().formatHex(digest.digest()))
}

private fun fingerprints(classes: List<ClassNode>) = classes.flatMap { node ->
    node.methods.filter { !it.name.startsWith("<") }.map { method ->
        val literals = method.instructions.filterIsInstance<LdcInsnNode>().mapNotNull { it.cst as? String }
        // 文本和外部调用用于筛掉短 getter；不完整的操作数归一化只用于产生候选。
        val externalCall = method.instructions.filterIsInstance<MethodInsnNode>().any { !it.owner.startsWith(GAME) }
        val shape = buildString {
            append(descriptorType.replace(method.desc, "Lgame;"))
            for (insn in method.instructions) {
                if (insn.opcode < 0) continue
                append('|').append(insn.opcode)
                when (insn) {
                    is LdcInsnNode -> append(':').append(insn.cst)
                    is org.objectweb.asm.tree.IntInsnNode -> append(':').append(insn.operand)
                    is MethodInsnNode -> if (!insn.owner.startsWith(GAME)) {
                        append(':').append(insn.owner).append('.').append(insn.name).append(insn.desc)
                    }
                }
            }
        }
        val key = if (literals.any { it.length >= 8 } && externalCall) hash(shape.encodeToByteArray()) else ""
        Method(node.name, method.name, method.desc, key)
    }
}

/**
 * 生成跨版本映射，或从 JAR/Tiny 样本编译结构规则。
 *
 * 映射模式先校验所有版本及稳定名冲突，再逐个写 TSV、Tiny、coverage 和 context 文件。
 * 文件写入不是整批事务，I/O 失败时可能已写出部分产物。结构模式由首个选项选择，
 * --compile-seeded-structures 仅输出已命名声明的规则，但未命名声明仍参与歧义判断。
 *
 * @param args 映射模式为 rules.tsv、输出目录、一个或多个 version=jar；
 * 结构模式为 --compile-structures 或 --compile-seeded-structures、输出 TSV、成对的 JAR 与 Tiny 路径
 * @throws IllegalArgumentException 参数、规则或输入类集合不符合要求
 * @throws IllegalStateException 规则不能唯一匹配，或稳定名称冲突
 * @throws java.io.IOException 输入读取或产物写入失败
 */
fun main(args: Array<String>) {
    if (args.firstOrNull() in setOf("--compile-structures", "--compile-seeded-structures")) {
        require(args.size >= 4 && args.size % 2 == 0) { "Usage: Devil ${args[0]} output.tsv jar names.tiny [...]" }
        compileStructureRules(Path.of(args[1]), args.drop(2).chunked(2).map { Path.of(it[0]) to Path.of(it[1]) },
            onlyMapped = args[0] == "--compile-seeded-structures")
        return
    }
    require(args.size >= 3) { "Usage: Devil rules.tsv output-directory version=jar [...]" }
    val rules = Rules(Path.of(args[0]))
    val out = Path.of(args[1])
    val inputs = args.drop(2).associate { spec ->
        val parts = spec.split('=', limit = 2)
        require(parts.size == 2 && parts[0].matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid input: $spec" }
        parts[0] to Path.of(parts[1])
    }.toSortedMap()
    require(inputs.size == args.size - 2) { "Duplicate version" }
    val rows = inputs.keys.associateWith { mutableListOf<String>() }
    val tiny = mutableMapOf<String, String>()
    val coverage = mutableMapOf<String, String>()
    val context = mutableMapOf<String, String>()
    val classHashes = mutableMapOf<String, String>()
    val unique = inputs.mapValues { (version, jar) ->
        val (classes, classHash) = readGameClasses(jar)
        require(classes.isNotEmpty()) { "$jar: no JVM game classes; convert APK/DEX with dex2jar first" }
        classHashes[version] = classHash
        val names = rules.apply(classes, classHash)
        context[version] = (listOf("stable\towner\tfield\tdescriptor\trelation\tscopeOwner\tscopeMethod\tscopeDescriptor\tsource") +
            names.contextEvidence.sorted()).joinToString("\n", postfix = "\n")
        val namedTypes = names.classNames()
        val namedMethods = names.methods.map { entry ->
            val method = entry.method
            val owner = names.owner(entry.owner).name
            val overloaded = names.methods.count { it.owner == entry.owner && it.name == entry.name } > 1
            val namedDescriptor = Regex("L([^;]+);").replace(method.desc) {
                "L${namedTypes[it.groupValues[1]] ?: it.groupValues[1]};"
            }
            val stableOwner = if (entry.owner == owner) namedTypes.getValue(owner) else entry.owner
            val stable = stableOwner + "." + entry.name + if (overloaded) namedDescriptor else ""
            rows.getValue(version).add(listOf(stable, owner, method.name, method.desc, entry.evidence).joinToString("\t"))
            Triple(owner, method.name, method.desc)
        }.toSet()
        tiny[version] = names.tiny()
        coverage[version] = coverage(classes, names)
        fingerprints(classes).filter { it.fingerprint.isNotEmpty() }.groupBy { it.fingerprint }
            .filterValues { it.size == 1 }.mapValues { it.value.single() }
            .filterValues { Triple(it.owner, it.name, it.desc) !in namedMethods }
    }
    // 新版本缺失或重复的指纹只影响该版本，保留其他版本之间已经成立的对应关系。
    val counts = unique.values.flatMap { it.keys }.groupingBy { it }.eachCount()
    for ((version, entries) in unique) {
        for ((key, method) in entries) {
            if (counts.getValue(key) < 2) continue
            rows.getValue(version).add(listOf("method_" + key.take(24), method.owner, method.name, method.desc, "fingerprint").joinToString("\t"))
        }
    }
    for (records in rows.values) {
        check(records.map { it.substringBefore('\t') }.distinct().size == records.size) { "Stable name collision" }
    }
    Files.createDirectories(out)
    for ((version, records) in rows) {
        val body = listOf("# version=$version sha256=" + hash(Files.readAllBytes(inputs.getValue(version))) +
            " classesSha256=" + classHashes.getValue(version),
            "stable\towner\tmethod\tdescriptor\tevidence") + records.sorted()
        Files.writeString(out.resolve("$version.tsv"), body.joinToString("\n", postfix = "\n"))
        Files.writeString(out.resolve("$version.tiny"), tiny.getValue(version))
        Files.writeString(out.resolve("$version.coverage.tsv"), coverage.getValue(version))
        Files.writeString(out.resolve("$version.context.tsv"), context.getValue(version))
        val candidates = records.count { it.endsWith("\tfingerprint") }
        println("$version: ${records.size - candidates} named methods, $candidates fingerprint candidates")
    }
}
