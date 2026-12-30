package com.jdbccoverage.report.dashboard

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.jdbccoverage.history.CumulativePoint
import com.jdbccoverage.history.GroupPoint
import com.jdbccoverage.history.HistoryEntry
import com.jdbccoverage.history.MethodChange
import com.jdbccoverage.model.AnalysisReport
import com.jdbccoverage.model.ImplementationStatus
import com.jdbccoverage.model.InterfaceResult
import com.jdbccoverage.model.JdbcVersion
import com.jdbccoverage.model.MethodResult
import com.jdbccoverage.model.MethodSignature
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

class DashboardRendererTest {

    private fun entry(
        date: String,
        percent: Double,
        changes: List<MethodChange> = emptyList(),
        spec: String = "spec-1",
        specChanged: Boolean = false,
    ) = HistoryEntry(
        date = date,
        driverName = "CUBRID JDBC",
        specVersion = spec,
        toolVersion = "2.0.0",
        sourceCommit = "abc1234def567890abc1234def567890abc1234d",
        profileUsed = "cubrid",
        overallPercent = percent,
        totalMethods = 889,
        implemented = (889 * percent / 100).toInt(),
        stub = 300,
        notFound = 200,
        cumulative = listOf(CumulativePoint("4.2", 340, 849)),
        groups = listOf(
            GroupPoint("MAIN", 340, 816),
            GroupPoint("PERIPHERAL", 5, 60),
            GroupPoint("XA", 2, 13),
        ),
        specChanged = specChanged,
        changes = changes,
    )

    private fun render(vararg entries: HistoryEntry): String = DashboardRenderer().render(
        listOf(DriverDashboardData(slug = "cubrid-jdbc", entries = entries.toList(), latest = null)),
    )

    @Test
    fun `renders a self-contained html with chart, table, and changes`() {
        val html = DashboardRenderer().render(
            listOf(
                DriverDashboardData(
                    slug = "cubrid-jdbc",
                    entries = listOf(
                        entry("2026-07-04", 40.0),
                        entry(
                            "2026-07-05",
                            41.0,
                            changes = listOf(
                                MethodChange("java.sql.Connection", "Connection.setSchema(String)", "NOT_FOUND", "FULLY_IMPLEMENTED"),
                            ),
                        ),
                    ),
                    latest = null,
                ),
            ),
        )

        assertThat(html).contains("<svg")
        assertThat(html).contains("CUBRID JDBC")
        assertThat(html).contains("Connection.setSchema(String)")
        assertThat(html).contains("41.0")
        // Per-group breakdown wired into the payload + template.
        assertThat(html).contains("\"group\":\"PERIPHERAL\"")
        assertThat(html).contains("JDBC (core)")
        // Self-contained: no external loads. (The SVG namespace URI string is
        // allowed — it is an identifier, not a network request.)
        assertThat(html).doesNotContain("<link", "<script src", "fetch(", "import(", "url(http")
        // Data embedded as JSON, not string-concatenated into JS
        assertThat(html).contains("application/json")
    }

    @Test
    fun `splits a trend into spec segments by comparing spec versions`() {
        // Given: spec-2 begins on 07-06 without specChanged, as in the real history
        val entries = listOf(
            entry("2026-07-05", 40.0, spec = "spec-1"),
            entry("2026-07-06", 42.0, spec = "spec-2"),
            entry("2026-07-07", 43.0, spec = "spec-2"),
            entry("2026-12-23", 70.0, spec = "spec-3", specChanged = true),
        )

        // When
        val segments = specSegments(entries)

        // Then
        assertThat(segments.map { segment -> segment.map { it.date } }).containsExactly(
            listOf("2026-07-05"),
            listOf("2026-07-06", "2026-07-07"),
            listOf("2026-12-23"),
        )
    }

    @Test
    fun `embeds spec segments, boundary markers and the metric definition`() {
        // When
        val html = render(
            entry("2026-07-05", 40.0, spec = "spec-1"),
            entry("2026-07-06", 42.0, spec = "spec-2"),
        )

        // Then
        assertThat(html).contains(
            "\"segments\":[[{\"date\":\"2026-07-05\",\"percent\":40.0,\"spec\":\"spec-1\"}]," +
                "[{\"date\":\"2026-07-06\",\"percent\":42.0,\"spec\":\"spec-2\"}]]",
        )
        assertThat(html).contains("\"stroke-dasharray\": \"6,4\"")
        assertThat(html).contains("It does not check correctness.")
        assertThat(html).contains("https://github.com/Srltas/jdbc-coverage/blob/main/docs/ANALYSIS_RULES.md")
    }

