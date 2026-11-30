package kim.der.relaycn.devil

import org.objectweb.asm.Opcodes.*
import org.objectweb.asm.Type
import org.objectweb.asm.tree.*

private const val DESKTOP = "com/corrodinggames/rts/java/"
internal data class MethodRule(val owner: String, val method: String, val anchors: Set<String>)

private fun MethodNode.code() = instructions.filter { it.opcode >= 0 }
private fun MethodNode.calls(owner: String, name: String) =
    instructions.filterIsInstance<MethodInsnNode>().any { it.owner == owner && it.name == name }
private fun MethodNode.strings() = instructions.filterIsInstance<LdcInsnNode>().mapNotNull { it.cst as? String }
private fun MethodNode.hasCode(vararg opcodes: Int) = code().map { it.opcode } == opcodes.toList()

private fun <T> Iterable<T>.only(label: String, predicate: (T) -> Boolean): T {
    val hits = filter(predicate)
    check(hits.size == 1) { "$label: expected one match, found ${hits.size}" }
    return hits.single()
}

/** 先从类本身的职责定位 owner，再允许方法和字段在这些 owner 中取名。 */
internal class DesktopNames(classes: List<ClassNode>, rules: List<MethodRule>) {
    private val launcher = classes.only("DesktopLauncher") { type ->
        type.methods.any { it.name == "main" && it.desc == "([Ljava/lang/String;)V" &&
            it.access and (ACC_PUBLIC or ACC_STATIC) == (ACC_PUBLIC or ACC_STATIC) } &&
            type.methods.any { it.calls("org/lwjgl/opengl/Display", "setResizable") }
    }
    private val renderer = classes.only("SlickRenderer") { type ->
        type.methods.any { it.calls("org/newdawn/slick/Graphics", "setDrawMode") } &&
            type.methods.any { it.calls("org/newdawn/slick/UnicodeFont", "loadGlyphs") }
    }
    private val fontKey = classes.only("FontKey") { type ->
        type.methods.any { it.name == "toString" && it.desc == "()Ljava/lang/String;" &&
            it.strings().any { text -> text.startsWith("FontKey:(size:") } } &&
            type.fields.any { it.desc == "Lorg/newdawn/slick/Font;" }
    }
    private val timing = classes.only("GameTiming") { type ->
        type.methods.any { it.desc == "(J)F" && it.calls("java/lang/System", "nanoTime") &&
            it.instructions.filterIsInstance<LdcInsnNode>().any { ldc -> ldc.cst == 1_000_000f } } &&
            type.methods.any { it.desc == "(JJ)D" && it.hasCode(LLOAD, LLOAD, LSUB, L2D, LDC, DDIV, DRETURN) }
    }
    private val owners = mapOf("DesktopLauncher" to launcher, "SlickRenderer" to renderer, "FontKey" to fontKey,
        "GameTiming" to timing)
    val methods = rules.associateWith { rule ->
        owners.getValue(rule.owner).methods.only("${rule.owner}.${rule.method}") {
            it.strings().containsAll(rule.anchors)
        }
    }.toMutableMap()
    fun owner(rule: MethodRule) = owners.getValue(rule.owner).name

    private val fields = mutableMapOf<Pair<String, String>, FieldInsnNode>()
    private val parameters = mutableMapOf<MethodNode, Map<Int, String>>()

