package kim.der.relaycn.devil.verification

import kim.der.relaycn.devil.main as generateMappings
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

fun main(args: Array<String>) {
    require(args.size == 1) { "Usage: VerifyStructures output-directory" }
    verifyStructures(Path.of(args[0]))
}

/** 参考名字只参与编写规则；输入改名、声明重排和无关类新增不应破坏识别。 */
internal fun verifyStructures(temp: Path) {
    Files.createDirectories(temp)
    fun fixture(file: String, owners: List<String>, field: String, method: String,
        reverse: Boolean = false, changed: Boolean = false, extra: Boolean = false): Path {
        val path = temp.resolve(file)
        JarOutputStream(Files.newOutputStream(path)).use { jar ->
            for (owner in owners + if (extra) listOf("com/corrodinggames/fixture/extra") else emptyList()) {
                val writer = ClassWriter(0)
                writer.visit(V1_8, ACC_PUBLIC, owner, null, "java/lang/Object", null)
                if (owner.endsWith("/extra")) {
                    writer.visitField(ACC_PUBLIC, "unrelated", "Ljava/lang/String;", null, null).visitEnd()
                } else {
                    val fields = listOf(field to "I", "spare" to "J", "a_" to "I")
                    for ((name, desc) in if (reverse) fields.reversed() else fields)
                        writer.visitField(ACC_PUBLIC, name, desc, null, null).visitEnd()
                    val methods = listOf(method, "unused")
                    for (name in if (reverse) methods.reversed() else methods) {
                        writer.visitMethod(ACC_PUBLIC, name, "()I", null, null).apply {
                            visitCode()
                            if (name == method) {
                                visitLdcInsn(if (changed) "new counter algorithm" else "counter value")
                                visitInsn(POP); visitVarInsn(ALOAD, 0); visitFieldInsn(GETFIELD, owner, field, "I")
                            } else visitInsn(ICONST_0)
                            visitInsn(IRETURN); visitMaxs(1, 1); visitEnd()
                        }
                    }
                }
                writer.visitEnd()
                jar.putNextEntry(JarEntry("$owner.class").apply { time = if (reverse) 1234000 else 0 })
                jar.write(writer.toByteArray()); jar.closeEntry()
            }
        }
        return path
    }
    val original = "com/corrodinggames/fixture/a"
    val renamed = "com/corrodinggames/fixture/z"
    val sample = fixture("reference.jar", listOf(original), "a", "b")
    val tiny = temp.resolve("reference.tiny")
    Files.writeString(tiny, "tiny\t2\t0\tofficial\tnamed\n" +
        "c\t$original\tcom/corrodinggames/fixture/Counter\n\tf\tI\ta\tvalue\n\tm\t()I\tb\treadCount\n")
    val catalog = temp.resolve("structure.tsv")
    generateMappings(arrayOf("--compile-structures", catalog.toString(), sample.toString(), tiny.toString()))
    check(original !in Files.readString(catalog)) { "Source class name leaked into structural selectors" }
    val reference = Files.readString(tiny)
    val compiled = Files.readString(catalog)
    val seeded = temp.resolve("seeded.tsv")
    generateMappings(arrayOf("--compile-seeded-structures", seeded.toString(), sample.toString(), tiny.toString()))
    check(Files.readAllLines(seeded).drop(1).map { it.substringAfterLast('\t') }.toSet() ==
        setOf("com/corrodinggames/fixture/Counter", "value", "readCount")) {
        "Seeded compilation must exclude unconfirmed preserved names"
    }
    Files.writeString(tiny, reference + "\tm\t()I\tb\totherCount\n")
    val duplicateReference = runCatching {
        generateMappings(arrayOf("--compile-structures", catalog.toString(), sample.toString(), tiny.toString()))
    }.exceptionOrNull()
    check(duplicateReference is IllegalArgumentException && "duplicate mapping" in duplicateReference.message.orEmpty())
    check(compiled == Files.readString(catalog)) { "Invalid reference overwrote structural rules" }
    Files.writeString(tiny, reference)
    val rules = temp.resolve("rules.tsv")
    Files.writeString(rules, "@structure\tstructure.tsv\n")
    val out = temp.resolve("out")
    fun run(input: Path) = generateMappings(arrayOf(rules.toString(), out.toString(), "fixture=$input"))
    run(sample)
    check("game\tfield\t3\t1\t1\t2\t66.67" in Files.readAllLines(out.resolve("fixture.coverage.tsv"))) {
        "Unmapped short names such as a_ must not count as readable"
    }
    run(fixture("renamed.jar", listOf(renamed), "x", "y", reverse = true, extra = true))
    val expected = Files.readString(out.resolve("fixture.tiny"))
    check("c\t$renamed\tcom/corrodinggames/fixture/Counter\n" in expected)
    check("\tf\tI\tx\tvalue\n" in expected && "\tm\t()I\ty\treadCount\n" in expected)
    val duplicate = fixture("duplicate.jar", listOf(original, renamed), "a", "b")
    val error = runCatching { run(duplicate) }.exceptionOrNull()
    check(error != null && "already named" in error.message.orEmpty()) { "Ambiguous classes should fail: $error" }
    check(expected == Files.readString(out.resolve("fixture.tiny"))) { "Failure overwrote structural output" }
    run(fixture("changed.jar", listOf(renamed), "x", "y", changed = true))
    check("\ty\treadCount\n" !in Files.readString(out.resolve("fixture.tiny"))) { "Changed method matched old body" }

    // 未确认的同构声明必须阻止名称转移，不能把参考样本的名字套给未知职责。
    val unknown = fixture("unknown.jar", listOf(renamed), "x", "y")
    val unknownNames = temp.resolve("unknown.tiny")
    Files.writeString(unknownNames, "tiny\t2\t0\tofficial\tnamed\n")
    generateMappings(arrayOf("--compile-structures", catalog.toString(), sample.toString(), tiny.toString(),
        unknown.toString(), unknownNames.toString()))
    run(unknown)
    val blocked = Files.readString(out.resolve("fixture.tiny"))
    check("Counter" !in blocked && "readCount" !in blocked && "\tvalue\n" !in blocked)

    // 不接受只依赖字段类型或类头、没有关联条件的第零轮规则。
    Files.writeString(catalog, "structure\t1\nf\t0\t${"0".repeat(64)}\tvalue\n")
    val invalid = runCatching { run(sample) }.exceptionOrNull()
    check(invalid is IllegalArgumentException && "invalid structural selector" in invalid.message.orEmpty())
    check(blocked == Files.readString(out.resolve("fixture.tiny")))

    Files.writeString(tiny, reference.replace("/Counter", "/AI").replace("readCount", "applyPendingWork"))
    generateMappings(arrayOf("--compile-structures", catalog.toString(), sample.toString(), tiny.toString()))
    run(unknown)
    val confirmed = Files.readString(out.resolve("fixture.tiny"))
    check("c\t$renamed\tcom/corrodinggames/fixture/AI\n" in confirmed && "\ty\tapplyPendingWork\n" in confirmed) {
        "Confirmed names must survive conservative coverage filtering"
    }
    println("Verified structural rules after renaming, declaration reorder, extra classes, changed body and ambiguity")
}
