package com.jdbccoverage.detector

import com.github.javaparser.StaticJavaParser
import com.github.javaparser.ast.CompilationUnit
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration
import com.github.javaparser.ast.body.MethodDeclaration
import com.github.javaparser.ast.expr.Expression
import com.github.javaparser.ast.expr.NameExpr
import com.github.javaparser.ast.stmt.IfStmt
import com.github.javaparser.ast.stmt.ReturnStmt
import com.github.javaparser.ast.stmt.Statement
import com.jdbccoverage.model.ImplementationStatus
import com.jdbccoverage.model.MethodSignature
import com.jdbccoverage.profile.ClassifyAs
import com.jdbccoverage.profile.StubHelper

/**
 * Detects the implementation level of JDBC methods in driver source code.
 *
 * Analyzes method bodies to determine if they are:
 * - Not found (method doesn't exist)
 * - Stubs (throw UnsupportedOperationException/SQLFeatureNotSupportedException,
 *   return default, etc.)
 * - Implemented (actual logic present)
 *
 * Driver profiles can extend the detector's recognition via two hooks:
 *
 * @param stubHelpers driver-specific helper-method calls that themselves
 *     throw an exception (e.g., MSSQL's
 *     `SQLServerException.throwNotSupportedException`). When a method body
 *     always reaches a call matching one of these patterns, the
 *     method is classified as a stub of the helper's declared type.
 *
 * @param extraStubExceptionClasses driver-specific exception class names
 *     that signal a stub when thrown (in addition to the built-in
 *     `STUB_EXCEPTION_NAME_REGEX` defaults).
 */
