package kim.der.relaycn.devil

import org.objectweb.asm.Opcodes.*
import org.objectweb.asm.tree.*

internal data class StructureKey(val kind: String, val owner: String, val name: String = "", val desc: String = "")
