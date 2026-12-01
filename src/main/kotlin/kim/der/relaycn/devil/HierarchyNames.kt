package kim.der.relaycn.devil

import org.objectweb.asm.Opcodes.*
import org.objectweb.asm.tree.ClassNode

/** 沿真实的虚方法声明传播名称；静态、私有和不同包的包级方法不构成重写。 */
internal fun completeHierarchy(classes: List<ClassNode>, names: NamedMappings) {
    val byName = classes.associateBy { it.name }
    val parentCache = mutableMapOf<String, Set<String>>()
    fun ancestors(name: String, visiting: Set<String> = emptySet()): Set<String> {
        parentCache[name]?.let { return it }
        check(name !in visiting) { "Cyclic hierarchy: $name" }
        val type = byName[name] ?: return emptySet()
        val parents = (type.interfaces + listOfNotNull(type.superName)).filter { it in byName }
        return (parents + parents.flatMap { ancestors(it, visiting + name) }).toSet().also { parentCache[name] = it }
    }
    val methods = classes.flatMap { type -> type.methods.filter {
        !it.name.startsWith('<') && it.access and (ACC_PRIVATE or ACC_STATIC) == 0
    }.map { MemberKey(type.name, it.name, it.desc) to it } }.toMap()
    val groups = methods.keys.associateWith { it }.toMutableMap()
    fun root(key: MemberKey): MemberKey {
        val parent = groups.getValue(key)
        if (parent == key) return key
        return root(parent).also { groups[key] = it }
    }
    fun join(a: MemberKey, b: MemberKey) { groups[root(a)] = root(b) }
    for (type in classes) {
        val visible = (ancestors(type.name) + type.name).flatMap { parent ->
            byName.getValue(parent).methods.mapNotNull { method ->
                val key = MemberKey(parent, method.name, method.desc)
                if (key !in methods) null
                else if (method.access and (ACC_PUBLIC or ACC_PROTECTED) != 0 ||
                    parent.substringBeforeLast('/') == type.name.substringBeforeLast('/')) key else null
            }
        }.groupBy { it.name to it.desc }
        visible.values.forEach { keys -> keys.drop(1).forEach { join(keys.first(), it) } }
    }
    val mapped = names.methodNames()
    for (members in methods.keys.groupBy(::root).values) {
        val targets = members.mapNotNull { mapped[it] }.distinct()
        check(targets.size <= 1) { "Override name conflict: $members -> $targets" }
        if (targets.isEmpty()) continue
        for (key in members.filter { it !in mapped }) {
            val alias = names.alias(key.owner) ?: key.owner.also { names.type(it, byName.getValue(it), it) }
            names.method(alias, targets.single(), methods.getValue(key), "override")
        }
    }
    // 包移动时，未单独命名的内部类必须跟随外部类，保留其原有后缀。
    val classNames = names.classNames().toMutableMap()
    for (type in classes.sortedBy { it.name.count { ch -> ch == '$' } }) {
        if ('$' !in type.name || classNames[type.name]?.let { it != type.name } == true) continue
        val outer = type.name.substringBeforeLast('$')
        val target = classNames[outer] ?: continue
        val nested = target + "$" + type.name.substringAfterLast('$')
        names.followOuter(type, nested)
        classNames[type.name] = nested
    }
}
