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

/** 使用真实1.14方法，只隔离验证已确认种子下的关系；种子抗扰动性由默认规则测试另行覆盖。 */
internal fun verifyContextRelationInput(input: Path, temp: Path) {
    Files.createDirectories(temp)
    val classes = linkedMapOf<String, String>()
    val members = linkedMapOf<List<String>, String>()
    var owner = ""
    for (line in Files.readAllLines(Path.of("mappings/1.14.tiny")).drop(1)) {
        val p = line.split('\t')
        if (p[0] == "c") { owner = p[1]; classes[owner] = p[2] }
        else if (p.size == 5 && p[1] in setOf("f", "m")) members[listOf(owner, p[1], p[3], p[2])] = p[4]
    }
    fun member(type: String, kind: String, name: String) = members.keys.single {
        classes[it[0]]!!.endsWith("/$type") && it[1] == kind && members[it] == name
    }
    val targets = listOf(member("GameObject", "f", "objectId"), member("Connection", "f", "connectionId"),
        member("CustomUnitMetadata", "f", "moveSpeed"))
    val scopes = listOf(member("OutputNetStream", "m", "writeGameObject"),
        member("OutputNetStream", "m", "writeConnectionId"), member("CustomUnit", "m", "getMoveSpeed"))
    val factor = member("CustomUnit", "f", "speedMultiplier")
    val seeds = scopes + listOf(factor)
    val seedOwners = (targets + seeds).map { it[0] }.toSet()
    val names = seeds.map { members.getValue(it) }.toSet() + seedOwners.map { classes.getValue(it) }
    val seedTiny = temp.resolve("seeds.tiny")
    Files.writeString(seedTiny, buildString {
        appendLine("tiny\t2\t0\tofficial\tnamed")
        for (type in seedOwners) {
            appendLine("c\t$type\t${classes.getValue(type)}")
            for (key in seeds.filter { it[0] == type }) {
                appendLine("\t${key[1]}\t${key[3]}\t${key[2]}\t${members.getValue(key)}")
            }
        }
    })
    val context = temp.resolve("contexts.tsv")
    val relations = Files.readAllLines(Path.of("rules/contexts.tsv")).filter {
        it.startsWith("argument-field\t") || it.startsWith("return-product-field\t")
    }
    check(relations.size == 3)
    Files.writeString(context, "context\t1\n" + relations.joinToString("\n", postfix = "\n"))
    for (mode in listOf("original", "slots", "unknown")) {
        val directory = temp.resolve(mode)
        Files.createDirectories(directory)
        val changed = directory.resolve("input.jar")
        var altered = 0
        JarFile(input.toFile()).use { original ->
            JarOutputStream(Files.newOutputStream(changed)).use { out ->
                for (entry in original.entries()) {
                    val bytes = original.getInputStream(entry).use { it.readAllBytes() }
                    out.putNextEntry(JarEntry(entry.name))
                    if (mode != "original" && scopes.any { entry.name == "${it[0]}.class" }) {
                        val node = ClassNode()
                        ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
                        for (scope in scopes.filter { it[0] == node.name }) {
                            val method = node.methods.single { it.name == scope[2] && it.desc == scope[3] }
                            val target = targets[scopes.indexOf(scope)]
                            val read = method.instructions.filterIsInstance<FieldInsnNode>().single {
                                it.owner == target[0] && it.name == target[2] && it.desc == target[3]
                            }
                            val value = if (target[3] == "F") method.instructions.single { it.opcode == FMUL } else read
                            if (mode == "slots") {
                                val store = when (target[3]) { "J" -> LSTORE; "I" -> ISTORE; else -> FSTORE }
                                val load = when (target[3]) { "J" -> LLOAD; "I" -> ILOAD; else -> FLOAD }
                                method.instructions.insert(value, InsnList().apply {
                                    add(VarInsnNode(store, method.maxLocals)); add(InsnNode(NOP))
                                    add(VarInsnNode(load, method.maxLocals))
                                })
                                method.maxLocals += 2
                            } else if (target[3] == "F") {
                                method.instructions.set(value, InsnNode(FADD))
                            } else {
                                // 保留原有明确字段调用，再加入同一sink的未知算术来源，复现并存路径误判。
                                val code = method.instructions.filter { it.opcode >= 0 }
                                val index = code.indexOf(read)
                                val block = code.subList(index - 3, index + 2)
                                check(block.map { it.opcode } == listOf(ALOAD, GETFIELD, ALOAD, GETFIELD, INVOKEVIRTUAL))
                                method.instructions.insert(block.last(), InsnList().apply {
                                    for (insn in block.dropLast(1)) add(insn.clone(mutableMapOf()))
                                    add(InsnNode(if (target[3] == "J") LCONST_1 else ICONST_1))
                                    add(InsnNode(if (target[3] == "J") LADD else IADD))
                                    add(block.last().clone(mutableMapOf()))
                                })
                            }
                            altered++
                        }
                        val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
                        node.accept(writer); out.write(writer.toByteArray())
                    } else out.write(bytes)
                    out.closeEntry()
                }
            }
        }
        check(altered == if (mode == "original") 0 else 3)
        // 只编写作用域、类与倍率的种子；目标字段不进入参考Tiny或结构规则。
        val structures = directory.resolve("seeds.tsv")
        generateMappings(arrayOf("--compile-structures", structures.toString(), changed.toString(), seedTiny.toString()))
        Files.writeString(structures, Files.readAllLines(structures).filter {
            it.startsWith("structure\t") || it.substringAfterLast('\t') in names
        }.joinToString("\n", postfix = "\n"))
        val rules = directory.resolve("rules.tsv")
        Files.writeString(rules, "@structure\tseeds.tsv\n@context\t${context.toAbsolutePath()}\n")
        generateMappings(arrayOf(rules.toString(), directory.toString(), "sample=$changed"))
        var type = ""
        val actual = Files.readAllLines(directory.resolve("sample.tiny")).mapNotNull { line ->
            val p = line.split('\t')
            if (p[0] == "c") {
                type = p[1]
                if (type in seedOwners) check(classes[type] == p[2])
                null
            }
            else if (p.size == 5) listOf(type, p[1], p[3], p[2]) to p[4] else null
        }.toMap()
        check(seeds.all { actual[it] == members[it] }) { "Real $mode lost a required seed" }
        val proofs = Files.readAllLines(directory.resolve("sample.context.tsv")).drop(1).map { it.split('\t') }
        for (key in targets) {
            val found = actual[key] == members[key]
            val proved = proofs.any { it[1] == key[0] && it[2] == key[2] && it[3] == key[3] &&
                it[0] == "${classes[key[0]]}.${members[key]}" }
            check(found == (mode != "unknown") && proved == found) { "Real $mode relation mismatch: $key" }
        }
        println("Verified real 1.14 $mode relations: ${if (mode == "unknown") 0 else 3} fields, all scope/factor seeds retained")
    }
}

fun main(args: Array<String>) = verifyContextRelationInput(Path.of(args[0]), Path.of(args[1]))
