package kim.der.relaycn.devil

import org.objectweb.asm.Opcodes.*
import org.objectweb.asm.Type
import org.objectweb.asm.tree.*
import java.nio.file.Files
import java.nio.file.Path

private val contextInvocations = mapOf("virtual" to INVOKEVIRTUAL, "static" to INVOKESTATIC, "interface" to INVOKEINTERFACE)

private fun AbstractInsnNode?.fieldRead(): FieldInsnNode? =
    (this as? FieldInsnNode)?.takeIf { it.opcode == GETFIELD || it.opcode == GETSTATIC }

private fun AbstractInsnNode?.literal(): Boolean = this != null &&
    (opcode in ACONST_NULL..DCONST_1 || opcode in setOf(BIPUSH, SIPUSH) ||
        this is LdcInsnNode && (cst is Number || cst is String))

/** 上下文规则显式声明语义种子和数据流关系，不按配置键自动猜字段名。 */
internal class ContextRules(path: Path) {
    private data class ContextRule(val parts: List<String>, val source: String)
    private data class ContextFieldLookup(val declaration: MemberKey? = null, val complete: Boolean = true)

    private val rules: List<ContextRule>
    init {
        val lines = Files.readAllLines(path)
        require(lines.firstOrNull() == "context\t1") { "$path: invalid context header" }
        val seen = mutableSetOf<List<String>>()
        rules = lines.drop(1).mapIndexedNotNull { index, line ->
            if (line.isBlank() || line.startsWith('#')) return@mapIndexedNotNull null
            val p = line.split('\t')
            val source = "$path:${index + 2}"
            val count = when (p[0]) {
                "call-field", "argument-field" -> 12
                "parameter-field" -> 8
                "return-field" -> 7
                "return-product-field" -> 10
                else -> 0
            }
            require(count > 0 && p.size == count && p.none(String::isEmpty)) { "$source: invalid context rule" }
            val internalName = Regex("[A-Za-z_$][A-Za-z0-9_$]*(?:/[A-Za-z_$][A-Za-z0-9_$]*)*")
            val memberName = Regex("[a-z][A-Za-z0-9]*")
            require(internalName.matches(p[1]) && internalName.matches(p[4]) && memberName.matches(p[2]) &&
                memberName.matches(p[5]) && fieldDescriptor.matches(p[3]) && methodDescriptor.matches(p[6])) {
                "$source: invalid context name or descriptor"
            }
            if (p[0] == "call-field") {
                require(internalName.matches(p[7]) && (memberName.matches(p[8]) || p[8] == "*") && methodDescriptor.matches(p[9]) &&
                    Type.getReturnType(p[9]).sort != Type.VOID) { "$source: invalid context callee" }
                val args = Type.getArgumentTypes(p[9])
                val argument = p[10].toIntOrNull()
                require(argument != null && argument in args.indices && args[argument].descriptor == "Ljava/lang/String;") {
                    "$source: invalid key argument"
                }
            } else if (p[0] == "argument-field") {
                val external = p[7].startsWith("external:")
                val calleeName = p[7].removePrefix("external:")
                require(internalName.matches(calleeName) && methodDescriptor.matches(p[9]) &&
                    (memberName.matches(p[8]) || !external && p[8] == "*")) {
                    "$source: invalid ${if (external) "external " else ""}callee"
                }
                // 外部API必须显式选择；禁止把游戏类或归一化描述符伪装成原名回退。
                require(!external || (normalizeDescriptor("L$calleeName;") == "L$calleeName;" &&
                    calleeName !in setOf("game", "rudp") && normalizeDescriptor(p[9]) == p[9] &&
                    "Lgame;" !in p[9] && "Lrudp;" !in p[9])) { "$source: invalid external callee" }
                require(p[10] in contextInvocations) { "$source: invalid invocation kind" }
                require(p[11].toIntOrNull() in Type.getArgumentTypes(p[9]).indices) { "$source: invalid call argument" }
            } else if (p[0] == "return-product-field") {
                require(p[3] == "F" && Type.getReturnType(p[6]).descriptor == "F" && p[9] == "F" &&
                    internalName.matches(p[7]) && memberName.matches(p[8])) { "$source: invalid float product" }
            } else if (p[0] == "parameter-field") {
                require(p[7].toIntOrNull() in Type.getArgumentTypes(p[6]).indices) { "$source: invalid parameter argument" }
            } else require(Type.getReturnType(p[6]).sort != Type.VOID) { "$source: void return source" }
            require(seen.add(p)) { "$source: duplicate context rule" }
            ContextRule(p, source)
        }
    }

