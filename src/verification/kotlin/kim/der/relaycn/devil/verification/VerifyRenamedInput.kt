package kim.der.relaycn.devil.verification

import kim.der.relaycn.devil.main as generateMappings
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Type
import org.objectweb.asm.tree.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream

/** 不执行测试 JAR；整体更换内部标识并重排声明，检查已编写规则独立于混淆标识。 */
internal fun verifyRenamedInput(input: Path, temp: Path, sourceRules: Path? = null) {
    Files.createDirectories(temp)
    val nodes = JarFile(input.toFile()).use { jar ->
        jar.entries().asSequence().filter { it.name.endsWith(".class") &&
            (it.name.startsWith("com/corrodinggames/") || it.name.startsWith("a/a/")) }.map { entry ->
            ClassNode().also { node -> jar.getInputStream(entry).use {
                ClassReader(it).accept(node, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
            } }
        }.toList()
    }
    val classes = nodes.sortedBy { it.name }.mapIndexed { index, node ->
        // 保持原来的包可见性分组，包内所有简单名称均替换。
        node.name to node.name.substringBeforeLast('/') + "/zz$index"
    }.toMap()
    val identifiers = nodes.flatMap { node -> node.fields.map { it.name } + node.methods.map { it.name } }
        .filterNot { it.startsWith('<') }.distinct().sorted().mapIndexed { index, name -> name to "zz$index" }.toMap()
    fun descriptor(text: String) = Regex("L([^;]+);").replace(text) { "L${classes[it.groupValues[1]] ?: it.groupValues[1]};" }
    fun type(text: String) = if (text.startsWith('[')) descriptor(text) else classes[text] ?: text
    val transformed = temp.resolve("renamed.jar")
    JarOutputStream(Files.newOutputStream(transformed)).use { jar ->
        for (node in nodes.reversed()) {
            node.fields.reverse(); node.methods.reverse()
            for (field in node.fields) { field.name = identifiers.getValue(field.name); field.desc = descriptor(field.desc); field.signature = null }
            for (method in node.methods) {
                if (!method.name.startsWith('<')) method.name = identifiers.getValue(method.name)
                method.desc = descriptor(method.desc); method.signature = null
                method.exceptions = method.exceptions.map(::type)
                for (insn in method.instructions) when (insn) {
                    is FieldInsnNode -> {
                        if (insn.owner in classes) insn.name = identifiers[insn.name] ?: insn.name
                        insn.owner = type(insn.owner); insn.desc = descriptor(insn.desc)
                    }
                    is MethodInsnNode -> {
                        if (insn.owner in classes && !insn.name.startsWith('<')) insn.name = identifiers[insn.name] ?: insn.name
                        insn.owner = type(insn.owner); insn.desc = descriptor(insn.desc)
                    }
                    is TypeInsnNode -> insn.desc = type(insn.desc)
                    is MultiANewArrayInsnNode -> insn.desc = descriptor(insn.desc)
                    is LdcInsnNode -> if (insn.cst is Type) insn.cst = Type.getType(descriptor((insn.cst as Type).descriptor))
                }
                method.tryCatchBlocks.forEach { it.type = it.type?.let(::type) }
            }
            node.name = classes.getValue(node.name); node.superName = node.superName?.let(::type)
            node.interfaces = node.interfaces.map(::type); node.signature = null
            node.outerClass = node.outerClass?.let(::type)
            node.innerClasses.clear(); node.nestMembers?.clear(); node.nestHostClass = null
            val writer = ClassWriter(0); node.accept(writer)
            jar.putNextEntry(JarEntry(node.name + ".class").apply { time = 0 })
            jar.write(writer.toByteArray()); jar.closeEntry()
        }
    }
    val rule = temp.resolve("rules.tsv")
    Files.writeString(rule, if (sourceRules != null) "@include\t${sourceRules.toAbsolutePath()}\n" else
        "@include\t${Path.of("rules/context-seeds.tsv").toAbsolutePath()}\n" +
        "@structure\t${Path.of("rules/structures.tsv").toAbsolutePath()}\n" +
        "@context\t${Path.of("rules/contexts.tsv").toAbsolutePath()}\n")
    fun run(jar: Path, directory: String) {
        generateMappings(arrayOf(rule.toString(), temp.resolve(directory).toString(), "sample=$jar"))
    }
    run(input, "original"); run(transformed, "changed")
    fun rows(path: Path, transform: Boolean): Set<String> {
        var owner = ""
        return Files.readAllLines(path).drop(1).mapNotNull { line ->
            val p = line.split('\t').toMutableList()
            if (p.first() == "c") {
                owner = p[1]
                // 只为成员建立的 identity 类不属于可恢复名称。
                if (p[1] == p[2]) return@mapNotNull null
                if (transform) p[1] = classes.getValue(p[1])
                p.joinToString("\t")
            } else if (p.size == 5 && p[1] in setOf("m", "f")) {
                if (transform) { p[2] = descriptor(p[2]); p[3] = identifiers.getValue(p[3]) }
                (if (transform) classes.getValue(owner) else owner) + p.joinToString("\t")
            } else null
        }.toSet()
    }
    val expected = rows(temp.resolve("original/sample.tiny"), true)
    val actual = rows(temp.resolve("changed/sample.tiny"), false)
    check(actual.containsAll(expected)) { "Rule rename lost ${expected.minus(actual).size} names: ${expected.minus(actual).take(5)}" }
    fun contextEvidence(directory: String, transform: Boolean) = Files.readAllLines(temp.resolve("$directory/sample.context.tsv"))
        .drop(1).map { line ->
            val p = line.split('\t').toMutableList()
            if (transform) {
                p[1] = classes.getValue(p[1]); p[2] = identifiers.getValue(p[2]); p[3] = descriptor(p[3])
                p[5] = classes.getValue(p[5]); p[6] = identifiers.getValue(p[6]); p[7] = descriptor(p[7])
            }
            p.joinToString("\t")
        }.toSet()
    val originalContext = contextEvidence("original", true)
    val changedContext = contextEvidence("changed", false)
    check(originalContext == changedContext) { "Context evidence changed after renaming: ${originalContext - changedContext}" }
    println("Verified ${expected.size} structural/context names after replacing internal identifiers and reordering ${nodes.size} classes")
    println("Verified ${changedContext.size} context proofs after replacing internal identifiers")
    // 桌面关系测试还要求覆盖聊天和速度来源；独立 Android 入口按自身种子验证。
    if (sourceRules != null) return
    val chatPrefix = "com/corrodinggames/rts/game/units/custom/actions/outcomes/ChatMessages."
    val chatFields = originalContext.map { it.substringBefore('\t') }.filter { it.startsWith(chatPrefix) }.toSet()
    check(chatFields.containsAll(listOf("showMessageToPlayer", "showMessageToAllPlayers", "showQuickWarLogToPlayer",
        "showQuickWarLogToAllPlayers").map { chatPrefix + it })) { "Renaming did not exercise chat context rules" }
    val relations = originalContext.map { it.split('\t') }
    for (name in listOf("GameObject.objectId", "Connection.connectionId")) {
        check(relations.any { it[0].endsWith("/$name") && it[4] == "argument-field" }) {
            "Renaming did not exercise call argument rule: $name"
        }
    }
    val hasDynamicMetadata = Files.readAllLines(temp.resolve("original/sample.tiny"))
        .any { it.startsWith("c\t") && it.endsWith("/DynamicMetadata") }
    if (!hasDynamicMetadata) {
        check(relations.any { it[0].endsWith("/CustomUnitMetadata.moveSpeed") && it[4] == "return-product-field" }) {
            "Renaming did not exercise the legacy speed product"
        }
    }
}
