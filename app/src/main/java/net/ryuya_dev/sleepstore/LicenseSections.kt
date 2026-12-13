package net.ryuya_dev.sleepstore

internal object LicenseSections {
    private val headings = listOf(
        "runtime" to "# Third party notices",
        "apache" to "                                 Apache License",
        "hamcrest" to "BSD License",
        "junit" to "JUnit",
        "xposed" to "LICENSE FOR THE MAIN PRODUCT",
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

    fun coordinates(runtime: String) = runtime.lineSequence()
        .map(String::trim)
        .filter { it.matches(coordinate) }
        .toList()

    private val coordinate = Regex("[^: ]+:[^: ]+:[^: ]+")
}
