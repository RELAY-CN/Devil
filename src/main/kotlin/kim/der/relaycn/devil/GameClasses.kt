package kim.der.relaycn.devil

import org.objectweb.asm.tree.ClassNode

internal data class GameClasses(val nodes: List<ClassNode>, val sha256: String)
