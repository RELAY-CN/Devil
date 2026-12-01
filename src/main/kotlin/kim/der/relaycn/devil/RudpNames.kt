package kim.der.relaycn.devil

import org.objectweb.asm.Opcodes.*
import org.objectweb.asm.tree.*

/** 上游 RUDP 的段类型常量、继承关系和参数读写同时成立，才恢复名称。 */
internal fun addRudpNames(classes: List<ClassNode>, names: NamedMappings) {
    val segment = names.owner("Segment")
    val byName = classes.associateBy { it.name }
    fun isSegment(type: ClassNode): Boolean {
        val visited = mutableSetOf<String>()
        var current: ClassNode? = type
        while (current != null && visited.add(current.name)) {
            if (current.name == segment.name) return true
            current = byName[current.superName]
        }
        return false
    }
    val family = classes.filter(::isSegment)
    val typeMethod = segment.methods.one("Segment.type") {
        it.desc == "()Ljava/lang/String;" && it.access and ACC_ABSTRACT != 0
    }
    names.method("Segment", "getType", typeMethod, "bytecode")
    val members = linkedMapOf("Segment" to segment)
    for (tag in listOf("ACK", "DAT", "EAK", "FIN", "NUL", "RST", "SYN")) {
        val type = family.one("${tag}Segment") { type ->
            type.methods.any { method ->
                val code = method.instructions.filter { it.opcode >= 0 }
                method.name == typeMethod.name && method.desc == typeMethod.desc && code.size == 2 &&
                    (code[0] as? LdcInsnNode)?.cst == tag && code[1].opcode == ARETURN
            }
        }
        val alias = "${tag}Segment"
        names.type(alias, type, "net/rudp/impl/$alias")
        names.method(alias, "getType", type.methods.single { it.name == typeMethod.name && it.desc == typeMethod.desc }, "bytecode")
        members[alias] = type
    }
    check(family.size == members.size) { "Unexpected RUDP segment subclass" }
    val serialize = segment.methods.one("Segment.getBytes") { it.desc == "()[B" }
    val parse = segment.methods.one("Segment.parseBytes") { it.desc == "([BII)V" }
    for ((alias, type) in members) {
        // 只传播真实存在的 override；没有声明的方法由 JVM 继承基类实现。
        for ((base, named) in listOf(serialize to "getBytes", parse to "parseBytes")) {
            type.methods.filter { it.name == base.name && it.desc == base.desc }.forEach {
                names.method(alias, named, it, "bytecode", if (named == "parseBytes")
                    mapOf(1 to "buffer", 2 to "offset", 3 to "length") else emptyMap())
            }
        }
    }
    fun assignFields(alias: String, method: MethodNode, parameters: Map<Int, String>) {
        val type = names.owner(alias)
        val code = method.instructions.filter { it.opcode >= 0 }
        for ((slot, name) in parameters) {
            val assignment = code.windowed(3).one("$alias.$name assignment") { (self, value, write) ->
                self is VarInsnNode && self.opcode == ALOAD && self.`var` == 0 &&
                    value is VarInsnNode && value.opcode == ILOAD && value.`var` == slot &&
                    write is FieldInsnNode && write.opcode == PUTFIELD && write.owner == type.name && write.desc == "I"
            }.last() as FieldInsnNode
            names.field(alias, name, type.fields.single { it.name == assignment.name && it.desc == assignment.desc })
        }
    }
    val init = segment.methods.one("Segment.initializeHeader") { it.desc == "(III)V" }
    val header = mapOf(1 to "flags", 2 to "sequenceNumber", 3 to "headerLength")
    assignFields("Segment", init, header)
    names.method("Segment", "initializeHeader", init, "bytecode", header)
    val ack = segment.methods.one("Segment.setAck") {
        it.desc == "(I)V" && it.instructions.any { instruction -> instruction.opcode == IOR }
    }
    assignFields("Segment", ack, mapOf(1 to "ackNumber"))
    names.method("Segment", "setAck", ack, "bytecode", mapOf(1 to "ackNumber"))

    val profile = names.owner("ReliableSocketProfile")
    val configure = profile.methods.one("ReliableSocketProfile.configure") {
        it.name != "<init>" && it.desc == "(IIIIIIIIIII)V"
    }
    val parameters = listOf("maxSendQueueSize", "maxRecvQueueSize", "maxSegmentSize", "maxOutstandingSegs",
        "maxRetrans", "maxCumulativeAcks", "maxOutOfSequence", "maxAutoReset", "nullSegmentTimeout",
        "retransmissionTimeout", "cumulativeAckTimeout")
    val slots = parameters.mapIndexed { index, name -> index + 1 to name }.toMap()
    val code = configure.instructions.filter { it.opcode >= 0 }
    for ((slot, parameter) in slots) {
        // 错误消息参数紧跟对应 JVM 槽位，再沿赋值恢复字段；不依赖字段顺序或混淆名。
        check(code.windowed(2).count { (literal, arg) ->
            literal is LdcInsnNode && literal.cst == parameter && arg is VarInsnNode && arg.opcode == ILOAD && arg.`var` == slot
        } == 1) { "ReliableSocketProfile.$parameter validation slot" }
    }
    assignFields("ReliableSocketProfile", configure, slots)
    names.method("ReliableSocketProfile", "configure", configure, "bytecode", slots)
}
