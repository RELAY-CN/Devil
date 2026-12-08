package kim.der.relaycn.devil

import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldNode
import org.objectweb.asm.tree.MethodNode

/** 所有规则共享一个命名表，重复选择和目标名冲突在写入任何产物前失败。 */
internal class NamedMappings(private val classes: List<ClassNode>) {
    private val owners = linkedMapOf<String, Pair<ClassNode, String>>()
    private val fields = linkedMapOf<Pair<String, String>, FieldNode>()
    val methods = mutableListOf<NamedMethod>()
    val contextEvidence = linkedSetOf<String>()

    fun owner(alias: String) = owners.getValue(alias).first
    fun alias(type: String) = owners.entries.singleOrNull { it.value.first.name == type }?.key
    fun classNames() = owners.values.associate { it.first.name to it.second }
    fun fieldNames() = fields.entries.associate { (key, field) ->
        MemberKey(owner(key.first).name, field.name, field.desc) to key.second
    }
    fun methodNames() = methods.associate { MemberKey(owner(it.owner).name, it.method.name, it.method.desc) to it.name }
    /**
     * 按外部类的名称调整内部类，但不覆盖已显式指定的名称。
     *
     * @param type 待调整的原始类节点
     * @param named 目标 JVM 内部类名
     * @throws IllegalStateException 已有显式名称或目标名称冲突
     */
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

    /**
     * 为尚未选择的类登记唯一别名和目标名。
     *
     * @param alias 后续成员规则使用的类别名
     * @param type 输入集合中的原始类
     * @param named 目标 JVM 内部名称
     * @throws IllegalStateException 别名、原始类或目标名称已被占用
     */
    fun type(alias: String, type: ClassNode, named: String) {
        check(alias !in owners) { "$alias already named" }
        check(owners.values.none { it.first.name == type.name || it.second == named }) { "$named already named" }
        check(classes.none { it.name == named && it.name != type.name }) { "Class target collision: $named" }
        owners[alias] = type to named
    }

    /**
     * 登记字段名并拒绝同类中的重复选择与名称碰撞。
     *
     * @param alias 已登记的所属类别名
     * @param name 目标字段名
     * @param field 必须属于该类的字段节点
     * @throws NoSuchElementException 类别名尚未登记
     * @throws IllegalStateException 字段不属于该类、被重复选择或目标名冲突
     */
    fun field(alias: String, name: String, field: FieldNode) {
        val type = owner(alias)
        check(field in type.fields)
        check(fields.none { it.key.first == alias && (it.key.second == name || it.value === field) }) {
            "$alias.${field.name} already named"
        }
        check(type.fields.none { it !== field && it.name == name }) { "Field target collision: $alias.$name" }
        fields[alias to name] = field
    }

    /**
     * 登记非构造方法的映射，以名称和描述符共同区分重载。
     *
     * @param alias 已登记的所属类别名
     * @param name 目标方法名
     * @param method 必须属于该类且不是构造器的节点
     * @param evidence 写入映射报告的匹配依据
     * @param parameters JVM 局部变量槽位到参数名的映射，不是从零开始的形参序号
     * @throws NoSuchElementException 类别名尚未登记
     * @throws IllegalStateException 节点不合法、被重复选择或相同描述符下目标名冲突
     */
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

    /**
     * 输出 official 到 named 的 Tiny v2 映射，不修改当前命名表。
     *
     * 类按别名、字段按目标名、方法按目标名及描述符、参数按槽位排序。
     *
     * @return 带末尾换行的 Tiny 文本；空映射仍包含命名空间表头
     */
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