    fun contribute(classes: List<ClassNode>, names: NamedMappings) {
        val types = classes.associateBy { it.name }
        val classNames = names.classNames()
        val methodNames = names.methodNames()
        val seedFields = names.fieldNames()
        val fieldNames = seedFields.toMutableMap()
        val flows = mutableMapOf<MethodNode, ContextFlow>()
        fun owner(named: String) = classes.singleOrNull { classNames[it.name] == named }
        fun method(owner: ClassNode?, named: String, desc: String, source: String): MethodNode? {
            val hits = owner?.methods.orEmpty().filter {
                (named == "*" || methodNames[MemberKey(owner!!.name, it.name, it.desc)] == named) &&
                    normalizeDescriptor(it.desc) == desc
            }
            check(hits.size <= 1) { "$source: ambiguous context method $named$desc" }
            return hits.singleOrNull()
        }
        fun field(ref: FieldInsnNode, owner: String = ref.owner, seen: Set<String> = emptySet()): ContextFieldLookup {
            if (owner in seen) return ContextFieldLookup(complete = false)
            val type = types[owner] ?: return ContextFieldLookup(complete = false)
            if (type.fields.any { it.name == ref.name && it.desc == ref.desc }) {
                return ContextFieldLookup(MemberKey(owner, ref.name, ref.desc))
            }
            val interfaces = type.interfaces.map { field(ref, it, seen + owner) }
            val declarations = interfaces.mapNotNull { it.declaration }.distinct()
            check(declarations.size <= 1) { "Ambiguous context field declaration: ${ref.owner}.${ref.name}" }
            // JVM 先查接口再查父类；缺失接口可能遮住同名字段，不能当作“没有字段”跳过。
            if (interfaces.any { !it.complete }) return ContextFieldLookup(complete = false)
            declarations.singleOrNull()?.let { return ContextFieldLookup(it) }
            if (type.access and ACC_INTERFACE != 0) return ContextFieldLookup()
            return type.superName?.let { field(ref, it, seen + owner) } ?: ContextFieldLookup()
        }

        for ((p, source) in rules) {
            val target = owner(p[1]) ?: continue
            val scope = owner(p[4]) ?: continue
            val scopeMethod = method(scope, p[5], p[6], source) ?: continue
            val hasCallee = p[0] == "call-field" || p[0] == "argument-field"
            val external = p[0] == "argument-field" && p[7].startsWith("external:")
            val calleeOwner = if (hasCallee && !external) owner(p[7]) else null
            val callee = if (hasCallee && !external) method(calleeOwner, p[8], p[9], source) ?: continue else null
            val factor = if (p[0] == "return-product-field") {
                val factorOwner = owner(p[7]) ?: continue
                val hits = factorOwner.fields.map { MemberKey(factorOwner.name, it.name, it.desc) }
                    .filter { seedFields[it] == p[8] && it.desc == p[9] }
                check(hits.size <= 1) { "$source: ambiguous context factor ${p[8]}" }
                hits.singleOrNull() ?: continue
            } else null
            fun matchesCall(call: MethodInsnNode): Boolean {
                if (external) {
                    return call.owner == p[7].removePrefix("external:") && call.name == p[8] && call.desc == p[9]
                }
                return call.owner == calleeOwner!!.name && call.name == callee!!.name && call.desc == callee.desc &&
                    (call.opcode == INVOKESTATIC) == (callee.access and ACC_STATIC != 0)
            }
            val flow = flows.getOrPut(scopeMethod) { ContextFlow(scope.name, scopeMethod) }
            val candidates = linkedSetOf<MemberKey>()
            val returnsField = p[0] == "return-field" || p[0] == "return-product-field"
            var unprovenSource = false
            for (insn in scopeMethod.instructions) {
                val ref: FieldInsnNode = when (p[0]) {
                    "return-field", "return-product-field" -> {
                        if (insn.opcode !in IRETURN..ARETURN || !flow.reachable(insn)) continue
                        val read = flow.input(insn)
                        // 空对象、-1 等字面哨兵允许与字段返回并存；计算和异源合流必须整条弃权。
                        if (read.literal()) continue
                        val value = if (p[0] == "return-field") read.fieldRead() else if (read?.opcode == FMUL) {
                            val left = flow.input(read, 1).fieldRead()
                            val right = flow.input(read).fieldRead()
                            // 只拆这一层FMUL；另一侧必须解析到已确认的乘数字段，不能把算术设为透明。
                            val leftKey = left?.let { field(it).declaration }
                            val rightKey = right?.let { field(it).declaration }
                            when {
                                leftKey == factor && rightKey != factor -> right
                                rightKey == factor && leftKey != factor -> left
                                else -> null
                            }
                        } else null
                        if (value == null) {
                            unprovenSource = true
                            continue
                        }
                        value
                    }
                    "argument-field" -> {
                        val call = insn as? MethodInsnNode ?: continue
                        if (call.opcode != contextInvocations.getValue(p[10]) || !matchesCall(call) ||
                            !flow.reachable(call)) continue
                        val argument = flow.argument(call, p[11].toInt())
                        // 同一sink可能在不同分支写入；未知路径不能被另一条明确字段路径掩盖。
                        if (argument.literal()) continue
                        val read = argument.fieldRead()
                        if (read == null) {
                            unprovenSource = true
                            continue
                        }
                        read
                    }
                    else -> {
                        if (insn !is FieldInsnNode || insn.opcode !in setOf(PUTFIELD, PUTSTATIC)) continue
                        if (p[0] == "parameter-field") {
                            if (!flow.parameter(insn, p[7].toInt())) continue
                        } else {
                            val call = flow.input(insn) as? MethodInsnNode ?: continue
                            // 先在明确的语义类内唯一选择 callee，再核对实际调用，不能任取同签名调用。
                            if (!matchesCall(call)) continue
                            val key = flow.argument(call, p[10].toInt()) as? LdcInsnNode ?: continue
                            if (key.cst != p[11]) continue
                        }
                        insn
                    }
                }
                val declaration = if (normalizeDescriptor(ref.desc) == p[3]) field(ref).declaration else null
                if (declaration?.owner == target.name) candidates += declaration
                else if (returnsField || p[0] == "argument-field") unprovenSource = true
            }
            check(candidates.size <= 1) { "$source: ambiguous context ${p[2]}: $candidates" }
            if (unprovenSource) continue
            val selected = candidates.singleOrNull() ?: continue
            val existing = fieldNames[selected]
            check(existing == null || existing == p[2]) { "$source: Context field conflict: $selected: $existing / ${p[2]}" }
            if (existing == null) {
                val alias = checkNotNull(names.alias(target.name))
                names.field(alias, p[2], target.fields.single { it.name == selected.name && it.desc == selected.desc })
                fieldNames[selected] = p[2]
            }
            val detail = p.drop(7).joinToString(" ").ifEmpty { "-" }
            names.contextEvidence += listOf(p[1] + "." + p[2], selected.owner, selected.name, selected.desc,
                p[0], scope.name, scopeMethod.name, scopeMethod.desc, detail).joinToString("\t")
        }
    }
}
