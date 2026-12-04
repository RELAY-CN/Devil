package kim.der.relaycn.devil.verification

import kim.der.relaycn.devil.main as generateMappings

import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream

private fun copyEntries(input: Path, output: JarOutputStream, select: (String) -> Boolean) {
    JarFile(input.toFile()).use { jar ->
        for (entry in jar.entries()) {
            if (!select(entry.name)) continue
            output.putNextEntry(JarEntry(entry.name))
            jar.getInputStream(entry).use { it.copyTo(output) }
            output.closeEntry()
        }
    }
}

private fun generate(out: Path, vararg versions: String) =
    generateMappings(arrayOf("rules/desktop.tsv", out.toString(), *versions))

private fun verifyCoverage(directory: Path, version: String) {
    val rows = Files.readAllLines(directory.resolve("$version.coverage.tsv")).drop(1)
        .map { it.split('\t') }.filter { it[0] == "game" }
    check(rows.map { it[1] }.toSet() == setOf("class", "method", "field"))
    for (row in rows) {
        val total = row[2].toLong()
        val covered = row[5].toLong()
        check(total > 0 && covered == row[3].toLong() + row[4].toLong() && covered <= total)
        // 直接比较声明数，避免四舍五入把不足九成的结果算成达标。
        check(covered * 10 >= total * 9) { "$version ${row[1]} below 90%: $covered/$total" }
    }
    println("Verified $version game class/method/field readability >= 90%")
}

fun main(args: Array<String>) {
    val old = Path.of(args[0])
    val latest = Path.of(args[1])
    val temp = Path.of(args[2])
    verifyRules(temp.resolve("rules"))
    verifyExact(temp.resolve("exact"))
    verifyStructures(temp.resolve("structures"))
    verifyContexts(temp.resolve("contexts"))
    verifyRenamedInput(old, temp.resolve("renamed-1.14"))
    verifyRenamedInput(latest, temp.resolve("renamed-1.15"))
    verifyContextInput(old, "1.14", temp.resolve("context-1.14"))
    verifyContextInput(latest, "1.15", temp.resolve("context-1.15"))
    verifyContextRelationInput(old, temp.resolve("context-relations-1.14"))
    verifyRudp(latest, temp.resolve("rudp"))
    val first = "1.14=$old"
    val second = "1.15=$latest"
    val generated = temp.resolve("reversed")
    generate(generated, second, first)
    for (version in listOf("1.14", "1.15")) {
        verifyCoverage(generated, version)
        for (extension in listOf("tiny", "tsv", "coverage.tsv", "context.tsv")) {
            val name = "$version.$extension"
            check(Files.mismatch(Path.of("mappings", name), generated.resolve(name)) == -1L) { "$name differs" }
        }
    }

    // 测试输入保留具名类，删除其他指纹来源，模拟后续发行版移除一部分函数。
    val baseRules = temp.resolve("base-rules.tsv")
    Files.writeString(baseRules, Files.readString(Path.of("rules/desktop.tsv")).lineSequence()
        .filter { !it.startsWith("@exact\t") && !it.startsWith("@structure\t") && !it.startsWith("@context\t") }
        .joinToString("\n").replace("@include\t", "@include\t${Path.of("rules").toAbsolutePath()}/"))
    val base = temp.resolve("base")
    generateMappings(arrayOf(baseRules.toString(), base.toString(), second))
    val keep = Files.readAllLines(base.resolve("1.15.tiny")).filter { it.startsWith("c\t") }
        .map { it.split('\t')[1] + ".class" }.toSet()
    val subset = temp.resolve("subset.jar")
    JarOutputStream(Files.newOutputStream(subset)).use { copyEntries(latest, it, keep::contains) }
    val expanded = temp.resolve("expanded")
    generate(expanded, first, "fixture=$subset", second)
    for (version in listOf("1.14", "1.15")) {
        val name = "$version.tsv"
        check(Files.readAllLines(expanded.resolve(name)).containsAll(Files.readAllLines(generated.resolve(name))))
        check(Files.mismatch(generated.resolve("$version.tiny"), expanded.resolve("$version.tiny")) == -1L)
    }
    check(Files.readAllLines(expanded.resolve("fixture.tsv")).size < Files.readAllLines(generated.resolve("1.15.tsv")).size)

    // 两个原版计时类具有不同的原名，放在同一输入中可制造真实的职责冲突。
    val conflict = temp.resolve("ambiguous.jar")
    JarOutputStream(Files.newOutputStream(conflict)).use { jar ->
        copyEntries(old, jar) { true }
        copyEntries(latest, jar) { it == "com/corrodinggames/rts/gameFramework/br.class" }
    }
    val error = runCatching { generate(temp.resolve("conflict"), first, "ambiguous=$conflict") }.exceptionOrNull()
    check(error is IllegalStateException && error.message == "GameTiming: expected one match, found 2") { "$error" }
    // 额外发行样本独立复现，候选集合不受可选输入是否存在影响。
    for (spec in args.drop(3)) {
        val version = spec.substringBefore('=')
        val rules = when (version) {
            "1.13.3" -> "rules/desktop.tsv"
            else -> error("Unknown verification input: $version")
        }
        val extra = temp.resolve(version)
        generateMappings(arrayOf(rules, extra.toString(), spec))
        verifyCoverage(extra, version)
        verifyRenamedInput(Path.of(spec.substringAfter('=')), temp.resolve("renamed-$version"))
        verifyContextInput(Path.of(spec.substringAfter('=')), version, temp.resolve("context-$version"))
        for (extension in listOf("tiny", "tsv", "coverage.tsv", "context.tsv")) {
            val name = "$version.$extension"
            check(Files.mismatch(Path.of("mappings", name), extra.resolve(name)) == -1L) { "$name differs" }
        }
        println("Verified $version output reproducibility")
    }
    args.drop(3).singleOrNull { it.startsWith("1.13.3=") }?.let { oldest ->
        val catalog = temp.resolve("recompiled-structures.tsv")
        generateMappings(arrayOf("--compile-structures", catalog.toString(),
            old.toString(), "rules/names/1.14.tiny", latest.toString(), "rules/names/1.15.tiny",
            oldest.substringAfter('='), "rules/names/1.13.3.tiny"))
        check(Files.mismatch(Path.of("rules/structures.tsv"), catalog) == -1L) { "Structural rule compilation differs" }
        println("Verified structural rule compilation from checked-in naming references")
    }
    println("Verified checked-in outputs, sparse third version and ambiguous GameTiming")
}
