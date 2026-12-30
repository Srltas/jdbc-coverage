package com.jdbccoverage.cli

import com.jdbccoverage.model.ImplementationStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class RunAnalysisTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `records JDK defaults and unused parameters, and leaves classless interfaces not found`() {
        // Given: a statement class that overrides no JDK default, and no DatabaseMetaData class
        val pkg = Files.createDirectories(tempDir.resolve("d"))
        Files.writeString(
            pkg.resolve("Stmt.java"),
            """
            package d;

            public class Stmt implements java.sql.Statement {
                public int executeUpdate(String sql, int[] columnIndexes) throws java.sql.SQLException {
                    return executeUpdate(sql);
                }
            }
            """.trimIndent(),
        )

        // When
        val report = runAnalysis(
            listOf(tempDir),
            driverName = "X",
            entryClasses = listOf("java.sql.Statement=d.Stmt"),
        )

        // Then
        val methods = checkNotNull(report).interfaces.flatMap { it.methods }
            .associateBy { "${it.specMethod.interfaceName.substringAfterLast('.')}.${it.specMethod.matchKey}" }
        val largeCount = methods.getValue("Statement.getLargeUpdateCount()")
        assertThat(largeCount.status).isEqualTo(ImplementationStatus.ThrowsUnsupported)
        assertThat(largeCount.jdkDefault).isTrue()
        assertThat(largeCount.implementingClass).isEqualTo("d.Stmt")
        val keysOnly = methods.getValue("Statement.executeUpdate(String,int[])")
        assertThat(keysOnly.status).isEqualTo(ImplementationStatus.Delegates)
        assertThat(keysOnly.jdkDefault).isFalse()
        assertThat(keysOnly.unusedParams).containsExactly("columnIndexes")
        val refCursors = methods.getValue("DatabaseMetaData.supportsRefCursors()")
        assertThat(refCursors.status).isEqualTo(ImplementationStatus.NotFound)
        assertThat(refCursors.jdkDefault).isFalse()
    }

    @Test
    fun `measures older sources without the pinned class only when asked to`() {
        // Given: CUBRID sources from before the driver had the Savepoint class its profile pins
        val pkg = Files.createDirectories(tempDir.resolve("cubrid/jdbc/driver"))
        Files.writeString(
            pkg.resolve("CUBRIDDriver.java"),
            "package cubrid.jdbc.driver; public class CUBRIDDriver implements java.sql.Driver {}",
        )

        // When
        val strict = runAnalysis(listOf(tempDir), driverName = "X")
        val lenient = runAnalysis(listOf(tempDir), driverName = "X", allowMissingPins = true)

        // Then
        assertThat(strict).isNull()
        val classes = checkNotNull(lenient).interfaces.associate { it.interfaceName to it.implementingClass }
        assertThat(classes["java.sql.Driver"]).isEqualTo("cubrid.jdbc.driver.CUBRIDDriver")
        assertThat(classes["java.sql.Savepoint"]).isNull()
    }
}
