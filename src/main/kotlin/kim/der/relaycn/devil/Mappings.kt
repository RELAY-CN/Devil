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
private data class Method(val owner: String, val name: String, val desc: String, val literals: Set<String>, val fingerprint: String)
private data class Rule(val owner: String, val method: String, val anchors: Set<String>)

private fun read(jar: Path): List<Method> = JarFile(jar.toFile()).use { input ->
    input.entries().asSequence().filter { it.name.startsWith(GAME) && it.name.endsWith(".class") }
        .flatMap { entry ->
            val node = ClassNode()
            input.getInputStream(entry).use { ClassReader(it).accept(node, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES) }
            node.methods.asSequence().filter { !it.name.startsWith("<") }.map { method ->
                val literals = method.instructions.filterIsInstance<LdcInsnNode>().mapNotNull { it.cst as? String }.toSet()
                // 自动迁移要求有稳定文本及外部 API 调用，并保留指令序列和操作数，避免误配短 getter。
                val calls = method.instructions.filterIsInstance<MethodInsnNode>().filterNot { it.owner.startsWith(GAME) }
                val shape = buildString {
                    append(descriptorType.replace(method.desc, "Lgame;"))
                    for (insn in method.instructions) {
                        if (insn.opcode < 0) continue
                        append('|').append(insn.opcode)
                        when (insn) {
                            is LdcInsnNode -> append(':').append(insn.cst)
                            is org.objectweb.asm.tree.IntInsnNode -> append(':').append(insn.operand)
                            is MethodInsnNode -> if (!insn.owner.startsWith(GAME)) append(':').append(insn.owner).append('.').append(insn.name).append(insn.desc)
                        }
                    }
                }
                val key = if (literals.any { it.length >= 8 } && calls.isNotEmpty()) hash(shape.encodeToByteArray()) else ""
                Method(node.name, method.name, method.desc, literals, key)
            }
        }.toList()
}

fun main(args: Array<String>) {
    require(args.size >= 4) { "Usage: Devil rules.tsv output-directory version=jar version=jar [...]" }
    val rules = Files.readAllLines(Path.of(args[0])).filter { it.isNotBlank() && !it.startsWith("#") }.map {
        val parts = it.split('\t')
        require(parts.size >= 4) { "Expected owner, method and two or more anchors: $it" }
        Rule(parts[0], parts[1], parts.drop(2).toSet())
    }
    val out = Path.of(args[1])
    val inputs = args.drop(2).associate { spec ->
        val parts = spec.split('=', limit = 2)
        require(parts.size == 2 && parts[0].matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid input: $spec" }
        parts[0] to Path.of(parts[1])
    }.toSortedMap()
    require(inputs.size == args.size - 2) { "Duplicate version" }
    val methods = inputs.mapValues { read(it.value) }
    val named = methods.mapValues { (_, entries) ->
        rules.associateWith { rule ->
            entries.singleOrNull { it.literals.containsAll(rule.anchors) }
                ?: error("Missing or ambiguous anchor for ${rule.owner}.${rule.method}")
        }
    }
    val unique = methods.mapValues { (_, entries) ->
        entries.filter { it.fingerprint.isNotEmpty() }.groupBy { it.fingerprint }.filterValues { it.size == 1 }.mapValues { it.value.single() }
    }
    val keys = unique.values.map { it.keys }.reduce { a, b -> a.intersect(b) }.sorted()
    val rows = inputs.keys.associateWith { mutableListOf<String>() }
    for ((version, aliases) in named) {
        for ((rule, method) in aliases) rows.getValue(version).add(listOf(rule.owner + "." + rule.method, method.owner, method.name, method.desc, "anchor").joinToString("\t"))
    }
    for (key in keys) {
        if (inputs.keys.any { unique.getValue(it).getValue(key) in named.getValue(it).values }) continue
        for (version in inputs.keys) {
            val method = unique.getValue(version).getValue(key)
            rows.getValue(version).add(listOf("method_" + key.take(24), method.owner, method.name, method.desc, "fingerprint").joinToString("\t"))
        }
    }
    Files.createDirectories(out)
    for ((version, records) in rows) {
        check(records.map { it.substringBefore('\t') }.distinct().size == records.size) { "Stable name collision" }
        val body = listOf("# version=$version sha256=" + hash(Files.readAllBytes(inputs.getValue(version))),
            "stable\towner\tmethod\tdescriptor\tevidence") + records.sorted()
        Files.writeString(out.resolve("$version.tsv"), body.joinToString("\n", postfix = "\n"))
        println("$version: ${rules.size} named anchors, ${records.size - rules.size} unique fingerprints")
    }
}
