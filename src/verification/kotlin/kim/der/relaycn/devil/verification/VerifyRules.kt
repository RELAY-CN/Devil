package kim.der.relaycn.devil.verification

import kim.der.relaycn.devil.main as generateMappings
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/** 用独立小样本验证规则边界，避免把真实版本的偶然结构当作加载器契约。 */
internal fun verifyRules(temp: Path) {
    Files.createDirectories(temp)
    fun jar(name: String, vararg owners: String, overload: Boolean = false): Path = temp.resolve(name).also { path ->
        JarOutputStream(Files.newOutputStream(path)).use { out ->
            for (owner in owners) {
                val writer = ClassWriter(0)
                writer.visit(V1_8, ACC_PUBLIC, owner, null, "java/lang/Object", null)
                for (descriptor in if (overload) listOf("()V", "(I)V") else listOf("()V")) {
                    writer.visitMethod(ACC_PUBLIC or ACC_STATIC, "a", descriptor, null, null).apply {
                        visitCode()
                        visitLdcInsn("start anchor"); visitInsn(POP)
                        visitLdcInsn("finish anchor"); visitInsn(POP)
                        visitInsn(RETURN); visitMaxs(1, if (descriptor == "()V") 0 else 1); visitEnd()
                    }
                }
                writer.visitEnd()
                out.putNextEntry(JarEntry("$owner.class")); out.write(writer.toByteArray()); out.closeEntry()
            }
        }
    }
    val input = jar("input.jar", "a/a/fixture")
    val rules = temp.resolve("rules.tsv")
    val included = temp.resolve("included.tsv")
    val content = "c\tFixture\tnet/rudp/Fixture\tstart anchor\tfinish anchor\n" +
        "m\tFixture\tstart\t()V\tstart anchor\tfinish anchor\n"
    Files.writeString(included, content)
    Files.writeString(rules, "@include\tincluded.tsv\n")
    val out = temp.resolve("out")
    fun run(jar: Path = input) = generateMappings(arrayOf(rules.toString(), out.toString(), "fixture=$jar"))
    fun fails(message: String, block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        check(error != null && error.message.orEmpty().contains(message)) { "Expected '$message', got $error" }
    }
    run()
    val tiny = Files.readString(out.resolve("fixture.tiny"))
    check("c\ta/a/fixture\tnet/rudp/Fixture\n" in tiny && "\tm\t()V\ta\tstart\n" in tiny)
    val original = Files.readString(out.resolve("fixture.tsv"))
    val repacked = temp.resolve("repacked.jar")
    java.util.jar.JarFile(input.toFile()).use { source ->
        JarOutputStream(Files.newOutputStream(repacked)).use { target ->
            for (entry in source.entries()) {
                target.putNextEntry(JarEntry(entry.name).apply { time = 0 })
                source.getInputStream(entry).use { it.copyTo(target) }
                target.closeEntry()
            }
        }
    }
    run(repacked)
    val repackedRows = Files.readString(out.resolve("fixture.tsv"))
    check(original.substringBefore(" classesSha256=") != repackedRows.substringBefore(" classesSha256="))
    check(original.substringAfter(" classesSha256=") == repackedRows.substringAfter(" classesSha256="))
    check(tiny == Files.readString(out.resolve("fixture.tiny")))
    val overloaded = jar("overloaded.jar", "a/a/fixture", overload = true)
    run(overloaded)
    val changed = Files.readString(out.resolve("fixture.tsv"))
    check(original.lineSequence().first().substringAfter(" classesSha256=") !=
        changed.lineSequence().first().substringAfter(" classesSha256="))
    run()
    Files.writeString(included, content.replace("()V\t", "(I)V|()V\t"))
    run()
    check(tiny == Files.readString(out.resolve("fixture.tiny")))
    fails("expected one match, found 2") { run(overloaded) }
    Files.writeString(included, content.replace("start anchor", "start\\u0020anchor"))
    run()
    check(tiny == Files.readString(out.resolve("fixture.tiny")))
    Files.writeString(included, content)
    fails("expected one match, found 2") { run(jar("ambiguous.jar", "a/a/one", "a/a/two")) }
    check(original == Files.readString(out.resolve("fixture.tsv"))) { "Failure overwrote existing output" }
    Files.writeString(included, content.replace("finish anchor", "missing anchor"))
    fails("expected one match, found 0") { run() }
    Files.writeString(included, "@include\trules.tsv\n")
    fails("Include cycle") { run() }
    Files.writeString(included, content + "m\tFixture\totherName\t()V\tstart anchor\n")
    fails("already named") { run() }
    Files.writeString(included, content + "f\tFixture\tfield\tI\n")
    fails("expected one match, found 0") { run() }
    Files.writeString(included, content + "m\tFixture\tbroken\tINVALID\tstart anchor\n")
    fails("descriptor") { run() }
    for (descriptor in listOf("()Vgarbage", "(V)V", "()[V", "(L;)V", "()V|")) {
        Files.writeString(included, content.replace("()V\t", "$descriptor\t"))
        fails("descriptor") { run() }
    }
    Files.writeString(included, content + "f\tFixture\tfield\tV\n")
    fails("descriptor") { run() }
    Files.writeString(included, content + "c\tOther\tnet/rudp/Fixture\tstart anchor\tfinish anchor\n")
    fails("already named") { run() }
    check(original == Files.readString(out.resolve("fixture.tsv")))
    println("Verified split rules, RUDP namespace, single input, missing/ambiguous/duplicate rules and no partial output")
}
