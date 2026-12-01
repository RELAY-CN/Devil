package kim.der.relaycn.devil

import org.objectweb.asm.Opcodes.*
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.MethodInsnNode

/** 改名不能让同一条成员访问解析到另一个声明，尤其不能撞上子类的静态字段。 */
internal fun checkBindings(classes: List<ClassNode>, names: NamedMappings) {
    val types = classes.associateBy { it.name }
    val fields = names.fieldNames()
    val methods = names.methodNames()
    fun resolve(owner: String, name: String, desc: String, field: Boolean, named: Boolean,
        seen: MutableSet<String> = mutableSetOf()): MemberKey? {
        if (!seen.add(owner)) return null
        val type = types[owner] ?: return null
        val entries = if (field) type.fields.map { MemberKey(owner, it.name, it.desc) }
            else type.methods.map { MemberKey(owner, it.name, it.desc) }
        val mapping = if (field) fields else methods
        entries.firstOrNull { it.desc == desc && (if (named) mapping[it] ?: it.name else it.name) == name }?.let { return it }
        val parents = if (field) type.interfaces + listOfNotNull(type.superName)
            else listOfNotNull(type.superName) + type.interfaces
        return parents.firstNotNullOfOrNull { resolve(it, name, desc, field, named, seen) }
    }
    for (type in classes) for (method in type.methods) for (instruction in method.instructions) {
        val key = when (instruction) {
            is FieldInsnNode -> MemberKey(instruction.owner, instruction.name, instruction.desc)
            is MethodInsnNode -> MemberKey(instruction.owner, instruction.name, instruction.desc)
            else -> continue
        }
        val field = instruction is FieldInsnNode
        val before = resolve(key.owner, key.name, key.desc, field, false) ?: continue
        val target = (if (field) fields else methods)[before] ?: before.name
        val after = resolve(key.owner, target, key.desc, field, true)
        check(before == after) { "Member binding changed: ${type.name}.${method.name}: $key -> $before / $after" }
    }
    // 即使当前没有写入该 owner 的调用，也不能意外新增虚方法重写。
    for (type in classes) for (declaration in type.methods) {
        if (declaration.name.startsWith('<')) continue
        val key = MemberKey(type.name, declaration.name, declaration.desc)
        val target = methods[key] ?: key.name
        if (declaration.access and (ACC_STATIC or ACC_PRIVATE) != 0) continue
        val parents = listOfNotNull(type.superName) + type.interfaces
        for (parent in parents) {
            val ancestor = resolve(parent, target, key.desc, false, true) ?: continue
            val ancestorMethod = types.getValue(ancestor.owner).methods.single { it.name == ancestor.name && it.desc == ancestor.desc }
            if (ancestorMethod.access and ACC_PRIVATE != 0) continue
            if (ancestorMethod.access and (ACC_PUBLIC or ACC_PROTECTED) == 0 &&
                ancestor.owner.substringBeforeLast('/') != type.name.substringBeforeLast('/')) continue
            val originalAncestor = resolve(parent, key.name, key.desc, false, false)
            check(ancestor == originalAncestor && ancestorMethod.access and ACC_STATIC == 0) {
                "New override after rename: $key -> $target collides with $ancestor"
            }
        }
    }
}
