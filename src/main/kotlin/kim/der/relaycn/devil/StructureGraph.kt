package kim.der.relaycn.devil

import org.objectweb.asm.ConstantDynamic
import org.objectweb.asm.Handle
import org.objectweb.asm.Opcodes.*
import org.objectweb.asm.Type
import org.objectweb.asm.tree.*
import java.security.MessageDigest
import java.util.HexFormat

internal data class StructureKey(val kind: String, val owner: String, val name: String = "", val desc: String = "")
internal data class StructureSelector(val kind: String, val round: Int, val digest: String)

/** 名称仅用于连接输入图；匹配条件包含指令、常量、外部 API 和带位置的读写关系。 */
internal class StructureGraph(val classes: List<ClassNode>) {
    val nodes = linkedMapOf<StructureKey, Any>()
    private val types = classes.associateBy { it.name }
    private val edges = mutableMapOf<StructureKey, MutableList<Pair<String, StructureKey>>>()
    private val base = mutableMapOf<StructureKey, String>()
    val rounds: List<Map<StructureKey, String>>

    private fun type(name: String): String = when {
        name.startsWith('[') -> descriptor(name)
        name in types -> "@internal"
        else -> name
    }
    private fun descriptor(value: String) = Regex("L([^;]+);").replace(value) { "L${type(it.groupValues[1])};" }
    private fun edge(from: StructureKey, label: String, to: StructureKey) {
        if (to !in nodes) return
        edges.getOrPut(from) { mutableListOf() }.add("out:$label" to to)
        edges.getOrPut(to) { mutableListOf() }.add("in:$label" to from)
    }
    private fun typeEdges(key: StructureKey, label: String, desc: String) {
        Regex("L([^;]+);").findAll(desc).forEachIndexed { index, match ->
            edge(key, "$label:$index", StructureKey("c", match.groupValues[1]))
        }
    }
    private fun resolve(kind: String, owner: String, name: String, desc: String,
        seen: MutableSet<String> = mutableSetOf()): StructureKey? {
        val key = StructureKey(kind, owner, name, desc)
        if (key in nodes) return key
        if (!seen.add(owner)) return null
        val node = types[owner] ?: return null
        val parents = if (kind == "f") node.interfaces + listOfNotNull(node.superName)
            else listOfNotNull(node.superName) + node.interfaces
        return parents.firstNotNullOfOrNull { resolve(kind, it, name, desc, seen) }
    }
    private fun constant(value: Any?): String = when (value) {
        null -> "null"
        is Type -> "type:${descriptor(value.descriptor)}"
        is Handle -> listOf(value.tag, type(value.owner),
            if (value.owner in types && !value.name.startsWith('<')) "@member" else value.name,
            descriptor(value.desc), value.isInterface).joinToString(":")
        is ConstantDynamic -> error("Structural rules do not yet support ConstantDynamic")
        else -> "${value.javaClass.name}:$value"
    }