class ImplementationDetector(
    private val stubHelpers: List<StubHelper> = emptyList(),
    private val extraStubExceptionClasses: List<String> = emptyList(),
) {

    /**
     * Detect how [classDecl] implements [specMethod].
     *
     * Searches the class and then its superclasses found in the parsed sources. When
     * none of them declares the method and the spec carries the JDK's default
     * declaration ([MethodSignature.jdkDefault]), that declaration is classified
     * instead and flagged [Detection.jdkDefault] (spec-3, design 4.3).
     */
    fun detect(
        specMethod: MethodSignature,
        classDecl: ClassOrInterfaceDeclaration,
    ): Detection {
        val chain = classChain(classDecl)
        val driverMethod = chain.firstNotNullOfOrNull { findMatchingMethod(specMethod, it) }
        val method = driverMethod
            ?: specMethod.jdkDefault?.let { parseJdkDefault(it) }
            ?: return Detection(ImplementationStatus.NotFound)

        val status = analyzeMethodBody(method, specMethod.fixedAnswer, chain)
        return Detection(
            status = status,
            jdkDefault = driverMethod == null,
            unusedParams = if (status in UNUSED_PARAM_STATUSES) unusedParameters(method) else emptyList(),
        )
    }

    /**
     * The class followed by its superclasses found in the parsed sources, nearest first.
     * Stops at a class already in the chain, so a self-referencing `extends` cannot loop.
     */
    private fun classChain(classDecl: ClassOrInterfaceDeclaration): List<ClassOrInterfaceDeclaration> {
        val chain = mutableListOf(classDecl)
        while (true) {
            val current = chain.last()
            val parentName = current.extendedTypes.firstOrNull()?.nameAsString ?: break
            val parent = findClassByName(parentName, current) ?: break
            if (chain.any { it === parent }) break
            chain += parent
        }
        return chain
    }

    /** Parse a JDK default declaration ([MethodSignature.jdkDefault]) into a method with a body. */
    private fun parseJdkDefault(declaration: String): MethodDeclaration =
        StaticJavaParser.parse("interface JdkDefault {\n$declaration}")
            .findFirst(MethodDeclaration::class.java)
            .orElseThrow { IllegalStateException("No method in jdkDefault declaration:\n$declaration") }

    /**
     * Find a class declaration by simple name.
     *
     * Resolution order:
     * 1. Same compilation unit (fastest, most specific)
     * 2. Registry: same-package classes preferred over other-package classes
     *    (prevents simple-name collisions across packages, e.g. mysql.cj.jdbc.Statement
     *    vs mysql.cj.xdevapi.Statement)
     */
    private fun findClassByName(
        simpleName: String,
        referenceClass: ClassOrInterfaceDeclaration,
    ): ClassOrInterfaceDeclaration? {
        // 1. Search in the same compilation unit first
        val cu = referenceClass.findCompilationUnit().orElse(null)
        cu?.findAll(ClassOrInterfaceDeclaration::class.java)
            ?.find { it.nameAsString == simpleName }
            ?.let { return it }

        // 2. Search in registered compilation units
        val candidates = parentClassRegistryBySimple[simpleName]
            ?: return null
        if (candidates.size == 1) return candidates.first()

        // Prefer class in the same package as the reference class
        val refPkg = cu
            ?.packageDeclaration
            ?.map { it.nameAsString }
            ?.orElse("") ?: ""
        return candidates.firstOrNull { decl ->
            decl.findCompilationUnit()
                .flatMap { it.packageDeclaration }
                .map { it.nameAsString }
                .orElse("") == refPkg
        } ?: candidates.first()
    }

    /**
     * Register all parsed compilation units so parent classes can be found
     * across files.
     *
     * Maintains two indices:
     * - FQN → ClassDecl  (used for exact lookups)
     * - simpleName → List<ClassDecl>  (used for parent-chain traversal where
     *   only the simple name is known from the `extends` clause)
     */
    fun registerCompilationUnits(compilationUnits: List<CompilationUnit>) {
        for (cu in compilationUnits) {
            cu.findAll(ClassOrInterfaceDeclaration::class.java)
                .filter { !it.isInterface }
                .forEach { classDecl ->
                    val fqn = classDecl.fullyQualifiedName.orElse(classDecl.nameAsString)
                    parentClassRegistryByFqn[fqn] = classDecl
                    parentClassRegistryBySimple
                        .getOrPut(classDecl.nameAsString) { mutableListOf() }
                        .add(classDecl)
                }
        }
    }

    // FQN → ClassDecl (for precise lookups when FQN is known)
    private val parentClassRegistryByFqn = mutableMapOf<String, ClassOrInterfaceDeclaration>()

    // simpleName → List<ClassDecl> (for parent-chain traversal; same-package preferred)
    private val parentClassRegistryBySimple =
        mutableMapOf<String, MutableList<ClassOrInterfaceDeclaration>>()

    /**
     * Find a method in the class that matches the spec method signature.
     * Parameter types are compared after stripping generic parameters so that
     * e.g. "Class<T>" in source matches "Class" in the spec YAML.
     */
    private fun findMatchingMethod(
        specMethod: MethodSignature,
        classDecl: ClassOrInterfaceDeclaration,
    ): MethodDeclaration? {
        return classDecl.methods.find { method ->
            method.nameAsString == specMethod.methodName &&
                method.parameters.size == specMethod.parameterTypes.size &&
                matchesParameterTypes(method, specMethod.parameterTypes)
        }
    }

    /**
     * Check if method parameter types match the spec.
     *
     * Matching strategy (all three comparisons applied after generic-stripping):
     * 1. Exact match after stripping generics: "Class<T>" → "Class" == "Class"
     * 2. FQN → simple name:  "java.lang.String" ends with ".String"
     * 3. Simple name → FQN:  "String" is contained in "java.lang.String"
     */
    private fun matchesParameterTypes(
        method: MethodDeclaration,
        specTypes: List<String>,
    ): Boolean {
        return method.parameters.zip(specTypes).all { (param, specType) ->
            val paramType = stripGenericParameters(param.type.asString())
            val normalizedSpec = stripGenericParameters(specType)
            paramType == normalizedSpec ||
                paramType.endsWith(".$normalizedSpec") ||
                normalizedSpec.endsWith(".$paramType")
        }
    }

    /**
     * Strip generic type parameters for matching purposes.
     * "Class<T>"           → "Class"
     * "Map<String,Class<?>>" → "Map"
     */
    private fun stripGenericParameters(type: String): String {
        val idx = type.indexOf('<')
        return if (idx >= 0) type.substring(0, idx).trim() else type
    }

    /**
     * Analyze the body of a method to determine implementation level.
     *
     * Classification rules (applied in order; a body inside a lock is judged by the
     * statements inside, see [openLock]):
     *
     * 1. No body (abstract/interface)  → NotFound
     * 2. Empty body {}                 → ReturnsDefault
     * 2a. spec-3: a [fixedAnswer] method whose body is
     *     `(validation/logging call)* return <fixed value>;` → ConstantAnswer
     *     ([isFixedValue]; static fields are looked up in [chain])
     *
     * Single-statement methods:
     * 3a. throw UnsupportedOperationException / SQLFeatureNotSupportedException → ThrowsUnsupported
     * 3b. throw SQLException (other)   → ThrowsSqlException
     * 3c. throw (other)                → ThrowsUnsupported
     * 3d. return null/0/false/""       → ReturnsDefault
     * 3e. return someMethod(...)       → Delegates
     *
     * Single try-statement (try { return x.method() } catch...):
     * 3f. try wrapping a single delegation → Delegates
     *
     * Multi-statement methods:
     * 4a. Throw-only body (always reaches a throw)                     → stub
     *     (classified as ThrowsUnsupported / ThrowsSqlException based on throw type)
     * 4b. Contains "not supported" throw pattern AND other real logic → Partial
     * 4c. Only validation/logging calls, then at most a literal return → ReturnsDefault
     * 4d. otherwise                                                    → FullyImplemented
     */
    internal fun analyzeMethodBody(
        method: MethodDeclaration,
        fixedAnswer: Boolean = false,
        chain: List<ClassOrInterfaceDeclaration> = emptyList(),
    ): ImplementationStatus {
        val body = method.body.orElse(null)
            ?: return ImplementationStatus.NotFound

        val statements = openLock(body.statements)
        if (statements.isEmpty()) {
            return ImplementationStatus.ReturnsDefault
        }

        // spec-3 (design 4.2): a fixed-answer method answering with a constant is implemented.
        if (fixedAnswer && isConstantAnswer(statements, chain)) {
            return ImplementationStatus.ConstantAnswer
        }

        // ── Single-statement analysis ─────────────────────────────────────
        if (statements.size == 1) {
            val stmt = statements[0]

            // throw new UnsupportedOperationException / SQLFeatureNotSupportedException / etc.
            if (stmt.isThrowStmt) {
                return classifyThrow(stmt.asThrowStmt().expression.toString())
            }

            // return null / return 0 / return false / return someMethod()
            if (stmt.isReturnStmt) {
                val expr = stmt.asReturnStmt().expression.orElse(null)
                if (expr == null || isDefaultValue(expr)) {
                    return ImplementationStatus.ReturnsDefault
                }
                if (expr.isMethodCallExpr) {
                    return ImplementationStatus.Delegates
                }
            }

            // try { return x.method() } catch (...) { ... }
            // Treat as Delegates when the try-block contains a single delegation.
            if (stmt.isTryStmt) {
                val tryBodyStmts = stmt.asTryStmt().tryBlock.statements
                if (tryBodyStmts.size == 1 && tryBodyStmts[0].isReturnStmt) {
                    val innerExpr = tryBodyStmts[0].asReturnStmt().expression.orElse(null)
                    if (innerExpr != null && innerExpr.isMethodCallExpr) {
                        return ImplementationStatus.Delegates
                    }
                }
                // Fall through to multi-statement analysis for other try structures
            }
        }

        // ── Multi-statement analysis ──────────────────────────────────────
        // Bug 4: If body is "throw-only" (setup/logging + terminal throw with no real
        // logic path), classify as a stub by the throw type rather than Partial.
        // This catches MSSQL stubs like:
        //   if (logger...) logger.entering(...);
        //   MessageFormat form = new MessageFormat(...);
        //   Object[] msgArgs = { "method()" };
        //   throw new SQLServerException(this, form.format(msgArgs), null, 0, false);
        val throwOnlyClassification = classifyAsThrowOnlyIfApplicable(statements)
        if (throwOnlyClassification != null) {
            return throwOnlyClassification
        }

        val hasUnsupportedThrow = statements.any { stmt -> isUnsupportedThrow(stmt) }
        if (hasUnsupportedThrow) {
            return ImplementationStatus.Partial
        }

        // Bug 8: methods whose body is "validation/logging calls + (terminal
        // no-op)" are effectively stubs that return a placeholder value. Cover
        // both void methods (last stmt absent or any) and non-void methods
        // whose last stmt is `return <literal>`.
        //
        // Examples caught:
        //   public String getCatalog()                    // CUBRID
        //   { checkIsOpen(); return ""; }                  → ReturnsDefault
        //
        //   public boolean isReadOnly()                   // CUBRID
        //   { checkIsOpen(); return false; }              → ReturnsDefault
        //
        //   public void setSchema(String s)               // generic JDBC stub
        //   { checkOpen(); }                              → ReturnsDefault (void)
        if (looksLikeNoopWithValidation(method, statements)) {
            return ImplementationStatus.ReturnsDefault
        }

        return ImplementationStatus.FullyImplemented
    }

    /**
     * Bug 1 + 4: classify a `throw <expr>` based on the thrown type's textual name.
     *
     * Recognised patterns (string-based, since type resolution may not be available
     * for driver-specific exception classes):
     * - UnsupportedOperationException             → ThrowsUnsupported
     * - SQLFeatureNotSupportedException           → ThrowsUnsupported  (JDBC standard)
     * - SQLException / *SQLException* (suffix)    → ThrowsSqlException
     *   (catches PSQLException, SQLServerException, SQLPrepareException, …)
     * - NotUpdatable / OperationNotSupportedException / *NotSupported* / *NotImplemented*
     *                                             → ThrowsSqlException (driver-specific)
     * - anything else                             → ThrowsUnsupported (default)
     */
    private fun classifyThrow(throwExpr: String): ImplementationStatus = when {
        "UnsupportedOperationException" in throwExpr -> ImplementationStatus.ThrowsUnsupported
        "SQLFeatureNotSupportedException" in throwExpr -> ImplementationStatus.ThrowsUnsupported
        // Match SQLException and any driver-specific subclass whose name ends with
        // "SQLException" (PSQLException, SQLServerException, BatchUpdateException-style, …).
        // We use a regex anchored on word boundary + a *SQLException* suffix.
        SQL_EXCEPTION_REGEX.containsMatchIn(throwExpr) -> ImplementationStatus.ThrowsSqlException
        // Driver-specific "not supported" / "not updatable" exception names that don't
        // contain "SQLException" textually but signal an unsupported operation.
        STUB_EXCEPTION_NAME_REGEX.containsMatchIn(throwExpr) -> ImplementationStatus.ThrowsSqlException
        // Profile-provided exception class names (driver-specific stubs that the
        // built-in patterns don't recognize).
        matchesExtraStubException(throwExpr) -> ImplementationStatus.ThrowsSqlException
        else -> ImplementationStatus.ThrowsUnsupported
    }

    /** True if `text` mentions any profile-provided stub-exception class name. */
    private fun matchesExtraStubException(text: String): Boolean {
        if (extraStubExceptionClasses.isEmpty()) return false
        return extraStubExceptionClasses.any { className ->
            // Word-boundary check so "Foo" doesn't match "FooBar"
            Regex("\\b" + Regex.escape(className) + "\\b").containsMatchIn(text)
        }
    }

    /**
     * Bug 4: detect "throw-only" methods: the body always reaches a `throw`, or a
     * driver-specific helper that throws ([matchStubHelper]), because no `return`
     * comes before it. Returns the appropriate stub status (by throw type) when
     * applicable, otherwise null.
     *
     * Examples matched:
     *   MSSQL stubs:
     *     if (loggerExternal.isLoggable(FINER)) loggerExternal.entering(...);
     *     MessageFormat form = new MessageFormat(...);
     *     Object[] msgArgs = {"executeQuery()"};
     *     throw new SQLServerException(this, form.format(msgArgs), null, 0, false);
     *
     *     SQLServerException.throwNotSupportedException(stmt.connection, stmt);
     *     return null;                            (spec-4: never runs)
     *
     *   CUBRID stub:
     *     SQLClientInfoException clientEx = new SQLClientInfoException();
     *     clientEx.initCause(new UnsupportedOperationException());
     *     throw clientEx;
     *
     * Examples NOT matched (fall through to Partial / FullyImplemented):
     *   - try { … return x; } catch { throw … }   (the throw is not on every path)
     *   - if (x) throw …; return real;            (has a return path)
     */
    private fun classifyAsThrowOnlyIfApplicable(
        statements: List<Statement>,
    ): ImplementationStatus? {
        for (stmt in statements) {
            if (stmt.isThrowStmt) {
                return classifyThrow(stmt.asThrowStmt().expression.toString())
            }
            val helper = matchStubHelper(stmt)
            if (helper != null) {
                return when (helper.classify) {
                    ClassifyAs.THROWS_UNSUPPORTED -> ImplementationStatus.ThrowsUnsupported
                    ClassifyAs.THROWS_SQL_EXCEPTION -> ImplementationStatus.ThrowsSqlException
                }
            }
            // A return, nested ones included, means some path ends without throwing.
            if (stmt.findAll(ReturnStmt::class.java).isNotEmpty()) return null
        }
        return null
    }

    /**
     * Returns the first [StubHelper] whose `callPattern` textually appears in
     * the given statement, or null when no profile helper matches. Used to
     * detect driver-specific "throwing helper" method calls. A call inside an
     * `if` or another block is on one path only and does not match.
     */
    private fun matchStubHelper(stmt: Statement): StubHelper? {
        if (!stmt.isExpressionStmt) return null
        val text = stmt.toString()
        return stubHelpers.firstOrNull { text.contains(it.callPattern) }
    }

    /**
     * Returns true if the statement (or any nested statement) throws an
     * "operation not supported" exception.
     *
     * Recognised patterns:
     * - UnsupportedOperationException (any context)
     * - SQLFeatureNotSupportedException (any context)
     * - SQLException (or subclass) with "not supported" in the message text
     * - Driver-specific names like NotUpdatable / OperationNotSupportedException
     */
    private fun isUnsupportedThrow(stmt: Statement): Boolean {
        val text = stmt.toString()
        if ("UnsupportedOperationException" in text) return true
        if ("SQLFeatureNotSupportedException" in text) return true
        // SQLException or *SQLException* subclass throw with "not supported" message
        if (SQL_EXCEPTION_REGEX.containsMatchIn(text) &&
            ("not supported" in text.lowercase() || "notsupported" in text.lowercase())
        ) {
            return true
        }
        // Driver-specific stub-style exception names (built-in defaults)
        if (STUB_EXCEPTION_NAME_REGEX.containsMatchIn(text)) return true
        // Driver-specific stub-style exception names supplied by the active profile
        if (matchesExtraStubException(text)) return true
        return false
    }

    private companion object {
        /**
         * Matches exception class names in the broader "SQL-related" family.
         * The pattern is "any prefix" + "SQL" + "any suffix" + "Exception".
         *
         * Matches (some examples):
         *   SQLException           → "" + SQL + "" + Exception
         *   PSQLException          → "P" + SQL + "" + Exception
         *   SQLServerException     → "" + SQL + "Server" + Exception
         *   SQLClientInfoException → "" + SQL + "ClientInfo" + Exception
         *   SQLPrepareException    → "" + SQL + "Prepare" + Exception
         *   MySQLException         → "My" + SQL + "" + Exception
         *   SQLNonTransientConnectionException, SQLRecoverableException, …
         *
         * This catches both java.sql.SQLException and any driver-specific subclass
         * with "SQL" in its name (Microsoft SQLServerException, PostgreSQL
         * PSQLException, MariaDB SQLPrepareException, MySQL's *SQLException, …).
         */
        val SQL_EXCEPTION_REGEX = Regex("""\b[A-Za-z0-9_]*SQL[A-Za-z0-9_]*Exception\b""")

        /**
         * Driver-specific exception names that signal "unsupported / cannot do
         * this" but don't contain "SQL" textually. These are functionally stubs.
         *
         * Examples:
         *   NotUpdatable (MySQL — used inside ResultSetImpl.updateXxx stubs)
         *   OperationNotSupportedException (MySQL)
         *   NotImplementedException / NotSupportedException (common 3rd-party)
         */
        val STUB_EXCEPTION_NAME_REGEX = Regex(
            """\b(?:NotUpdatable|OperationNotSupportedException|NotImplementedException|NotSupportedException)\b""",
        )

        /** Upper-case constant name, e.g. `SQL_MAX_CHAR_LITERAL_LEN` (design 4.2). */
        val CONSTANT_NAME_REGEX = Regex("[A-Z][A-Z0-9_]*")

        /** Qualifier text read as a type name, e.g. `Connection`, `java.sql.Connection` (design 4.2). */
        val TYPE_NAME_REGEX = Regex("""([a-z]\w*\.)*[A-Z]\w*""")

        /** Statuses whose body gets [Detection.unusedParams] (design 4.4). */
        val UNUSED_PARAM_STATUSES: Set<ImplementationStatus> = setOf(
            ImplementationStatus.FullyImplemented,
            ImplementationStatus.Delegates,
            ImplementationStatus.Partial,
        )
    }

    /**
     * Bug 8 + Bug 9: returns true when a method body is "validation/logging
     * calls only, with an optional terminal literal return". Such bodies
     * are functionally no-ops — the method has no real logic, just a
     * hardcoded answer.
     *
     * Bug 9 update: `return true`, `return 1`, `return any literal` are
     * also recognised (not only the default-value literals). Pattern like
     *   public boolean supportsX() {
     *       checkIsOpen();
     *       return true;     // hardcoded answer, no real logic
     *   }
     * is functionally identical to `return false` and should be classified
     * the same way (RETURNS_DEFAULT). Previously, the rule looked only at
     * "default" literals (false/null/0/"") which left ~250 supports*
     * methods misclassified as FullyImplemented.
     *
     * spec-3: a fixed-answer method that returns a constant never gets here;
     * [isConstantAnswer] classifies it as ConstantAnswer first.
     *
     * Recognised shapes (all classified as ReturnsDefault):
     *   - void method,  all stmts are validation/logging
     *   - non-void method, preceding stmts are validation/logging AND
     *     last stmt is `return <literal>`
     *   - empty body — already handled before this point
     */
    private fun looksLikeNoopWithValidation(
        method: MethodDeclaration,
        statements: List<Statement>,
    ): Boolean {
        if (statements.isEmpty()) return false
        val last = statements.last()
        val preceding = statements.dropLast(1)

        // Last statement must be either a no-op terminator or itself validation/logging.
        val lastIsNoopReturn = last.isReturnStmt && run {
            val expr = last.asReturnStmt().expression.orElse(null)
            expr == null || isLiteralExpression(expr)
        }
        val terminalOk = when {
            method.type.isVoidType -> isValidationOrLoggingCall(last) || lastIsNoopReturn
            lastIsNoopReturn -> true
            else -> false
        }
        if (!terminalOk) return false

        return preceding.all { isValidationOrLoggingCall(it) }
    }

    /**
     * Heuristic: returns true when a statement is nothing more than a call to a
     * validation helper or a logging method, e.g.:
     *   checkOpen();  checkClosed();  logger.debug("...");  log.trace("...");
     *
     * Used to detect void methods that override but do nothing meaningful:
     *   public void setSchema(String s) { checkOpen(); }
     *
     * spec-4: an `if` around nothing but such calls counts as well, e.g.
     *   if (logger.isLoggable(Level.FINER)) { logger.entering(...); }
     */
    private fun isValidationOrLoggingCall(stmt: Statement): Boolean {
        if (stmt.isIfStmt) return guardsOnlyValidationOrLogging(stmt.asIfStmt())
        if (!stmt.isExpressionStmt) return false
        val expr = stmt.asExpressionStmt().expression
        if (!expr.isMethodCallExpr) return false
        val name = expr.asMethodCallExpr().nameAsString.lowercase()
        return name.startsWith("check") ||
            name.startsWith("assert") ||
            name.startsWith("verify") ||
            name.startsWith("log") ||
            name.startsWith("trace") ||
            name.startsWith("debug") ||
            name.startsWith("warn") ||
            name in setOf("info", "fine", "finer", "finest", "entering", "exiting", "severe")
    }

    private fun isDefaultValue(expr: Expression): Boolean = when {
        expr.isNullLiteralExpr -> true
        expr.isBooleanLiteralExpr -> !expr.asBooleanLiteralExpr().value
        expr.isIntegerLiteralExpr -> expr.asIntegerLiteralExpr().value == "0"
        expr.isLongLiteralExpr -> expr.asLongLiteralExpr().value in listOf("0L", "0l", "0")
        expr.isDoubleLiteralExpr -> expr.asDoubleLiteralExpr().value in listOf("0.0", "0.0d", "0.0D")
        expr.isStringLiteralExpr -> expr.asStringLiteralExpr().value.isEmpty()
        else -> false
    }

    /**
     * Bug 9: returns true for ANY literal expression (true, false, null,
     * any int/long/double/string literal). Used by
     * [looksLikeNoopWithValidation] — when a method's last statement is
     * `return <literal>`, the method is effectively a no-op stub
     * regardless of whether the literal happens to be the "default" value
     * for its type. Examples: `return true` (hardcoded supports*),
     * `return 1` (constant version), `return "CUBRID"` (constant name).
     */
    private fun isLiteralExpression(expr: Expression): Boolean = when {
        expr.isNullLiteralExpr -> true
        expr.isBooleanLiteralExpr -> true   // both true and false count
        expr.isIntegerLiteralExpr -> true
        expr.isLongLiteralExpr -> true
        expr.isDoubleLiteralExpr -> true
        expr.isStringLiteralExpr -> true
        expr.isCharLiteralExpr -> true
        else -> false
    }

    private fun guardsOnlyValidationOrLogging(guard: IfStmt): Boolean {
        val then = guard.thenStmt
        val guarded = if (then.isBlockStmt) then.asBlockStmt().statements else listOf(then)
        return guard.elseStmt.isEmpty && guarded.all { isValidationOrLoggingCall(it) }
    }

    // ── spec-4: bodies inside a lock ────────────────────────────────────────

    /**
     * When a body only holds a lock around its work, returns the statements inside the
     * lock, so that it is judged like the same body without one. Recognised shapes:
     *   try (ResourceLock ignore = lock.obtain()) { … }
     *   lock.lock(); try { … } finally { lock.unlock(); }
     *
     * A try with a catch, another resource, or other cleanup does work of its own and stays.
     */
    private fun openLock(statements: List<Statement>): List<Statement> {
        val locked = statements.lastOrNull()?.toTryStmt()?.orElse(null) ?: return statements
        val holdsOnlyLock = locked.catchClauses.isEmpty() &&
            locked.resources.all { isLockResource(it) } &&
            locked.finallyBlock.map { block -> block.statements.all { isCallTo("unlock", it) } }.orElse(true)
        if (!holdsOnlyLock) return statements
        return statements.dropLast(1).filterNot { isCallTo("lock", it) } + locked.tryBlock.statements
    }

    private fun isLockResource(resource: Expression): Boolean =
        resource.isVariableDeclarationExpr &&
            resource.asVariableDeclarationExpr().elementType.asString().endsWith("Lock")

    private fun isCallTo(methodName: String, stmt: Statement): Boolean {
        val expr = stmt.toExpressionStmt().orElse(null)?.expression ?: return false
        return expr.isMethodCallExpr && expr.asMethodCallExpr().nameAsString == methodName
    }

    // ── spec-3: fixed answers and unused parameters ─────────────────────────

    /** `(validation/logging call)* return <fixed value>;` with no statement cap (design 4.2). */
    private fun isConstantAnswer(
        statements: List<Statement>,
        chain: List<ClassOrInterfaceDeclaration>,
    ): Boolean {
        val last = statements.last()
        val expr = if (last.isReturnStmt) last.asReturnStmt().expression.orElse(null) else null
        return expr != null &&
            isFixedValue(expr, chain) &&
            statements.dropLast(1).all { isValidationOrLoggingCall(it) }
    }

    /**
     * A fixed value (design 4.2): a non-null literal; a static field, meaning an upper-case
     * constant name, a static field declared in [chain], `this.` such a field, or a field
     * qualified by a type name (`Type.X`, `pkg.Type.X`); or an expression built only from
     * those with parentheses, unary, cast, and binary operators (string concatenation included).
     * Method calls, instance fields, conditionals, object creation, and null are not fixed.
     */
    private fun isFixedValue(expr: Expression, chain: List<ClassOrInterfaceDeclaration>): Boolean = when {
        expr.isNullLiteralExpr -> false
        expr.isLiteralExpr -> true
        expr.isEnclosedExpr -> isFixedValue(expr.asEnclosedExpr().inner, chain)
        expr.isUnaryExpr -> isFixedValue(expr.asUnaryExpr().expression, chain)
        expr.isCastExpr -> isFixedValue(expr.asCastExpr().expression, chain)
        expr.isBinaryExpr ->
            isFixedValue(expr.asBinaryExpr().left, chain) && isFixedValue(expr.asBinaryExpr().right, chain)
        expr.isNameExpr -> expr.asNameExpr().nameAsString.let { name ->
            CONSTANT_NAME_REGEX.matches(name) || isStaticField(name, chain)
        }
        expr.isFieldAccessExpr -> expr.asFieldAccessExpr().let { access ->
            if (access.scope.isThisExpr) {
                isStaticField(access.nameAsString, chain)
            } else {
                TYPE_NAME_REGEX.matches(access.scope.toString())
            }
        }
        else -> false
    }

    /** True if a class in [chain] declares a static field named [name]. */
    private fun isStaticField(name: String, chain: List<ClassOrInterfaceDeclaration>): Boolean =
        chain.any { cls ->
            cls.fields.any { field -> field.isStatic && field.variables.any { it.nameAsString == name } }
        }

    /**
     * Parameters the body never references by name (design 4.4). References inside lambdas
     * and anonymous classes count, because every [NameExpr] in the body is collected.
     */
    private fun unusedParameters(method: MethodDeclaration): List<String> {
        val body = method.body.orElse(null) ?: return emptyList()
        val referenced = body.findAll(NameExpr::class.java).map { it.nameAsString }.toSet()
        return method.parameters.map { it.nameAsString }.filterNot { it in referenced }
    }
}

/**
 * What [ImplementationDetector.detect] found for one spec method.
 *
 * @property jdkDefault true when [status] comes from the JDK's default declaration
 *     because the driver does not declare the method (design 4.3)
 * @property unusedParams parameters the classified body never references; only for
 *     FULLY_IMPLEMENTED, DELEGATES, and PARTIAL (design 4.4)
 */
data class Detection(
    val status: ImplementationStatus,
    val jdkDefault: Boolean = false,
    val unusedParams: List<String> = emptyList(),
)