    @Test
    fun `today table does not compare with a run under another spec`() {
        // When
        val sameSpec = render(entry("2026-12-21", 55.0, spec = "spec-2"), entry("2026-12-22", 55.8, spec = "spec-2"))
        val newSpec = render(
            entry("2026-12-22", 55.8, spec = "spec-2"),
            entry("2026-12-23", 70.7, spec = "spec-3", specChanged = true),
        )

        // Then
        assertThat(sameSpec).contains("\"prevPercent\":55.0")
        assertThat(newSpec).contains("\"prevPercent\":null")
    }

    /** The recent changes data block of a page rendered from one list of entries per driver. */
    private fun recentChanges(vararg drivers: List<HistoryEntry>): JsonNode {
        val html = DashboardRenderer().render(drivers.map { DriverDashboardData(slug = "any", entries = it, latest = null) })
        return ObjectMapper().readTree(html.substringAfter("id=\"changes-data\">").substringBefore("</script>"))
    }

    @Test
    fun `recent changes lists every day a method changed, newest first`() {
        // Given
        val changes = recentChanges(
            listOf(
                entry("2026-07-04", 40.0),
                entry(
                    "2026-07-05",
                    41.0,
                    changes = listOf(
                        MethodChange("java.sql.Connection", "Connection.setSchema(String)", "NOT_FOUND", "FULLY_IMPLEMENTED"),
                        MethodChange("java.sql.Blob", "Blob.free()", "THROWS_UNSUPPORTED", "DELEGATES"),
                    ),
                ),
                entry("2026-07-06", 41.0),
            ),
            listOf(
                entry("2026-07-04", 50.0),
                entry(
                    "2026-07-06",
                    49.9,
                    changes = listOf(
                        MethodChange("java.sql.Clob", "Clob.free()", "FULLY_IMPLEMENTED", "RETURNS_DEFAULT"),
                    ),
                ),
            ),
        )

        // Then
        assertThat(changes.map { listOf(it["date"].asText(), it["driver"].asInt(), it["previous"].asDouble(), it["percent"].asDouble()) })
            .containsExactly(listOf("2026-07-06", 1, 50.0, 49.9), listOf("2026-07-05", 0, 40.0, 41.0))
        assertThat(changes[1]["methods"].names()).containsExactly("Connection.setSchema(String)", "Blob.free()")
        val status = changes[0]["methods"][0]
        assertThat(status["before"]["label"].asText()).isEqualTo("Fully Implemented")
        assertThat(status["before"]["level"].asText()).isEqualTo("IMPLEMENTED")
        assertThat(status["after"]["label"].asText()).isEqualTo("Returns Default")
        assertThat(status["after"]["level"].asText()).isEqualTo("STUB")
    }

    @Test
    fun `recent changes lists a new spec version without comparing across it`() {
        // Given: as in the spec-2 history, the first day under a new spec may lack specChanged
        val changes = recentChanges(
            listOf(
                entry("2026-07-05", 40.0, spec = "spec-1"),
                entry("2026-07-06", 42.0, spec = "spec-2"),
                entry("2026-07-07", 42.0, spec = "spec-2"),
            ),
        )

        // Then
        assertThat(changes.map { it["date"].asText() to it["spec"].asText() }).containsExactly("2026-07-06" to "spec-2")
        assertThat(changes[0]["previous"].isNull).isTrue()
        assertThat(changes[0]["methods"]).isEmpty()
    }

    private fun method(name: String, status: ImplementationStatus, version: JdbcVersion = JdbcVersion.V1_0) = MethodResult(
        MethodSignature("java.sql.${name.substringBefore('.')}", name.substringAfter('.'), listOf("int"), "void", version),
        status,
    )

    private fun report(driver: String, spec: String, day: String, vararg methods: MethodResult) = AnalysisReport(
        driverName = driver,
        sourcePath = "/tmp/src",
        analyzedAt = Instant.parse("${day}T00:00:00Z"),
        interfaces = methods.groupBy { it.specMethod.interfaceName }.map { (name, list) -> InterfaceResult(name, "d.C", list) },
        specVersion = spec,
    )