    init {
        for (c in classes) {
            nodes[StructureKey("c", c.name)] = c
            c.fields.forEach { nodes[StructureKey("f", c.name, it.name, it.desc)] = it }
            c.methods.forEach { nodes[StructureKey("m", c.name, it.name, it.desc)] = it }
        }
        for ((key, node) in nodes) {
            val parts = mutableListOf(key.kind)
            when (node) {
                is ClassNode -> {
                    parts += listOf(node.access.toString(), type(node.superName.orEmpty()))
                    parts += node.interfaces.map(::type).sorted()
                    node.superName?.let { edge(key, "super", StructureKey("c", it)) }
                    node.interfaces.forEach { edge(key, "interface", StructureKey("c", it)) }
                }
                is FieldNode -> {
                    parts += listOf(node.access.toString(), descriptor(node.desc), constant(node.value))
                    edge(key, "owner", StructureKey("c", key.owner))
                    typeEdges(key, "descriptor", node.desc)
                }
                is MethodNode -> {
                    parts += listOf(node.access.toString(), descriptor(node.desc),
                        if (node.name.startsWith('<')) node.name else "@member")
                    edge(key, "owner", StructureKey("c", key.owner))
                    typeEdges(key, "descriptor", node.desc)
                    val positions = mutableMapOf<AbstractInsnNode, Int>()
                    var offset = 0
                    node.instructions.forEach { positions[it] = offset; if (it.opcode >= 0) offset++ }
                    node.instructions.filter { it.opcode >= 0 }.forEachIndexed { index, insn ->
                        parts += "opcode:${insn.opcode}"
                        when (insn) {
                            is IntInsnNode -> parts += "int:${insn.operand}"
                            is VarInsnNode -> parts += "var:${insn.`var`}"
                            is IincInsnNode -> parts += "increment:${insn.`var`}:${insn.incr}"
                            is JumpInsnNode -> parts += "jump:${positions.getValue(insn.label)}"
                            is TableSwitchInsnNode -> parts += "switch:${insn.min}:${insn.max}:${positions.getValue(insn.dflt)}:" +
                                insn.labels.joinToString(",") { positions.getValue(it).toString() }
                            is LookupSwitchInsnNode -> parts += "lookup:${insn.keys}:${positions.getValue(insn.dflt)}:" +
                                insn.labels.joinToString(",") { positions.getValue(it).toString() }
                            is TypeInsnNode -> {
                                parts += "type:${type(insn.desc)}"
                                typeEdges(key, "type:$index", if (insn.desc.startsWith('[')) insn.desc else "L${insn.desc};")
                            }
                            is MultiANewArrayInsnNode -> {
                                parts += "array:${descriptor(insn.desc)}:${insn.dims}"
                                typeEdges(key, "array:$index", insn.desc)
                            }
                            is LdcInsnNode -> {
                                parts += "constant:${constant(insn.cst)}"
                                if (insn.cst is Type) typeEdges(key, "literal:$index", (insn.cst as Type).descriptor)
                                require(insn.cst !is Handle) { "Structural rules do not yet support LDC method handles" }
                            }
                            is FieldInsnNode -> reference(key, index, "f", insn.owner, insn.name, insn.desc, parts)
                            is MethodInsnNode -> {
                                reference(key, index, "m", insn.owner, insn.name, insn.desc, parts)
                                parts += "interface:${insn.itf}"
                            }
                            is InvokeDynamicInsnNode -> error("Structural rules do not yet support invokedynamic")
                        }
                    }
                    for (handler in node.tryCatchBlocks) {
                        parts += "catch:${positions.getValue(handler.start)}:${positions.getValue(handler.end)}:" +
                            "${positions.getValue(handler.handler)}:${type(handler.type.orEmpty())}"
                        handler.type?.let { edge(key, "catch", StructureKey("c", it)) }
                    }
                    // 同一输入内的重写关系可以消除空方法和同体 getter 的歧义。
                    if (!node.name.startsWith('<') && node.access and (ACC_PRIVATE or ACC_STATIC) == 0) {
                        val seen = mutableSetOf<String>()
                        fun parents(owner: String) {
                            if (!seen.add(owner)) return
                            val parent = types[owner] ?: return
                            val inherited = parent.methods.singleOrNull { it.name == node.name && it.desc == node.desc }
                            if (inherited != null && inherited.access and (ACC_PRIVATE or ACC_STATIC) == 0 &&
                                (inherited.access and (ACC_PUBLIC or ACC_PROTECTED) != 0 ||
                                    owner.substringBeforeLast('/') == key.owner.substringBeforeLast('/'))) {
                                edge(key, "override", StructureKey("m", owner, inherited.name, inherited.desc))
                            }
                            parent.superName?.let(::parents); parent.interfaces.forEach(::parents)
                        }
                        types.getValue(key.owner).superName?.let(::parents)
                        types.getValue(key.owner).interfaces.forEach(::parents)
                    }
                }
            }
            base[key] = digest(parts)
        }
        val values = mutableListOf(base.toMap())
        repeat(3) {
            val previous = values.last()
            values += nodes.keys.associateWith { key ->
                digest(listOf(base.getValue(key)) + edges[key].orEmpty().map { (label, other) ->
                    "$label:${previous.getValue(other)}"
                }.sorted())
            }
        }
        rounds = values
    }

    private fun reference(key: StructureKey, index: Int, kind: String, owner: String, name: String,
        desc: String, parts: MutableList<String>) {
        parts += listOf("reference:$kind", type(owner),
            if (owner in types && !name.startsWith('<')) "@member" else name, descriptor(desc))
        resolve(kind, owner, name, desc)?.let { edge(key, "reference:$index", it) }
        edge(key, "reference-owner:$index", StructureKey("c", owner))
        typeEdges(key, "reference-type:$index", desc)
    }

    companion object {
        // 长度前缀避免常量里的分隔符制造同一种序列；摘要只作特征索引，不用作输出名字。
        private fun digest(parts: List<String>): String {
            val digest = MessageDigest.getInstance("SHA-256")
            for (part in parts) {
                val bytes = part.encodeToByteArray()
                digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array())
                digest.update(bytes)
            }
            return HexFormat.of().formatHex(digest.digest())
        }
    }
}
