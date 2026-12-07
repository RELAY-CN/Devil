package kim.der.relaycn.devil.verification

import kim.der.relaycn.devil.main as generateMappings
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes.ILOAD
import org.objectweb.asm.Opcodes.ICONST_3
import org.objectweb.asm.Opcodes.ICONST_4
import org.objectweb.asm.Opcodes.IUSHR
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.InsnNode
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.VarInsnNode
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream

/** 对指定平台的原版 JAR 执行协议证据损坏检查，无需启动游戏。 */
fun main(args: Array<String>) {
    require(args.size == 2) { "Usage: VerifyRudp input.jar output-directory" }
    verifyRudp(Path.of(args[0]), Path.of(args[1]))
}

/** 修改真实 RUDP 的协议标记和参数来源，确认结构证据失效时不会输出猜测的名字。 */
internal fun verifyRudp(input: Path, temp: Path) {
    Files.createDirectories(temp)
    fun mutated(name: String, change: (ClassNode) -> Int): Path {
        var changes = 0
        val target = temp.resolve("$name.jar")
        JarFile(input.toFile()).use { source ->
            JarOutputStream(Files.newOutputStream(target)).use { output ->
                for (entry in source.entries()) {
                    if (!entry.name.startsWith("a/a/") || !entry.name.endsWith(".class")) continue
                    val node = ClassNode()
                    source.getInputStream(entry).use { ClassReader(it).accept(node, 0) }
                    changes += change(node)
                    val writer = ClassWriter(0)
                    node.accept(writer)
                    output.putNextEntry(JarEntry(entry.name))
                    output.write(writer.toByteArray())
                    output.closeEntry()
                }
            }
        }
        check(changes == 1) { "$name changed $changes sites" }
        return target
    }
    val duplicateType = mutated("duplicate-type") { type ->
        val tags = type.methods.flatMap { it.instructions.filterIsInstance<LdcInsnNode>() }.filter { it.cst == "SYN" }
        tags.forEach { it.cst = "ACK" }
        tags.size
    }
    val wrongSlot = mutated("wrong-slot") { type ->
        val reads = type.methods.filter { it.desc == "(IIIIIIIIIII)V" }.flatMap { method ->
            method.instructions.filter { it.opcode >= 0 }.windowed(2).filter { (literal, value) ->
                literal is LdcInsnNode && literal.cst == "maxSendQueueSize" && value is VarInsnNode && value.opcode == ILOAD
            }.map { it[1] as VarInsnNode }
        }
        reads.forEach { it.`var` = 2 }
        reads.size
    }
    val wrongVersionBits = mutated("wrong-version-bits") { type ->
        if (type.methods.none { method ->
            method.instructions.filterIsInstance<LdcInsnNode>().any { it.cst == "SYN" }
        }) return@mutated 0
        var changes = 0
        for (method in type.methods.filter { it.desc == "([BII)V" }) {
            val shifts = method.instructions.filter { it.opcode >= 0 }.windowed(2).filter {
                it[0].opcode == ICONST_4 && it[1].opcode == IUSHR
            }
            shifts.forEach { method.instructions.set(it[0], InsnNode(ICONST_3)) }
            changes += shifts.size
        }
        changes
    }
    for ((jar, message) in listOf(duplicateType to "ACKSegment: expected one match, found 2",
        wrongSlot to "ReliableSocketProfile.maxSendQueueSize validation slot",
        wrongVersionBits to "SYN version high nibble: expected one match, found 0")) {
        val out = temp.resolve(jar.fileName.toString() + "-out")
        Files.createDirectories(out)
        val sentinel = out.resolve("broken.tiny")
        Files.writeString(sentinel, "unchanged")
        val error = runCatching {
            generateMappings(arrayOf("rules/rudp.tsv", out.toString(), "broken=$jar"))
        }.exceptionOrNull()
        check(error is IllegalStateException && error.message == message) { "$error" }
        check(Files.readString(sentinel) == "unchanged" && !Files.exists(out.resolve("broken.tsv")))
    }
    println("Verified RUDP type ambiguity, profile parameter and SYN version evidence, unchanged output on failure")
}
