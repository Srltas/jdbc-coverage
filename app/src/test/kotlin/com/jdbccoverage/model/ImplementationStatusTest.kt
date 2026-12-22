package com.jdbccoverage.model

import com.jdbccoverage.model.ImplementationStatus.Companion.toLevel1
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

class ImplementationStatusTest {

    @Test
    fun `constant answer round-trips through its key`() {
        // Given
        val status = ImplementationStatus.ConstantAnswer

        // When
        val parsed = ImplementationStatus.fromKey(status.key)

        // Then
        assertThat(status.key).isEqualTo("CONSTANT_ANSWER")
        assertThat(status.label).isEqualTo("Constant Answer")
        assertThat(parsed).isEqualTo(status)
    }

    @Test
    fun `constant answer is implemented and scores like partial`() {
        // Given
        val status = ImplementationStatus.ConstantAnswer

        // When / Then
        assertThat(status.isImplemented()).isTrue()
        assertThat(status.isStub()).isFalse()
        assertThat(status.toLevel1()).isEqualTo(Level1Status.IMPLEMENTED)
        assertThat(status.score())
            .isEqualTo(ImplementationStatus.Partial.score())
            .isLessThan(ImplementationStatus.FullyImplemented.score())
    }

    @Test
    fun `reports count constant answers as implemented`() {
        // Given
        val method = MethodResult(
            specMethod = MethodSignature(
                "java.sql.DatabaseMetaData", "getDatabaseProductName", emptyList(), "String", JdbcVersion.V1_0,
            ),
            status = ImplementationStatus.ConstantAnswer,
        )

        // When
        val report = AnalysisReport(
            driverName = "X",
            sourcePath = "/tmp/src",
            analyzedAt = Instant.parse("2026-12-22T00:00:00Z"),
            interfaces = listOf(InterfaceResult("java.sql.DatabaseMetaData", "d.Meta", listOf(method))),
        )

        // Then
        assertThat(method.level).isEqualTo(Level1Status.IMPLEMENTED)
        assertThat(report.totalImplemented).isEqualTo(1)
        assertThat(report.statusDistribution).containsEntry("Constant Answer", 1)
    }
}
