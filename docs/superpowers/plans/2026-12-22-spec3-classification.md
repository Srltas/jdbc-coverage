# spec-3 분류 개편 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 고정 답 메서드와 JDK 기본 메서드를 실제 구현 여부에 맞게 분류하고(spec-3), 메서드마다 `level`, `jdkDefault`, `unusedParams`를 내보내며, 측정 클래스 핀과 대시보드의 spec 경계 표시를 더한다.

**Architecture:** 분류 근거는 스펙 YAML의 속성 두 개(`fixedAnswer` 147개, `jdkDefault` 50개)에 두고, 코드에는 규칙만 둔다. `ImplementationDetector.detect`가 상태와 함께 `jdkDefault`, `unusedParams`를 `Detection`으로 돌려주고, CLI가 이를 `MethodResult`로 옮긴다. 대시보드는 히스토리를 spec 구간으로 나눠 구간마다 선을 따로 그린다.

**Tech Stack:** Kotlin 2.2 (JVM 21 toolchain), Gradle 단일 모듈 `:app`, JavaParser 3.26.4, Jackson 2.18 (JSON, YAML), JUnit 5와 AssertJ. 일회성 YAML 생성과 감사 대조에는 Python 3 표준 라이브러리만 쓴다.

**Spec:** `docs/superpowers/specs/2026-12-22-spec3-classification-design.md` (아래에서 "설계"). 검증 기준 자료: `docs/audit/`.

## Global Constraints

- 브랜치 `spec-3`에서만 작업한다. 이 브랜치는 이미 있으므로 커밋을 위에 쌓기만 하고, amend, rebase, reset으로 고쳐 쓰지 않는다.
- `git push`는 하지 않는다. push는 사용자가 한다.
- 커밋 제목은 각 작업에 적힌 것을 그대로 쓴다. 형식은 Conventional Commits `type(scope): summary` 한 줄이고, 영어, 소문자 시작, 50자 이하다. 본문, `Co-Authored-By` 같은 트레일러, 이슈 키를 붙이지 않는다.
- `git add`에는 그 작업이 바꾼 파일만 지정한다. 빌드와 테스트가 통과할 때만 커밋한다.
- 모든 Gradle 명령은 JDK 21로 돌린다: `export JAVA_HOME=$(/usr/libexec/java_home -v 21)`.
- 테스트: `./gradlew :app:test --console=plain`. 설치본: `./gradlew :app:installDist --console=plain`, 실행 파일은 `app/build/install/jdbc-coverage/bin/jdbc-coverage`.
- 버전: `SPEC_VERSION = "spec-3"`, `TOOL_VERSION = "2.1.0"`.
- 새 상태: 키 `CONSTANT_ANSWER`, 표시 이름 `Constant Answer`, 점수 3, level `IMPLEMENTED`.
- JSON: 메서드마다 `level`, `jdkDefault`, `unusedParams`를 값과 상관없이 항상 쓴다. YAML 속성 `fixedAnswer`, `jdkDefault`는 `specMethod`로 내보내지 않는다.
- 문서, 주석, 커밋 메시지에 em-dash(—)와 en-dash 범위를 새로 쓰지 않는다. 고쳐 쓰는 줄에 있던 em-dash는 쉼표, 콜론, 괄호로 바꾼다.
- Kotlin 규칙은 `.claude/skills/kotlin-conventions.md`를 따른다: data class, 백틱으로 감싼 영어 테스트 이름, Given-When-Then, AssertJ. 타입은 단순 이름과 import로 쓴다.
- 기존 테스트는 모두 통과해야 한다.
- 임시 작업 폴더: `WORK=/private/tmp/claude-501/s/741766167560/scratchpad/spec3`. 세션 임시 폴더라 사라질 수 있으니, 쓰기 전에 `mkdir -p "$WORK"`를 한다. 저장소에 남길 것은 여기에 두지 않는다.
- 최종 검증 기준: CUBRID ab164c88을 분석해 `docs/audit/compare.py`가 정확 비교 889/889, MAIN 엄격 기준 일치 96.8%를 내야 한다.

## 파일 구조

| 파일 | 맡는 일 | 작업 |
|---|---|---|
| `app/src/main/kotlin/com/jdbccoverage/model/ImplementationStatus.kt` | 상태 정의, 점수, level | 1 |
| `app/src/main/kotlin/com/jdbccoverage/model/AnalysisResult.kt` | `MethodResult`의 `jdkDefault`, `unusedParams`, `level` | 1 |
| `app/src/main/kotlin/com/jdbccoverage/model/MethodSignature.kt` | 스펙 속성 `fixedAnswer`, `jdkDefault` (직렬화하지 않음) | 2 |
| `app/src/main/kotlin/com/jdbccoverage/spec/JdbcSpecLoader.kt` | 속성 파싱, `SPEC_VERSION` | 2, 3 |
| `app/src/main/resources/jdbc-spec/*.yaml` (17개) | `fixedAnswer` 147개, `jdkDefault` 50개 | 2 |
| `app/src/main/kotlin/com/jdbccoverage/detector/ImplementationDetector.kt` | 고정 답 규칙, JDK 기본 선언 분류, unusedParams, `Detection` | 3 |
| `app/src/main/kotlin/com/jdbccoverage/cli/Main.kt` | `Detection`을 `MethodResult`로 옮김, `TOOL_VERSION` | 3 |
| `app/src/main/resources/profiles/*.yaml` (5개) | Wrapper 핀, CUBRID 핀 | 4 |
| `app/src/main/kotlin/com/jdbccoverage/report/dashboard/DashboardRenderer.kt` | spec 구간, 경계 표시, vs prev, 지표 정의 | 5 |
| `README.md`, `docs/ANALYSIS_RULES.md` | 지표 정의와 spec-3 규칙 | 6 |
| `docs/superpowers/specs/2026-12-22-spec3-classification-design.md` | 상태 줄 | 7 |

테스트 파일은 작업마다 적는다.

---

### Task 1: CONSTANT_ANSWER 상태와 메서드 결과 필드

**Files:**
- Modify: `app/src/main/kotlin/com/jdbccoverage/model/ImplementationStatus.kt` (전체 교체)
- Modify: `app/src/main/kotlin/com/jdbccoverage/model/AnalysisResult.kt:1-13`
- Create: `app/src/test/kotlin/com/jdbccoverage/model/ImplementationStatusTest.kt`
- Modify: `app/src/test/kotlin/com/jdbccoverage/report/json/JsonReporterTest.kt` (전체 교체)

**Interfaces:**
- Consumes: 없음
- Produces:
  - `ImplementationStatus.ConstantAnswer`: key `CONSTANT_ANSWER`, label `Constant Answer`, `score()` 3, `isImplemented()` true, `isStub()` false, `toLevel1()` `Level1Status.IMPLEMENTED`, `fromKey("CONSTANT_ANSWER")`
  - `MethodResult(specMethod: MethodSignature, status: ImplementationStatus, implementingClass: String? = null, sourceLocation: String? = null, jdkDefault: Boolean = false, unusedParams: List<String> = emptyList())`와 계산 속성 `level: Level1Status`

- [ ] **Step 1: 실패하는 테스트 작성**

`app/src/test/kotlin/com/jdbccoverage/model/ImplementationStatusTest.kt`를 만든다.

```kotlin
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
```

`app/src/test/kotlin/com/jdbccoverage/report/json/JsonReporterTest.kt` 전체를 아래로 바꾼다. 기존 테스트 하나는 그대로 두고 두 개를 더한다.

```kotlin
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
```

- [ ] **Step 2: 테스트가 실패하는지 확인**

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
./gradlew :app:test --tests 'com.jdbccoverage.model.ImplementationStatusTest' --tests 'com.jdbccoverage.report.json.JsonReporterTest' --console=plain
```

Expected: `compileTestKotlin` 단계에서 FAIL. `ConstantAnswer`, `level`, 이름 붙은 인자 `jdkDefault`, `unusedParams`를 찾지 못한다는 오류.

- [ ] **Step 3: ImplementationStatus 구현**

`app/src/main/kotlin/com/jdbccoverage/model/ImplementationStatus.kt` 전체를 아래로 바꾼다. 바뀌는 곳은 `ConstantAnswer` 선언, `isImplemented`, `score`, `toLevel1`, `fromKey`다.

```kotlin
package com.jdbccoverage.model

/**
 * Represents how a JDBC method is implemented in the driver source code.
 *
 * Level 1 (MVP): NOT_FOUND, STUB, IMPLEMENTED
 * Level 2 (v0.2): Full detail including throw type, default returns, delegation
 */
sealed interface ImplementationStatus {

    /** Human-readable label for Level 2 display */
    val label: String

    /** Serialization key for JSON output/input */
    val key: String

    /** Method does not exist in the driver source */
    data object NotFound : ImplementationStatus {
        override val label = "Not Found"
        override val key = "NOT_FOUND"
    }

    // --- Stub variants (grouped as STUB for Level 1 reporting) ---

    /** Method body throws UnsupportedOperationException */
    data object ThrowsUnsupported : ImplementationStatus {
        override val label = "Throws Unsupported"
        override val key = "THROWS_UNSUPPORTED"
    }

    /** Method body throws SQLException (or driver-specific subclass) signalling unsupported */
    data object ThrowsSqlException : ImplementationStatus {
        override val label = "Throws SQLException"
        override val key = "THROWS_SQL_EXCEPTION"
    }

    /** Method body only returns a default value (null, 0, false, "") */
    data object ReturnsDefault : ImplementationStatus {
        override val label = "Returns Default"
        override val key = "RETURNS_DEFAULT"
    }

    // --- Implemented variants ---

    /** Method delegates to another method without additional logic */
    data object Delegates : ImplementationStatus {
        override val label = "Delegates"
        override val key = "DELEGATES"
    }

    /** Method has partial implementation (some branches throw/return default) */
    data object Partial : ImplementationStatus {
        override val label = "Partial"
        override val key = "PARTIAL"
    }

    /**
     * spec-3: a fixed-answer method (spec trait `fixedAnswer`) answering with a constant,
     * i.e. a literal, a static constant, or an expression built from those.
     */
    data object ConstantAnswer : ImplementationStatus {
        override val label = "Constant Answer"
        override val key = "CONSTANT_ANSWER"
    }

    /** Method has full implementation */
    data object FullyImplemented : ImplementationStatus {
        override val label = "Fully Implemented"
        override val key = "FULLY_IMPLEMENTED"
    }

    /** Level 1 check: is this status considered "implemented"? */
    fun isImplemented(): Boolean = when (this) {
        is Delegates, is Partial, is ConstantAnswer, is FullyImplemented -> true
        else -> false
    }

    /** Level 1 check: is this status considered a "stub"? */
    fun isStub(): Boolean = when (this) {
        is ThrowsUnsupported, is ThrowsSqlException, is ReturnsDefault -> true
        else -> false
    }

    /**
     * Numeric score used to determine improvement/regression direction.
     * Higher value = better implementation.
     *
     * ConstantAnswer sits below FullyImplemented so that a fixed answer later
     * computed from server state shows up as an improvement.
     */
    fun score(): Int = when (this) {
        is NotFound -> 0
        is ThrowsUnsupported, is ThrowsSqlException, is ReturnsDefault -> 1
        is Delegates -> 2
        is Partial, is ConstantAnswer -> 3
        is FullyImplemented -> 4
    }

    companion object {
        /** Level 1 classification: collapse detailed status into 3 categories */
        fun ImplementationStatus.toLevel1(): Level1Status = when (this) {
            is NotFound -> Level1Status.NOT_FOUND
            is ThrowsUnsupported, is ThrowsSqlException, is ReturnsDefault -> Level1Status.STUB
            is Delegates, is Partial, is ConstantAnswer, is FullyImplemented -> Level1Status.IMPLEMENTED
        }

        /** Deserialize from serialization key */
        fun fromKey(key: String): ImplementationStatus = when (key) {
            "NOT_FOUND" -> NotFound
            "THROWS_UNSUPPORTED" -> ThrowsUnsupported
            // Accept both new (snake_case) and legacy (one-word) keys for backward
            // compatibility with baselines produced by older versions of the tool.
            "THROWS_SQL_EXCEPTION", "THROWS_SQLEXCEPTION" -> ThrowsSqlException
            "RETURNS_DEFAULT" -> ReturnsDefault
            "DELEGATES" -> Delegates
            "PARTIAL" -> Partial
            "CONSTANT_ANSWER" -> ConstantAnswer
            "FULLY_IMPLEMENTED" -> FullyImplemented
            else -> throw IllegalArgumentException("Unknown ImplementationStatus key: $key")
        }
    }
}

