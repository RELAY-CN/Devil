package kim.der.relaycn.devil

import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.LdcInsnNode
import java.nio.file.Files
import java.nio.file.Path

internal fun normalizeDescriptor(desc: String): String = desc
    .replace(Regex("Lcom/corrodinggames/[^;]+;"), "Lgame;")
    .replace(Regex("La/a/[^;]+;"), "Lrudp;")

/**
 * 要求匹配结果恰好为一项，防止规则歧义被顺序选择掩盖。
 *
 * @receiver 待扫描的候选集合
 * @param label 失败消息中的规则位置或名称
 * @param predicate 匹配条件
 * @return 唯一匹配项
 * @throws IllegalStateException 零项或多项满足条件
 */
internal fun <T> Iterable<T>.one(label: String, predicate: (T) -> Boolean): T {
    val hits = filter(predicate)
    check(hits.size == 1) { "$label: expected one match, found ${hits.size}" }
    return hits.single()
}

private const val INTERNAL_NAME = "[A-Za-z_$][A-Za-z0-9_$]*(?:/[A-Za-z_$][A-Za-z0-9_$]*)*"

private const val VALUE_TYPE = "\\[*(?:[ZCBSIFJD]|L$INTERNAL_NAME;)"

internal val methodDescriptor = Regex("\\((?:$VALUE_TYPE)*\\)(?:V|$VALUE_TYPE)")

internal val fieldDescriptor = Regex(VALUE_TYPE)

// 把有语义的空格写成可见转义，避免编辑器清理行尾空格后改变匹配条件。
private fun List<String>.anchors() = map { it.replace("\\u0020", " ") }.toSet()

/**
 * 载入规则及其包含文件，按规则文件所在目录解析相对路径。
 *
 * 构造时读取文件并以真实路径检测包含环；应用时才解析类和成员的匹配关系。
 *
 * @param path 入口 TSV 规则文件
 * @throws IllegalArgumentException 包含循环、列格式错误或重复配置
 * @throws java.io.IOException 规则文件无法读取
 */
internal class Rules(path: Path) {
    private val rows = mutableListOf<Rule>()
    private val desktop = mutableListOf<MethodRule>()
    private var rudp = false
    private val exact = linkedMapOf<String, Path>()
    private val structures = mutableListOf<Path>()
    private val contexts = mutableListOf<Path>()

    init { load(path, linkedSetOf()) }

    private fun load(path: Path, visiting: MutableSet<Path>) {
        val real = path.toRealPath()
        require(visiting.add(real)) { "Include cycle: ${(visiting + real).joinToString(" -> ")}" }
        Files.readAllLines(real).forEachIndexed { index, line ->
            if (line.isBlank() || line.startsWith("#")) return@forEachIndexed
            val parts = line.split('\t')
            val source = "$path:${index + 1}"
            require(parts.none { it.isEmpty() }) { "$source: empty column" }
            when (parts[0]) {
                "@context" -> {
                    require(parts.size == 2) { "$source: expected context rule path" }
                    val selected = real.parent.resolve(parts[1]).normalize()
                    require(selected !in contexts) { "$source: duplicate context rule path" }
                    contexts.add(selected)
                }
                "@structure" -> {
                    require(parts.size == 2) { "$source: expected structure rule path" }
                    val selected = real.parent.resolve(parts[1]).normalize()
                    require(selected !in structures) { "$source: duplicate structure rule path" }
                    structures.add(selected)
                }
                "@exact" -> {
                    require(parts.size == 3 && parts[1].matches(Regex("[0-9a-f]{64}"))) { "$source: expected class digest and mapping path" }
                    require(exact.putIfAbsent(parts[1], real.parent.resolve(parts[2])) == null) { "$source: duplicate exact digest" }
                }
                "@include" -> {
                    require(parts.size == 2) { "$source: expected include path" }
                    load(real.parent.resolve(parts[1]), visiting)
                }
                "@rudp" -> {
                    require(parts.size == 1 && !rudp) { "$source: duplicate or invalid @rudp" }
                    rudp = true
                }
                "c", "m", "f" -> {
                    val minimum = when (parts[0]) { "c", "m" -> 5; else -> 4 }
                    require(parts.size >= minimum && (parts[0] != "f" || parts.size == 4)) { "$source: invalid rule" }
                    rows += Rule(parts, source)
                }
                else -> {
                    require(parts.size >= 4 && parts[0] in setOf("DesktopLauncher", "SlickRenderer")) {
                        "$source: unknown rule ${parts[0]}"
                    }
                    desktop += MethodRule(parts[0], parts[1], parts.drop(2).anchors())
                }
            }
        }
        visiting.remove(real)
    }

