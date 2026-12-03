package kim.der.relaycn.devil.verification

import kim.der.relaycn.devil.main as generateMappings
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes.*
import org.objectweb.asm.tree.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream

/** 用真实游戏方法插入无关指令并迁移临时槽，验证上下文规则相对结构规则的额外收益。 */
internal fun verifyContextInput(input: Path, version: String, temp: Path) {
    Files.createDirectories(temp)
    var owner = ""
    val mapping = Files.readAllLines(Path.of("mappings", "$version.tiny"))
    val chat = mapping.single { it.startsWith("c\t") && it.endsWith("/ChatMessages") }.split('\t')[1]
    val fields = mutableSetOf<String>()
    for (line in mapping) {
        if (line.startsWith("c\t")) owner = line.split('\t')[1]
        // 旧版 debugMessage 使用 getStringStrict；其种子依赖结构，扰动后允许弃权。
        else if (owner == chat && line.startsWith("\tf\t") && (version == "1.15" || !line.endsWith("\tdebugMessage")) &&
            line.substringAfterLast('\t') in setOf("showMessageToPlayer", "showMessageToAllPlayers", "showMessageToAllEnemyPlayers",
                "showQuickWarLogToPlayer", "showQuickWarLogToAllPlayers", "debugMessage")) fields += line
    }
    check(fields.size == when (version) { "1.13.3" -> 4; "1.14" -> 5; else -> 6 })
    val changed = temp.resolve("changed.jar")
    var altered = 0
    JarFile(input.toFile()).use { original ->
        JarOutputStream(Files.newOutputStream(changed)).use { out ->
            for (entry in original.entries()) {
                val bytes = original.getInputStream(entry).use { it.readAllBytes() }
                out.putNextEntry(JarEntry(entry.name))
                if (entry.name == "$chat.class") {
                    val node = ClassNode()
                    ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
                    val method = node.methods.single { method ->
                        method.instructions.filterIsInstance<LdcInsnNode>().any { it.cst == "showMessageToPlayer" }
                    }
                    for (insn in method.instructions) {
                        if (insn is VarInsnNode && insn.`var` >= 7) insn.`var` += 4
                        if (insn is IincInsnNode && insn.`var` >= 7) insn.`var` += 4
                    }
                    method.maxLocals += 4
                    method.instructions.insert(InsnList().apply {
                        add(InsnNode(NOP)); add(LdcInsnNode("context verification trace")); add(InsnNode(POP))
                    })
                    node.fields.reverse(); node.methods.reverse()
                    val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
                    node.accept(writer); out.write(writer.toByteArray()); altered++
                } else out.write(bytes)
                out.closeEntry()
            }
        }
    }
    check(altered == 1)
    val without = temp.resolve("without-context.tsv")
    val ruleLines = Files.readAllLines(Path.of("rules/desktop.tsv"))
    Files.writeString(without, ruleLines.filterNot { it.startsWith("@context\t") }.joinToString("\n", postfix = "\n")
        .replace("@include\t", "@include\t${Path.of("rules").toAbsolutePath()}/")
        .replace("@structure\t", "@structure\t${Path.of("rules").toAbsolutePath()}/"))
    fun run(rules: Path, name: String): Set<String> {
        val directory = temp.resolve(name)
        generateMappings(arrayOf(rules.toString(), directory.toString(), "sample=$changed"))
        var selected = false
        return Files.readAllLines(directory.resolve("sample.tiny")).filter { line ->
            if (line.startsWith("c\t")) selected = line.split('\t')[1] == chat
            selected && line.startsWith("\tf\t")
        }.toSet()
    }
    val baseline = run(without, "baseline")
    val actual = run(Path.of("rules/desktop.tsv"), "context")
    check(actual.containsAll(fields)) { "$version context lost fields after perturbation: ${fields - actual}" }
    check(fields.intersect(baseline).isEmpty()) { "$version structure unexpectedly recovered context targets" }
    val proofs = Files.readAllLines(temp.resolve("context/sample.context.tsv")).drop(1).map { it.split('\t') }
        .filter { it[1] == chat }.map { "\tf\t${it[3]}\t${it[2]}\t${it[0].substringAfterLast('.')}" }.toSet()
    check(proofs.containsAll(fields)) { "$version lacks context proofs after perturbation: ${fields - proofs}" }
    println("Verified $version context recovered ${fields.size} chat fields after body/slot changes; ${fields.minus(baseline).size} additional to structure")
}

fun main(args: Array<String>) = verifyContextInput(Path.of(args[0]), args[1], Path.of(args[2]))