enum class Level1Status(val display: String) {
    NOT_FOUND("Not Found"),
    STUB("Stub"),
    IMPLEMENTED("Implemented"),
}
```

- [ ] **Step 4: MethodResult 구현**

`app/src/main/kotlin/com/jdbccoverage/model/AnalysisResult.kt`의 1행부터 13행(패키지 선언부터 `MethodResult` 끝까지)을 아래로 바꾼다. 나머지는 그대로 둔다.

```kotlin
package com.jdbccoverage.model

import com.jdbccoverage.model.ImplementationStatus.Companion.toLevel1
import java.time.Instant

/**
 * Result of analyzing a single method.
 *
 * @property jdkDefault true when [status] was classified from the JDK's default
 *     declaration because the driver does not declare the method (spec-3)
 * @property unusedParams parameters the classified body never references by name;
 *     filled for FULLY_IMPLEMENTED, DELEGATES, and PARTIAL only (spec-3)
 */
data class MethodResult(
    val specMethod: MethodSignature,
    val status: ImplementationStatus,
    val implementingClass: String? = null,
    val sourceLocation: String? = null,
    val jdkDefault: Boolean = false,
    val unusedParams: List<String> = emptyList(),
) {
    /** IMPLEMENTED, STUB, or NOT_FOUND, derived from [status] so consumers need no status-key list. */
    val level: Level1Status get() = status.toLevel1()
}
```

- [ ] **Step 5: 테스트가 통과하는지 확인**

```bash
./gradlew :app:test --tests 'com.jdbccoverage.model.ImplementationStatusTest' --tests 'com.jdbccoverage.report.json.JsonReporterTest' --console=plain
./gradlew :app:test --console=plain
```

Expected: 둘 다 `BUILD SUCCESSFUL`.

- [ ] **Step 6: 커밋**

```bash
git add app/src/main/kotlin/com/jdbccoverage/model/ImplementationStatus.kt \
  app/src/main/kotlin/com/jdbccoverage/model/AnalysisResult.kt \
  app/src/test/kotlin/com/jdbccoverage/model/ImplementationStatusTest.kt \
  app/src/test/kotlin/com/jdbccoverage/report/json/JsonReporterTest.kt
git commit -m "feat(model): add CONSTANT_ANSWER and result fields"
```

---

### Task 2: 스펙 YAML의 fixedAnswer와 jdkDefault

**Files:**
- Modify: `app/src/main/kotlin/com/jdbccoverage/model/MethodSignature.kt` (전체 교체)
- Modify: `app/src/main/kotlin/com/jdbccoverage/spec/JdbcSpecLoader.kt:65-88` (`parseYaml`)
- Modify (생성 스크립트로): `app/src/main/resources/jdbc-spec/*.yaml` 중 17개
- Modify: `app/src/test/kotlin/com/jdbccoverage/spec/JdbcSpecLoaderTest.kt` (테스트 4개 추가)

**Interfaces:**
- Consumes: 없음
- Produces:
  - `MethodSignature(interfaceName, methodName, parameterTypes, returnType, jdbcVersion, fixedAnswer: Boolean = false, jdkDefault: String? = null)`. 두 속성은 `@get:JsonIgnore`라 JSON에 나가지 않는다.
  - 번들 스펙: `fixedAnswer == true` 147개(DatabaseMetaData 144, Driver 3), `jdkDefault != null` 50개. `jdkDefault` 값은 JDK 26의 메서드 선언 텍스트다(예: `"default long getLargeUpdateCount() throws SQLException {\n    throw new UnsupportedOperationException(\"getLargeUpdateCount not implemented\");\n}\n"`).

- [ ] **Step 1: 실패하는 테스트 작성**

`app/src/test/kotlin/com/jdbccoverage/spec/JdbcSpecLoaderTest.kt`에 import 한 줄을 더한다(기존 import 순서상 `com.jdbccoverage.model.SpecGroup` 다음).

```kotlin
import com.jdbccoverage.report.json.createObjectMapper
```

같은 파일의 마지막 `}` 앞에 아래 테스트 네 개를 더한다.

```kotlin
    @Test
    fun `parses fixedAnswer and jdkDefault traits`() {
        // Given
        val yaml = """
            methods:
            - name: supportsRefCursors
              params: []
              returns: boolean
              since: 4.2
              fixedAnswer: true
              jdkDefault: |
                default boolean supportsRefCursors() throws SQLException {
                    return false;
                }
            - name: getURL
              params: []
              returns: String
              since: 1.0
        """.trimIndent()

        // When
        val (refCursors, url) = loader.parseYaml("java.sql.DatabaseMetaData", yaml.byteInputStream())

        // Then
        assertThat(refCursors.fixedAnswer).isTrue()
        assertThat(refCursors.jdkDefault)
            .isEqualTo("default boolean supportsRefCursors() throws SQLException {\n    return false;\n}\n")
        assertThat(url.fixedAnswer).isFalse()
        assertThat(url.jdkDefault).isNull()
    }

    @Test
    fun `spec-3 marks 147 fixed-answer methods`() {
        // When
        val fixed = loader.loadAll().filter { it.fixedAnswer }

        // Then
        assertThat(fixed.groupingBy { it.interfaceName }.eachCount()).containsExactlyInAnyOrderEntriesOf(
            mapOf("java.sql.DatabaseMetaData" to 144, "java.sql.Driver" to 3),
        )
        assertThat(fixed.filter { it.jdbcVersion.ordinal <= JdbcVersion.V4_2.ordinal }).hasSize(146)
        val dmd = loader.loadInterface("java.sql.DatabaseMetaData").associateBy { it.matchKey }
        listOf("getDatabaseProductName()", "supportsConvert(int,int)", "getRowIdLifetime()").forEach {
            assertThat(dmd.getValue(it).fixedAnswer).describedAs(it).isTrue()
        }
        listOf(
            "getURL()", "getUserName()", "getDatabaseProductVersion()", "getDatabaseMajorVersion()",
            "getDatabaseMinorVersion()", "isReadOnly()", "getTables(String,String,String,String[])",
        ).forEach {
            assertThat(dmd.getValue(it).fixedAnswer).describedAs(it).isFalse()
        }
    }

    @Test
    fun `spec-3 carries 50 JDK default declarations`() {
        // When
        val withDefault = loader.loadAll().filter { it.jdkDefault != null }
        val largeCount = loader.loadInterface("java.sql.Statement").single { it.matchKey == "getLargeUpdateCount()" }

        // Then
        assertThat(withDefault).hasSize(50)
        assertThat(withDefault.filter { it.jdbcVersion.ordinal <= JdbcVersion.V4_2.ordinal }).hasSize(27)
        assertThat(largeCount.jdkDefault)
            .startsWith("default long getLargeUpdateCount() throws SQLException {")
            .contains("throw new UnsupportedOperationException(\"getLargeUpdateCount not implemented\");")
    }

    @Test
    fun `spec traits are not written to JSON`() {
        // Given
        val refCursors = loader.loadInterface("java.sql.DatabaseMetaData").single { it.matchKey == "supportsRefCursors()" }

        // When
        val json = createObjectMapper().writeValueAsString(refCursors)

        // Then
        assertThat(refCursors.fixedAnswer).isTrue()
        assertThat(refCursors.jdkDefault).isNotNull()
        assertThat(json).contains("\"matchKey\"").doesNotContain("fixedAnswer").doesNotContain("jdkDefault")
    }
```

- [ ] **Step 2: 테스트가 실패하는지 확인**

```bash
./gradlew :app:test --tests 'com.jdbccoverage.spec.JdbcSpecLoaderTest' --console=plain
```

Expected: `compileTestKotlin`에서 FAIL. `fixedAnswer`, `jdkDefault`를 찾지 못한다는 오류.

- [ ] **Step 3: MethodSignature에 속성 추가**

`app/src/main/kotlin/com/jdbccoverage/model/MethodSignature.kt` 전체를 아래로 바꾼다.

```kotlin
package com.jdbccoverage.model

import com.fasterxml.jackson.annotation.JsonIgnore

/**
 * Represents a JDBC interface method from the specification.
 *
 * @property interfaceName Fully qualified interface name (e.g., "java.sql.Connection")
 * @property methodName Method name (e.g., "setSchema")
 * @property parameterTypes Ordered list of parameter types (e.g., ["String"])
 * @property returnType Return type (e.g., "void")
 * @property jdbcVersion JDBC version that introduced this method
 * @property fixedAnswer spec-3 trait: the method asks for a fixed property of the product
 *     or driver, so answering with a constant implements it. Classification only; not serialized.
 * @property jdkDefault spec-3 trait: the JDK's default declaration of the method (signature
 *     and body), or null when the interface has none. Classification only; not serialized.
 */
data class MethodSignature(
    val interfaceName: String,
    val methodName: String,
    val parameterTypes: List<String>,
    val returnType: String,
    val jdbcVersion: JdbcVersion,
    @get:JsonIgnore val fixedAnswer: Boolean = false,
    @get:JsonIgnore val jdkDefault: String? = null,
) {
    /** Short display name: "Connection.setSchema(String)" */
    val displayName: String
        get() {
            val simpleName = interfaceName.substringAfterLast('.')
            val params = parameterTypes.joinToString(", ")
            return "$simpleName.$methodName($params)"
        }

    /** Unique key for matching: "methodName(type1,type2)" */
    val matchKey: String
        get() = "$methodName(${parameterTypes.joinToString(",")})"
}
```

이 data class의 equals에 두 속성이 들어가지만, JSON에서 읽은 `MethodSignature`와 스펙의 것을 equals로 비교하는 코드는 없다. DiffEngine은 `"${interfaceName}::${matchKey}"` 키로 비교한다.

- [ ] **Step 4: 로더가 속성을 읽게 함**

`app/src/main/kotlin/com/jdbccoverage/spec/JdbcSpecLoader.kt`의 `parseYaml` 안에서 아래 부분을 바꾼다.

기존:

```kotlin
            MethodSignature(
                interfaceName = interfaceName,
                methodName = name,
                parameterTypes = params,
                returnType = returns,
                jdbcVersion = JdbcVersion.fromString(since) ?: JdbcVersion.V1_0,
            )
```

새 코드:

```kotlin
            MethodSignature(
                interfaceName = interfaceName,
                methodName = name,
                parameterTypes = params,
                returnType = returns,
                jdbcVersion = JdbcVersion.fromString(since) ?: JdbcVersion.V1_0,
                fixedAnswer = methodNode.get("fixedAnswer")?.asBoolean() ?: false,
                jdkDefault = methodNode.get("jdkDefault")?.asText(),
            )
```

- [ ] **Step 5: 파싱 테스트만 통과하는지 확인**

```bash
./gradlew :app:test --tests 'com.jdbccoverage.spec.JdbcSpecLoaderTest' --console=plain
```

Expected: FAIL 3개(`spec-3 marks 147 fixed-answer methods`, `spec-3 carries 50 JDK default declarations`, `spec traits are not written to JSON`). 번들 YAML에 아직 속성이 없기 때문이다. `parses fixedAnswer and jdkDefault traits`는 PASS.

- [ ] **Step 6: 생성 스크립트 저장**

번들 YAML에 속성을 한 번만 넣는 일회성 스크립트다. 저장소에는 넣지 않는다(이 계획 문서가 원본을 보관한다). 경계는 설계 4.2의 (A), JDK 선언은 JDK 26 `src.zip`에서 읽는다.

```bash
export WORK=/private/tmp/claude-501/s/741766167560/scratchpad/spec3
mkdir -p "$WORK"
```

아래 내용을 `$WORK/spec3_traits.py`로 저장한다.

```python
"""Add the spec-3 classification traits to the bundled JDBC spec YAML (one-off).

  fixedAnswer: true   the 147 fixed-answer methods (design 4.2, boundary (A))
  jdkDefault: |       the JDK 26 default declaration of the 50 methods that have one (design 4.3)

Usage: python3 spec3_traits.py <jdbc-spec dir> <JDK 26 lib/src.zip>
"""
import re
import sys
import zipfile
from pathlib import Path

FIXED_RETURNS = {"boolean", "int", "long", "String", "RowIdLifetime"}
STATE_METHODS = {"getURL", "getUserName", "getDatabaseProductVersion",
                 "getDatabaseMajorVersion", "getDatabaseMinorVersion", "isReadOnly"}
DRIVER_FIXED = {"getMajorVersion", "getMinorVersion", "jdbcCompliant"}
DEFAULT_RE = re.compile(
    r"(?m)^([ \t]*)default\s+(?:<[^>]+>\s*)?[\w.<>\[\], ?]+?\s+(\w+)\s*\(([^)]*)\)[^{;]*\{")


