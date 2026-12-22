package com.jdbccoverage.detector

import com.github.javaparser.StaticJavaParser
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration
import com.github.javaparser.ast.body.MethodDeclaration
import com.jdbccoverage.model.ImplementationStatus
import com.jdbccoverage.model.JdbcVersion
import com.jdbccoverage.model.MethodSignature
import com.jdbccoverage.spec.JdbcSpecLoader
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * spec-3 classification (docs/superpowers/specs/2026-12-22-spec3-classification-design.md):
 * fixed-answer methods (4.2), JDK default declarations (4.3), and unusedParams (4.4).
 */
class ImplementationDetectorSpec3Test {

    private val detector = ImplementationDetector()

    private fun parseMethod(code: String): MethodDeclaration =
        StaticJavaParser.parse("class Test { $code }").findAll(MethodDeclaration::class.java).first()

    private fun fixedAnswer(code: String): ImplementationStatus =
        detector.analyzeMethodBody(parseMethod(code), fixedAnswer = true)

    /** Parses and registers [source]; the first class declared is the entry class. */
    private fun entryClassOf(source: String): ClassOrInterfaceDeclaration {
        val cu = StaticJavaParser.parse(source)
        detector.registerCompilationUnits(listOf(cu))
        return cu.findAll(ClassOrInterfaceDeclaration::class.java).first { !it.isInterface }
    }

    private fun dmd(name: String, returns: String) = MethodSignature(
        "java.sql.DatabaseMetaData", name, emptyList(), returns, JdbcVersion.V1_0, fixedAnswer = true,
    )

    private fun statement(name: String, vararg params: String) = MethodSignature(
        "java.sql.Statement", name, params.toList(), "int", JdbcVersion.V1_0,
    )

    // ── 4.2 fixed-answer methods ────────────────────────────────────────────

    @Test
    fun `fixed-answer literal after validation is a constant answer`() {
        // Given: CUBRID getDatabaseProductName
        val code = """
            public String getDatabaseProductName() throws SQLException {
                checkIsOpen();
                return "CUBRID";
            }
        """

        // When / Then
        assertThat(fixedAnswer(code)).isEqualTo(ImplementationStatus.ConstantAnswer)
        assertThat(detector.analyzeMethodBody(parseMethod(code))).isEqualTo(ImplementationStatus.ReturnsDefault)
    }

    @Test
    fun `fixed-answer single literal return is a constant answer`() {
        assertThat(fixedAnswer("public boolean supportsGroupBy() { return true; }"))
            .isEqualTo(ImplementationStatus.ConstantAnswer)
        assertThat(fixedAnswer("public boolean supportsBatchUpdates() { return false; }"))
            .isEqualTo(ImplementationStatus.ConstantAnswer)
    }

    @Test
    fun `constants and constant expressions are fixed values`() {
        listOf(
            "return SQL_MAX_CHAR_LITERAL_LEN;",
            "return (SQL_MAX_CHAR_LITERAL_LEN / 8);",
            "return CUBRIDDriver.version_string;",
            "return java.sql.Connection.TRANSACTION_READ_COMMITTED;",
            "return RowIdLifetime.ROWID_UNSUPPORTED;",
            "return \"ABS, \" + \"CEIL\";",
            "return -1;",
            "return (int) MAX_LEN;",
        ).forEach { ret ->
            // When
            val status = fixedAnswer("public int getX() throws SQLException { checkIsOpen(); $ret }")

            // Then
            assertThat(status).describedAs(ret).isEqualTo(ImplementationStatus.ConstantAnswer)
        }
    }

    @Test
    fun `static fields declared in the class chain are fixed values`() {
        // Given: a lower-case static field declared in the parent class
        val entry = entryClassOf(
            """
            class Meta extends BaseMeta {
                public int getMaxColumnsInTable() throws SQLException { checkIsOpen(); return maxColumns; }
                public int getMaxColumnsInIndex() throws SQLException { checkIsOpen(); return this.maxColumns; }
            }
            class BaseMeta { static final int maxColumns = 1024; }
            """,
        )

        // When
        val bare = detector.detect(dmd("getMaxColumnsInTable", "int"), entry)
        val qualified = detector.detect(dmd("getMaxColumnsInIndex", "int"), entry)

        // Then
        assertThat(bare.status).isEqualTo(ImplementationStatus.ConstantAnswer)
        assertThat(qualified.status).isEqualTo(ImplementationStatus.ConstantAnswer)
    }