    /**
     * 在新的命名表上应用锚点、结构、精确、上下文及继承规则。
     *
     * 精确规则只选择 classHash 对应版本。各阶段共享本次命名表，最终验证绑定关系；
     * 任一阶段失败均向上传递，不向调用方返回半成品。
     *
     * @param classes 本次版本的类节点
     * @param classHash readGameClasses 生成的类内容摘要，仅用于选择精确规则
     * @return 完成冲突及绑定校验的独立命名表
     * @throws IllegalArgumentException 规则内容、描述符或名称不合法
     * @throws IllegalStateException 匹配不唯一、命名冲突或绑定不成立
     * @throws NoSuchElementException 成员规则引用了未登记的类别名
     */
    fun apply(classes: List<ClassNode>, classHash: String): NamedMappings {
        val names = NamedMappings(classes)
        val strings = classes.associateWith { type ->
            type.methods.flatMap { method -> method.instructions.filterIsInstance<LdcInsnNode>().mapNotNull { it.cst as? String } }.toSet()
        }
        for ((parts, source) in rows.filter { it.parts[0] == "c" }) {
            val (_, alias, named) = parts
            require(alias.matches(Regex("[A-Z][A-Za-z0-9]*")) && named.matches(Regex(INTERNAL_NAME))) {
                "$source: invalid class name"
            }
            val anchors = parts.drop(3).anchors()
            require(anchors.size >= 2) { "$source: class needs two distinct anchors" }
            names.type(alias, classes.one("$source $alias") { strings.getValue(it).containsAll(anchors) }, named)
        }
        for ((parts, source) in rows.filter { it.parts[0] != "c" }) {
            val (kind, alias, named, desc) = parts
            require(named.matches(Regex("[a-z][A-Za-z0-9]*"))) { "$source: invalid member name" }
            val owner = names.owner(alias)
            if (kind == "f") {
                val actual = if (desc.startsWith("L@") && desc.endsWith(';')) {
                    "L${names.owner(desc.substring(2, desc.length - 1)).name};"
                } else desc
                require(fieldDescriptor.matches(actual)) { "$source: invalid field descriptor $desc" }
                names.field(alias, named, owner.fields.one("$source $alias.$named") { it.desc == actual })
            } else {
                val descriptors = desc.split('|').toSet()
                require(descriptors.all(methodDescriptor::matches)) {
                    "$source: invalid method descriptor $desc"
                }
                val anchors = parts.drop(4).anchors()
                val method = owner.methods.one("$source $alias.$named") { method ->
                    !method.name.startsWith('<') && normalizeDescriptor(method.desc) in descriptors &&
                        method.instructions.filterIsInstance<LdcInsnNode>().mapNotNull { it.cst as? String }.containsAll(anchors)
                }
                names.method(alias, named, method, "anchor")
            }
        }
        if (rudp) addRudpNames(classes, names)
        if (desktop.isNotEmpty()) DesktopNames(classes, desktop).contribute(names)
        structures.forEach { StructureRules(it).contribute(classes, names) }
        exact[classHash]?.let { ExactNames(it).contribute(classes, names) }
        contexts.forEach { ContextRules(it).contribute(classes, names) }
        completeHierarchy(classes, names)
        checkBindings(classes, names)
        return names
    }
}