    /** The method map data block of a page rendered from [reports]. */
    private fun methodMap(vararg reports: AnalysisReport?): JsonNode {
        val html = DashboardRenderer().render(
            reports.map { DriverDashboardData(slug = "any", entries = listOf(entry("2026-12-22", 70.7)), latest = it) },
        )
        return ObjectMapper().readTree(html.substringAfter("id=\"map-data\">").substringBefore("</script>"))
    }

    private fun JsonNode.names(): List<String> = map { it["name"].asText() }

    @Test
    fun `method map lists the headline methods by interface with every driver's status`() {
        // Given: the second driver reports its interfaces in another order, and SQLInput is peripheral
        val map = methodMap(
            report(
                "CUBRID JDBC", "spec-3", "2026-12-22",
                method("Wrapper.unwrap", ImplementationStatus.Delegates, JdbcVersion.V4_0),
                method("Savepoint.getSavepointId", ImplementationStatus.NotFound, JdbcVersion.V3_0),
                method("SQLInput.readInt", ImplementationStatus.NotFound, JdbcVersion.V2_0),
                method("SQLInput.readLong", ImplementationStatus.NotFound, JdbcVersion.V2_0),
                method("SQLInput.readByte", ImplementationStatus.NotFound, JdbcVersion.V2_0),
                method("Statement.setMaxRows", ImplementationStatus.FullyImplemented),
                method("Statement.setPoolable", ImplementationStatus.ReturnsDefault, JdbcVersion.V4_0),
            ),
            report(
                "PostgreSQL JDBC", "spec-3", "2026-12-22",
                method("Statement.setMaxRows", ImplementationStatus.FullyImplemented),
                method("Statement.setPoolable", ImplementationStatus.FullyImplemented, JdbcVersion.V4_0),
                method("Savepoint.getSavepointId", ImplementationStatus.Partial, JdbcVersion.V3_0),
                method("Wrapper.unwrap", ImplementationStatus.ThrowsUnsupported, JdbcVersion.V4_0),
            ),
        )

        // Then: the largest interface first, equal sizes by name, methods in spec order
        assertThat(map["interfaces"].names()).containsExactly("Statement", "Savepoint", "Wrapper")
        assertThat(map["interfaces"][0]["methods"].map { it.asText() }).containsExactly("setMaxRows(int)", "setPoolable(int)")
        assertThat(map["interfaces"][0]["versions"].map { it.asText() }).containsExactly("1.0", "4.0")
        // One status per method in the same order for each driver
        val statuses = map["drivers"].associate { driver ->
            driver["name"].asText() to driver["statuses"].map { i ->
                map["statuses"][i.asInt()].let { it["label"].asText() to it["level"].asText() }
            }
        }
        assertThat(statuses["CUBRID JDBC"]).containsExactly(
            "Fully Implemented" to "IMPLEMENTED",
            "Returns Default" to "STUB",
            "Not Found" to "NOT_FOUND",
            "Delegates" to "IMPLEMENTED",
        )
        assertThat(statuses["PostgreSQL JDBC"]).containsExactly(
            "Fully Implemented" to "IMPLEMENTED",
            "Fully Implemented" to "IMPLEMENTED",
            "Partial" to "IMPLEMENTED",
            "Throws Unsupported" to "STUB",
        )
    }

    @Test
    fun `method map leaves out drivers without a report or measured under an older spec`() {
        // Given: under spec-2 the older report knows another set of methods
        val map = methodMap(
            report("CUBRID JDBC", "spec-3", "2026-12-23", method("Savepoint.getSavepointId", ImplementationStatus.Partial)),
            null,
            report("PostgreSQL JDBC", "spec-2", "2026-12-22", method("Savepoint.getSavepointName", ImplementationStatus.Partial)),
        )

        // Then
        assertThat(map["drivers"].names()).containsExactly("CUBRID JDBC")
    }

    @Test
    fun `without any report the method map stays hidden`() {
        // When
        val html = render(entry("2026-12-22", 70.7))

        // Then
        assertThat(html).contains("<section id=\"map\" hidden>")
        assertThat(html).contains("id=\"map-data\">null</script>")
    }
}
