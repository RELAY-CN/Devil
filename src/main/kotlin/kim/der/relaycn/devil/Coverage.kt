package kim.der.relaycn.devil

import org.objectweb.asm.Opcodes.*
import org.objectweb.asm.tree.ClassNode

private val unreadable = Regex("[a-zA-Z]{1,2}(?:[0-9]*|_+)|(?:C|m|f)[0-9]+.*|(?:method|field|class)_[0-9a-f]+.*")
internal fun readableName(name: String) = !unreadable.matches(name) && !name.contains("PENDING", ignoreCase = true)
internal fun readableClass(name: String) = name.substringAfterLast('/').split('$').all {
    it.all(Char::isDigit) || readableName(it)
}

/** 使用全部游戏声明作分母，避免只统计已选规则或只统计顶层类而夸大覆盖。 */
internal fun coverage(classes: List<ClassNode>, names: NamedMappings): String = buildString {
    appendLine("scope\tkind\ttotal\trenamed\tpreserved\tcovered\tpercent")
    val classNames = names.classNames()
    val methodNames = names.methodNames()
    val fieldNames = names.fieldNames()
    for ((scope, prefix) in listOf("game" to "com/corrodinggames/", "rudp" to "a/a/")) {
        val types = classes.filter { it.name.startsWith(prefix) }
        val counts = linkedMapOf("class" to IntArray(3), "method" to IntArray(3), "field" to IntArray(3))
        fun count(kind: String, original: String, target: String, isClass: Boolean = false) {
            val row = counts.getValue(kind)
            row[0]++
            val usable = if (isClass) readableClass(target) else readableName(target)
            if (usable) row[if (target == original) 2 else 1]++
        }
        for (type in types) {
            count("class", type.name, classNames[type.name] ?: type.name, true)
            for (method in type.methods) {
                if (method.name.startsWith('<') || method.access and (ACC_SYNTHETIC or ACC_BRIDGE) != 0) continue
                val key = MemberKey(type.name, method.name, method.desc)
                count("method", method.name, methodNames[key] ?: method.name)
            }
            for (field in type.fields) {
                if (field.access and ACC_SYNTHETIC != 0) continue
                val key = MemberKey(type.name, field.name, field.desc)
                count("field", field.name, fieldNames[key] ?: field.name)
            }
        }
        for ((kind, row) in counts) {
            val covered = row[1] + row[2]
            val percent = if (row[0] == 0) "0.00" else "%.2f".format(java.util.Locale.ROOT, covered * 100.0 / row[0])
            appendLine("$scope\t$kind\t${row[0]}\t${row[1]}\t${row[2]}\t$covered\t$percent")
        }
    }
}
