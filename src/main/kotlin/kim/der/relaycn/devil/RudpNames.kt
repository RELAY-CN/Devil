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

    fun namedField(alias: String, name: String): FieldNode {
        val type = names.owner(alias)
        val key = names.fieldNames().entries.single { it.key.owner == type.name && it.value == name }.key
        return type.fields.single { it.name == key.name && it.desc == key.desc }
    }
    fun getter(alias: String, fieldName: String, methodName: String) {
        val type = names.owner(alias)
        val field = namedField(alias, fieldName)
        // Android 会内联访问器；仅给仍存在的直接字段读取命名，不创造声明。
        val matches = type.methods.filter { method ->
            val code = method.instructions.filter { it.opcode >= 0 }
            method.desc == "()${field.desc}" && code.size == 3 &&
                (code[0] as? VarInsnNode)?.let { it.opcode == ALOAD && it.`var` == 0 } == true &&
                (code[1] as? FieldInsnNode)?.let {
                    it.opcode == GETFIELD && it.owner == type.name && it.name == field.name && it.desc == field.desc
                } == true && code[2].opcode == if (field.desc == "I") IRETURN else ARETURN
        }
        check(matches.size <= 1) { "$alias.$methodName: ambiguous field getter" }
        matches.singleOrNull()?.let { names.method(alias, methodName, it, "bytecode") }
    }
    getter("Segment", "headerLength", "getLength")
    getter("Segment", "sequenceNumber", "getSequenceNumber")
    val flags = namedField("Segment", "flags")
    val ackNumber = namedField("Segment", "ackNumber")
    val getAck = segment.methods.one("Segment.getAck") { method ->
        val code = method.instructions.filter { it.opcode >= 0 }
        val reads = code.filterIsInstance<FieldInsnNode>()
        method.desc == "()I" && reads.size == 2 && reads.all { it.opcode == GETFIELD && it.owner == segment.name } &&
            reads.map { it.name }.toSet() == setOf(flags.name, ackNumber.name) &&
            code.any { it.opcode == IAND } && code.any { it.opcode == ICONST_M1 } &&
            code.any { it is IntInsnNode && it.operand == 0x40 }
    }
    names.method("Segment", "getAck", getAck, "bytecode")
    // 四个线上头字段之外的唯一整数是重传计数；socket 重传路径递增它，序列化不读取它。
    val headerFields = names.fieldNames().keys.filter { it.owner == segment.name }.map { it.name }.toSet()
    val retries = segment.fields.one("Segment.retransmissionCount") { it.desc == "I" && it.name !in headerFields }
    names.field("Segment", "retransmissionCount", retries)
    getter("Segment", "retransmissionCount", "getRetransmissionCount")
    segment.methods.filter { method ->
        val code = method.instructions.filter { it.opcode >= 0 }
        method.desc == "(I)V" && code.size == 4 &&
            (code[0] as? VarInsnNode)?.let { it.opcode == ALOAD && it.`var` == 0 } == true &&
            (code[1] as? VarInsnNode)?.let { it.opcode == ILOAD && it.`var` == 1 } == true &&
            (code[2] as? FieldInsnNode)?.let {
                it.opcode == PUTFIELD && it.owner == segment.name && it.name == retries.name && it.desc == "I"
            } == true && code[3].opcode == RETURN
    }.also { check(it.size <= 1) { "Segment.setRetransmissionCount: ambiguous setter" } }.singleOrNull()?.let {
        names.method("Segment", "setRetransmissionCount", it, "bytecode", mapOf(1 to "retransmissionCount"))
    }

    val syn = names.owner("SYNSegment")
    val synInit = syn.methods.one("SYNSegment constructor") { it.name == "<init>" && it.desc == "(IIIIIIIIII)V" }
    val synParameters = listOf("maxOutstandingSegs", "maxSegmentSize", "retransmissionTimeout", "cumulativeAckTimeout",
        "nullSegmentTimeout", "maxRetrans", "maxCumulativeAcks", "maxOutOfSequence", "maxAutoReset")
    assignFields("SYNSegment", synInit, synParameters.mapIndexed { index, name -> index + 2 to name }.toMap())
    val synParse = syn.methods.single { it.name == parse.name && it.desc == parse.desc }
    val versionWrite = synParse.instructions.filter { it.opcode >= 0 }.windowed(3).one("SYN version high nibble") {
        it[0].opcode == ICONST_4 && it[1].opcode == IUSHR &&
            (it[2] as? FieldInsnNode)?.let { field ->
                field.opcode == PUTFIELD && field.owner == syn.name && field.desc == "I"
            } == true
    }.last() as FieldInsnNode
    names.field("SYNSegment", "protocolVersion", syn.fields.single { it.name == versionWrite.name })
    val synFields = names.fieldNames().keys.filter { it.owner == syn.name }.map { it.name }.toSet()
    names.field("SYNSegment", "optionFlags", syn.fields.one("SYN option flags at byte 6") {
        it.desc == "I" && it.name !in synFields
    })
    for (alias in listOf("SYNSegment", "ReliableSocketProfile")) {
        for (parameter in parameters) {
            if (alias == "SYNSegment" && parameter !in synParameters) continue
            getter(alias, parameter, "get" + parameter.replaceFirstChar { it.uppercase() })
        }
    }
    for ((alias, fieldName, desc) in listOf(Triple("DATSegment", "data", "[B"), Triple("EAKSegment", "ackedSequences", "[I"))) {
        names.field(alias, fieldName, names.owner(alias).fields.one("$alias.$fieldName") { it.desc == desc })
        getter(alias, fieldName, "get" + fieldName.replaceFirstChar { it.uppercase() })
    }
}
