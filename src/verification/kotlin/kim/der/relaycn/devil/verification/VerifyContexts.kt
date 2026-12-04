package kim.der.relaycn.devil.verification

import kim.der.relaycn.devil.main as generateMappings
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Label
import org.objectweb.asm.Opcodes.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/** 独立锚点提供种子，禁用结构规则后验证真实值流，而非指令相邻或字符串共现。 */
internal fun verifyContexts(temp: Path) {
    Files.createDirectories(temp)
    verifyContextRelations(temp.resolve("relations"))
    val prefix = "com/corrodinggames/context/"
    fun fixture(mode: String, renamed: Boolean = false): Path {
        val readable = mode == "readable-input"
        val base = prefix + if (readable) "Base" else if (renamed) "z" else "a"
        val scope = prefix + if (readable) "Scope" else if (renamed) "y" else "b"
        val reader = prefix + if (readable) "Reader" else if (renamed) "x" else "c"
        val field = if (renamed) "q" else "f"
        val read = if (readable) "getInteger" else if (renamed) "r" else "a"
        val slot = if (renamed) 13 else 6
        val knownInterface = prefix + "Empty"
        val owners = listOf(base, scope, reader) + if (mode == "known-interface") listOf(knownInterface) else emptyList()
        return temp.resolve("$mode-$renamed.jar").also { file ->
            JarOutputStream(Files.newOutputStream(file)).use { jar ->
                for (owner in owners.let { if (renamed) it.reversed() else it }) {
                    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
                    val interfaces = if (owner != scope) null else when (mode) {
                        "external-interface" -> arrayOf("external/Unknown")
                        "known-interface" -> arrayOf(knownInterface)
                        else -> null
                    }
                    val access = ACC_PUBLIC or if (owner == knownInterface) ACC_INTERFACE or ACC_ABSTRACT else 0
                    cw.visit(V1_8, access, owner, null, if (owner == scope) base else "java/lang/Object", interfaces)
                    fun anchors(first: String, second: String) {
                        cw.visitMethod(ACC_PUBLIC or ACC_STATIC, "anchors", "()V", null, null).apply {
                            visitCode(); visitLdcInsn(first); visitInsn(POP); visitLdcInsn(second); visitInsn(POP)
                            visitInsn(RETURN); visitMaxs(0, 0); visitEnd()
                        }
                    }
                    when (owner) {
                        base -> {
                            anchors("base one", "base two")
                            val fields = listOf(field to "I", "other" to "I", "wide" to "J", "text" to "Ljava/lang/String;")
                            for ((name, desc) in if (renamed) fields.reversed() else fields)
                                cw.visitField(ACC_PUBLIC, name, desc, null, null).visitEnd()
                            if (mode == "target-collision") cw.visitField(ACC_PUBLIC, "count", "I", null, null).visitEnd()
                        }
                        reader -> {
                            anchors("reader one", "reader two")
                            for (name in if (mode == "single-reader") listOf(read) else listOf(read, "wrong")) {
                                cw.visitMethod(ACC_PUBLIC, name,
                                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Integer;)Ljava/lang/Integer;", null, null).apply {
                                    visitCode(); visitLdcInsn(if (name == read) "read integer" else "wrong reader")
                                    visitInsn(POP); visitVarInsn(ALOAD, 3); visitInsn(ARETURN); visitMaxs(0, 0); visitEnd()
                                }
                            }
                        }
                        scope -> {
                            anchors("scope one", "scope two")
                            cw.visitMethod(ACC_PUBLIC, if (readable) "loadConfig" else "load", "(L$reader;Z)V", null, null).apply {
                                visitCode(); visitLdcInsn("load config"); visitInsn(POP)
                                if (renamed) { visitInsn(NOP); visitLdcInsn("unrelated log"); visitInsn(POP) }
                                visitVarInsn(ALOAD, 1)
                                visitLdcInsn(if (mode == "wrong-key-position") "count" else "section")
                                visitLdcInsn(if (mode == "wrong-key-position") "section" else "count")
                                visitInsn(ACONST_NULL)
                                visitMethodInsn(INVOKEVIRTUAL, reader, if (mode == "wrong-reader") "wrong" else read,
                                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Integer;)Ljava/lang/Integer;", false)
                                if (mode == "discarded") { visitInsn(POP); visitInsn(ACONST_NULL) }
                                visitVarInsn(ASTORE, slot)
                                if (mode == "exception-source") {
                                    val start = Label(); val end = Label(); val handler = Label(); val done = Label()
                                    visitTryCatchBlock(start, end, handler, "java/lang/RuntimeException")
                                    visitLabel(start); visitVarInsn(ALOAD, slot)
                                    visitMethodInsn(INVOKEVIRTUAL, "java/lang/Integer", "intValue", "()I", false); visitInsn(POP)
                                    visitLabel(end); visitJumpInsn(GOTO, done)
                                    visitLabel(handler); visitInsn(POP); visitInsn(ACONST_NULL); visitVarInsn(ASTORE, slot)
                                    visitLabel(done)
                                }
                                if (mode == "loop-source") {
                                    val start = Label(); val end = Label()
                                    visitLabel(start); visitVarInsn(ILOAD, 2); visitJumpInsn(IFEQ, end)
                                    visitInsn(ACONST_NULL); visitVarInsn(ASTORE, slot)
                                    visitInsn(ICONST_0); visitVarInsn(ISTORE, 2); visitJumpInsn(GOTO, start); visitLabel(end)
                                }
                                val joined = Label()
                                visitVarInsn(ILOAD, 2); visitJumpInsn(IFEQ, joined)
                                if (mode == "mixed-source") { visitInsn(ACONST_NULL); visitVarInsn(ASTORE, slot) }
                                else { visitVarInsn(ALOAD, slot); visitVarInsn(ASTORE, slot) }
                                visitLabel(joined)
                                fun write(name: String) {
                                    visitVarInsn(ALOAD, 0); visitVarInsn(ALOAD, slot)
                                    visitTypeInsn(CHECKCAST, "java/lang/Integer")
                                    visitMethodInsn(INVOKEVIRTUAL, "java/lang/Integer", "intValue", "()I", false)
                                    if (mode == "arithmetic") { visitInsn(ICONST_1); visitInsn(IADD) }
                                    if (mode == "unknown-call") visitMethodInsn(INVOKESTATIC, "java/lang/Math", "abs", "(I)I", false)
                                    visitFieldInsn(PUTFIELD, scope, name, "I")
                                }
                                write(field)
                                if (mode == "ambiguous") write("other")
                                if (mode == "repeated") write(field)
                                if (mode == "dead-write") {
                                    val end = Label(); visitJumpInsn(GOTO, end); write("other"); visitLabel(end)
                                }
                                visitInsn(RETURN); visitMaxs(0, 0); visitEnd()
                            }
                            cw.visitMethod(ACC_PUBLIC, "store", "(JLjava/lang/String;)V", null, null).apply {
                                visitCode(); visitLdcInsn("store arguments"); visitInsn(POP)
                                visitVarInsn(LLOAD, 1); visitVarInsn(LSTORE, slot)
                                visitVarInsn(ALOAD, 0); visitVarInsn(LLOAD, slot); visitFieldInsn(PUTFIELD, scope, "wide", "J")
                                visitVarInsn(ALOAD, 0); visitVarInsn(ALOAD, 3); visitFieldInsn(PUTFIELD, scope, "text", "Ljava/lang/String;")
                                visitInsn(RETURN); visitMaxs(0, 0); visitEnd()
                            }
                            cw.visitMethod(ACC_PUBLIC, "fetch", "()I", null, null).apply {
                                visitCode(); visitLdcInsn("fetch value"); visitInsn(POP)
                                fun readField(name: String) {
                                    visitVarInsn(ALOAD, 0); visitFieldInsn(GETFIELD, scope, name, "I")
                                }
                                if (mode.startsWith("return-")) {
                                    val next = Label()
                                    readField("other"); visitJumpInsn(IFEQ, next)
                                    readField(field); visitInsn(IRETURN); visitLabel(next)
                                    when (mode) {
                                        "return-constant" -> { visitInsn(ICONST_M1); visitInsn(IRETURN) }
                                        "return-two-fields" -> { readField("other"); visitInsn(IRETURN) }
                                        "return-unknown" -> {
                                            readField(field)
                                            visitMethodInsn(INVOKESTATIC, "java/lang/Math", "abs", "(I)I", false)
                                            visitInsn(IRETURN)
                                        }
                                        "return-mixed" -> {
                                            val other = Label(); val joined = Label()
                                            readField("other"); visitJumpInsn(IFEQ, other)
                                            readField(field); visitJumpInsn(GOTO, joined)
                                            visitLabel(other); readField("other"); visitLabel(joined); visitInsn(IRETURN)
                                        }
                                        "return-dead" -> {
                                            val live = Label(); visitJumpInsn(GOTO, live)
                                            readField("other"); visitInsn(IRETURN); visitLabel(live)
                                        }
                                    }
                                }
                                visitVarInsn(ALOAD, 0); visitFieldInsn(GETFIELD, scope, field, "I")
                                visitVarInsn(ISTORE, slot); visitInsn(NOP); visitVarInsn(ILOAD, slot)
                                visitInsn(IRETURN); visitMaxs(0, 0); visitEnd()
                            }
                        }
                    }
                    cw.visitEnd(); jar.putNextEntry(JarEntry("$owner.class")); jar.write(cw.toByteArray()); jar.closeEntry()
                }
            }
        }
    }
    val seeds = "c\tBase\t${prefix}Base\tbase one\tbase two\n" +
        "c\tScope\t${prefix}Scope\tscope one\tscope two\n" +
        "c\tReader\t${prefix}Reader\treader one\treader two\n" +
        "m\tScope\tloadConfig\t(Lgame;Z)V\tload config\n" +
        "m\tScope\tstoreArguments\t(JLjava/lang/String;)V\tstore arguments\n" +
        "m\tScope\treadValue\t()I\tfetch value\n" +
        "m\tReader\tgetInteger\t(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Integer;)Ljava/lang/Integer;\tread integer\n"
    val call = "call-field\t${prefix}Base\tcount\tI\t${prefix}Scope\tloadConfig\t(Lgame;Z)V\t${prefix}Reader" +
        "\tgetInteger\t(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Integer;)Ljava/lang/Integer;\t1\tcount\n"
    val parameters = "parameter-field\t${prefix}Base\ttotal\tJ\t${prefix}Scope\tstoreArguments\t(JLjava/lang/String;)V\t0\n" +
        "parameter-field\t${prefix}Base\tmessage\tLjava/lang/String;\t${prefix}Scope\tstoreArguments\t(JLjava/lang/String;)V\t1\n"
    val returned = "return-field\t${prefix}Base\tcount\tI\t${prefix}Scope\treadValue\t()I\n"
    val rules = temp.resolve("rules.tsv")
    val context = temp.resolve("context.tsv")
    Files.writeString(rules, seeds + "@context\tcontext.tsv\n")
    Files.writeString(context, "context\t1\n" + call + parameters)
    val out = temp.resolve("out")
    fun run(mode: String = "normal", renamed: Boolean = false) =
        generateMappings(arrayOf(rules.toString(), out.toString(), "fixture=${fixture(mode, renamed)}"))
    fun tiny() = Files.readString(out.resolve("fixture.tiny"))
    run()
    check("\tf\tI\tf\tcount\n" in tiny())
    check("\tf\tJ\twide\ttotal\n" in tiny() && "\tf\tLjava/lang/String;\ttext\tmessage\n" in tiny())
    run(renamed = true)
    check("\tf\tI\tq\tcount\n" in tiny() && "c\t${prefix}z\t${prefix}Base\n" in tiny())
    check(Files.readString(out.resolve("fixture.context.tsv")).contains("call-field"))
    run("repeated")
    run("dead-write")
    for (mode in listOf("wrong-key-position", "wrong-reader", "discarded", "mixed-source", "arithmetic",
        "unknown-call", "exception-source", "loop-source")) {
        run(mode)
        check("\tcount\n" !in tiny()) { "Unproven value matched: $mode" }
    }
    run()
    val saved = listOf("tiny", "tsv", "coverage.tsv", "context.tsv").associateWith {
        Files.readString(out.resolve("fixture.$it"))
    }
    fun fails(expected: String) {
        val error = runCatching { run(if (expected == "ambiguous context") "ambiguous" else "normal") }.exceptionOrNull()
        check(error != null && expected in error.message.orEmpty()) { "Expected $expected, got $error" }
        saved.forEach { (ext, text) -> check(text == Files.readString(out.resolve("fixture.$ext"))) }
    }
    fails("ambiguous context")
    Files.writeString(context, "context\t1\n" + call + parameters + returned)
    run() // 不同规则重复证明同一字段应当幂等。
    check("\tf\tI\tf\tcount\n" in tiny())
    Files.writeString(context, "context\t1\n" + call + returned.replace("\tcount\t", "\totherName\t"))
    // 成功调用会更新证据，因此单独比较本次失败前的内容。
    val beforeConflict = tiny()
    val conflict = runCatching { run() }.exceptionOrNull()
    check(conflict != null && "Context field conflict" in conflict.message.orEmpty())
    check(beforeConflict == tiny())
    Files.writeString(context, "context\t1\n" + call.replace("\t1\tcount", "\t3\tcount"))
    val invalid = runCatching { run() }.exceptionOrNull()
    check(invalid is IllegalArgumentException && "argument" in invalid.message.orEmpty())
    check(beforeConflict == tiny())
    Files.writeString(context, "context\t1\n" + call.replace("\tgetInteger\t", "\t*\t"))
    val ambiguousCallee = runCatching { run() }.exceptionOrNull()
    check(ambiguousCallee != null && "ambiguous context method" in ambiguousCallee.message.orEmpty())
    check(beforeConflict == tiny())
    run("single-reader")
    check("\tf\tI\tf\tcount\n" in tiny())
    Files.writeString(context, "context\t1\n" + call)
    val beforeTargetCollision = tiny()
    val targetCollision = runCatching { run("target-collision") }.exceptionOrNull()
    check(targetCollision != null && "Field target collision" in targetCollision.message.orEmpty())
    check(beforeTargetCollision == tiny())

    // return-field 必须独立证明名称；不能让 call-field 的成功遮住返回路径错误。
    Files.writeString(context, "context\t1\n" + returned)
    for (mode in listOf("normal", "known-interface", "return-constant", "return-same-field", "return-dead")) {
        run(mode)
        check("\tf\tI\tf\tcount\n" in tiny()) { "Return source was lost: $mode" }
    }
    run(renamed = true)
    check("\tf\tI\tq\tcount\n" in tiny())
    for (mode in listOf("return-mixed", "return-unknown", "external-interface")) {
        run(mode)
        check("\tcount\n" !in tiny()) { "Unproven return or inheritance matched: $mode" }
    }
    val beforeReturns = tiny()
    val ambiguousReturns = runCatching { run("return-two-fields") }.exceptionOrNull()
    check(ambiguousReturns != null && "ambiguous context" in ambiguousReturns.message.orEmpty())
    check(beforeReturns == tiny())

    Files.writeString(context, "context\t1\n" + call)
    run("external-interface")
    check("\tcount\n" !in tiny()) { "Missing interface was ignored while resolving a write" }
    // 即便原始标识恰好可读，也必须由规则种子确认类、scope 和普通 callee。
    for (missing in listOf("c\tBase\t", "m\tScope\tloadConfig\t", "m\tReader\tgetInteger\t")) {
        Files.writeString(rules, seeds.lineSequence().filterNot { it.startsWith(missing) }.joinToString("\n") +
            "@context\tcontext.tsv\n")
        run("readable-input")
        check("\tcount\n" !in tiny()) { "Unconfirmed readable identifier matched: $missing" }
    }
    println("Verified context value flow, renaming, slots, branches, inheritance, ambiguity and preserved outputs")
}

fun main(args: Array<String>) = verifyContexts(Path.of(args.single()))
