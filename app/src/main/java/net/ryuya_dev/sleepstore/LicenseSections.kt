package net.ryuya_dev.sleepstore

internal object LicenseSections {
    private val headings = listOf(
        "runtime" to "# Third party notices",
        "apache" to "                                 Apache License",
        "hamcrest" to "BSD License",
        "junit" to "JUnit",
        "xposed" to "LICENSE FOR THE MAIN PRODUCT",
        "dexkit" to "# DexKit 2.3.1",
        "cxx" to "# libc++ 1.2.0",
        "kotlin" to "# Kotlin standard library 2.5.0",
    )

    // 見出し順が変わった場合は分割を中止し、元の文書を丸ごと参照できるようにする。
    fun split(text: String): Map<String, String> {
        val sections = linkedMapOf<String, String>()
        var start = 0
        var key = "project"
        for ((name, heading) in headings) {
            val boundary = text.indexOf("\n$heading", start)
            if (boundary < 0) return emptyMap()
            sections[key] = text.substring(start, boundary + 1)
            key = name
            start = boundary + 1
        }
        sections[key] = text.substring(start)
        return sections
    }

    /** 同一のライセンス本文を共有し、固有の条項だけを該当する依存に追加する。 */
    fun licenseFor(id: String): Pair<String, String> = when (id.substringBeforeLast(':')) {
        "dev.ryuya.xposedkit:xposed-runtime-kit" -> "MIT" to "project"
        "org.luckypray:dexkit" -> "Apache-2.0 + LGPL-3.0-or-later" to "dexkit"
        "dev.rikka.ndk.thirdparty:cxx" -> "Apache-2.0 WITH LLVM-exception" to "cxx"
        "org.jetbrains.kotlin:kotlin-stdlib" -> "Apache-2.0 + BSD-3-Clause + BSL-1.0" to "kotlin"
        else -> "Apache-2.0" to "apache"
    }

    fun coordinates(runtime: String) = runtime.lineSequence()
        .map(String::trim)
        .filter { it.matches(coordinate) }
        .toList()

    private val coordinate = Regex("[^: ]+:[^: ]+:[^: ]+")
}