    init {
        require(methods.size == rules.size && rules.distinctBy { it.owner to it.method }.size == rules.size)
        val now = timing.methods.only("nowNanos") { it.desc == "()J" && it.access and ACC_STATIC != 0 &&
            it.hasCode(INVOKESTATIC, LRETURN) && it.calls("java/lang/System", "nanoTime") }
        val elapsed = timing.methods.only("elapsedMillisSince") { it.desc == "(J)F" && it.access and ACC_STATIC != 0 &&
            it.hasCode(INVOKESTATIC, LLOAD, LSUB, L2F, LDC, FDIV, FRETURN) && it.calls("java/lang/System", "nanoTime") &&
            (it.code()[1] as VarInsnNode).`var` == 0 && (it.code()[4] as LdcInsnNode).cst == 1_000_000f }
        val between = timing.methods.only("millisBetween") {
            val code = it.code()
            it.desc == "(JJ)D" && it.access and ACC_STATIC != 0 && it.hasCode(LLOAD, LLOAD, LSUB, L2D, LDC, DDIV, DRETURN) &&
                (code[0] as VarInsnNode).`var` == 2 && (code[1] as VarInsnNode).`var` == 0 &&
                (code[4] as LdcInsnNode).cst == 1_000_000.0
        }
        for ((name, method) in mapOf("nowNanos" to now, "elapsedMillisSince" to elapsed, "millisBetween" to between)) {
            methods[MethodRule("GameTiming", name, emptySet())] = method
        }
        require(methods.values.distinct().size == methods.size) { "Two semantic names select the same method" }
        parameters[elapsed] = mapOf(0 to "startNanos")
        parameters[between] = mapOf(0 to "startNanos", 2 to "endNanos")
        val named = methods.entries.associate { "${it.key.owner}.${it.key.method}" to it.value }
        val startup = named.getValue("DesktopLauncher.startDesktop")
        val main = launcher.methods.single { it.name == "main" && it.desc == "([Ljava/lang/String;)V" }
        val entry = main.code()
        check(startup.desc == main.desc && startup.access and ACC_STATIC == 0)
        entry.windowed(2).only("main(args) -> startDesktop(args)") { (arg, call) ->
            arg is VarInsnNode && arg.opcode == ALOAD && arg.`var` == 0 &&
                call is MethodInsnNode && call.opcode == INVOKEVIRTUAL &&
                call.owner == launcher.name && call.name == startup.name && call.desc == startup.desc
        }
        parameters[startup] = mapOf(1 to "args")

        val console = named.getValue("DesktopLauncher.readConsoleCommands").code()
        val increment = console.windowed(4).only("stdin error counter increment") { (read, one, add, write) ->
            read is FieldInsnNode && read.opcode == GETFIELD && read.owner == launcher.name && read.desc == "I" &&
                one.opcode == ICONST_1 && add.opcode == IADD && write is FieldInsnNode && write.opcode == PUTFIELD &&
                write.owner == read.owner && write.name == read.name && write.desc == read.desc
        }
        field("DesktopLauncher", "stdinErrorCount", increment.first())

        val font = named.getValue("SlickRenderer.getOrCreateFont")
        val keyType = Type.getObjectType(fontKey.name)
        check(font.desc == Type.getMethodDescriptor(keyType, keyType, Type.BOOLEAN_TYPE))
        val code = font.code()
        val cache = code.windowed(2).only("font cache lookup") { (read, use) ->
            read is FieldInsnNode && read.opcode == GETFIELD && read.owner == renderer.name &&
                use is MethodInsnNode && use.owner == "java/util/ArrayList" && use.name == "iterator"
        }.first() as FieldInsnNode
        check(code.windowed(3).any { (read, arg, use) ->
            read is FieldInsnNode && read.owner == cache.owner && read.name == cache.name && read.desc == cache.desc &&
                read.opcode == GETFIELD && arg is VarInsnNode && arg.opcode == ALOAD && arg.`var` == 1 &&
                use is MethodInsnNode && use.owner == "java/util/ArrayList" && use.name == "add"
        })
        field("SlickRenderer", "fontCache", cache)
        parameters[font] = mapOf(1 to "fontKey")

        val size = code.windowed(3).only("Font.deriveFont(size)") { (read, convert, derive) ->
            read is FieldInsnNode && read.opcode == GETFIELD && read.desc == "I" && convert.opcode == I2F &&
                derive is MethodInsnNode && derive.owner == "java/awt/Font" && derive.name == "deriveFont" &&
                derive.desc == "(F)Ljava/awt/Font;"
        }.first()
        field("FontKey", "size", size)
        for ((name, path) in mapOf("bold" to "font/Roboto-Bold.ttf", "fallback" to "font/DroidSansFallback.ttf")) {
            val guard = code.windowed(3).only("guard for $path") { (read, branch, literal) ->
                read is FieldInsnNode && read.opcode == GETFIELD && read.desc == "Z" &&
                    branch.opcode == IFEQ && literal is LdcInsnNode && literal.cst == path
            }
            field("FontKey", name, guard.first())
        }
        field("FontKey", "font", code.only("cached Slick Font") {
            it is FieldInsnNode && it.opcode == PUTFIELD && it.owner == fontKey.name && it.desc == "Lorg/newdawn/slick/Font;"
        })
    }

    private fun field(owner: String, name: String, instruction: AbstractInsnNode) {
        val ref = instruction as FieldInsnNode
        val type = owners.getValue(owner)
        check(type.name == ref.owner && type.fields.count { it.name == ref.name && it.desc == ref.desc } == 1)
        check(fields.values.none { it.owner == ref.owner && it.name == ref.name && it.desc == ref.desc })
        fields[owner to name] = ref
    }

    fun tiny(): String = buildString {
        appendLine("tiny\t2\t0\tofficial\tnamed")
        for ((alias, type) in owners.toSortedMap()) {
            val pkg = if (alias == "GameTiming") "com/corrodinggames/rts/gameFramework/" else DESKTOP
            appendLine("c\t${type.name}\t$pkg$alias")
            for ((key, field) in fields.entries.filter { it.key.first == alias }.sortedBy { it.key.second }) {
                appendLine("\tf\t${field.desc}\t${field.name}\t${key.second}")
            }
            for ((rule, method) in methods.entries.filter { it.key.owner == alias }.sortedBy { it.key.method }) {
                appendLine("\tm\t${method.desc}\t${method.name}\t${rule.method}")
                parameters[method]?.forEach { (slot, name) -> appendLine("\t\tp\t$slot\t\t$name") }
            }
        }
    }
}
