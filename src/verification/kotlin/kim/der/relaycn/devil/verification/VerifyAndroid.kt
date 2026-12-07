package kim.der.relaycn.devil.verification

import kim.der.relaycn.devil.main as generateMappings
import java.nio.file.Files
import java.nio.file.Path

/** 独立 Android 样本校准结构种子，复现产物并检查更换混淆名后的规则行为。 */
fun main(args: Array<String>) {
    require(args.size == 2) { "Usage: VerifyAndroid original.jar output-directory" }
    val input = Path.of(args[0])
    val temp = Path.of(args[1])
    Files.createDirectories(temp)
    val compiled = temp.resolve("android-structures.tsv")
    generateMappings(arrayOf("--compile-seeded-structures", compiled.toString(), input.toString(),
        "rules/names/android-1.15.tiny"))
    check(Files.mismatch(compiled, Path.of("rules/android-structures.tsv")) == -1L)
    val generated = temp.resolve("generated")
    generateMappings(arrayOf("rules/android.tsv", generated.toString(), "android-1.15=$input"))
    for (suffix in listOf("tiny", "tsv", "coverage.tsv", "context.tsv")) {
        val name = "android-1.15.$suffix"
        check(Files.mismatch(generated.resolve(name), Path.of("mappings", name)) == -1L) { "$name differs" }
    }
    verifyStructures(temp.resolve("structures"))
    verifyRudp(input, temp.resolve("rudp"))
    verifyRenamedInput(input, temp.resolve("renamed"), Path.of("rules/android.tsv"))
    println("Verified independent Android structure compilation, checked-in outputs and renamed input")
}
