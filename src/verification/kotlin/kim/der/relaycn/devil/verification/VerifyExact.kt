package kim.der.relaycn.devil.verification

import kim.der.relaycn.devil.main as generateMappings
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/** 验证摘要约束、真实重写传播和会改变字段解析目标的改名。 */
internal fun verifyExact(temp: Path) {
    Files.createDirectories(temp)
    val parent = "com/corrodinggames/fixture/a"
    val child = "com/corrodinggames/fixture/b"
    fun fixture(path: Path, timestamp: Long, changed: Boolean = false) {
        JarOutputStream(Files.newOutputStream(path)).use { jar ->
            for ((owner, superName) in listOf(parent to "java/lang/Object", child to parent, "$parent\$1" to "java/lang/Object")) {
                val writer = ClassWriter(0)
                writer.visit(V1_8, ACC_PUBLIC, owner, null, superName, null)
                if (!owner.endsWith("\$1")) {
                    writer.visitField(ACC_PUBLIC, if (owner == parent) "a" else "value", "I", null, null).visitEnd()
                    writer.visitMethod(ACC_PUBLIC, "a", "()I", null, null).apply {
                        visitCode(); visitInsn(if (changed) ICONST_2 else ICONST_1); visitInsn(IRETURN)
                        visitMaxs(1, 1); visitEnd()
                    }
                    if (owner == child) writer.visitMethod(ACC_PUBLIC, "read", "()I", null, null).apply {
                        visitCode(); visitVarInsn(ALOAD, 0); visitFieldInsn(GETFIELD, child, "a", "I"); visitInsn(IRETURN)
                        visitMaxs(1, 1); visitEnd()
                    }
                }
                writer.visitEnd()
                jar.putNextEntry(JarEntry("$owner.class").apply { time = timestamp })
                jar.write(writer.toByteArray()); jar.closeEntry()
            }
        }
    }
    val input = temp.resolve("input.jar")
    fixture(input, 0)
    val rules = temp.resolve("rules.tsv")
    val exact = temp.resolve("names.tiny")
    val out = temp.resolve("out")
    fun run(jar: Path = input) = generateMappings(arrayOf(rules.toString(), out.toString(), "test=$jar"))
    Files.writeString(rules, "# empty rules\n")
    run()
    val hash = Files.readAllLines(out.resolve("test.tsv")).first().substringAfter("classesSha256=")
    val mapping = "tiny\t2\t0\tofficial\tnamed\n" +
        "c\t$parent\tcom/corrodinggames/fixture/Counter\n\tm\t()I\ta\tcount\n" +
        "c\t$child\tcom/corrodinggames/fixture/ChildCounter\n"
    Files.writeString(exact, mapping)
    Files.writeString(rules, "@exact\t$hash\tnames.tiny\n")
    run()
    val expected = Files.readString(out.resolve("test.tiny"))
    check(expected.split("\tm\t()I\ta\tcount\n").size == 3) { "Missing override mapping" }
    check("com/corrodinggames/fixture/Counter\$1" in expected) { "Nested class stranded" }
    val repacked = temp.resolve("repacked.jar")
    fixture(repacked, 200000)
    run(repacked)
    check(Files.readString(out.resolve("test.tiny")) == expected)
    val changed = temp.resolve("changed.jar")
    fixture(changed, 0, true)
    run(changed)
    check("Counter" !in Files.readString(out.resolve("test.tiny"))) { "Exact mapping applied to changed bytecode" }
    run()
    fun fails(text: String, content: String) {
        Files.writeString(exact, content)
        val error = runCatching { run() }.exceptionOrNull()
        check(error != null && text in error.message.orEmpty()) { "Expected $text, got $error" }
        check(expected == Files.readString(out.resolve("test.tiny"))) { "Failure overwrote outputs" }
    }
    fails("duplicate class", mapping + "c\t$parent\tOther\n")
    fails("expected one match", mapping.replace("()I\ta", "(I)I\ta"))
    fails("Override name conflict", mapping + "\tm\t()I\ta\totherCount\n")
    fails("Member binding changed", mapping.replace("\tm\t()I", "\tf\tI\ta\tvalue\n\tm\t()I"))
    fails("Method target collision", mapping.replace("\ta\tcount", "\ta\tread"))
    val coverage = Files.readAllLines(out.resolve("test.coverage.tsv"))
    check(coverage.any { it.startsWith("game\tmethod\t3\t2\t1\t3\t100.00") })
    println("Verified exact digest, repacking, changed bytecode, overrides, nested classes, binding changes and coverage denominator")
}
