package kim.der.relaycn.devil

import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldNode
import org.objectweb.asm.tree.MethodNode
import java.nio.file.Files
import java.nio.file.Path

private fun validStructureName(kind: String, name: String): Boolean {
    val pattern = if (kind == "c") "[A-Za-z_$][A-Za-z0-9_$]*(?:/[A-Za-z_$][A-Za-z0-9_$]*)*"
        else "[A-Za-z_$][A-Za-z0-9_$]*"
    return name.matches(Regex(pattern))
}

/** 结构规则不包含输入的类名、成员名或整包摘要，目标名称来自已确认的参考映射。 */
internal class StructureRules(path: Path) {
    private val rules = linkedMapOf<StructureSelector, String>()
    init {
        val lines = Files.readAllLines(path)
        require(lines.firstOrNull() == "structure\t1") { "$path: invalid structure rule header" }
        lines.drop(1).forEachIndexed { index, line ->
            val p = line.split('\t')
            require(p.size == 4 && p[0] in setOf("c", "m", "f") && p[1].toIntOrNull() in 1..3 &&
                p[2].matches(Regex("[0-9a-f]{64}"))) { "$path:${index + 2}: invalid structural selector" }
            require(validStructureName(p[0], p[3])) { "$path:${index + 2}: invalid target name" }
            val key = StructureSelector(p[0], p[1].toInt(), p[2])
            require(rules.putIfAbsent(key, p[3]) == null) { "$path:${index + 2}: duplicate structural selector" }
        }
    }

    fun contribute(classes: List<ClassNode>, names: NamedMappings) {
        val graph = StructureGraph(classes)
        val selected = linkedMapOf<StructureKey, String>()
        for (key in graph.nodes.keys) {
            val targets = graph.rounds.mapIndexedNotNull { round, labels ->
                rules[StructureSelector(key.kind, round, labels.getValue(key))]
            }.distinct()
            check(targets.size <= 1) { "Conflicting structural rules: $key -> $targets" }
            if (targets.isNotEmpty()) selected[key] = targets.single()
        }
        val classNames = names.classNames().toMutableMap()
        val fieldNames = names.fieldNames().toMutableMap()
        val methodNames = names.methodNames().toMutableMap()
        for ((key, target) in selected.filterKeys { it.kind == "c" }) {
            val existing = classNames[key.owner]
            if (existing == null) names.type(key.owner, graph.nodes.getValue(key) as ClassNode, target)
            else check(existing == target) { "Structural class conflict: ${key.owner}: $existing / $target" }
            classNames[key.owner] = target
        }
        for ((key, target) in selected.filterKeys { it.kind != "c" }) {
            val member = MemberKey(key.owner, key.name, key.desc)
            val mapping = if (key.kind == "f") fieldNames else methodNames
            val existing = mapping[member]
            if (existing != null) {
                check(existing == target) { "Structural member conflict: $key: $existing / $target" }
                continue
            }
            val alias = names.alias(key.owner) ?: key.owner.also {
                names.type(it, graph.nodes.getValue(StructureKey("c", it)) as ClassNode, it)
            }
            if (key.kind == "f") names.field(alias, target, graph.nodes.getValue(key) as FieldNode)
            else names.method(alias, target, graph.nodes.getValue(key) as MethodNode, "structure")
            mapping[member] = target
        }
    }
}

/** 编写阶段读取原版和确认过的名字；运行规则只需结构规则文件与待识别 JAR。 */
internal fun compileStructureRules(output: Path, samples: List<Pair<Path, Path>>, onlyMapped: Boolean = false) {
    val targets = linkedMapOf<StructureSelector, MutableSet<String>>()
    val entries = mutableListOf<Pair<List<StructureSelector>, String>>()
    for ((jar, mapping) in samples) {
        val graph = StructureGraph(readGameClasses(jar).nodes)
        val mapped = linkedMapOf<StructureKey, String>()
        fun record(key: StructureKey, target: String) {
            require(validStructureName(key.kind, target)) { "$mapping: invalid target name $target" }
            require(mapped.putIfAbsent(key, target) == null) { "$mapping: duplicate mapping for $key" }
        }
        var owner: String? = null
        val lines = Files.readAllLines(mapping)
        require(lines.firstOrNull() == "tiny\t2\t0\tofficial\tnamed") { "$mapping: invalid Tiny header" }
        for (line in lines.drop(1)) {
            val p = line.split('\t')
            when {
                p.size == 3 && p[0] == "c" -> {
                    owner = p[1]; record(StructureKey("c", p[1]), p[2])
                }
                p.size == 5 && p[0].isEmpty() && p[1] in setOf("m", "f") ->
                    record(StructureKey(p[1], requireNotNull(owner), p[3], p[2]), p[4])
                p.size == 6 && p[0].isEmpty() && p[1].isEmpty() && p[2] == "p" -> Unit
                else -> error("$mapping: invalid mapping row: $line")
            }
        }
        require(mapped.keys.all { it in graph.nodes }) { "$mapping: mapped declaration missing from input" }
        for (key in graph.nodes.keys) {
            val original = if (key.kind == "c") key.owner else key.name
            val target = mapped[key] ?: original
            // 已确认的 AI、pendingWork 等名称应保留；覆盖统计的保守筛选不决定是否编写规则。
            val confirmed = key in mapped && target != original
            // 独立平台只接受显式核实的种子；其余声明仍参与歧义阻断。
            val semantic = !key.name.startsWith('<') && (!onlyMapped || key in mapped) && (confirmed ||
                if (key.kind == "c") readableClass(target) else readableName(target))
            val name = if (semantic) target else ""
            val selectors = graph.rounds.mapIndexed { round, labels -> StructureSelector(key.kind, round, labels.getValue(key)) }
            selectors.forEach { targets.getOrPut(it) { linkedSetOf() }.add(name) }
            if (semantic) entries += selectors to name
        }
    }
    val rules = linkedMapOf<StructureSelector, String>()
    for ((selectors, name) in entries) {
        // 单个类头或字段类型不能作为独立规则，至少包含一层实际关联。
        val selector = selectors.drop(1).firstOrNull { targets.getValue(it) == setOf(name) } ?: continue
        rules[selector] = name
    }
    val text = buildString {
        appendLine("structure\t1")
        rules.entries.sortedWith(compareBy({ it.key.kind }, { it.value }, { it.key.round }, { it.key.digest })).forEach { (key, name) ->
            appendLine("${key.kind}\t${key.round}\t${key.digest}\t$name")
        }
    }
    Files.createDirectories(output.toAbsolutePath().parent)
    Files.writeString(output, text)
    println("Compiled ${rules.size} structural rules from ${samples.size} samples")
}
