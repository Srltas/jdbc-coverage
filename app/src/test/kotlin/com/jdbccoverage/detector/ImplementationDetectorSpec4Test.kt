package com.jdbccoverage.detector

import com.github.javaparser.StaticJavaParser
import com.github.javaparser.ast.body.MethodDeclaration
import com.jdbccoverage.model.ImplementationStatus
import com.jdbccoverage.profile.ClassifyAs
import com.jdbccoverage.profile.StubHelper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** spec-4 (design 3): bodies that do the same get the same status in every driver's coding style. */
class ImplementationDetectorSpec4Test {

    private val detector = ImplementationDetector(
        stubHelpers = listOf(
            StubHelper("SQLServerException.throwNotSupportedException", ClassifyAs.THROWS_SQL_EXCEPTION),
        ),
    )

    private fun statusOf(code: String): ImplementationStatus =
        detector.analyzeMethodBody(
            StaticJavaParser.parse("class Test { $code }").findFirst(MethodDeclaration::class.java).get(),
        )

    // ── Rule 1: an `if` that only guards logging ─────────────────────────────

    @Test
    fun `logging behind a level check is still only logging`() {
        // MSSQL ResultSet.clearWarnings()
        val status = statusOf(
            """
            public void clearWarnings() throws SQLServerException {
                if (loggerExternal.isLoggable(Level.FINER)) {
                    loggerExternal.entering(getClassNameLogging(), "clearWarnings");
                }
                if (loggerExternal.isLoggable(Level.FINER))
                    loggerExternal.exiting(getClassNameLogging(), "clearWarnings");
            }
            """,
        )
        assertThat(status).isEqualTo(ImplementationStatus.ReturnsDefault)
    }

    @Test
    fun `an if that does work or has an else is not logging`() {
        val work = statusOf("void setFetchSize(int rows) { if (rows > 0) { checkClosed(); fetchSize = rows; } }")
        val otherwise = statusOf("void close() { if (closed) { log.debug(\"twice\"); } else { release(); } }")

        assertThat(listOf(work, otherwise)).containsOnly(ImplementationStatus.FullyImplemented)
    }

    // ── Rule 2: a body inside a lock ─────────────────────────────────────────

    @Test
    fun `a body inside a lock resource is judged by what it does`() {
        // PostgreSQL Clob.setString(long, String)
        val throwing = statusOf(
            """
            public int setString(long pos, String str) throws SQLException {
                try (ResourceLock ignore = lock.obtain()) {
                    checkFreed();
                    throw Driver.notImplemented(this.getClass(), "setString(long,str)");
                }
            }
            """,
        )
        val working = statusOf(
            """
            public void free() throws SQLException {
                try (ResourceLock ignore = lock.obtain()) {
                    subLOs = null;
                }
            }
            """,
        )

        assertThat(throwing).isEqualTo(ImplementationStatus.ThrowsUnsupported)
        assertThat(working).isEqualTo(ImplementationStatus.FullyImplemented)
    }

    @Test
    fun `a body between lock and unlock is judged by what it does`() {
        // MySQL PooledConnection.getConnection()
        val status = statusOf(
            """
            public Connection getConnection() throws SQLException {
                this.lock.lock();
                try {
                    return getConnection(true, false);
                } finally {
                    this.lock.unlock();
                }
            }
            """,
        )
        assertThat(status).isEqualTo(ImplementationStatus.Delegates)
    }

    @Test
    fun `a try that does more than hold a lock keeps its own status`() {
        val cleanup = statusOf("void free() { try { checkFreed(); } finally { stream.close(); } }")
        val resource = statusOf("void ping() { try (Statement s = open()) { checkClosed(); } }")
        val handler = statusOf("void ping() { lock.lock(); try { checkClosed(); } catch (Exception e) { abort(e); } finally { lock.unlock(); } }")

        assertThat(listOf(cleanup, resource, handler)).containsOnly(ImplementationStatus.FullyImplemented)
    }

    // ── Rule 3: nothing runs after a call that always throws ─────────────────

    @Test
    fun `code after a throwing helper does not count`() {
        // MSSQL ResultSet.getArray(int)
        val status = statusOf(
            """
            public Array getArray(int i) throws SQLServerException {
                SQLServerException.throwNotSupportedException(stmt.connection, stmt);
                return null;
            }
            """,
        )
        assertThat(status).isEqualTo(ImplementationStatus.ThrowsSqlException)
    }

    @Test
    fun `a throwing helper on one path only does not make a stub`() {
        val branch = statusOf(
            """
            public void setHoldability(int holdability) throws SQLServerException {
                if (holdability == 0) {
                    SQLServerException.throwNotSupportedException(this, this);
                }
                this.holdability = holdability;
            }
            """,
        )
        val afterReturn = statusOf(
            """
            public Array getArray(int i) throws SQLServerException {
                if (i == 1) {
                    return first;
                }
                SQLServerException.throwNotSupportedException(stmt.connection, stmt);
                return null;
            }
            """,
        )

        assertThat(branch.isImplemented()).isTrue()
        assertThat(afterReturn.isImplemented()).isTrue()
    }

    // ── Rule 4: any number of checks before a literal ────────────────────────

    @Test
    fun `the number of checks before a literal does not matter`() {
        // CUBRID ResultSet.rowInserted()
        val status = statusOf(
            """
            public synchronized boolean rowInserted() throws SQLException {
                checkIsOpen();
                checkIsSensitive();
                checkRowIsValidForGet();
                return false;
            }
            """,
        )
        assertThat(status).isEqualTo(ImplementationStatus.ReturnsDefault)
    }
}
