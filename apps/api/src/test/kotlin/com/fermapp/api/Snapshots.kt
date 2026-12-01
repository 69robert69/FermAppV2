package com.fermapp.api

import com.fasterxml.jackson.core.util.DefaultIndenter
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.TreeMap
import org.assertj.core.api.Assertions.assertThat

/**
 * JSON snapshots under src/test/resources/snapshots (or the folder in `-Dsnapshot.dir`). A missing snapshot is recorded; run with
 * `-Dsnapshot.update=true` to record again after an intended change. On a mismatch the
 * actual output is written to target/NAME-actual.json, to compare with any diff tool.
 */
object Snapshots {

    fun assertMatches(mapper: ObjectMapper, name: String, value: Any?) {
        // The default indenter uses the platform line separator (CRLF on Windows); snapshots always use LF.
        val printer = DefaultPrettyPrinter().withObjectIndenter(DefaultIndenter("  ", "\n"))
        val json = mapper.writer(printer).writeValueAsString(value) + "\n"
        val snapshot = Path.of(System.getProperty("snapshot.dir", "src/test/resources/snapshots"), "$name.json")
        if (java.lang.Boolean.getBoolean("snapshot.update") || !Files.exists(snapshot)) {
            Files.createDirectories(snapshot.parent)
            Files.writeString(snapshot, json, StandardCharsets.UTF_8)
        }
        val expected = Files.readString(snapshot, StandardCharsets.UTF_8)
        if (json != expected) {
            Files.writeString(Path.of("target/$name-actual.json"), json, StandardCharsets.UTF_8)
        }
        assertThat(json).isEqualTo(expected)
    }

    /** Objects as sorted maps, so that JSON built from Map.of (random order per JVM) compares reliably. */
    fun canonical(node: JsonNode?): Any? {
        if (node == null) {
            return null
        }
        if (node.isObject) {
            val sorted = TreeMap<String, Any?>()
            node.properties().forEach { (key, value) -> sorted[key] = canonical(value) }
            return sorted
        }
        if (node.isArray) {
            return node.map { canonical(it) }
        }
        return node
    }
}