    @Test
    fun `null, conditionals, calls and instance fields are not fixed values`() {
        // Given
        val entry = entryClassOf(
            """
            class Meta {
                private int maxRows;
                private Conn con;
                public String getCatalogSeparator() throws SQLException { checkIsOpen(); return null; }
                public boolean supportsSavepoints() throws SQLException { checkIsOpen(); return major >= 11 ? true : false; }
                public boolean supportsSchemasInDataManipulation() throws SQLException { checkIsOpen(); return con.isSchemaSupported(); }
                public boolean supportsSchemasInTableDefinitions() throws SQLException { return con.isSchemaSupported(); }
                public int getMaxRowSize() throws SQLException { checkIsOpen(); return maxRows; }
                public int getMaxStatements() throws SQLException { checkIsOpen(); return this.maxRows; }
                public String getProcedureTerm() throws SQLException { checkIsOpen(); return con.procedureTerm; }
            }
            """,
        )

        // When
        fun statusOf(name: String, returns: String) = detector.detect(dmd(name, returns), entry).status

        // Then
        assertThat(statusOf("getCatalogSeparator", "String")).isEqualTo(ImplementationStatus.ReturnsDefault)
        assertThat(statusOf("supportsSavepoints", "boolean")).isEqualTo(ImplementationStatus.FullyImplemented)
        assertThat(statusOf("supportsSchemasInDataManipulation", "boolean"))
            .isEqualTo(ImplementationStatus.FullyImplemented)
        assertThat(statusOf("supportsSchemasInTableDefinitions", "boolean")).isEqualTo(ImplementationStatus.Delegates)
        assertThat(statusOf("getMaxRowSize", "int")).isEqualTo(ImplementationStatus.FullyImplemented)
        assertThat(statusOf("getMaxStatements", "int")).isEqualTo(ImplementationStatus.FullyImplemented)
        assertThat(statusOf("getProcedureTerm", "String")).isEqualTo(ImplementationStatus.FullyImplemented)
    }

    @Test
    fun `fixed-answer rule has no cap on validation calls`() {
        // Given: four validation and logging calls before the answer
        val code = """
            public int getMaxConnections() throws SQLException {
                checkIsOpen();
                checkConnection();
                logger.fine("getMaxConnections");
                verifyState();
                return 0;
            }
        """

        // When / Then
        assertThat(fixedAnswer(code)).isEqualTo(ImplementationStatus.ConstantAnswer)
    }

    @Test
    fun `methods without fixedAnswer keep the spec-2 rules`() {
        // Given
        val literal = parseMethod("public int getFetchSize() throws SQLException { checkIsOpen(); return 0; }")
        val constant = parseMethod(
            "public int getHoldability() throws SQLException { checkIsOpen(); return HOLD_CURSORS_OVER_COMMIT; }",
        )

        // When / Then
        assertThat(detector.analyzeMethodBody(literal)).isEqualTo(ImplementationStatus.ReturnsDefault)
        assertThat(detector.analyzeMethodBody(constant)).isEqualTo(ImplementationStatus.FullyImplemented)
    }

    // ── 4.3 JDK default declarations ────────────────────────────────────────

    @Test
    fun `a method the driver leaves to the JDK is classified by the JDK declaration`() {
        // Given: entry classes that override none of the defaults
        val stmt = entryClassOf("class Stmt { }")
        val meta = entryClassOf("class Meta { }")
        val conn = entryClassOf("class Conn { }")

        // When
        fun detectDefault(key: String, entry: ClassOrInterfaceDeclaration) = detector.detect(SPEC.getValue(key), entry)

        // Then
        assertThat(detectDefault("Statement.getLargeUpdateCount()", stmt))
            .isEqualTo(Detection(ImplementationStatus.ThrowsUnsupported, jdkDefault = true))
        assertThat(detectDefault("Statement.executeLargeUpdate(String,int)", stmt).status)
            .isEqualTo(ImplementationStatus.ThrowsUnsupported)
        assertThat(detectDefault("Statement.getLargeMaxRows()", stmt).status)
            .isEqualTo(ImplementationStatus.ReturnsDefault)
        assertThat(detectDefault("Statement.enquoteLiteral(String)", stmt))
            .isEqualTo(Detection(ImplementationStatus.Delegates, jdkDefault = true))
        assertThat(detectDefault("DatabaseMetaData.supportsRefCursors()", meta))
            .isEqualTo(Detection(ImplementationStatus.ConstantAnswer, jdkDefault = true))
        assertThat(detectDefault("Connection.beginRequest()", conn).status)
            .isEqualTo(ImplementationStatus.ReturnsDefault)
        assertThat(detectDefault("Connection.enquoteIdentifier(String,boolean)", conn))
            .isEqualTo(Detection(ImplementationStatus.FullyImplemented, jdkDefault = true))
    }

