package kim.der.relaycn.devil

import org.objectweb.asm.Opcodes.*
import org.objectweb.asm.tree.*

internal data class MethodRule(val owner: String, val method: String, val anchors: Set<String>)