def skip_literal(src, i):
    """Index just past the string or char literal that starts at src[i]."""
    quote, j = src[i], i + 1
    while src[j] != quote:
        j += 2 if src[j] == "\\" else 1
    return j + 1


def strip_comments(src):
    out, i = [], 0
    while i < len(src):
        if src[i] in "\"'":
            j = skip_literal(src, i)
            out.append(src[i:j])
            i = j
        elif src.startswith("//", i):
            j = src.find("\n", i)
            i = len(src) if j < 0 else j
        elif src.startswith("/*", i):
            i = src.index("*/", i + 2) + 2
        else:
            out.append(src[i])
            i += 1
    return "".join(out)


def block_end(src, i):
    """Index just past the brace block that opens at src[i]."""
    depth = 0
    while True:
        if src[i] in "\"'":
            i = skip_literal(src, i)
            continue
        depth += {"{": 1, "}": -1}.get(src[i], 0)
        i += 1
        if depth == 0:
            return i


def param_types(params):
    parts, depth, cur = [], 0, ""
    for ch in params:
        if ch == "," and depth == 0:
            parts.append(cur)
            cur = ""
            continue
        depth += {"<": 1, ">": -1}.get(ch, 0)
        cur += ch
    if cur.strip():
        parts.append(cur)
    types = []
    for p in parts:
        p = re.sub(r"@\w+", "", p).replace("final ", "").strip()
        m = re.fullmatch(r"(.+?)\s+(\w+)((?:\[\])*)", p)
        t = re.sub(r"<.*>", "", m.group(1) + m.group(3)).replace(" ", "")
        types.append(t.split(".")[-1])
    return types


def jdk_defaults(src):
    """{(name, (param types...)): declaration text} for every default method."""
    src = strip_comments(src)
    found = {}
    for m in DEFAULT_RE.finditer(src):
        text = src[m.start():block_end(src, m.end() - 1)]
        indent = m.group(1)
        lines = [l[len(indent):] if l.startswith(indent) else l.lstrip() for l in text.split("\n")]
        lines = [l.rstrip() for l in lines if l.strip()]
        found[(m.group(2), tuple(param_types(m.group(3))))] = lines
    return found


def unquote(s):
    return s.strip().strip('"')


def main(spec_dir, src_zip):
    totals = {"fixedAnswer": 0, "jdkDefault": 0}
    with zipfile.ZipFile(src_zip) as z:
        for path in sorted(Path(spec_dir).glob("*.yaml")):
            iface = path.stem
            module = "java.transaction.xa" if iface.startswith("javax.transaction.xa.") else "java.sql"
            entry = f"{module}/{iface.replace('.', '/')}.java"
            defaults = jdk_defaults(z.read(entry).decode("utf-8")) if entry in z.namelist() else {}
            lines = path.read_text(encoding="utf-8").split("\n")
            if any(l.startswith(("  fixedAnswer:", "  jdkDefault:")) for l in lines):
                sys.exit(f"{path.name}: already has spec-3 traits")
            starts = [i for i, l in enumerate(lines) if l.startswith("- name: ")]
            out = lines[:starts[0]]
            used = set()
            for k, s in enumerate(starts):
                block = lines[s:starts[k + 1] if k + 1 < len(starts) else len(lines)]
                name = block[0][len("- name: "):].strip()
                params = [] if "  params: []" in block else [
                    unquote(l[len("  - "):]) for l in block if l.startswith("  - ")]
                returns = next(unquote(l[len("  returns:"):]) for l in block if l.startswith("  returns:"))
                since_at = next(i for i, l in enumerate(block) if l.startswith("  since:"))
                extra = []
                if (iface == "java.sql.DatabaseMetaData" and returns in FIXED_RETURNS
                        and name not in STATE_METHODS) or (
                        iface == "java.sql.Driver" and name in DRIVER_FIXED):
                    extra.append("  fixedAnswer: true")
                    totals["fixedAnswer"] += 1
                key = (name, tuple(params))
                if key in defaults:
                    extra.append("  jdkDefault: |")
                    extra += ["    " + l for l in defaults[key]]
                    used.add(key)
                    totals["jdkDefault"] += 1
                out += block[:since_at + 1] + extra + block[since_at + 1:]
            unmatched = set(defaults) - used
            if unmatched:
                sys.exit(f"{iface}: JDK default methods missing from the YAML: {sorted(unmatched)}")
            path.write_text("\n".join(out), encoding="utf-8")
    print(totals)
    if totals != {"fixedAnswer": 147, "jdkDefault": 50}:
        sys.exit("unexpected totals")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
```

- [ ] **Step 7: 스크립트 실행**

```bash
ls /Library/Java/JavaVirtualMachines/temurin-26.jdk/Contents/Home/lib/src.zip
python3 -I "$WORK/spec3_traits.py" app/src/main/resources/jdbc-spec \
  /Library/Java/JavaVirtualMachines/temurin-26.jdk/Contents/Home/lib/src.zip
git status --short app/src/main/resources/jdbc-spec | wc -l
git diff --numstat app/src/main/resources/jdbc-spec | awk '{a += $1; d += $2} END {print a, d}'
```

Expected:

```
{'fixedAnswer': 147, 'jdkDefault': 50}
      17
366 0
```

스크립트가 "unexpected totals"로 끝나면 YAML이 이미 바뀐 상태다. 이 시점의 YAML에는 다른 작업이 없으므로 `git restore app/src/main/resources/jdbc-spec`로 되돌리고 원인을 찾는다. 결과 예(`java.sql.Statement.yaml`):

```yaml
- name: getLargeUpdateCount
  params: []
  returns: long
  since: 4.2
  jdkDefault: |
    default long getLargeUpdateCount() throws SQLException {
        throw new UnsupportedOperationException("getLargeUpdateCount not implemented");
    }
```

- [ ] **Step 8: 테스트가 통과하는지 확인**

```bash
./gradlew :app:test --tests 'com.jdbccoverage.spec.JdbcSpecLoaderTest' --console=plain
./gradlew :app:test --console=plain
```

Expected: 둘 다 `BUILD SUCCESSFUL`. 분류 코드는 아직 속성을 쓰지 않으므로 다른 테스트 결과는 바뀌지 않는다.

- [ ] **Step 9: 커밋**

```bash
git add app/src/main/kotlin/com/jdbccoverage/model/MethodSignature.kt \
  app/src/main/kotlin/com/jdbccoverage/spec/JdbcSpecLoader.kt \
  app/src/main/resources/jdbc-spec \
  app/src/test/kotlin/com/jdbccoverage/spec/JdbcSpecLoaderTest.kt
git commit -m "feat(spec): add fixedAnswer and jdkDefault traits"
```

`app/src/main/resources/jdbc-spec`에는 Step 7에서 바뀐 YAML 17개 말고 다른 변경이 없어야 한다(`git status --short`로 확인).

---

### Task 3: spec-3 분류 규칙과 버전

**Files:**
- Modify: `app/src/main/kotlin/com/jdbccoverage/detector/ImplementationDetector.kt`
- Modify: `app/src/main/kotlin/com/jdbccoverage/cli/Main.kt:25`, `:155-165`
- Modify: `app/src/main/kotlin/com/jdbccoverage/spec/JdbcSpecLoader.kt:91-100`
- Create: `app/src/test/kotlin/com/jdbccoverage/detector/ImplementationDetectorSpec3Test.kt`
- Create: `app/src/test/kotlin/com/jdbccoverage/cli/RunAnalysisTest.kt`
- Modify: `app/src/test/kotlin/com/jdbccoverage/detector/ImplementationDetectorTest.kt:285` (주석)
- Modify: `app/src/test/kotlin/com/jdbccoverage/spec/JdbcSpecLoaderTest.kt` (`spec-2`를 `spec-3`으로)

**Interfaces:**
- Consumes: Task 1의 `ImplementationStatus.ConstantAnswer`, `MethodResult(…, jdkDefault, unusedParams)`. Task 2의 `MethodSignature.fixedAnswer`, `MethodSignature.jdkDefault`와 번들 YAML.
- Produces:
  - `data class Detection(val status: ImplementationStatus, val jdkDefault: Boolean = false, val unusedParams: List<String> = emptyList())` (패키지 `com.jdbccoverage.detector`, `ImplementationDetector.kt` 끝)
  - `ImplementationDetector.detect(specMethod: MethodSignature, classDecl: ClassOrInterfaceDeclaration): Detection`
  - `internal fun analyzeMethodBody(method: MethodDeclaration, fixedAnswer: Boolean = false, chain: List<ClassOrInterfaceDeclaration> = emptyList()): ImplementationStatus`
  - `JdbcSpecLoader.SPEC_VERSION == "spec-3"`, `TOOL_VERSION == "2.1.0"`

규칙의 기준은 설계 4.2(고정 답), 4.3(JDK 기본 선언), 4.4(unusedParams)다. 감사 기대값(`docs/audit/`의 `spec3_expected`)은 같은 규칙으로 만든 추정 도구에서 나왔으므로, 규칙을 바꾸지 말고 그대로 옮긴다.

- [ ] **Step 1: 분류 규칙 테스트 작성**

`app/src/test/kotlin/com/jdbccoverage/detector/ImplementationDetectorSpec3Test.kt`를 만든다.

```kotlin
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
```

- [ ] **Step 2: CLI 연결 테스트 작성**

`app/src/test/kotlin/com/jdbccoverage/cli/RunAnalysisTest.kt`를 만든다. 진입 클래스가 없는 인터페이스는 JDK 기본 선언이 있어도 NOT_FOUND로 남는지(설계 4.3)도 여기서 본다.

```kotlin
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
}
```

- [ ] **Step 3: 버전 테스트를 spec-3으로 바꿈**

```bash
grep -n 'spec-2' app/src/test/kotlin/com/jdbccoverage/spec/JdbcSpecLoaderTest.kt
sed -i '' 's/spec-2/spec-3/g' app/src/test/kotlin/com/jdbccoverage/spec/JdbcSpecLoaderTest.kt
grep -c 'spec-2' app/src/test/kotlin/com/jdbccoverage/spec/JdbcSpecLoaderTest.kt
```

Expected: 첫 grep은 6줄(테스트 이름 5개와 `isEqualTo("spec-2")` 1개), 마지막 grep은 `0`. 그 사실들(34개 인터페이스, 889개 메서드, 4.2 이하 849개, MAIN 816)은 spec-3에서도 그대로다.

`app/src/test/kotlin/com/jdbccoverage/detector/ImplementationDetectorTest.kt`의 Bug 9 구역 주석 아래에 두 줄을 더한다.

기존:

```kotlin
    // ── Bug 9: ANY literal return after validation is also a stub ───────────
```

새 코드:

```kotlin
    // ── Bug 9: ANY literal return after validation is also a stub ───────────
    // These use the default fixedAnswer = false. Fixed-answer methods (spec-3)
    // answer with constants and are covered in ImplementationDetectorSpec3Test.
```

- [ ] **Step 4: 테스트가 실패하는지 확인**

```bash
./gradlew :app:test --console=plain
```

Expected: `compileTestKotlin`에서 FAIL. `Detection`을 찾지 못하고, `analyzeMethodBody`에 `fixedAnswer` 인자가 없다는 오류.

- [ ] **Step 5: 분류기 import 추가**

`app/src/main/kotlin/com/jdbccoverage/detector/ImplementationDetector.kt`의 import를 바꾼다.

기존:

```kotlin
import com.github.javaparser.ast.CompilationUnit
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration
import com.github.javaparser.ast.body.MethodDeclaration
import com.github.javaparser.ast.expr.Expression
import com.github.javaparser.ast.stmt.ReturnStmt
```

새 코드:

```kotlin
import com.github.javaparser.StaticJavaParser
import com.github.javaparser.ast.CompilationUnit
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration
import com.github.javaparser.ast.body.MethodDeclaration
import com.github.javaparser.ast.expr.Expression
import com.github.javaparser.ast.expr.NameExpr
import com.github.javaparser.ast.stmt.ReturnStmt
```

- [ ] **Step 6: detect를 Detection을 돌려주게 바꿈**

같은 파일에서 `detect`와 `searchParentClasses` 전체(40행의 KDoc부터 83행까지)를 아래로 바꾼다. `searchParentClasses`는 `classChain`이 대신하므로 지운다. 부모를 찾는 방법(`findClassByName`, 참조 클래스는 바로 아래 자식)은 그대로다.

기존:

```kotlin
    /**
     * Detect implementation status for a spec method in the given class.
     * Searches the class and its parent classes in the source.
     */
    fun detect(
        specMethod: MethodSignature,
        classDecl: ClassOrInterfaceDeclaration,
    ): ImplementationStatus {
        // Search in the class itself
        val method = findMatchingMethod(specMethod, classDecl)
        if (method != null) {
            return analyzeMethodBody(method)
        }

        // Search in parent classes within the same compilation unit set
        val parentResult = searchParentClasses(specMethod, classDecl)
        if (parentResult != null) {
            return parentResult
        }

        return ImplementationStatus.NotFound
    }

    /**
     * Walk up the inheritance chain looking for the method in parent classes.
     */
    private fun searchParentClasses(
        specMethod: MethodSignature,
        classDecl: ClassOrInterfaceDeclaration,
    ): ImplementationStatus? {
        val parentTypeName = classDecl.extendedTypes.firstOrNull()?.nameAsString
            ?: return null

        val parentClass = findClassByName(parentTypeName, classDecl)
            ?: return null

        val method = findMatchingMethod(specMethod, parentClass)
        if (method != null) {
            return analyzeMethodBody(method)
        }

        // Continue up the chain recursively
        return searchParentClasses(specMethod, parentClass)
    }
