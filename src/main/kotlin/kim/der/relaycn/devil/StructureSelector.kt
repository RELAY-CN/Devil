package kim.der.relaycn.devil

import org.objectweb.asm.Opcodes.*
import org.objectweb.asm.tree.*

internal data class StructureSelector(val kind: String, val round: Int, val digest: String)
