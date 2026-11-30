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
private data class Method(val owner: String, val name: String, val desc: String, val fingerprint: String)

private fun read(jar: Path): List<ClassNode> = JarFile(jar.toFile()).use { input ->
    input.entries().asSequence().filter { it.name.startsWith(GAME) && it.name.endsWith(".class") }
        .map { entry ->
            val node = ClassNode()
            input.getInputStream(entry).use { ClassReader(it).accept(node, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES) }
            node
        }.toList()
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

fun main(args: Array<String>) {
    require(args.size >= 4) { "Usage: Devil rules.tsv output-directory version=jar version=jar [...]" }
    val rules = Files.readAllLines(Path.of(args[0])).filter { it.isNotBlank() && !it.startsWith("#") }.map {
        val parts = it.split('\t')
        require(parts.size >= 4) { "Expected owner, method and two or more anchors: $it" }
        MethodRule(parts[0], parts[1], parts.drop(2).toSet())
    }
    val out = Path.of(args[1])
    val inputs = args.drop(2).associate { spec ->
        val parts = spec.split('=', limit = 2)
        require(parts.size == 2 && parts[0].matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid input: $spec" }
        parts[0] to Path.of(parts[1])
    }.toSortedMap()
    require(inputs.size == args.size - 2) { "Duplicate version" }
    val rows = inputs.keys.associateWith { mutableListOf<String>() }
    val tiny = mutableMapOf<String, String>()
    val unique = inputs.mapValues { (version, jar) ->
        val classes = read(jar)
        val names = DesktopNames(classes, rules)
        val namedMethods = names.methods.map { (rule, method) ->
            val owner = names.owner(rule)
            val evidence = if (rule.anchors.isEmpty()) "bytecode" else "anchor"
            rows.getValue(version).add(listOf(rule.owner + "." + rule.method, owner, method.name, method.desc, evidence).joinToString("\t"))
            Triple(owner, method.name, method.desc)
        }.toSet()
        tiny[version] = names.tiny()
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
    Files.createDirectories(out)
    for ((version, records) in rows) {
        check(records.map { it.substringBefore('\t') }.distinct().size == records.size) { "Stable name collision" }
        val body = listOf("# version=$version sha256=" + hash(Files.readAllBytes(inputs.getValue(version))),
            "stable\towner\tmethod\tdescriptor\tevidence") + records.sorted()
        Files.writeString(out.resolve("$version.tsv"), body.joinToString("\n", postfix = "\n"))
        Files.writeString(out.resolve("$version.tiny"), tiny.getValue(version))
        val candidates = records.count { it.endsWith("\tfingerprint") }
        println("$version: ${records.size - candidates} reviewed methods, $candidates fingerprint candidates")
    }
}
