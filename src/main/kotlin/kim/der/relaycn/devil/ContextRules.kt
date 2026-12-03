package kim.der.relaycn.devil

import org.objectweb.asm.Opcodes.*
import org.objectweb.asm.Type
import org.objectweb.asm.tree.*
import java.nio.file.Files
import java.nio.file.Path

private data class ContextRule(val parts: List<String>, val source: String)
private data class ContextFieldLookup(val declaration: MemberKey? = null, val complete: Boolean = true)

/** 上下文规则显式声明语义种子和数据流关系，不按配置键自动猜字段名。 */
internal class ContextRules(path: Path) {
    private val rules: List<ContextRule>
    init {
        val lines = Files.readAllLines(path)
        require(lines.firstOrNull() == "context\t1") { "$path: invalid context header" }
        val seen = mutableSetOf<List<String>>()
        rules = lines.drop(1).mapIndexedNotNull { index, line ->
            if (line.isBlank() || line.startsWith('#')) return@mapIndexedNotNull null
            val p = line.split('\t')
            val source = "$path:${index + 2}"
            val count = when (p[0]) { "call-field" -> 12; "parameter-field" -> 8; "return-field" -> 7; else -> 0 }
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
        val fieldNames = names.fieldNames().toMutableMap()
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
            val calleeOwner = if (p[0] == "call-field") owner(p[7]) else null
            val callee = if (p[0] == "call-field") method(calleeOwner, p[8], p[9], source) ?: continue else null
            val flow = flows.getOrPut(scopeMethod) { ContextFlow(scope.name, scopeMethod) }
            val candidates = linkedSetOf<MemberKey>()
            var unprovenReturn = false
            for (insn in scopeMethod.instructions) {
                val ref: FieldInsnNode = when (p[0]) {
                    "return-field" -> {
                        if (insn.opcode !in IRETURN..ARETURN || !flow.reachable(insn)) continue
                        val read = flow.input(insn)
                        // 空对象、-1 等字面哨兵允许与字段返回并存；计算和异源合流必须整条弃权。
                        if (read != null && (read.opcode in ACONST_NULL..DCONST_1 || read.opcode in setOf(BIPUSH, SIPUSH) ||
                            read is LdcInsnNode && (read.cst is Number || read.cst is String))) continue
                        if (read !is FieldInsnNode || read.opcode !in setOf(GETFIELD, GETSTATIC)) {
                            unprovenReturn = true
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
                            if (call.owner != calleeOwner!!.name || call.name != callee!!.name || call.desc != callee.desc) continue
                            if ((call.opcode == INVOKESTATIC) != (callee.access and ACC_STATIC != 0)) continue
                            val key = flow.argument(call, p[10].toInt()) as? LdcInsnNode ?: continue
                            if (key.cst != p[11]) continue
                        }
                        insn
                    }
                }
                val declaration = if (normalizeDescriptor(ref.desc) == p[3]) field(ref).declaration else null
                if (declaration?.owner == target.name) candidates += declaration
                else if (p[0] == "return-field") unprovenReturn = true
            }
            check(candidates.size <= 1) { "$source: ambiguous context ${p[2]}: $candidates" }
            if (unprovenReturn) continue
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
