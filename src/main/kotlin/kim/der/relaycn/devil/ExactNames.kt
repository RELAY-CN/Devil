package kim.der.relaycn.devil

import org.objectweb.asm.tree.ClassNode
import java.nio.file.Files
import java.nio.file.Path

/** 显式映射只应用于内容摘要相同的原版；版本标签不参与匹配。 */
internal class ExactNames(private val path: Path) {
    fun contribute(classes: List<ClassNode>, names: NamedMappings) {
        val byName = classes.associateBy { it.name }
        val classNames = names.classNames().toMutableMap()
        val fieldNames = names.fieldNames().toMutableMap()
        val methodNames = names.methodNames().toMutableMap()
        val lines = Files.readAllLines(path)
        require(lines.firstOrNull() == "tiny\t2\t0\tofficial\tnamed") { "$path: expected Tiny v2 official -> named" }
        var owner: ClassNode? = null
        val seenClasses = mutableSetOf<String>()
        val seenMembers = mutableSetOf<Pair<String, MemberKey>>()
        lines.drop(1).forEachIndexed { index, line ->
            val p = line.split('\t')
            val source = "$path:${index + 2}"
            if (p.first() == "c" && p.size == 3) {
                require(seenClasses.add(p[1])) { "$source: duplicate class" }
                require(p[2].matches(Regex("[A-Za-z_$][A-Za-z0-9_$]*(?:/[A-Za-z_$][A-Za-z0-9_$]*)*"))) { "$source: invalid class name" }
                val type = requireNotNull(byName[p[1]]) { "$source: missing class ${p[1]}" }
                owner = type
                val existing = classNames[type.name]
                if (existing == null) {
                    names.type(type.name, type, p[2])
                    classNames[type.name] = p[2]
                } else require(existing == p[2]) { "$source: conflicting class name $existing / ${p[2]}" }
            } else {
                require(p.size == 5 && p[0].isEmpty() && p[1] in setOf("f", "m")) { "$source: invalid exact mapping" }
                val type = requireNotNull(owner) { "$source: missing owner" }
                val key = MemberKey(type.name, p[3], p[2])
                require(seenMembers.add(p[1] to key)) { "$source: duplicate member" }
                require(p[4].matches(Regex("[A-Za-z_$][A-Za-z0-9_$]*")) && !p[3].startsWith('<')) { "$source: invalid name" }
                val alias = requireNotNull(names.alias(type.name))
                val existing = if (p[1] == "f") fieldNames[key] else methodNames[key]
                if (existing != null) {
                    require(existing == p[4]) { "$source: conflicting member name $existing / ${p[4]}" }
                } else if (p[1] == "f") {
                    names.field(alias, p[4], type.fields.one(source) { it.name == p[3] && it.desc == p[2] })
                    fieldNames[key] = p[4]
                } else {
                    names.method(alias, p[4], type.methods.one(source) { it.name == p[3] && it.desc == p[2] }, "exact")
                    methodNames[key] = p[4]
                }
            }
        }
    }
}
