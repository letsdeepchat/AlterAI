plugins {
    kotlin("jvm") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
    id("org.jetbrains.compose") version "1.9.3"
    application
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
    }
}
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

/**
 * The shared UI uses Android string resources (R.string / R.plurals with stringResource / pluralStringResource).
 * Compose Desktop has neither, so this generates both from the app's strings.xml: an `R` object whose ids index a
 * table of the real English strings, and the two functions in their Android package. Screenshots show the real text.
 */
val generatedStrings = layout.buildDirectory.dir("generated/strings")
val generateStrings by tasks.registering {
    val input = file("../../app/src/main/res/values/strings.xml")
    inputs.file(input)
    outputs.dir(generatedStrings)
    doLast {
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(input)
        fun unescape(v: String): String {
            val t = v.trim().let { if (it.length >= 2 && it.startsWith("\"") && it.endsWith("\"")) it.substring(1, it.length - 1) else it }
            val out = StringBuilder()
            var i = 0
            while (i < t.length) {
                val c = t[i]
                if (c == '\\' && i + 1 < t.length) {
                    when (val n = t[i + 1]) { 'n' -> out.append('\n'); 't' -> out.append('\t'); else -> out.append(n) }
                    i += 2
                } else { out.append(c); i++ }
            }
            return out.toString()
        }
        fun lit(v: String) = "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\$", "\\\$") + "\""
        val strings = doc.getElementsByTagName("string").let { nl -> (0 until nl.length).map { nl.item(it) as org.w3c.dom.Element } }
            .map { it.getAttribute("name") to unescape(it.textContent) }
        val plurals = doc.getElementsByTagName("plurals").let { nl -> (0 until nl.length).map { nl.item(it) as org.w3c.dom.Element } }
            .map { e ->
                val items = e.getElementsByTagName("item").let { nl -> (0 until nl.length).map { nl.item(it) as org.w3c.dom.Element } }
                e.getAttribute("name") to items.associate { it.getAttribute("quantity") to unescape(it.textContent) }
            }
        val dir = generatedStrings.get().asFile
        dir.deleteRecursively()
        File(dir, "com/altercall").mkdirs()
        File(dir, "androidx/compose/ui/res").mkdirs()
        File(dir, "com/altercall/R.kt").writeText(buildString {
            appendLine("package com.altercall")
            appendLine("// Generated from app/src/main/res/values/strings.xml by tools/ui-preview. Do not edit.")
            appendLine("object R {")
            appendLine("    object string {")
            strings.forEachIndexed { i, (n, _) -> appendLine("        const val $n = ${i + 1}") }
            appendLine("    }")
            appendLine("    object plurals {")
            plurals.forEachIndexed { i, (n, _) -> appendLine("        const val $n = ${100_000 + i + 1}") }
            appendLine("    }")
            appendLine("    internal val stringTable: Array<String> = arrayOf(\"\", ${strings.joinToString(", ") { lit(it.second) }})")
            appendLine("    internal val pluralTable: Array<Pair<String, String>> = arrayOf(\"\" to \"\", ${plurals.joinToString(", ") { (_, q) -> lit(q["one"] ?: q["other"].orEmpty()) + " to " + lit(q["other"].orEmpty()) }})")
            appendLine("}")
        })
        File(dir, "androidx/compose/ui/res/StringResources.kt").writeText(
            """
            |package androidx.compose.ui.res
            |
            |import androidx.compose.runtime.Composable
            |import com.altercall.R
            |
            |// Desktop stand-ins for Android's string resource functions (English only, like the screenshots).
            |@Composable
            |fun stringResource(id: Int): String = R.stringTable[id]
            |
            |@Composable
            |fun stringResource(id: Int, vararg formatArgs: Any): String = R.stringTable[id].format(*formatArgs)
            |
            |@Composable
            |fun pluralStringResource(id: Int, count: Int): String = R.pluralTable[id - 100_000].let { if (count == 1) it.first else it.second }
            |
            |@Composable
            |fun pluralStringResource(id: Int, count: Int, vararg formatArgs: Any): String = pluralStringResource(id, count).format(*formatArgs)
            |""".trimMargin(),
        )
    }
}

sourceSets {
    main {
        kotlin.srcDirs(
            "src/main/kotlin",
            "../../core/src/main/kotlin",
            "../../app/src/main/java/com/altercall/presentation/ui",
            generatedStrings,
        )
    }
}
tasks.named("compileKotlin") { dependsOn(generateStrings) }

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(compose.ui)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
}

application { mainClass.set("RenderKt") }

tasks.named<JavaExec>("run") {
    workingDir = rootDir
    args(file("../../docs/screenshots").absolutePath)
    jvmArgs("-Djava.awt.headless=true", "-Dskiko.renderApi=SOFTWARE")
}
// Compose Multiplatform 1.9 matches the app's Compose BOM 2025.10 (Compose 1.9), so the shared UI
// code can use the same Material3 / foundation APIs as the app (e.g. TextAutoSize).
