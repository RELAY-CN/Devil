package kim.der.relaycn.devil

import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldNode
import org.objectweb.asm.tree.MethodNode

internal data class NamedMethod(val owner: String, val method: MethodNode, val name: String,
    val evidence: String, val parameters: Map<Int, String>)
internal data class MemberKey(val owner: String, val name: String, val desc: String)

/** 所有规则共享一个命名表，重复选择和目标名冲突在写入任何产物前失败。 */
internal class NamedMappings(private val classes: List<ClassNode>) {
    private val owners = linkedMapOf<String, Pair<ClassNode, String>>()
    private val fields = linkedMapOf<Pair<String, String>, FieldNode>()
    val methods = mutableListOf<NamedMethod>()

    fun owner(alias: String) = owners.getValue(alias).first
    fun alias(type: String) = owners.entries.singleOrNull { it.value.first.name == type }?.key
    fun classNames() = owners.values.associate { it.first.name to it.second }
    fun fieldNames() = fields.entries.associate { (key, field) ->
        MemberKey(owner(key.first).name, field.name, field.desc) to key.second
    }
    fun methodNames() = methods.associate { MemberKey(owner(it.owner).name, it.method.name, it.method.desc) to it.name }
    fun followOuter(type: ClassNode, named: String) {
        val alias = alias(type.name)
        if (alias == null) type(type.name, type, named)
        else {
            check(owners.getValue(alias).second == type.name) { "Cannot replace explicit class name: ${type.name}" }
            check(owners.values.none { it.first !== type && it.second == named } &&
                classes.none { it.name == named && it !== type }) { "Class target collision: $named" }
            owners[alias] = type to named
        }
    }

    fun type(alias: String, type: ClassNode, named: String) {
        check(alias !in owners) { "$alias already named" }
        check(owners.values.none { it.first.name == type.name || it.second == named }) { "$named already named" }
        check(classes.none { it.name == named && it.name != type.name }) { "Class target collision: $named" }
        owners[alias] = type to named
    }

    fun field(alias: String, name: String, field: FieldNode) {
        val type = owner(alias)
        check(field in type.fields)
        check(fields.none { it.key.first == alias && (it.key.second == name || it.value === field) }) {
            "$alias.${field.name} already named"
        }
        check(type.fields.none { it !== field && it.name == name }) { "Field target collision: $alias.$name" }
        fields[alias to name] = field
    }

    fun method(alias: String, name: String, method: MethodNode, evidence: String, parameters: Map<Int, String> = emptyMap()) {
        val type = owner(alias)
        check(method in type.methods && !method.name.startsWith("<"))
        check(methods.none { it.owner == alias && (it.method === method || it.name == name && it.method.desc == method.desc) }) {
            "$alias.${method.name}${method.desc} already named"
        }
        check(type.methods.none { it !== method && it.name == name && it.desc == method.desc }) {
            "Method target collision: $alias.$name${method.desc}"
        }
        methods += NamedMethod(alias, method, name, evidence, parameters)
    }

    fun tiny(): String = buildString {
        appendLine("tiny\t2\t0\tofficial\tnamed")
        for ((alias, pair) in owners.toSortedMap()) {
            val (type, named) = pair
            appendLine("c\t${type.name}\t$named")
            for ((key, field) in fields.entries.filter { it.key.first == alias }.sortedBy { it.key.second }) {
                appendLine("\tf\t${field.desc}\t${field.name}\t${key.second}")
            }
            for (entry in methods.filter { it.owner == alias }.sortedWith(compareBy({ it.name }, { it.method.desc }))) {
                appendLine("\tm\t${entry.method.desc}\t${entry.method.name}\t${entry.name}")
                entry.parameters.toSortedMap().forEach { (slot, name) -> appendLine("\t\tp\t$slot\t\t$name") }
            }
        }
    }
}