```

새 코드:

```kotlin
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
```

- [ ] **Step 7: analyzeMethodBody에 고정 답 규칙을 넣음**

KDoc의 규칙 목록에 한 항목을 더한다.

기존:

```kotlin
     * 1. No body (abstract/interface)  → NotFound
     * 2. Empty body {}                 → ReturnsDefault
     *
     * Single-statement methods:
```

새 코드:

```kotlin
     * 1. No body (abstract/interface)  → NotFound
     * 2. Empty body {}                 → ReturnsDefault
     * 2a. spec-3: a [fixedAnswer] method whose body is
     *     `(validation/logging call)* return <fixed value>;` → ConstantAnswer
     *     ([isFixedValue]; static fields are looked up in [chain])
     *
     * Single-statement methods:
```

시그니처와 첫 부분을 바꾼다.

기존:

```kotlin
    internal fun analyzeMethodBody(method: MethodDeclaration): ImplementationStatus {
        val body = method.body.orElse(null)
            ?: return ImplementationStatus.NotFound

        val statements = body.statements
        if (statements.isEmpty()) {
            return ImplementationStatus.ReturnsDefault
        }
```

새 코드:

```kotlin
    internal fun analyzeMethodBody(
        method: MethodDeclaration,
        fixedAnswer: Boolean = false,
        chain: List<ClassOrInterfaceDeclaration> = emptyList(),
    ): ImplementationStatus {
        val body = method.body.orElse(null)
            ?: return ImplementationStatus.NotFound

        val statements = body.statements
        if (statements.isEmpty()) {
            return ImplementationStatus.ReturnsDefault
        }

        // spec-3 (design 4.2): a fixed-answer method answering with a constant is implemented.
        if (fixedAnswer && isConstantAnswer(statements, chain)) {
            return ImplementationStatus.ConstantAnswer
        }
```

`looksLikeNoopWithValidation`의 KDoc에 한 문단을 더한다.

기존:

```kotlin
     * Recognised shapes (all classified as ReturnsDefault):
```

새 코드:

```kotlin
     * spec-3: a fixed-answer method that returns a constant never gets here;
     * [isConstantAnswer] classifies it as ConstantAnswer first.
     *
     * Recognised shapes (all classified as ReturnsDefault):
```

- [ ] **Step 8: 상수와 규칙 함수 추가**

`private companion object`의 끝에 상수 세 개를 더한다.

기존:

```kotlin
        val STUB_EXCEPTION_NAME_REGEX = Regex(
            """\b(?:NotUpdatable|OperationNotSupportedException|NotImplementedException|NotSupportedException)\b""",
        )
    }
```

새 코드:

```kotlin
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
```

파일 끝(클래스의 마지막 함수 `isLiteralExpression`과 클래스를 닫는 `}`)을 바꿔, 규칙 함수와 `Detection`을 더한다.

기존:

```kotlin
        expr.isCharLiteralExpr -> true
        else -> false
    }
}
```

새 코드:

```kotlin
        expr.isCharLiteralExpr -> true
        else -> false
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
```

- [ ] **Step 9: CLI가 Detection을 결과로 옮김**

`app/src/main/kotlin/com/jdbccoverage/cli/Main.kt`의 `runAnalysis`에서 바꾼다.

기존:

```kotlin
        val methodResults = methods.map { specMethod ->
            if (classDecl != null) {
                MethodResult(
                    specMethod = specMethod,
                    status = detector.detect(specMethod, classDecl),
                    implementingClass = implClassName,
                )
            } else {
```

새 코드:

```kotlin
        val methodResults = methods.map { specMethod ->
            if (classDecl != null) {
                val detection = detector.detect(specMethod, classDecl)
                MethodResult(
                    specMethod = specMethod,
                    status = detection.status,
                    implementingClass = implClassName,
                    jdkDefault = detection.jdkDefault,
                    unusedParams = detection.unusedParams,
                )
            } else {
```

진입 클래스가 없는 `else` 쪽(`MethodResult(specMethod = specMethod, status = ImplementationStatus.NotFound)`)은 그대로 둔다. 설계 4.3대로 JDK 기본 선언을 보지 않는다.

같은 파일 25행:

```kotlin
const val TOOL_VERSION = "2.1.0"
```

- [ ] **Step 10: SPEC_VERSION 올림**

`app/src/main/kotlin/com/jdbccoverage/spec/JdbcSpecLoader.kt`의 KDoc과 상수를 바꾼다. spec-2 문단은 그대로 두고, 첫 문단을 고쳐 쓰고 spec-3 문단을 더한다.

기존:

```kotlin
        /**
         * Frozen spec identifier stamped into every snapshot. Bump ONLY when the
         * bundled YAML set, its scope, or the metric's grouping changes — a bump
         * rebases the daily history.
         *
         * spec-2: same 34 interfaces / 889 methods as spec-1, but coverage is now
         * reported per [SpecGroup] — the headline is MAIN (816), with PERIPHERAL (60)
         * and XA/JTA (13) as separate metrics (previously one flat 889 number).
         */
        const val SPEC_VERSION = "spec-2"
```

새 코드:

```kotlin
        /**
         * Frozen spec identifier stamped into every snapshot. Bump it whenever the
         * numbers change meaning: the bundled YAML set, its scope, the metric's
         * grouping, or the classification rules. A bump rebases the daily history.
         *
         * spec-2: same 34 interfaces / 889 methods as spec-1, but coverage is now
         * reported per [SpecGroup] — the headline is MAIN (816), with PERIPHERAL (60)
         * and XA/JTA (13) as separate metrics (previously one flat 889 number).
         *
         * spec-3: same methods and groups; the classification changes. Fixed-answer
         * methods answering with a constant count as implemented (CONSTANT_ANSWER),
         * methods left to a JDK default are classified by that default, and more entry
         * classes are pinned. See docs/superpowers/specs/2026-12-22-spec3-classification-design.md.
         */
        const val SPEC_VERSION = "spec-3"
```

- [ ] **Step 11: 테스트가 통과하는지 확인**

```bash
./gradlew :app:test --tests 'com.jdbccoverage.detector.*' --tests 'com.jdbccoverage.cli.RunAnalysisTest' --tests 'com.jdbccoverage.spec.JdbcSpecLoaderTest' --console=plain
./gradlew :app:test --console=plain
```

Expected: 둘 다 `BUILD SUCCESSFUL`. `ImplementationDetectorTest`의 Bug 9 테스트(`return true`, `return 1073741823`, `return "CUBRID"`가 RETURNS_DEFAULT)는 기본값 `fixedAnswer = false`로 부르므로 그대로 통과해야 한다. 실패하면 규칙이 `fixedAnswer` 없이도 적용되고 있다는 뜻이다.

- [ ] **Step 12: 커밋**

```bash
git add app/src/main/kotlin/com/jdbccoverage/detector/ImplementationDetector.kt \
  app/src/main/kotlin/com/jdbccoverage/cli/Main.kt \
  app/src/main/kotlin/com/jdbccoverage/spec/JdbcSpecLoader.kt \
  app/src/test/kotlin/com/jdbccoverage/detector/ImplementationDetectorSpec3Test.kt \
  app/src/test/kotlin/com/jdbccoverage/detector/ImplementationDetectorTest.kt \
  app/src/test/kotlin/com/jdbccoverage/cli/RunAnalysisTest.kt \
  app/src/test/kotlin/com/jdbccoverage/spec/JdbcSpecLoaderTest.kt
git commit -m "feat(detector): add spec-3 classification rules"
```

---

### Task 4: 측정 클래스 핀

**Files:**
- Modify: `app/src/main/resources/profiles/cubrid.yaml`, `pgjdbc.yaml`, `mysql.yaml`, `mariadb.yaml`, `mssql.yaml`
- Modify: `app/src/test/kotlin/com/jdbccoverage/profile/DriverProfileLoaderTest.kt` (테스트 2개 추가)
- Modify: `app/src/test/kotlin/com/jdbccoverage/resolver/JdbcInterfaceResolverTest.kt` (테스트 1개 추가)

**Interfaces:**
- Consumes: 없음 (리졸버는 `overrides`의 모든 키를 받아들인다: `JdbcInterfaceResolver.kt`의 override 반복문)
- Produces: 5개 프로필 모두 `entryClasses["java.sql.Wrapper"] == entryClasses["java.sql.Connection"]`. cubrid 프로필의 핀 20개.

- [ ] **Step 1: 실패하는 테스트 작성**

`app/src/test/kotlin/com/jdbccoverage/profile/DriverProfileLoaderTest.kt`의 마지막 `}` 앞에 더한다.

```kotlin
    @Test
    fun `every bundled profile measures Wrapper on its Connection class`() {
        // When
        val profiles = DriverProfileLoader(mapper).listBundled()

        // Then
        assertThat(profiles.map { it.name }).containsExactlyInAnyOrder("mssql", "mysql", "pgjdbc", "mariadb", "cubrid")
        profiles.forEach { profile ->
            assertThat(profile.entryClasses["java.sql.Wrapper"])
                .describedAs(profile.name)
                .isNotNull()
                .isEqualTo(profile.entryClasses["java.sql.Connection"])
        }
    }

    @Test
    fun `cubrid profile pins every interface the driver implements`() {
        // When
        val cubrid = DriverProfileLoader(mapper).loadBundled("cubrid")

        // Then
        assertThat(cubrid).isNotNull()
        assertThat(cubrid!!.entryClasses).hasSize(20)
            .containsEntry("java.sql.Wrapper", "cubrid.jdbc.driver.CUBRIDConnection")
            .containsEntry("javax.sql.DataSource", "cubrid.jdbc.driver.CUBRIDDataSource")
            .containsEntry("javax.transaction.xa.Xid", "cubrid.jdbc.driver.CUBRIDXid")
    }
```

`app/src/test/kotlin/com/jdbccoverage/resolver/JdbcInterfaceResolverTest.kt`에 import를 더하고(`assertThatThrownBy` 위) 테스트를 더한다. 이 테스트는 지금 코드에서도 통과한다. javax 키를 핀으로 쓴 적이 없어서, 동작을 문서로 고정하려는 것이다(설계 6장).

```kotlin
import org.assertj.core.api.Assertions.assertThat
```

```kotlin
    @Test
    fun `pins accept javax interface keys`() {
        // Given
        val cu = StaticJavaParser.parse("package d; public class DS { } class XR { }")

        // When
        val resolved = JdbcInterfaceResolver().resolve(
            listOf(cu),
            overrides = mapOf("javax.sql.DataSource" to "d.DS", "javax.transaction.xa.XAResource" to "d.XR"),
        )

        // Then
        assertThat(resolved["javax.sql.DataSource"]?.nameAsString).isEqualTo("DS")
        assertThat(resolved["javax.transaction.xa.XAResource"]?.nameAsString).isEqualTo("XR")
    }
```

- [ ] **Step 2: 테스트가 실패하는지 확인**

```bash
./gradlew :app:test --tests 'com.jdbccoverage.profile.DriverProfileLoaderTest' --tests 'com.jdbccoverage.resolver.JdbcInterfaceResolverTest' --console=plain
```

Expected: FAIL 2개(프로필 테스트 두 개, Wrapper 핀이 null이고 cubrid 핀이 10개). `pins accept javax interface keys`는 PASS.

- [ ] **Step 3: 프로필 수정**

`cubrid.yaml`의 머리 주석을 바꾼다.

기존:

```yaml
# This profile is mostly metadata for auto-detection plus entry-class
# pinning for stability.
```

새 코드:

```yaml
# This profile is mostly metadata for auto-detection plus entry-class
# pinning for stability. Since spec-3 every interface the driver implements
# is pinned, so the measured classes cannot shift silently. java.sql.Wrapper
# is measured on the Connection class; unpinned, the resolver's subclass
# preference picked cubrid.jdbc.lb.LoadBalanceConnection.
```

`cubrid.yaml`의 마지막 줄 `  java.sql.Clob: cubrid.jdbc.driver.CUBRIDClob` 다음에 더한다. 핀 클래스는 ab164c88 분석에서 자동으로 뽑히던 클래스 그대로다(설계 6장).

```yaml
  java.sql.Savepoint: cubrid.jdbc.driver.CUBRIDSavepoint
  java.sql.Wrapper: cubrid.jdbc.driver.CUBRIDConnection
  javax.sql.CommonDataSource: cubrid.jdbc.driver.CUBRIDDataSource
  javax.sql.DataSource: cubrid.jdbc.driver.CUBRIDDataSource
  javax.sql.ConnectionPoolDataSource: cubrid.jdbc.driver.CUBRIDConnectionPoolDataSource
  javax.sql.XADataSource: cubrid.jdbc.driver.CUBRIDXADataSource
  javax.sql.PooledConnection: cubrid.jdbc.driver.CUBRIDPooledConnection
  javax.sql.XAConnection: cubrid.jdbc.driver.CUBRIDXAConnection
  javax.transaction.xa.XAResource: cubrid.jdbc.driver.CUBRIDXAResource
  javax.transaction.xa.Xid: cubrid.jdbc.driver.CUBRIDXid
```

나머지 네 프로필은 `entryClasses`의 마지막 항목 다음에 두 줄을 더한다.

`pgjdbc.yaml` (`  java.sql.Array: org.postgresql.jdbc.PgArray` 다음):

```yaml
  # spec-3: every profile measures java.sql.Wrapper on its Connection class.
  java.sql.Wrapper: org.postgresql.jdbc.PgConnection
```

`mysql.yaml` (`  java.sql.SQLXML: com.mysql.cj.jdbc.MysqlSQLXML` 다음):

```yaml
  # spec-3: every profile measures java.sql.Wrapper on its Connection class.
  java.sql.Wrapper: com.mysql.cj.jdbc.ConnectionImpl
```

`mariadb.yaml` (`  java.sql.Clob: org.mariadb.jdbc.MariaDbClob` 다음):

```yaml
  # spec-3: every profile measures java.sql.Wrapper on its Connection class.
  java.sql.Wrapper: org.mariadb.jdbc.Connection
```

`mssql.yaml` (`  java.sql.CallableStatement: com.microsoft.sqlserver.jdbc.SQLServerCallableStatement` 다음, 빈 줄과 `stubHelpers:` 앞):

```yaml
  # spec-3: every profile measures java.sql.Wrapper on its Connection class.
  java.sql.Wrapper: com.microsoft.sqlserver.jdbc.SQLServerConnection43
```

- [ ] **Step 4: 테스트가 통과하는지 확인**

```bash
./gradlew :app:test --tests 'com.jdbccoverage.profile.DriverProfileLoaderTest' --tests 'com.jdbccoverage.resolver.JdbcInterfaceResolverTest' --console=plain
./gradlew :app:test --console=plain
```

Expected: 둘 다 `BUILD SUCCESSFUL`. 핀한 클래스가 실제 드라이버 소스에 있는지는 Task 7에서 5개 드라이버를 돌려 확인한다(없으면 분석이 IllegalStateException으로 멈춘다).

- [ ] **Step 5: 커밋**

```bash
git add app/src/main/resources/profiles/cubrid.yaml app/src/main/resources/profiles/pgjdbc.yaml \
  app/src/main/resources/profiles/mysql.yaml app/src/main/resources/profiles/mariadb.yaml \
  app/src/main/resources/profiles/mssql.yaml \
  app/src/test/kotlin/com/jdbccoverage/profile/DriverProfileLoaderTest.kt \
  app/src/test/kotlin/com/jdbccoverage/resolver/JdbcInterfaceResolverTest.kt
git commit -m "feat(profile): pin Wrapper and all CUBRID classes"
```

---

### Task 5: 대시보드 spec 경계

**Files:**
- Modify: `app/src/main/kotlin/com/jdbccoverage/report/dashboard/DashboardRenderer.kt`
- Modify: `app/src/test/kotlin/com/jdbccoverage/report/dashboard/DashboardRendererTest.kt`

**Interfaces:**
- Consumes: `HistoryEntry.specVersion`, `HistoryEntry.specChanged` (기존)
- Produces:
  - `internal fun specSegments(entries: List<HistoryEntry>): List<List<HistoryEntry>>` (같은 파일의 최상위 함수)
  - 대시보드 데이터: 드라이버마다 `segments` (점 `{date, percent, spec}`의 목록의 목록). `series` 키는 없어지고, 페이지 스크립트가 `segments`를 펼쳐 만든다.
  - `prevPercent`: 직전 실행의 spec이 다르면 `null`

dataviz 기준: 경계선은 참조선이라 데이터 선 아래에 1.5px, 점선 `6,4`, 보조 글자색(`--text-2`)으로 그린다. 마우스를 올리면 나오는 십자선(1px, `3,3`)과 점선 간격으로 구분된다. 점 하나짜리 구간은 r=4(지름 8px) 점이다. 라벨은 글자색 토큰을 쓴다.

- [ ] **Step 1: 실패하는 테스트 작성**

`app/src/test/kotlin/com/jdbccoverage/report/dashboard/DashboardRendererTest.kt`의 `entry` 도우미를 바꾸고 `render` 도우미를 더한다. 기존 호출(`entry("2026-07-04", 40.0)`, `entry(…, changes = …)`)은 그대로 컴파일된다.

기존:

```kotlin
    private fun entry(date: String, percent: Double, changes: List<MethodChange> = emptyList()) = HistoryEntry(
        date = date,
        driverName = "CUBRID JDBC",
        specVersion = "spec-1",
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
        changes = changes,
    )
```

새 코드:

```kotlin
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
```

같은 파일의 마지막 `}` 앞에 테스트 세 개를 더한다.

```kotlin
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
```

- [ ] **Step 2: 테스트가 실패하는지 확인**

```bash
./gradlew :app:test --tests 'com.jdbccoverage.report.dashboard.DashboardRendererTest' --console=plain
```

Expected: `compileTestKotlin`에서 FAIL. `specSegments`를 찾지 못한다는 오류.

- [ ] **Step 3: 데이터 쪽 구현**

`app/src/main/kotlin/com/jdbccoverage/report/dashboard/DashboardRenderer.kt`의 import에 한 줄을 더한다.

```kotlin
import com.fasterxml.jackson.databind.SerializationFeature
import com.jdbccoverage.history.HistoryEntry
import com.jdbccoverage.report.json.createObjectMapper
```

`render`의 데이터 두 항목을 바꾼다.

기존:

```kotlin
                "series" to d.entries.map { mapOf("date" to it.date, "percent" to it.overallPercent) },
                "last" to last,
                "prevPercent" to prev?.overallPercent,
```

새 코드:

```kotlin
                "segments" to specSegments(d.entries).map { segment ->
                    segment.map { mapOf("date" to it.date, "percent" to it.overallPercent, "spec" to it.specVersion) }
                },
                "last" to last,
                // A run measured under another spec is not comparable, so the table shows "-" (design 7).
                "prevPercent" to prev?.takeIf { it.specVersion == last.specVersion }?.overallPercent,
```

클래스 `DashboardRenderer`의 닫는 `}` 다음, `private val TEMPLATE` 앞에 함수를 더한다.

```kotlin
/**
 * Splits a driver's history into runs of consecutive entries measured under the same
 * spec version; the chart draws one line per segment (design 7). Boundaries come from
 * comparing neighbours' [HistoryEntry.specVersion], not from [HistoryEntry.specChanged]:
 * the first spec-2 entry (2026-07-06) was recorded with specChanged = false.
 */
internal fun specSegments(entries: List<HistoryEntry>): List<List<HistoryEntry>> {
    val segments = mutableListOf<MutableList<HistoryEntry>>()
    for (entry in entries) {
        val current = segments.lastOrNull()
        if (current != null && current.last().specVersion == entry.specVersion) {
            current.add(entry)
        } else {
            segments.add(mutableListOf(entry))
        }
    }
    return segments
}
```

- [ ] **Step 4: 페이지 쪽 구현**

`TEMPLATE` 안에서 네 곳을 바꾼다. TEMPLATE은 Kotlin raw 문자열이라 `$`를 쓰지 않는다.

(1) CSS. 기존:

```css
.spec-note { color: var(--text-2); font-size: .8rem; }
```

새 코드:

```css
.spec-note { color: var(--text-2); font-size: .8rem; }
.spec-note a { color: inherit; }
```

(2) 범례 아래 지표 정의 한 줄. 기존:

```html
<div id="legend"></div>
```

새 코드:

```html
<div id="legend"></div>
<p class="spec-note">Coverage counts spec methods whose body in the measured driver class is not a recognized stub. It does not check correctness. <a href="https://github.com/Srltas/jdbc-coverage/blob/main/docs/ANALYSIS_RULES.md">How methods are classified</a></p>
```

(3) 데이터를 읽은 직후. 기존:

```js
var data = JSON.parse(document.getElementById("data").textContent);
```

새 코드:

```js
var data = JSON.parse(document.getElementById("data").textContent);
// The trend arrives split into spec segments (one line each); series is the same points, flat.
data.forEach(function (d) { d.series = [].concat.apply([], d.segments); });
```

(4) 선 그리기. 기존:

```js
data.forEach(function (d) {
  var pts = d.series.map(function (p) { return x(allDates.indexOf(p.date)) + "," + y(p.percent); }).join(" ");
  svg.appendChild(el("polyline", { points: pts, fill: "none", stroke: colorOf(d), "stroke-width": 2,
    "stroke-linejoin": "round", "stroke-linecap": "round" }));
  var lastP = d.series[d.series.length - 1];
```

새 코드:

```js
// Spec boundaries (design 7): a dashed marker where a driver's spec version changes,
// drawn under the data lines; one marker per date and spec across drivers.
var marks = {};
data.forEach(function (d) {
  d.segments.slice(1).forEach(function (seg) { marks[seg[0].date + " " + seg[0].spec] = seg[0]; });
});
Object.keys(marks).sort().forEach(function (k) {
  var bx = x(allDates.indexOf(marks[k].date));
  svg.appendChild(el("line", { x1: bx, y1: PAD.t, x2: bx, y2: PAD.t + ih, stroke: text2,
    "stroke-width": 1.5, "stroke-dasharray": "6,4" }));
  svg.appendChild(el("text", { x: bx + 4, y: PAD.t - 4, fill: text2, "font-size": 11 }, marks[k].spec));
});
data.forEach(function (d) {
  // One line per spec segment; a segment with a single run is drawn as a dot.
  d.segments.forEach(function (seg) {
    if (seg.length === 1) {
      svg.appendChild(el("circle", { cx: x(allDates.indexOf(seg[0].date)), cy: y(seg[0].percent), r: 4,
        fill: colorOf(d) }));
      return;
    }
    var pts = seg.map(function (p) { return x(allDates.indexOf(p.date)) + "," + y(p.percent); }).join(" ");
    svg.appendChild(el("polyline", { points: pts, fill: "none", stroke: colorOf(d), "stroke-width": 2,
      "stroke-linejoin": "round", "stroke-linecap": "round" }));
  });
  var lastP = d.series[d.series.length - 1];
```

그 아래(`var lx = …`부터 선 그리기 `data.forEach`의 끝까지)는 그대로 둔다.

- [ ] **Step 5: 테스트가 통과하는지 확인**

```bash
./gradlew :app:test --tests 'com.jdbccoverage.report.dashboard.DashboardRendererTest' --console=plain
./gradlew :app:test --console=plain
```

Expected: 둘 다 `BUILD SUCCESSFUL`.

- [ ] **Step 6: 실제 히스토리로 렌더링해 눈으로 확인**

gh-pages 히스토리에는 spec-1(2026-07-05 하루)과 spec-2가 있으므로, spec-2 경계와 점 하나짜리 구간을 지금 바로 볼 수 있다.

```bash
export WORK=/private/tmp/claude-501/s/741766167560/scratchpad/spec3
rm -rf "$WORK/site-before" && mkdir -p "$WORK/site-before"
./gradlew :app:installDist --console=plain
git fetch -q origin gh-pages
git archive origin/gh-pages history latest | tar -x -C "$WORK/site-before"
app/build/install/jdbc-coverage/bin/jdbc-coverage dashboard "$WORK/site-before" -o "$WORK/site-before/index.html"
CHROME="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
"$CHROME" --headless=new --disable-gpu --hide-scrollbars --window-size=1100,1000 \
  --screenshot="$WORK/site-before/light.png" "file://$WORK/site-before/index.html"
"$CHROME" --headless=new --disable-gpu --hide-scrollbars --force-dark-mode --window-size=1100,1000 \
  --screenshot="$WORK/site-before/dark.png" "file://$WORK/site-before/index.html"
```

두 PNG를 Read 도구로 열어 본다. 확인할 것:
- 드라이버마다 2026-07-05에 점 하나가 있고, 선은 07-06부터 시작한다.
- 왼쪽 끝 가까이에 점선 세로선이 있고, 위쪽 여백에 `spec-2` 라벨이 있다. 데이터 선이 세로선 위로 지나간다.
- 범례 아래에 지표 정의 한 줄과 링크가 있다.
- `spec-2` 라벨이 축 글자(`100` 등)나 다른 라벨과 겹치지 않는다. 다크 모드에서도 세로선과 라벨이 보인다.
- 선 끝의 드라이버 라벨끼리 겹치거나 오른쪽에서 잘리는 것은 이번 변경 전부터 있던 문제다(2026-12-20 gh-pages 렌더링에서 확인). 고치지 말고 보고에만 적는다.

문제가 있으면 Step 4를 고치고 Step 5부터 다시 한다.

- [ ] **Step 7: 커밋**

```bash
git add app/src/main/kotlin/com/jdbccoverage/report/dashboard/DashboardRenderer.kt \
  app/src/test/kotlin/com/jdbccoverage/report/dashboard/DashboardRendererTest.kt
git commit -m "feat(dashboard): split trend lines at spec changes"
```

---

### Task 6: 문서

**Files:**
- Modify: `README.md`
- Modify: `docs/ANALYSIS_RULES.md`

**Interfaces:**
- Consumes: Task 1부터 5의 동작과 이름. 수치는 설계와 `docs/audit/README.md`의 것을 쓴다.
- Produces: 없음

새로 쓰는 글에 em-dash와 en-dash 범위를 넣지 않는다. 아래 "기존"은 파일에 있는 그대로의 글이므로 Edit 도구의 old_string으로 쓴다.

- [ ] **Step 1: README 상태 수와 spec 표기**

기존:

```markdown
- 메서드 본문을 분석해 7단계로 분류하고(구현/스텁/부재), 스텁(`throw UnsupportedOperationException`,
```

새 글:

```markdown
- 메서드 본문을 분석해 8단계로 분류하고(구현/스텁/부재), 스텁(`throw UnsupportedOperationException`,
```

기존:

```markdown
- 스펙은 JDK 26 기준 34개 인터페이스 **889 메서드로 동결**(`spec-2`)되어 있습니다. 대표 커버리지는
```

새 글:

```markdown
- 스펙은 JDK 26 기준 34개 인터페이스 **889 메서드로 동결**(`spec-3`)되어 있습니다. 대표 커버리지는
```

- [ ] **Step 2: README에 JSON 필드와 "이 수치가 뜻하는 것"**

"드라이버 프로파일" 문단 끝과 `## 매일 자동 실행 (GitHub Actions)` 사이에 넣는다.

기존:

```markdown
드라이버 리팩터링 시 `app/src/main/resources/profiles/<name>.yaml`을 갱신하세요).

## 매일 자동 실행 (GitHub Actions)
```

새 글:

```markdown
드라이버 리팩터링 시 `app/src/main/resources/profiles/<name>.yaml`을 갱신하세요).

**JSON 출력**: `interfaces[].methods[]`의 각 항목에 `status`(8단계 키)와 함께 아래 필드를 기록합니다.
값이 `false`나 `[]`여도 항상 기록합니다.

| 필드 | 뜻 |
|---|---|
| `level` | `IMPLEMENTED`, `STUB`, `NOT_FOUND` 중 하나. `status`에서 계산하므로, 상태 키가 늘어도 이 값으로 구현 여부를 읽을 수 있습니다. |
| `jdkDefault` | 드라이버가 메서드를 재정의하지 않아 JDK 기본 구현으로 판정했으면 `true` |
| `unusedParams` | 본문이 한 번도 참조하지 않는 인자 이름. FULLY_IMPLEMENTED, DELEGATES, PARTIAL에만 계산하고, 상태에는 영향을 주지 않습니다. |

## 이 수치가 뜻하는 것

- **세는 것**: 인터페이스마다 대표 구현 클래스 하나(프로파일 핀 또는 자동 탐지)를 정하고, 스펙
  메서드 가운데 본문이 알려진 스텁 모양이 아닌 것의 비율을 셉니다. 메서드가 맞게 동작하는지는
  보지 않습니다. 대표 클래스가 아닌 구현 클래스(예: 메타데이터 조회가 돌려주는 ResultSet)도 재지
  않습니다.
- **감사 결과** (2026-12-22, CUBRID ab164c88의 889개 전수, [docs/audit/](docs/audit/README.md)):
  주력 JDBC 816개에서 메서드별 구현 여부가 감사와 96.8% 일치했습니다. 감사로 잰 구현율은 69.5%,
  도구 값은 70.7%입니다.
- **읽는 법**: 같은 spec 버전 안에서 한 드라이버의 추이는 믿을 만합니다. 절대값과 드라이버 간
  비교는 참고치입니다. 코드 스타일에 따라 오차가 드라이버마다 다르게 들어가기 때문입니다.
- **메서드별 `status`는 보조 신호입니다.** 완료 판정은 이슈, PR, 테스트로 하세요.

## 매일 자동 실행 (GitHub Actions)
```

- [ ] **Step 3: README 스펙 관리**

기존:

```markdown
스펙을 갱신하면 `JdbcSpecLoader.SPEC_VERSION`을 반드시 올리세요.
```

새 글:

```markdown
스펙을 갱신하면 `JdbcSpecLoader.SPEC_VERSION`을 반드시 올리세요.

spec-3부터 YAML에 분류용 속성이 두 가지 있습니다. `fixedAnswer: true`는 상수가 곧 답인 고정 답
메서드 147개(DatabaseMetaData 144, Driver 3)에, `jdkDefault`는 JDK 26이 기본 구현을 둔 메서드
50개에 붙습니다(값은 JDK 26의 메서드 선언). 둘 다 분류에만 쓰고 JSON으로 내보내지 않습니다.
기준은 [docs/ANALYSIS_RULES.md](docs/ANALYSIS_RULES.md)의 4.8절과 4.9절에 있습니다.
```

- [ ] **Step 4: ANALYSIS_RULES 3.5절과 4장 머리**

기존:

```markdown
상속 체인을 끝까지 올라가도 메서드를 찾지 못하면 → `NOT_FOUND`
```

새 글:

```markdown
상속 체인을 끝까지 올라가도 메서드를 찾지 못하면 → `NOT_FOUND`

단, 스펙에 JDK 기본 선언(`jdkDefault`)이 있으면 그 선언을 분류한다(§ 4.9, spec-3). 진입 클래스 자체가 없으면 언제나 `NOT_FOUND`다.
```

기존:

```markdown
## 4. 7단계 분류 룰셋 — 메서드 구현 상태 판단

매칭된 메서드의 body를 분석하여 7개 분류 중 하나로 판정.

### 4.1 7단계 분류 정의
```

새 글:

```markdown
## 4. 8단계 분류 룰셋: 메서드 구현 상태 판단

매칭된 메서드의 body를 분석하여 8개 분류 중 하나로 판정.

### 4.1 8단계 분류 정의
```

기존:

```markdown
| `PARTIAL` | 일부 경로는 throw, 일부 경로는 실제 로직 | 3 | IMPLEMENTED |
```

새 글:

```markdown
| `PARTIAL` | 일부 경로는 throw, 일부 경로는 실제 로직 | 3 | IMPLEMENTED |
| `CONSTANT_ANSWER` | 고정 답 메서드(§ 4.8)가 상수로 답함 (spec-3) | 3 | IMPLEMENTED |
```

기존:

```markdown
점수는 diff 비교(IMPROVED/REGRESSED 판정)에 사용. 소스:
```

새 글:

```markdown
점수는 diff 비교(IMPROVED/REGRESSED 판정)에 사용. CONSTANT_ANSWER를 FULLY_IMPLEMENTED보다 낮게 둔 것은, 고정 답이 나중에 서버 상태로 계산하는 답으로 바뀌면 개선으로 보이게 하려는 것. 소스:
```

- [ ] **Step 5: ANALYSIS_RULES 4.2절 결정 트리**

제목과 코드 블록 사이에 한 문단을 넣고, 트리의 첫 줄과 분기를 바꾼다.

기존:

````markdown
### 4.2 분류 의사결정 흐름 (Decision Tree)

```
analyzeMethodBody(method)
├─ body 없음 (abstract / interface) → NOT_FOUND
├─ body 비어 있음 `{}` → RETURNS_DEFAULT
│
````

새 글:

````markdown
### 4.2 분류 의사결정 흐름 (Decision Tree)

분류할 body는 드라이버 메서드의 body다. 드라이버가 메서드를 선언하지 않았고 스펙에 `jdkDefault`가 있으면, 그 JDK 선언의 body를 같은 트리로 분류한다(§ 4.9).

```
analyzeMethodBody(method, fixedAnswer, chain)
├─ body 없음 (abstract / interface) → NOT_FOUND
├─ body 비어 있음 `{}` → RETURNS_DEFAULT
├─ fixedAnswer 메서드 AND "(validation/logging)* return <고정 값>" → CONSTANT_ANSWER [§ 4.8, spec-3]
│
````

기존:

```
    │       public int getMaxX() { checkOpen(); return 100; }          ← literal int
```

새 글:

```
    │       public int getMaxX() { checkOpen(); return 100; }          ← literal int
    │     (fixedAnswer 메서드라면 위의 CONSTANT_ANSWER 분기가 먼저 적용됨)
```

- [ ] **Step 6: ANALYSIS_RULES 4.5절과 4.7절**

기존:

```markdown
- 모든 char literal
```

새 글:

```markdown
- 모든 char literal

**spec-3**: `fixedAnswer` 메서드에서는 null이 아닌 리터럴이 고정 답이므로 § 4.8의 CONSTANT_ANSWER가 먼저 적용된다. 이 절의 규칙은 그 밖의 메서드와 `return null`에 적용된다.
```

기존:

```markdown
L3_independent_classifier.py(검증 스크립트는 리포 외부 아카이브에 보관)가 우리 detector와 별개 알고리즘으로 분류 → cross-check. 최신 결과: **4,480쌍 중 87.1% 동의, 진짜 분석기 오류 추정 ~40건 = 정확도 ~99%**.
```

새 글:

```markdown
L3_independent_classifier.py(검증 스크립트는 리포 외부 아카이브에 보관)가 우리 detector와 별개 알고리즘으로 분류 → cross-check. 최신 결과: **4,480쌍 중 87.1% 동의, 진짜 분석기 오류 추정 ~40건 = 정확도 ~99%**.

이 수치는 2026-05 검증 당시의 분류 정의와 얼마나 일치하는지를 잰 것이다. 분류 정의 자체가 실제 구현 여부와 맞는지는 2026-12-22 감사에서 쟀다(§ 9).

### 4.8 고정 답 메서드 (spec-3)

**대상**: 스펙 YAML에서 `fixedAnswer: true`가 붙은 147개. 제품이나 드라이버의 고정 속성을 묻는 메서드라서, 상수가 곧 올바른 구현이다.

- DatabaseMetaData 144개: 반환형이 boolean, int, long, String, RowIdLifetime인 메서드. 연결이나 서버 상태를 묻는 6개(getURL, getUserName, getDatabaseProductVersion, getDatabaseMajorVersion, getDatabaseMinorVersion, isReadOnly)는 뺀다. `supportsConvert(int,int)`처럼 인자를 받는 메서드도 포함한다.
- Driver 3개: getMajorVersion, getMinorVersion, jdbcCompliant

**판정**: body가 `(validation/logging 호출)* return <고정 값>;`이면 CONSTANT_ANSWER. 다른 규칙보다 먼저 적용하고, 문장 수 상한은 없다. validation/logging 호출의 정의는 § 4.4.

**고정 값**:
- null이 아닌 리터럴
- static 필드: 대문자 상수 이름(`[A-Z][A-Z0-9_]*`), 진입 클래스와 그 상위 클래스(파싱한 소스에 있는 것)에 선언된 static 필드, `this.`로 읽은 그런 필드, 형식 이름으로 한정한 필드. 한정자 텍스트가 `([a-z]\w*\.)*[A-Z]\w*`에 맞으면 형식 이름으로 본다(예: `Connection.X`, `java.sql.Connection.X`, `CUBRIDDriver.version_string`).
- 위 둘로만 된 식: 괄호, 단항, 형 변환, 이항(문자열 연결 포함)

메서드 호출, 인스턴스 필드, 조건식, 객체 생성, null은 고정 값이 아니다. 그런 body는 기존 규칙을 따른다. 예: `return null` → RETURNS_DEFAULT, `checkIsOpen(); return con.isSchemaSupported();` → FULLY_IMPLEMENTED.

`fixedAnswer`가 아닌 메서드는 바뀌지 않는다. 리터럴 반환은 RETURNS_DEFAULT, 상수 이름 반환은 FULLY_IMPLEMENTED다.

**한계**: 답이 맞는지는 보지 않는다. 예를 들어 CUBRID의 supportsStoredProcedures() → false는 prepareCall이 구현돼 있어도 CONSTANT_ANSWER다.

### 4.9 JDK 기본 메서드 (spec-3)

**대상**: JDK가 기본 구현을 둔 메서드 50개. 스펙 YAML의 `jdkDefault`에 JDK 26의 메서드 선언(시그니처와 body, Javadoc과 애너테이션 제외)을 둔다. JDBC 4.2 이하의 27개는 JDK 8의 body와 같다.

**판정**: 진입 클래스가 있고, 그 클래스와 상위 클래스 어디에도 메서드가 없으면 JDK 선언을 § 4.2의 같은 트리(§ 4.8 포함)로 분류하고 결과에 `jdkDefault: true`를 기록한다. 드라이버가 재정의했으면 드라이버 body로 판정한다. 진입 클래스가 없으면 `NOT_FOUND`다.

JDK 26 body의 판정: 예외를 던지는 32개는 THROWS_UNSUPPORTED, 빈 body 2개(beginRequest, endRequest)와 getLargeMaxRows의 `return 0`은 RETURNS_DEFAULT, DatabaseMetaData 3개(getMaxLogicalLobSize, supportsRefCursors, supportsSharding)는 CONSTANT_ANSWER, enquote 계열 위임 7개는 DELEGATES, Connection.enquoteIdentifier와 close() 4개는 FULLY_IMPLEMENTED.

### 4.10 unusedParams (spec-3)

분류한 body(드라이버 body 또는 JDK 선언)가 이름으로 한 번도 참조하지 않는 인자 목록이다. 람다와 익명 클래스 안의 참조도 참조로 친다. FULLY_IMPLEMENTED, DELEGATES, PARTIAL에만 계산하고 그 밖은 빈 목록이다. 상태에는 영향을 주지 않는다.

CUBRID ab164c88에서는 36개 메서드에 붙는다. 생성 키 오버로드 6개(예: `executeUpdate(String,int[])`의 `columnIndexes`)처럼 인자를 버리는 결함과, 카탈로그 인자처럼 무시하는 게 정당한 경우가 섞여 있어서 표시로만 둔다.
```

- [ ] **Step 7: ANALYSIS_RULES 5.4절 핀 표**

기존:

```markdown
| **mssql** | Connection→SQLServerConnection43, Statement/PreparedStatement/CallableStatement 각각 | `SQLServerException.throwNotSupportedException` | — |
| **mysql** | 13개 인터페이스 명시 | — | `NotUpdatable`, `OperationNotSupportedException` |
| **pgjdbc** | 13개 인터페이스 명시 | — | — |
| **mariadb** | 11개 인터페이스 명시 | — | — |
| **cubrid** | 10개 인터페이스 명시 | — | — |
```

새 글:

```markdown
| **mssql** | Connection→SQLServerConnection43, Statement/PreparedStatement/CallableStatement 각각, Wrapper (5개) | `SQLServerException.throwNotSupportedException` | 없음 |
| **mysql** | 14개 인터페이스 명시 (Wrapper 포함) | 없음 | `NotUpdatable`, `OperationNotSupportedException` |
| **pgjdbc** | 14개 인터페이스 명시 (Wrapper 포함) | 없음 | 없음 |
| **mariadb** | 12개 인터페이스 명시 (Wrapper 포함) | 없음 | 없음 |
| **cubrid** | 20개: 드라이버가 구현하는 인터페이스 전부 (Wrapper 포함) | 없음 | 없음 |

spec-3부터 5개 프로파일 모두 `java.sql.Wrapper`를 Connection 핀 클래스로 고정한다. 핀이 없으면 자동 탐지가 Wrapper를 구현하는 수많은 클래스 중 하나를 고른다(CUBRID에서는 `cubrid.jdbc.lb.LoadBalanceConnection`). CUBRID는 핀이 없던 나머지 9개(javax.sql 6개, Savepoint, XAResource, Xid)도 고정해, 소스가 바뀌어도 측정 클래스가 조용히 바뀌지 않게 했다.
```

- [ ] **Step 8: ANALYSIS_RULES 6장**

기존:

```markdown
→ 분석기 정확도 약 **98.6% 이상**.
```

새 글:

```markdown
→ 당시(2026-05) 분류 정의 기준으로 분석기 정확도 약 98.6%. 분류 정의 자체가 실제와 맞는지는 2026-12-22 감사에서 다시 쟀다(§ 6.7, § 9).

### 6.7 감사에서 남는 오판 유형 (spec-3)

2026-12-22 감사(CUBRID ab164c88, § 9)에서 spec-3 규칙으로도 실제와 다르게 나오는 29개의 유형이다. 규칙으로 막아도 효과가 작아 알려진 한계로 둔다.

| 유형 | 도구 판정 | 감사 판정 | 개수와 예 |
|---|---|---|---|
| 핵심 인자를 버리는 오버로드 | 구현 | 미구현 | 6개: 생성 키 `executeUpdate(String,int[])` 등. `unusedParams`가 모두 표시한다 |
| 쓰기 전용 필드 | 구현 | 미구현 | 4개: DataSource 계열 setLoginTimeout (저장하지만 아무도 읽지 않음) |
| 빈 결과 반환, 출력만 함 | 구현 | 미구현 | 2개: getVersionColumns, XAResource.forget |
| 규격이 허용하는 최소 동작 | 구현 | 미구현으로 셈 | 9개: getClientInfo(), rowInserted 등 |
| 개념이 없는 DB의 완전한 최소 동작 | 스텁 | 구현 | 8개: getCatalog, setCatalog, getCatalogSeparator 등 |
```

- [ ] **Step 9: ANALYSIS_RULES 7장**

기존:

```markdown
- 7단계로 **세부 분류** (FULLY/DELEGATES/PARTIAL/UNSUPPORTED/SQL_EXCEPTION/DEFAULT)
```

새 글:

```markdown
- 8단계로 **세부 분류** (FULLY/CONSTANT/DELEGATES/PARTIAL/UNSUPPORTED/SQL_EXCEPTION/DEFAULT)
```

기존:

```markdown
- **메서드가 정확히 동작하는지** (정확성, 버그 유무)
```

새 글:

```markdown
- **메서드가 정확히 동작하는지** (정확성, 버그 유무)
- **고정 답이 맞는지** (예: supportsStoredProcedures() → false가 사실인지)
- **대표 클래스가 아닌 구현 클래스** (예: CUBRID의 메타데이터 ResultSet인 CUBRIDResultSetWithoutQuery, LB 계열 클래스)
- **인자를 버리는 구현**: `unusedParams`로 표시만 하고 상태는 바꾸지 않음
```

- [ ] **Step 10: ANALYSIS_RULES 8장 그림**

상자 안쪽 폭(한글은 두 칸)을 맞춘 줄이다. 그대로 바꾼다.

기존 → 새 글 (줄 단위):

```
│   매칭 실패 → NOT_FOUND                                     │
→
│   매칭 실패 → jdkDefault 선언 분류, 없으면 NOT_FOUND        │
```

```
│ 5. BODY 분류 (7단계)                                        │
│   body 분석으로 FULLY/DELEGATES/PARTIAL/UNSUP/SQL_EXC/      │
│   DEFAULT 중 하나로 판정 (§ 4.2 결정 트리)                  │
→
│ 5. BODY 분류 (8단계)                                        │
│   body 분석으로 FULLY/CONSTANT/DELEGATES/PARTIAL/UNSUP/     │
│   SQL_EXC/DEFAULT 중 하나로 판정 (§ 4.2 결정 트리)          │
```

```
│   - 메서드별 7단계 분류                                     │
→
│   - 메서드별 8단계 분류 + level/jdkDefault/unusedParams     │
```

바꾼 뒤 상자 줄(양 끝이 `│`인 줄)의 폭을 확인한다. 4.2절 결정 트리에도 `│`로 시작하는 줄이 있으므로 양 끝을 함께 본다.

```bash
python3 -I - <<'EOF'
import unicodedata
w = lambda s: sum(2 if unicodedata.east_asian_width(c) in "WF" else 1 for c in s)
lines = open("docs/ANALYSIS_RULES.md", encoding="utf-8").read().split("\n")
box = [l for l in lines if len(l) > 1 and l.startswith("│") and l.endswith("│")]
print(len(box), sorted({w(l) for l in box}))
EOF
```

Expected: `21 [63]`

- [ ] **Step 11: ANALYSIS_RULES 9장과 10장**

기존:

```markdown
| Layer 3 — Classification | 독립 분류기와 4,480쌍 비교 | 동의율 **87.1%**, 진짜 오류 ~40건 |
| **종합 정확도 (보수적)** | | **~98.6%** |
```

새 글:

```markdown
| Layer 3: Classification (2026-05) | 독립 분류기와 4,480쌍 비교 | 동의율 **87.1%**, 진짜 오류 ~40건 |
| 감사 (2026-12-22) | CUBRID ab164c88의 889개 전수: 리플렉션, 블라인드 검토 5명, 직접 판정 | 메서드 찾기 889/889 일치. MAIN 구현 여부 일치 spec-2 81.9%, spec-3 **96.8%** |

Layer 3과 예전에 적던 종합 정확도(~98.6%)는 그때의 분류 정의와 얼마나 일치하는지를 잰 수치였다. 2026-12-22 감사는 분류 정의가 실제 구현 여부와 맞는지를 쟀고, 그 결과로 spec-3 규칙을 정했다. 감사 자료와 재현 방법: [docs/audit/](audit/README.md).
```

기존:

```markdown
| 11 | (알려진 한계) | enum 후보 미인식 (MysqlType) |
```

새 글:

```markdown
| 11 | (알려진 한계) | enum 후보 미인식 (MysqlType) |
| 12 | analyzeMethodBody | spec-3: `fixedAnswer` 메서드의 상수 답 → CONSTANT_ANSWER (§ 4.8). Bug 9는 그 밖의 메서드에만 적용 |
| 13 | detect | spec-3: 재정의하지 않은 JDK 기본 메서드를 JDK 선언으로 분류하고 `jdkDefault: true` 기록 (§ 4.9) |
| 14 | 출력 | spec-3: 메서드마다 `level`, `jdkDefault`, `unusedParams` 기록 (§ 4.10) |
| 15 | Profile | spec-3: 5개 프로파일 Wrapper 핀, CUBRID는 구현하는 인터페이스 20개 전부 핀 (§ 5.4) |
```

- [ ] **Step 12: 새로 쓴 글에 대시가 없는지 확인**

```bash
git diff -U0 README.md docs/ANALYSIS_RULES.md | grep '^+' | grep -c '—\|–'
```

Expected: `0`

- [ ] **Step 13: 커밋**

```bash
git add README.md docs/ANALYSIS_RULES.md
git commit -m "docs: document spec-3 rules and metric meaning"
```

---

### Task 7: 검증

**Files:**
- Modify: `docs/superpowers/specs/2026-12-22-spec3-classification-design.md:4` (상태 줄)
- 검증이 예상과 다르면: `docs/audit/2026-12-22-cubrid-ab164c88.tsv` 또는 Task 1부터 5의 코드

**Interfaces:**
- Consumes: Task 1부터 6의 모든 결과
- Produces: 검증 결과 보고

- [ ] **Step 1: 전체 테스트와 설치본**

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
./gradlew :app:test :app:installDist --console=plain
```

Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 2: 드라이버 소스 준비**

설계 9장의 커밋이다(CUBRID는 감사 커밋, 나머지는 2026-12-17 일일 실행 커밋). 이미 받아 둔 것이 있으면 그대로 쓰고, 없으면 받는다.

```bash
export WORK=/private/tmp/claude-501/s/741766167560/scratchpad/spec3
D=/private/tmp/claude-501/s/741766167560/scratchpad/drivers
mkdir -p "$WORK/verify" "$D"
checkout() {  # dir url commit
  [ -d "$D/$1/.git" ] || git clone -q "$2" "$D/$1"
  git -C "$D/$1" cat-file -e "$3^{commit}" 2>/dev/null || git -C "$D/$1" fetch -q origin "$3"
  git -C "$D/$1" checkout -q --detach "$3"
  printf '%-22s %s\n' "$1" "$(git -C "$D/$1" rev-parse HEAD)"
}
checkout cubrid-upstream https://github.com/CUBRID/cubrid-jdbc ab164c88af72cfd18a65b0640595bc3d270e0cfb
checkout pgjdbc https://github.com/pgjdbc/pgjdbc 49f22f9e262427865cb4c3575e7ac8c1e8141a90
checkout mysql-connector-j https://github.com/mysql/mysql-connector-j fac9201148ebe3f84a5754cb86ebbacaf1cdce7f
checkout mariadb-connector-j https://github.com/mariadb-corporation/mariadb-connector-j 8e08d7cf1906c3bce39ba9a91e0114e8fa36cfa1
checkout mssql-jdbc https://github.com/microsoft/mssql-jdbc 735e141474c903762f43ee6242c936609bc2ee44
```

Expected: 다섯 줄의 해시가 인자로 준 커밋과 같다.

- [ ] **Step 3: 5개 드라이버 분석 (히스토리 사본에 기록)**

gh-pages 히스토리 사본에 spec-3 실행을 한 번 더한다. 일일 실행과 같은 경로와 이름이다(`.github/workflows/daily.yml`).

```bash
rm -rf "$WORK/site" && mkdir -p "$WORK/site"
git fetch -q origin gh-pages
git archive origin/gh-pages history latest | tar -x -C "$WORK/site"
BIN=app/build/install/jdbc-coverage/bin/jdbc-coverage
$BIN analyze "$D/cubrid-upstream/src/jdbc" -n "CUBRID JDBC" -o json:"$WORK/verify/cubrid-jdbc.json" --history "$WORK/site"
$BIN analyze "$D/pgjdbc/pgjdbc/src/main/java" -n "PostgreSQL JDBC" -o json:"$WORK/verify/postgresql-jdbc.json" --history "$WORK/site"
$BIN analyze "$D/mysql-connector-j" -n "MySQL Connector/J" -o json:"$WORK/verify/mysql-connector-j.json" --history "$WORK/site"
$BIN analyze "$D/mariadb-connector-j/src/main/java" -n "MariaDB Connector/J" -o json:"$WORK/verify/mariadb-connector-j.json" --history "$WORK/site"
$BIN analyze "$D/mssql-jdbc/src/main/java" -n "Microsoft SQL Server JDBC" -o json:"$WORK/verify/microsoft-sql-server-jdbc.json" --history "$WORK/site"
```

Expected: 다섯 번 모두 오류 없이 끝난다. 핀한 클래스가 없으면 `Entry class '…' (pinned for …) not found`로 멈추므로, 그 경우 Task 4의 핀을 고친다.

- [ ] **Step 4: 감사 대조 (CUBRID)**

```bash
python3 -I docs/audit/compare.py "$WORK/verify/cubrid-jdbc.json"
```

Expected: 종료 코드 0, 처음 11줄은 아래와 같다. 그 뒤에는 상태별 정밀도와 불일치 목록이 나온다.

```
result: specVersion=spec-3 toolVersion=2.1.0

exact status check against spec3_expected: 889/889 match

implemented-vs-not agreement with the audit
  ALL        strict  n=889  agree=860 (96.7%)  tool=590 (66.4%)  audit=577 (64.9%)
  ALL        lenient n=889  agree=865 (97.3%)  tool=590 (66.4%)  audit=590 (66.4%)
  MAIN       strict  n=816  agree=790 (96.8%)  tool=577 (70.7%)  audit=567 (69.5%)
  MAIN       lenient n=816  agree=793 (97.2%)  tool=577 (70.7%)  audit=578 (70.8%)
  MAIN<=4.2  strict  n=776  agree=750 (96.6%)  tool=566 (72.9%)  audit=556 (71.6%)
  MAIN<=4.2  lenient n=776  agree=755 (97.3%)  tool=566 (72.9%)  audit=565 (72.8%)
```

정확 비교가 889/889가 아니면 멈추고 불일치 메서드마다 원인을 가린다(superpowers:systematic-debugging). 구현이 설계 4.2부터 4.4와 다르면 코드를 고친다. 설계대로인데 기대값이 틀렸으면 TSV의 `spec3_expected`를 고치고, `docs/audit/README.md`의 수치도 맞춘 뒤, 이유를 사용자에게 보고한다.

- [ ] **Step 5: CUBRID 세부 확인**

```bash
python3 -I - "$WORK/verify/cubrid-jdbc.json" <<'EOF'
import json, sys
r = json.load(open(sys.argv[1]))
ms = [(i["interfaceName"].rsplit(".", 1)[-1], m) for i in r["interfaces"] for m in i["methods"]]
missing = [m for _, m in ms if not {"level", "jdkDefault", "unusedParams"} <= m.keys()]
print("methods:", len(ms), "missing fields:", len(missing))
print("jdkDefault:", sum(m["jdkDefault"] for _, m in ms))
flagged = [(f'{s}.{m["specMethod"]["matchKey"]}', m["unusedParams"]) for s, m in ms if m["unusedParams"]]
print("unusedParams:", len(flagged))
for key, names in flagged:
    if key.split("(")[0] in ("Connection.prepareStatement", "Statement.execute", "Statement.executeUpdate"):
        print("  ", key, names)
expected = {
    "java.sql.Driver": "CUBRIDDriver", "java.sql.Connection": "CUBRIDConnection",
    "java.sql.Statement": "CUBRIDStatement", "java.sql.PreparedStatement": "CUBRIDPreparedStatement",
    "java.sql.CallableStatement": "CUBRIDCallableStatement", "java.sql.ResultSet": "CUBRIDResultSet",
    "java.sql.DatabaseMetaData": "CUBRIDDatabaseMetaData", "java.sql.ResultSetMetaData": "CUBRIDResultSetMetaData",
    "java.sql.Savepoint": "CUBRIDSavepoint", "java.sql.Blob": "CUBRIDBlob", "java.sql.Clob": "CUBRIDClob",
    "java.sql.Wrapper": "CUBRIDConnection",
    "javax.sql.CommonDataSource": "CUBRIDDataSource", "javax.sql.DataSource": "CUBRIDDataSource",
    "javax.sql.ConnectionPoolDataSource": "CUBRIDConnectionPoolDataSource",
    "javax.sql.XADataSource": "CUBRIDXADataSource", "javax.sql.PooledConnection": "CUBRIDPooledConnection",
    "javax.sql.XAConnection": "CUBRIDXAConnection", "javax.transaction.xa.XAResource": "CUBRIDXAResource",
    "javax.transaction.xa.Xid": "CUBRIDXid",
}
actual = {i["interfaceName"]: i["implementingClass"] for i in r["interfaces"] if i["implementingClass"]}
print("measured classes match:", actual == {k: "cubrid.jdbc.driver." + v for k, v in expected.items()})
EOF
```

Expected:

```
methods: 889 missing fields: 0
jdkDefault: 32
unusedParams: 36
   Connection.prepareStatement(String,int[]) ['indexes']
   Connection.prepareStatement(String,String[]) ['colName']
   Statement.execute(String,int[]) ['columnIndexes']
   Statement.execute(String,String[]) ['columnNames']
   Statement.executeUpdate(String,int[]) ['columnIndexes']
   Statement.executeUpdate(String,String[]) ['columnNames']
measured classes match: True
```

`jdkDefault` 32개는 설계 4.3의 표, `unusedParams` 36개는 설계 4.4의 감사 결과와 같은 수다.

- [ ] **Step 6: 5개 드라이버 수치**

```bash
python3 -I - "$WORK"/verify/*.json <<'EOF'
import json, sys
for path in sys.argv[1:]:
    r = json.load(open(path))
    v42 = next(c for c in r["cumulativeCoverage"] if c["version"] == "V4_2")
    pins = {i["interfaceName"]: i["implementingClass"] for i in r["interfaces"]}
    wrapper = next(i for i in r["interfaces"] if i["interfaceName"] == "java.sql.Wrapper")
    wrapper_impl = sum(m["level"] == "IMPLEMENTED" for m in wrapper["methods"])
    print(f'{r["driverName"]:27s} {r["specVersion"]}  MAIN {r["overallCoveragePercent"]:.1f}%  '
          f'<=4.2 {v42["coveragePercent"]:.1f}%  Wrapper on Connection class: '
          f'{pins["java.sql.Wrapper"] == pins["java.sql.Connection"]} ({wrapper_impl}/2 implemented)')
EOF
```

Expected: 다섯 줄 모두 `spec-3`, `Wrapper on Connection class: True (2/2 implemented)`. Wrapper 핀 전에도 다섯 드라이버 모두 2/2였으므로, 핀이 구현 수를 바꾸지 않았다는 확인이다(설계 6장, 9장). 수치는 설계 10장과 비교한다.

| 드라이버 | MAIN | ≤4.2 |
|---|---:|---:|
| CUBRID JDBC | 70.7% (정확히) | 72.9% (정확히) |
| PostgreSQL JDBC | 73.4% ± 1%p | 75.5% ± 1%p |
| MySQL Connector/J | 89.0% ± 1%p | 92.0% ± 1%p |
| MariaDB Connector/J | 89.6% ± 1%p | 92.5% ± 1%p |
| Microsoft SQL Server JDBC | 92.6% ± 1%p | 95.1% ± 1%p |

CUBRID 밖의 수치는 설계 단계의 추정치다. 1%p를 넘게 다르면 상태가 바뀐 메서드를 뽑아 원인을 확인하고 보고한다(코드 오류가 아니면 고치지 않는다).

- [ ] **Step 7: 대시보드 렌더링 확인**

Step 3에서 히스토리 사본에 spec-3 점이 하나씩 더해졌다.

```bash
$BIN dashboard "$WORK/site" -o "$WORK/site/index.html"
CHROME="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
"$CHROME" --headless=new --disable-gpu --hide-scrollbars --window-size=1100,1400 \
  --screenshot="$WORK/site/light.png" "file://$WORK/site/index.html"
"$CHROME" --headless=new --disable-gpu --hide-scrollbars --force-dark-mode --window-size=1100,1400 \
  --screenshot="$WORK/site/dark.png" "file://$WORK/site/index.html"
```

두 PNG를 Read 도구로 열어 확인한다.
- 선이 2026-07-06과 spec-3 실행일에서 끊긴다. spec-3 구간은 점 하나로 그려지고, 드라이버마다 13%p에서 16%p 위에 있다.
- 점선 세로선 두 개에 `spec-2`, `spec-3` 라벨이 위쪽 여백에 있다.
- Today 표의 "vs prev"가 다섯 드라이버 모두 `-`이고, Changes에 "Spec version changed" 메모가 있다.
- `spec-2`, `spec-3` 라벨이 다른 글자와 겹치지 않고, 다크 모드에서도 보인다. 선 끝 드라이버 라벨의 겹침은 기존 문제이므로 범위 밖이다(Task 5 Step 6).

- [ ] **Step 8: 설계 문서 상태 줄**

`docs/superpowers/specs/2026-12-22-spec3-classification-design.md`의 4행을 바꾼다.

기존:

```markdown
- **상태**: 설계 확정, 구현 전
```

새 글:

```markdown
- **상태**: 구현 완료 (`spec-3` 브랜치, 구현 계획 `docs/superpowers/plans/2026-12-22-spec3-classification.md`)
```

```bash
git add docs/superpowers/specs/2026-12-22-spec3-classification-design.md
git commit -m "docs(specs): mark spec-3 design implemented"
```

- [ ] **Step 9: 마무리 확인과 보고**

```bash
git status --short
git log --oneline main..spec-3
git ls-remote origin spec-3
```

Expected: 작업 트리가 깨끗하다. `main..spec-3`에 이 계획의 커밋이 보인다. `ls-remote` 출력이 비어 있다(아직 push하지 않음).

사용자에게 한국어로 보고한다: Step 4의 대조 결과, Step 6의 수치 표, Step 7의 스크린샷 확인 결과, 그리고 push는 사용자가 한다는 점. push 명령(`git push -u origin spec-3`)은 위 확인이 모두 끝난 뒤에만 건넨다.
