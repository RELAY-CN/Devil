package kim.der.relaycn.devil

import org.objectweb.asm.tree.MethodNode

internal data class NamedMethod(val owner: String, val method: MethodNode, val name: String,
    val evidence: String, val parameters: Map<Int, String>)
