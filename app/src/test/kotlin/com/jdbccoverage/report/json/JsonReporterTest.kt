package com.jdbccoverage.report.json

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.jdbccoverage.model.AnalysisReport
import com.jdbccoverage.model.ImplementationStatus
import com.jdbccoverage.model.InterfaceResult
import com.jdbccoverage.model.JdbcVersion
import com.jdbccoverage.model.MethodResult
import com.jdbccoverage.model.MethodSignature
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.Instant

class JsonReporterTest {

    @TempDir
    lateinit var tempDir: Path

    private fun emptyReport() = AnalysisReport(
        driverName = "X",
        sourcePath = "/tmp/src",
        analyzedAt = Instant.parse("2026-07-05T00:00:00Z"),
        interfaces = emptyList(),
    )

    /** One implementation that ignores a parameter and one stub reached through a JDK default. */
    private fun spec3Report() = AnalysisReport(
        driverName = "X",
        sourcePath = "/tmp/src",
        analyzedAt = Instant.parse("2026-12-22T00:00:00Z"),
        interfaces = listOf(
            InterfaceResult(
                interfaceName = "java.sql.Statement",
                implementingClass = "d.Stmt",
                methods = listOf(
                    MethodResult(
                        specMethod = MethodSignature(
                            "java.sql.Statement", "executeUpdate", listOf("String", "int[]"), "int", JdbcVersion.V3_0,
                        ),
                        status = ImplementationStatus.FullyImplemented,
                        implementingClass = "d.Stmt",
                        unusedParams = listOf("columnIndexes"),
                    ),
                    MethodResult(
                        specMethod = MethodSignature(
                            "java.sql.Statement", "getLargeUpdateCount", emptyList(), "long", JdbcVersion.V4_2,
                        ),
                        status = ImplementationStatus.ThrowsUnsupported,
                        implementingClass = "d.Stmt",
                        jdkDefault = true,
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `creates missing parent directories before writing`() {
        val nested = tempDir.resolve("history/latest/x.json")
        JsonReporter().report(emptyReport(), nested)
        assertThat(nested).exists()
        assertThat(JsonReporter().loadReport(nested).driverName).isEqualTo("X")
    }

    @Test
    fun `writes level, jdkDefault and unusedParams for every method`() {
        // Given
        val out = tempDir.resolve("r.json")

        // When
        JsonReporter().report(spec3Report(), out)

        // Then
        val methods = ObjectMapper().readTree(out.toFile())["interfaces"][0]["methods"]
        assertThat(methods[0]["level"].asText()).isEqualTo("IMPLEMENTED")
        assertThat(methods[0]["jdkDefault"].asBoolean()).isFalse()
        assertThat(methods[0]["unusedParams"].map { it.asText() }).containsExactly("columnIndexes")
        assertThat(methods[1]["level"].asText()).isEqualTo("STUB")
        assertThat(methods[1]["jdkDefault"].asBoolean()).isTrue()
        assertThat(methods[1]["unusedParams"].isArray).isTrue()
        assertThat(methods[1]["unusedParams"].size()).isZero()
    }

    @Test
    fun `reads results written before level, jdkDefault and unusedParams existed`() {
        // Given: a result file with the three fields removed
        val out = tempDir.resolve("old.json")
        JsonReporter().report(spec3Report(), out)
        val mapper = ObjectMapper()
        val tree = mapper.readTree(out.toFile())
        tree["interfaces"].flatMap { it["methods"] }.forEach {
            (it as ObjectNode).remove(listOf("level", "jdkDefault", "unusedParams"))
        }
        mapper.writeValue(out.toFile(), tree)

        // When
        val methods = JsonReporter().loadReport(out).interfaces.single().methods

        // Then
        assertThat(methods.map { it.status })
            .containsExactly(ImplementationStatus.FullyImplemented, ImplementationStatus.ThrowsUnsupported)
        assertThat(methods.map { it.jdkDefault }).containsOnly(false)
        assertThat(methods.flatMap { it.unusedParams }).isEmpty()
    }
}
