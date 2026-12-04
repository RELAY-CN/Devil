package kim.der.relaycn.devil.verification

import kim.der.relaycn.devil.main as generateMappings
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Label
import org.objectweb.asm.Opcodes.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/** 关闭结构规则，分别验证实参来源和具名乘数；正例不能由另一条规则补出名称。 */
internal fun verifyContextRelations(temp: Path) {
    Files.createDirectories(temp)
    val prefix = "com/corrodinggames/relations/"
    val rules = temp.resolve("rules.tsv")
    val context = temp.resolve("context.tsv")
    val out = temp.resolve("out")
    val seeds = "c\tBase\t${prefix}Base\tbase one\tbase two\n" +
        "c\tScope\t${prefix}Scope\tscope one\tscope two\n" +
        "c\tSink\t${prefix}Sink\tsink one\tsink two\n" +
        "m\tScope\tserialize\t(Ljava/io/DataOutputStream;Z)V\tserialize fields\n" +
        "m\tScope\tspeed\t(Z)F\tread speed\n" +
        "m\tSink\taccept\t(JID)V\taccept fields\n" +
        "f\tScope\tscale\tF\n"
    val argument = "argument-field\t${prefix}Base\tobjectId\tJ\t${prefix}Scope\tserialize" +
        "\t(Ljava/io/DataOutputStream;Z)V\texternal:java/io/DataOutputStream\twriteLong\t(J)V\tvirtual\t0\n"
    val internalArgument = "argument-field\t${prefix}Base\tcount\tI\t${prefix}Scope\tserialize" +
        "\t(Ljava/io/DataOutputStream;Z)V\t${prefix}Sink\taccept\t(JID)V\tstatic\t1\n"
    val product = "return-product-field\t${prefix}Base\tmoveSpeed\tF\t${prefix}Scope\tspeed" +
        "\t(Z)F\t${prefix}Scope\tscale\tF\n"

    fun fixture(mode: String, renamed: Boolean): Path {
        val base = prefix + if (renamed) "Base" else "a"
        val scope = prefix + if (renamed) "Scope" else "b"
        val sink = prefix + if (renamed) "Sink" else "c"
        val id = if (renamed) "z" else "f"
        val speed = if (renamed) "y" else "v"
        val scale = if (renamed) "scale" else "s"
        val slot = if (renamed) 14 else 4
        return temp.resolve("fixture.jar").also { file ->
            JarOutputStream(Files.newOutputStream(file)).use { jar ->
                for (owner in listOf(base, scope, sink).let { if (renamed) it.reversed() else it }) {
                    val cw = ClassWriter(ClassWriter.COMPUTE_MAXS)
                    cw.visit(V1_8, ACC_PUBLIC, owner, null, if (owner == scope) base else "java/lang/Object", null)
                    val label = when (owner) { base -> "base"; scope -> "scope"; else -> "sink" }
                    cw.visitMethod(ACC_PUBLIC or ACC_STATIC, "anchors", "()V", null, null).apply {
                        visitCode(); visitLdcInsn("$label one"); visitInsn(POP); visitLdcInsn("$label two"); visitInsn(POP)
                        visitInsn(RETURN); visitMaxs(0, 0); visitEnd()
                    }
                    if (owner == base) {
                        val fields = listOf(id to "J", "g" to "J", "n" to "I", speed to "F", "w" to "F")
                        for ((name, desc) in fields.let { if (renamed) it.reversed() else it }) {
                            cw.visitField(ACC_PUBLIC, name, desc, null, null).visitEnd()
                        }
                    } else if (owner == sink) {
                        cw.visitMethod(ACC_PUBLIC or ACC_STATIC, if (renamed) "accept" else "a", "(JID)V", null, null).apply {
                            visitCode(); visitLdcInsn("accept fields"); visitInsn(POP)
                            visitInsn(RETURN); visitMaxs(0, 0); visitEnd()
                        }
                    } else {
                        cw.visitField(ACC_PUBLIC, scale, "F", null, null).visitEnd()
                        cw.visitMethod(ACC_PUBLIC, if (renamed) "serialize" else "write", "(Ljava/io/DataOutputStream;Z)V", null, null).apply {
                            visitCode(); visitLdcInsn("serialize fields"); visitInsn(POP)
                            fun readId(name: String) { visitVarInsn(ALOAD, 0); visitFieldInsn(GETFIELD, scope, name, "J") }
                            fun writeId(name: String) {
                                readId(name); visitVarInsn(LSTORE, slot)
                                if (mode in setOf("mixed-argument", "joined-arguments")) {
                                    val joined = Label(); visitVarInsn(ILOAD, 2); visitJumpInsn(IFEQ, joined)
                                    if (mode == "joined-arguments") readId("g") else visitInsn(LCONST_0)
                                    visitVarInsn(LSTORE, slot); visitLabel(joined)
                                }
                                if (mode != "static-call") visitVarInsn(ALOAD, 1)
                                visitVarInsn(LLOAD, slot)
                                if (mode == "argument-arithmetic") { visitInsn(LCONST_1); visitInsn(LADD) }
                                if (mode == "unknown-argument") {
                                    visitMethodInsn(INVOKESTATIC, "java/lang/Math", "abs", "(J)J", false)
                                }
                                visitMethodInsn(if (mode == "static-call") INVOKESTATIC else INVOKEVIRTUAL,
                                    if (mode == "wrong-owner") "external/Writer" else "java/io/DataOutputStream",
                                    if (mode == "wrong-call") "writeDouble" else "writeLong", "(J)V", false)
                            }
                            writeId(id)
                            if (mode in setOf("known-and-unknown", "argument-sentinel")) {
                                visitVarInsn(ALOAD, 1)
                                if (mode == "known-and-unknown") {
                                    readId("g"); visitInsn(LCONST_1); visitInsn(LADD)
                                } else visitInsn(LCONST_0)
                                visitMethodInsn(INVOKEVIRTUAL, "java/io/DataOutputStream", "writeLong", "(J)V", false)
                            }
                            if (mode == "two-arguments") writeId("g")
                            if (mode == "repeated-argument") writeId(id)
                            if (mode == "dead-argument") {
                                val live = Label(); visitJumpInsn(GOTO, live); writeId("g"); visitLabel(live)
                            }
                            // 参数1位于long和double之间，不能按JVM字槽数量当作栈值数量索引。
                            visitInsn(LCONST_1); visitVarInsn(ALOAD, 0); visitFieldInsn(GETFIELD, scope, "n", "I")
                            visitInsn(DCONST_1)
                            visitMethodInsn(INVOKESTATIC, sink, if (renamed) "accept" else "a", "(JID)V", false)
                            visitInsn(RETURN); visitMaxs(0, 0); visitEnd()
                        }
                        cw.visitMethod(ACC_PUBLIC, if (renamed) "speed" else "get", "(Z)F", null, null).apply {
                            visitCode(); visitLdcInsn("read speed"); visitInsn(POP)
                            fun readFloat(name: String) {
                                visitVarInsn(ALOAD, 0); visitFieldInsn(GETFIELD, scope, name, "F")
                            }
                            fun emitProduct(name: String, joined: Label? = null) {
                                if (mode == "swapped-product") readFloat(scale)
                                readFloat(name); visitVarInsn(FSTORE, slot)
                                if (mode in setOf("mixed-product", "joined-operands")) {
                                    val joined = Label(); visitVarInsn(ILOAD, 1); visitJumpInsn(IFEQ, joined)
                                    if (mode == "joined-operands") readFloat("w") else visitInsn(FCONST_0)
                                    visitVarInsn(FSTORE, slot); visitLabel(joined)
                                }
                                visitInsn(NOP); visitVarInsn(FLOAD, slot)
                                if (mode != "swapped-product") {
                                    when (mode) {
                                        "constant-factor" -> visitInsn(FCONST_1)
                                        "wrong-factor" -> readFloat("w")
                                        "self-product" -> readFloat(name)
                                        else -> readFloat(scale)
                                    }
                                }
                                visitInsn(if (mode == "add-product") FADD else FMUL)
                                if (mode == "unknown-product") {
                                    visitMethodInsn(INVOKESTATIC, "java/lang/Math", "abs", "(F)F", false)
                                }
                                visitVarInsn(FSTORE, slot + 2); visitVarInsn(FLOAD, slot + 2)
                                if (joined == null) visitInsn(FRETURN) else visitJumpInsn(GOTO, joined)
                            }
                            val joined = Label()
                            if (mode in setOf("sentinel-product", "unknown-exit", "two-products", "dead-product", "joined-products")) {
                                val other = Label(); visitVarInsn(ILOAD, 1); visitJumpInsn(IFEQ, other)
                                emitProduct(speed, if (mode == "joined-products") joined else null); visitLabel(other)
                                when (mode) {
                                    "sentinel-product" -> { visitInsn(FCONST_0); visitInsn(FRETURN) }
                                    "unknown-exit" -> { readFloat(speed); visitInsn(FRETURN) }
                                    "two-products" -> emitProduct("w")
                                    "joined-products" -> emitProduct("w", joined)
                                    "dead-product" -> {
                                        val live = Label(); visitJumpInsn(GOTO, live); emitProduct("w"); visitLabel(live)
                                    }
                                }
                            }
                            if (mode == "joined-products") { visitLabel(joined); visitInsn(FRETURN) }
                            else emitProduct(speed)
                            visitMaxs(0, 0); visitEnd()
                        }
                    }
                    cw.visitEnd(); jar.putNextEntry(JarEntry("$owner.class")); jar.write(cw.toByteArray()); jar.closeEntry()
                }
            }
        }
    }
    fun run(relation: String, mode: String = "normal", renamed: Boolean = false, missing: String? = null) {
        Files.writeString(rules, seeds.lineSequence().filterNot {
            missing != null && (it.startsWith(missing) ||
                missing.startsWith("c\t") && it.split('\t').getOrNull(1) == missing.split('\t')[1])
        }
            .joinToString("\n") + "@context\tcontext.tsv\n")
        Files.writeString(context, "context\t1\n$relation")
        generateMappings(arrayOf(rules.toString(), out.toString(), "fixture=${fixture(mode, renamed)}"))
    }
    fun has(name: String) = Files.readAllLines(out.resolve("fixture.tiny")).any { it.endsWith("\t$name") }
    fun proves(name: String, relation: String) = Files.readAllLines(out.resolve("fixture.context.tsv"))
        .drop(1).any { it.split('\t').let { p -> p[0].endsWith(".$name") && p[4] == relation } }
    for (renamed in listOf(false, true)) {
        run(argument, renamed = renamed)
        check(has("objectId") && proves("objectId", "argument-field"))
        run(internalArgument, renamed = renamed)
        check(has("count") && proves("count", "argument-field"))
        run(product, renamed = renamed)
        check(has("moveSpeed") && proves("moveSpeed", "return-product-field"))
    }
    for (mode in listOf("repeated-argument", "dead-argument", "argument-sentinel")) {
        run(argument, mode); check(has("objectId"))
    }
    for (mode in listOf("wrong-owner", "wrong-call", "static-call", "mixed-argument", "argument-arithmetic",
        "unknown-argument", "known-and-unknown", "joined-arguments")) {
        run(argument, mode)
        check(!has("objectId") && !proves("objectId", "argument-field")) { "Unproven argument matched: $mode" }
    }
    for (mode in listOf("swapped-product", "sentinel-product", "dead-product")) {
        run(product, mode); check(has("moveSpeed"))
    }
    for (mode in listOf("add-product", "constant-factor", "wrong-factor", "self-product", "mixed-product",
        "unknown-product", "unknown-exit", "joined-operands", "joined-products")) {
        run(product, mode)
        check(!has("moveSpeed") && !proves("moveSpeed", "return-product-field")) { "Unproven product matched: $mode" }
    }
    for (missing in listOf("c\tBase\t", "c\tScope\t", "m\tScope\tspeed\t", "f\tScope\tscale\t")) {
        run(product, renamed = true, missing = missing)
        check(!has("moveSpeed")) { "Unconfirmed product seed matched: $missing" }
    }
    run(internalArgument, renamed = true, missing = "m\tSink\taccept\t")
    check(!has("count")) { "Readable callee matched without a seed" }

    fun fails(relation: String, mode: String, expected: String) {
        run(argument)
        val before = listOf("tiny", "tsv", "coverage.tsv", "context.tsv").associateWith {
            Files.readString(out.resolve("fixture.$it"))
        }
        val error = runCatching { run(relation, mode) }.exceptionOrNull()
        check(error != null && expected in error.message.orEmpty()) { "Expected $expected: $error" }
        before.forEach { (ext, contents) -> check(contents == Files.readString(out.resolve("fixture.$ext"))) }
    }
    fails(argument, "two-arguments", "ambiguous context")
    fails(product, "two-products", "ambiguous context")
    fails(argument.replace("\t0\n", "\t1\n"), "normal", "argument")
    fails(argument.replace("\tvirtual\t", "\tany\t"), "normal", "invocation")
    fails(argument.replace("\twriteLong\t", "\t*\t"), "normal", "external callee")
    fails(argument.replace("external:java/io/DataOutputStream", "external:${prefix}Scope"), "normal", "external callee")
    fails(product.replace("\tF\n", "\tD\n"), "normal", "product")
    println("Verified explicit call arguments, wide slots, named float products, missing seeds, ambiguity and preserved outputs")
}
