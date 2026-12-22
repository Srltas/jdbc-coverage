package com.jdbccoverage.report.dashboard

import com.jdbccoverage.history.CumulativePoint
import com.jdbccoverage.history.GroupPoint
import com.jdbccoverage.history.HistoryEntry
import com.jdbccoverage.history.MethodChange
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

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
}
