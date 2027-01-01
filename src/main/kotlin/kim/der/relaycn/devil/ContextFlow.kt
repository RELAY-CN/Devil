package kim.der.relaycn.devil

import org.objectweb.asm.Opcodes.*
import org.objectweb.asm.Type
import org.objectweb.asm.tree.*
import org.objectweb.asm.tree.analysis.Analyzer
import org.objectweb.asm.tree.analysis.SourceInterpreter
import org.objectweb.asm.tree.analysis.SourceValue

internal class ContextFlow(owner: String, val method: MethodNode) {
    /** ASM 负责栈、宽值、控制流和异常边；这里只定义哪些操作保留同一个值来源。 */
    private class OriginInterpreter : SourceInterpreter(ASM9) {
        private val unknown = LabelNode()
        val parameters = mutableMapOf<AbstractInsnNode, Int>()

        override fun newValue(type: Type?): SourceValue? =
            super.newValue(type)?.let { SourceValue(it.size, unknown) }

        override fun newParameterValue(isInstanceMethod: Boolean, local: Int, type: Type): SourceValue =
            SourceValue(type.size, LabelNode().also { parameters[it] = local })

        override fun copyOperation(insn: AbstractInsnNode, value: SourceValue): SourceValue = value

        override fun unaryOperation(insn: AbstractInsnNode, value: SourceValue): SourceValue =
            if (insn.opcode == CHECKCAST) value else super.unaryOperation(insn, value)

        override fun naryOperation(insn: AbstractInsnNode, values: MutableList<out SourceValue>): SourceValue {
            if (insn is MethodInsnNode && insn.opcode == INVOKEVIRTUAL && values.size == 1) {
                val unbox = when (insn.owner) {
                    "java/lang/Boolean" -> "booleanValue" to "Z"
                    "java/lang/Byte" -> "byteValue" to "B"
                    "java/lang/Character" -> "charValue" to "C"
                    "java/lang/Short" -> "shortValue" to "S"
                    "java/lang/Integer" -> "intValue" to "I"
                    "java/lang/Long" -> "longValue" to "J"
                    "java/lang/Float" -> "floatValue" to "F"
                    "java/lang/Double" -> "doubleValue" to "D"
                    else -> null
                }
                if (unbox != null && insn.name == unbox.first && insn.desc == "()${unbox.second}")
                    return SourceValue(Type.getReturnType(insn.desc).size, values.single().insns)
            }
            return super.naryOperation(insn, values)
        }
    }

    private val interpreter = OriginInterpreter()
    private val frames = Analyzer(interpreter).analyze(owner, method)
    private val positions = method.instructions.withIndex().associate { it.value to it.index }

    // 合流必须仍是同一个源指令；不同常量、调用或未知值都不凭相似性合并。
    private fun origin(value: SourceValue?) = value?.insns?.singleOrNull()
    fun reachable(insn: AbstractInsnNode): Boolean = frames[positions.getValue(insn)] != null

    fun input(insn: AbstractInsnNode, fromTop: Int = 0): AbstractInsnNode? {
        val frame = frames[positions.getValue(insn)] ?: return null
        return origin(frame.getStack(frame.stackSize - 1 - fromTop))
    }
    fun argument(call: MethodInsnNode, index: Int): AbstractInsnNode? =
        input(call, Type.getArgumentTypes(call.desc).size - 1 - index)

    fun parameter(insn: AbstractInsnNode, index: Int): Boolean {
        val arguments = Type.getArgumentTypes(method.desc)
        val slot = (if (method.access and ACC_STATIC == 0) 1 else 0) + arguments.take(index).sumOf { it.size }
        return interpreter.parameters[input(insn)] == slot
    }
}