    @Test
    fun `every bundled JDK default declaration parses and classifies`() {
        // Given
        val empty = entryClassOf("class Empty { }")
        val defaults = SPEC.values.filter { it.jdkDefault != null }

        // When
        val detections = defaults.map { detector.detect(it, empty) }

        // Then: design 4.3, JDK 26 bodies
        assertThat(detections).hasSize(50).allMatch { it.jdkDefault }
        assertThat(detections.groupingBy { it.status.key }.eachCount()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                "THROWS_UNSUPPORTED" to 32,
                "RETURNS_DEFAULT" to 3,
                "CONSTANT_ANSWER" to 3,
                "DELEGATES" to 7,
                "FULLY_IMPLEMENTED" to 5,
            ),
        )
    }

    @Test
    fun `every bundled JDK default declaration has its spec method's match key`() {
        // Given
        val defaults = SPEC.values.filter { it.jdkDefault != null }

        // When: parse each declaration as the detector does and rebuild its match key
        val mismatched = defaults.filter { spec ->
            val method = StaticJavaParser.parse("interface JdkDefault {\n${spec.jdkDefault}}")
                .findAll(MethodDeclaration::class.java).single()
            val params = method.parameters.joinToString(",") { it.type.asString().substringBefore('<') }
            "${method.nameAsString}($params)" != spec.matchKey
        }

        // Then
        assertThat(defaults).hasSize(50)
        assertThat(mismatched.map { it.displayName }).isEmpty()
    }

    @Test
    fun `a driver override or inherited method wins over the JDK declaration`() {
        // Given
        val entry = entryClassOf(
            """
            class Stmt extends BaseStmt {
                public long getLargeUpdateCount() throws SQLException { return largeCount; }
            }
            class BaseStmt {
                public long getLargeMaxRows() throws SQLException { checkOpen(); return maxRows; }
            }
            """,
        )

        // When
        val own = detector.detect(SPEC.getValue("Statement.getLargeUpdateCount()"), entry)
        val inherited = detector.detect(SPEC.getValue("Statement.getLargeMaxRows()"), entry)

        // Then
        assertThat(own).isEqualTo(Detection(ImplementationStatus.FullyImplemented))
        assertThat(inherited).isEqualTo(Detection(ImplementationStatus.FullyImplemented))
    }

    @Test
    fun `a method without a JDK default stays not found`() {
        // Given
        val entry = entryClassOf("class Stmt { }")

        // When
        val detection = detector.detect(SPEC.getValue("Statement.executeUpdate(String)"), entry)

        // Then
        assertThat(detection).isEqualTo(Detection(ImplementationStatus.NotFound))
    }

    // ── 4.4 unusedParams ────────────────────────────────────────────────────

    @Test
    fun `unused parameters are listed for implemented bodies only`() {
        // Given
        val entry = entryClassOf(
            """
            class Stmt {
                public int executeUpdate(String sql, int[] columnIndexes) throws SQLException { return executeUpdate(sql); }
                public void setFetchSize(int rows) throws SQLException { this.fetchSize = rows; }
                public void setQueryTimeout(int seconds) throws SQLException { run(() -> apply(seconds)); }
                public void setCursorName(String name) throws SQLException { throw new SQLFeatureNotSupportedException(); }
            }
            """,
        )

        // When
        val keysOnly = detector.detect(statement("executeUpdate", "String", "int[]"), entry)
        val used = detector.detect(statement("setFetchSize", "int"), entry)
        val inLambda = detector.detect(statement("setQueryTimeout", "int"), entry)
        val stub = detector.detect(statement("setCursorName", "String"), entry)

        // Then
        assertThat(keysOnly).isEqualTo(Detection(ImplementationStatus.Delegates, unusedParams = listOf("columnIndexes")))
        assertThat(used).isEqualTo(Detection(ImplementationStatus.FullyImplemented))
        assertThat(inLambda).isEqualTo(Detection(ImplementationStatus.FullyImplemented))
        assertThat(stub).isEqualTo(Detection(ImplementationStatus.ThrowsUnsupported))
    }

    @Test
    fun `constant answers carry no unused parameters`() {
        // Given
        val entry = entryClassOf(
            "class Meta { public boolean supportsConvert(int fromType, int toType) { return false; } }",
        )
        val spec = MethodSignature(
            "java.sql.DatabaseMetaData", "supportsConvert", listOf("int", "int"), "boolean", JdbcVersion.V1_0,
            fixedAnswer = true,
        )

        // When
        val detection = detector.detect(spec, entry)

        // Then
        assertThat(detection).isEqualTo(Detection(ImplementationStatus.ConstantAnswer))
    }

    private companion object {
        /** Bundled spec methods keyed by "Interface.matchKey", e.g. "Statement.getLargeUpdateCount()". */
        val SPEC: Map<String, MethodSignature> = JdbcSpecLoader().loadAll()
            .associateBy { "${it.interfaceName.substringAfterLast('.')}.${it.matchKey}" }
    }
}
