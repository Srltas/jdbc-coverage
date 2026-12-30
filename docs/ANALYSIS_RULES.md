# JDBC Coverage — 분석 룰셋

이 문서는 jdbc-coverage 도구가 **"무엇을 측정하고 어떻게 판단하는가"**를 정의하는 단일 참조 문서입니다. 사내 보고용 신뢰성을 위해 모든 룰을 명시적으로 정리합니다.

기준 버전:
- **JDK**: 26 (Temurin 26.0.1)
- **JDBC API**: 1.0 ~ 4.5
- **분석 대상 인터페이스 수**: 34개 (RowSet 계열 제외)
- **분석 대상 메서드 수**: 889개 (각 시그니처 단위)

---

## 0. 핵심 개념

이 도구가 답하려는 질문: **"이 JDBC 드라이버의 소스 코드는 JDBC 표준 API의 몇 %를 의미 있게 구현하고 있는가?"**

답을 내려면 세 가지를 정의해야 합니다:

| 정의 | 답 |
|---|---|
| 분모 — **어떤 메서드가 카운트 대상인가?** | § 1 |
| 어디서 찾을지 — **구현 클래스를 어떻게 식별하는가?** | § 2 |
| 어떻게 매칭하는가 — **spec 메서드와 source 메서드를 어떻게 짝짓는가?** | § 3 |
| 어떻게 판단하는가 — **각 메서드가 어떻게 분류되는가?** | § 4 |

---

## 1. 분모 정의 — 어떤 메서드를 카운트하는가

### 1.1 기준 JDK와 JDBC 버전

- **JDK 26 src.zip**에서 직접 추출 (스펙 재생성 로직은 git 히스토리에 보관)
- JavaDoc의 `@since` 태그를 JDBC 버전으로 매핑
- 매핑 표:

| Java `@since` | JDBC 버전 | 시점 |
|---|---|---|
| `1.1` | **1.0** | JDK 1.1 |
| `1.2` | **2.0** | JDK 1.2 |
| `1.4` | **3.0** | JDK 1.4 |
| `1.6`, `6` | **4.0** | Java 6 |
| `1.7`, `7` | **4.1** | Java 7 |
| `1.8`, `8` | **4.2** | Java 8 |
| `9` ~ `23` | **4.3** | Java 9~23 |
| `24`, `25` | **4.4** | Java 24~25 (메서드 신규 추가 없음) |
| `26` 이상 | **4.5** | Java 26+ |

소스: JdkVersionMapping.kt (스펙 추출 도구는 v2.0.0에서 제거 — git 히스토리에 보관)

### 1.2 포함 패키지

| 패키지 | 인터페이스 수 | 비고 |
|---|---|---|
| `java.sql.*` | 24 | public interface 중 SQLData·NClob·ShardingKey 제외 |
| `javax.sql.*` (RowSet 제외) | 8 | DataSource, PooledConnection, XA* 등 (EventListener 2종 제외) |
| `javax.transaction.xa.*` | 2 | XAResource, Xid |
| **합계** | **34** | |

소스: [JdbcSpecLoader.kt:92-115](../app/src/main/kotlin/com/jdbccoverage/spec/JdbcSpecLoader.kt:92)

### 1.3 인터페이스 전체 목록 (참고)

`java.sql` (24): Connection, Statement, PreparedStatement, CallableStatement, ResultSet, DatabaseMetaData, Driver, SQLInput, SQLOutput, Array, Struct, Ref, Blob, Clob, Savepoint, ParameterMetaData, ResultSetMetaData, SQLXML, RowId, Wrapper, DriverAction, SQLType, ConnectionBuilder, ShardingKeyBuilder

`javax.sql` (8): CommonDataSource, DataSource, ConnectionPoolDataSource, PooledConnection, XAConnection, XADataSource, PooledConnectionBuilder, XAConnectionBuilder

`javax.transaction.xa` (2): XAResource, Xid

### 1.4 RowSet 제외 결정

다음 6개 인터페이스는 의도적으로 분석에서 제외:
- `javax.sql.RowSet`, `RowSetInternal`, `RowSetListener`, `RowSetMetaData`, `RowSetReader`, `RowSetWriter`

이유:
1. **JDBC 드라이버가 구현하지 않는다** — 5개 메이저 드라이버(CUBRID, pgjdbc, MySQL, MariaDB, MSSQL) 모두 RowSet 구현체 0건 (소스 grep으로 확인)
2. **JDK 자체의 책임** — `com.sun.rowset.JdbcRowSetImpl`, `CachedRowSetImpl` 등 reference impl이 JDK에 포함됨 (`java.sql.rowset` 모듈)
3. **포함 시 모든 드라이버 커버리지가 일률적으로 ~15%p 하락** — 분모만 늘리고 분자는 +0, 의미 있는 정보 없음

### 1.5 메서드 카운팅 단위

- **각 메서드 시그니처 1개당 1**로 카운트
- **모든 오버로드 개별 카운트**:
  ```
  setObject(int, Object)           ← 1개
  setObject(int, Object, int)      ← 1개 (별개)
  setObject(int, Object, int, int) ← 1개 (별개)
  setObject(int, Object, SQLType)  ← 1개 (별개)
  ```
- `abstract` 메서드와 `default` 메서드 모두 포함
- 인터페이스의 static 메서드는 reflection 기준으로 `getDeclaredMethods()`에 포함되면 카운트

### 1.6 인터페이스 자체에 메서드가 없는 경우 (marker interface)

`NClob`, `ShardingKey` 같은 marker interface는 자체 메서드가 0개입니다 (상위 인터페이스 메서드만 가짐). 이런 경우:
- spec yaml 파일은 생성되지 않음 (메서드 0개라 의미 없음)
- 메서드 커버리지 지표에 아무 기여도 하지 않으므로, spec-1부터는 분석 대상 목록(`JDBC_INTERFACES`)에서도 제외됨

### 1.7 검증 (Layer 1)

L1_compare_reflection.py(검증 스크립트는 리포 외부 아카이브에 보관)가 JDK 26 reflection ground truth와 우리 spec yaml을 비교. 최신 검증 결과 **34/34 인터페이스, 889/889 메서드 100% 일치**.

---

## 2. Entry Class 자동 탐색 — 구현 클래스를 어떻게 찾는가

각 JDBC 인터페이스마다 "이 드라이버에서 이 인터페이스를 대표하는 구현 클래스"를 1개 선정합니다. 분류는 그 클래스에서 시작.

### 2.1 후보 풀

CompilationUnit으로 파싱된 모든 `.java` 파일에서:
- `class` 키워드 사용 (enum/interface 제외)
- 그 클래스가 **목표 JDBC 인터페이스를 직접 또는 transitive로 구현**

[JdbcInterfaceResolver.kt:57-60](../app/src/main/kotlin/com/jdbccoverage/resolver/JdbcInterfaceResolver.kt:57)

> **알려진 한계**: `enum` 클래스는 후보에서 빠짐. MySQL의 `MysqlType` enum이 `java.sql.SQLType`을 구현하지만 인식 안 됨. 영향: 4,480 분류 중 3건(0.07%). § 6 참조.

### 2.2 선정 우선순위 (7단계 필터)

후보가 여러 개일 때 다음 순서로 좁힘:

| 우선순위 | 필터 | 의도 |
|---|---|---|
| 1 | **Concrete > abstract** | 추상 클래스는 인스턴스화 안 되니 fallback으로만 |
| 2 | **Top-level > nested** | inner/anonymous 클래스보다 표준 클래스 우선 |
| 3 | **Clean name > Wrapper/Pooling/Proxy/Adapter/Delegate** | `StatementWrapper`보다 `StatementImpl` 선호 |
| 4 | **Direct implementor > transitive** | `implements Connection`이 `extends FooConn`보다 우선 |
| 5 | **Primary interface match** | `SQLServerCallableStatement` (primary=CallableStatement)는 `java.sql.Statement` entry class로 선택되지 않음 |
| 6 | **Leaf subclass > superclass** | `SQLServerConnection43`이 `SQLServerConnection`보다 우선 (JDBC 4.3+ 메서드 포함) |
| 7 | **메서드 수 많은 것** | 그래도 동률이면 가장 풍부한 구현 |

[JdbcInterfaceResolver.kt:177-226](../app/src/main/kotlin/com/jdbccoverage/resolver/JdbcInterfaceResolver.kt:177)

#### Primary interface match (우선순위 5) 세부

각 클래스의 "primary JDBC interface"는 그 클래스가 구현하는 JDBC 인터페이스 중 **가장 specific한 것** (다른 후보가 extend하지 않는 leaf).

`JDBC_INTERFACE_ANCESTORS` 테이블 ([resolver:408-445](../app/src/main/kotlin/com/jdbccoverage/resolver/JdbcInterfaceResolver.kt:408)):
- `CallableStatement → {PreparedStatement, Statement, Wrapper}`
- `PreparedStatement → {Statement, Wrapper}`
- `NClob → {Clob}`
- `DataSource → {CommonDataSource, Wrapper}`
- 등등

예: `SQLServerCallableStatement`의 primary = `CallableStatement` (CallableStatement가 PreparedStatement/Statement를 transitive로 extend). 그래서 `java.sql.Statement` entry class를 고를 때 이 클래스는 후보에서 빠짐.

### 2.3 명시적 Override

자동 탐색을 무시하고 지정하는 방법:

| 방법 | 우선순위 | 예시 |
|---|---|---|
| CLI `--entry-class iface=class` | **최우선** | `--entry-class java.sql.Connection=com.foo.MyConn` |
| Profile YAML `entryClasses` | CLI 다음 | `entryClasses: { java.sql.Connection: com.foo.MyConn }` |
| 자동 탐색 | fallback | (위 둘이 없을 때) |

지정한 클래스가 소스에 없으면 분석이 실패한다. 숫자가 조용히 바뀌는 것을 막기 위해서다. 드라이버에 그 클래스가 생기기 전의 과거 소스를 잴 때만 `--allow-missing-pins`로 그 지정을 건너뛴다.

### 2.4 검증 (Layer 2)

L2_source_matching.py(검증 스크립트는 리포 외부 아카이브에 보관)가 NOT_FOUND로 분류된 메서드 전부를 인터페이스 구현체 소스 트리에서 type-aware grep으로 cross-check. 최신 결과: **5드라이버 658개 NOT_FOUND 중 진짜 false negative는 3개 (0.46%)**.

---

## 3. 메서드 매칭 — Spec 메서드와 Source 메서드를 어떻게 짝짓는가

Entry class에서 시작해서 spec method와 일치하는 소스 method를 찾습니다.

### 3.1 매칭 규칙

다음 모두 일치해야 매칭 성공:

1. **메서드 이름 정확 일치** (`equals`)
2. **파라미터 개수 일치**
3. **파라미터 타입 일치** (정규화 후)

[ImplementationDetector.kt:163-172](../app/src/main/kotlin/com/jdbccoverage/detector/ImplementationDetector.kt:163)

### 3.2 파라미터 타입 정규화

타입 비교 전 다음 정규화:

| 처리 | 예시 |
|---|---|
| 제네릭 제거 | `Class<T>` → `Class`, `Map<String,Object>` → `Map` |
| FQN ↔ Simple name 양방 매칭 | `java.lang.String` ↔ `String` |
| Varargs 변환 | `String...` → `String[]` |

[ImplementationDetector.kt:182-203](../app/src/main/kotlin/com/jdbccoverage/detector/ImplementationDetector.kt:182)

### 3.3 상속 체인 탐색

Entry class에서 메서드를 못 찾으면 부모 클래스로 올라가며 재귀 탐색:

```
SQLServerCallableStatement
  ↑ extends
SQLServerPreparedStatement
  ↑ extends
SQLServerStatement       ← 여기서 executeQuery(String) 발견
```

[ImplementationDetector.kt:73-83](../app/src/main/kotlin/com/jdbccoverage/detector/ImplementationDetector.kt:73)

### 3.4 같은 simple name이 여러 package에 있을 때

`Statement`라는 클래스가 `com.mysql.cj.jdbc.Statement`와 `com.mysql.cj.xdevapi.Statement`처럼 두 패키지에 있을 수 있음. 이때:
- 참조 클래스(자식 클래스)와 **같은 패키지**의 것을 우선
- 그래도 없으면 첫 번째 후보

[ImplementationDetector.kt:100-126](../app/src/main/kotlin/com/jdbccoverage/detector/ImplementationDetector.kt:100)

### 3.5 매칭 실패 시

상속 체인을 끝까지 올라가도 메서드를 찾지 못하면 → `NOT_FOUND`

단, 스펙에 JDK 기본 선언(`jdkDefault`)이 있으면 그 선언을 분류한다(§ 4.9, spec-3). 진입 클래스 자체가 없으면 언제나 `NOT_FOUND`다.

---

## 4. 8단계 분류 룰셋: 메서드 구현 상태 판단

매칭된 메서드의 body를 분석하여 8개 분류 중 하나로 판정.

### 4.1 8단계 분류 정의

| 분류 | 의미 | 점수 | Level 1 |
|---|---|---|---|
| `FULLY_IMPLEMENTED` | 실제 로직 보유 | 4 | IMPLEMENTED |
| `PARTIAL` | 일부 경로는 throw, 일부 경로는 실제 로직 | 3 | IMPLEMENTED |
| `CONSTANT_ANSWER` | 고정 답 메서드(§ 4.8)가 상수로 답함 (spec-3) | 3 | IMPLEMENTED |
| `DELEGATES` | 다른 메서드를 호출하여 결과 반환 (위임) | 2 | IMPLEMENTED |
| `RETURNS_DEFAULT` | null/0/false/literal 같은 placeholder 반환, no-op | 1 | STUB |
| `THROWS_UNSUPPORTED` | UnsupportedOperationException 또는 SQLFeatureNotSupportedException throw | 1 | STUB |
| `THROWS_SQL_EXCEPTION` | SQLException 계열 throw (실질적으로 미지원) | 1 | STUB |
| `NOT_FOUND` | spec에 있지만 source에서 매칭 실패하고 JDK 기본 선언(`jdkDefault`)도 없음, 또는 구현 클래스 없음 | 0 | NOT_FOUND |

점수는 diff 비교(IMPROVED/REGRESSED 판정)에 사용. CONSTANT_ANSWER를 FULLY_IMPLEMENTED보다 낮게 둔 것은, 고정 답이 나중에 서버 상태로 계산하는 답으로 바뀌면 개선으로 보이게 하려는 것. 소스: [ImplementationStatus.kt](../app/src/main/kotlin/com/jdbccoverage/model/ImplementationStatus.kt)

### 4.2 분류 의사결정 흐름 (Decision Tree)

분류할 body는 드라이버 메서드의 body다. 드라이버가 메서드를 선언하지 않았고 스펙에 `jdkDefault`가 있으면, 그 JDK 선언의 body를 같은 트리로 분류한다(§ 4.9). 잠금으로만 감싼 body는 잠금 안쪽의 문장으로 분류한다(§ 4.11, spec-4).

```
analyzeMethodBody(method, fixedAnswer, chain)
├─ body 없음 (abstract / interface) → NOT_FOUND
├─ body 비어 있음 `{}` → RETURNS_DEFAULT
├─ fixedAnswer 메서드 AND "(validation/logging)* return <고정 값>" → CONSTANT_ANSWER [§ 4.8, spec-3]
│
├─ 단일 statement
│   ├─ throw <Exception> → classifyThrow() [§ 4.3]
│   ├─ return <default-literal> → RETURNS_DEFAULT
│   │     (null, false, 0, 0L, 0.0, "")
│   ├─ return <method-call>() → DELEGATES
│   └─ try { return <method-call>() } catch (…) → DELEGATES
│
└─ 다중 statement
    ├─ A. 바깥 단계에 throw가 있고 그 앞에 return 없음 → classifyThrow() [§ 4.3]
    │     (= throw-only body: setup/logging + throw, § 4.6)
    ├─ B. 바깥 단계에 stubHelper 호출이 있고 그 앞에 return 없음 [Profile only]
    │     → profile에 정의된 classify (THROWS_UNSUPPORTED 또는 THROWS_SQL_EXCEPTION)
    ├─ C. 본문 어디든 unsupported throw 패턴 있음 → PARTIAL
    │     (즉 일부 경로는 throw, 다른 경로는 정상 — 우리는 보수적으로 PARTIAL로 봄)
    ├─ D. "validation/logging only" 또는
    │     "validation/logging + 마지막 return literal"
    │     → RETURNS_DEFAULT [Bug 8 + Bug 9, spec-4부터 문장 수 제한 없음]
    │     예:
    │       public void setSchema(String s) { checkOpen(); }           ← void no-op
    │       public boolean isReadOnly() { checkOpen(); return false; } ← literal false
    │       public boolean supportsX() { checkOpen(); return true; }   ← literal true (Bug 9)
    │       public int getMaxX() { checkOpen(); return 100; }          ← literal int
    │     (fixedAnswer 메서드라면 위의 CONSTANT_ANSWER 분기가 먼저 적용됨)
    └─ E. 그 외 → FULLY_IMPLEMENTED
```

[ImplementationDetector.kt:234-323](../app/src/main/kotlin/com/jdbccoverage/detector/ImplementationDetector.kt:234)

### 4.3 throw 분류 (classifyThrow)

`throw <expr>`의 expression 문자열을 분석:

| 패턴 | 분류 |
|---|---|
| `UnsupportedOperationException` 포함 | `THROWS_UNSUPPORTED` |
| `SQLFeatureNotSupportedException` 포함 | `THROWS_UNSUPPORTED` |
| `*SQL*Exception` 패턴 (정규식: `\b\w*SQL\w*Exception\b`) — SQLException, PSQLException, SQLServerException, SQLClientInfoException 등 | `THROWS_SQL_EXCEPTION` |
| `NotUpdatable`, `OperationNotSupportedException`, `NotImplementedException`, `NotSupportedException` (정확 단어) | `THROWS_SQL_EXCEPTION` |
| Profile `stubExceptionClasses`에 명시된 이름 | `THROWS_SQL_EXCEPTION` |
| 그 외 | `THROWS_UNSUPPORTED` (fallback) |

[ImplementationDetector.kt:338-352](../app/src/main/kotlin/com/jdbccoverage/detector/ImplementationDetector.kt:338)

### 4.4 "Validation/Logging call" 정의

다음 메서드 이름으로 시작하면 validation/logging으로 분류:
- `check*`, `assert*`, `verify*`
- `log*`, `trace*`, `debug*`, `warn*`
- 정확히 일치: `info`, `fine`, `finer`, `finest`, `entering`, `exiting`, `severe`

**spec-4**: `else`가 없고 안에 위와 같은 호출만 있는 `if`도 validation/logging으로 본다. 예: `if (logger.isLoggable(FINER)) { logger.entering(...); }`

[ImplementationDetector.kt:554-604](../app/src/main/kotlin/com/jdbccoverage/detector/ImplementationDetector.kt:554)

### 4.5 "Literal expression" 정의 (Bug 9)

`return <expr>`에서 `<expr>`이 다음 중 하나면 literal로 인정 (RETURNS_DEFAULT 판정에 사용):
- `null` literal
- `true` 또는 `false`
- 모든 integer literal (0 뿐만 아니라 100, 1073741823 등)
- 모든 long literal
- 모든 double literal
- 모든 string literal (빈 문자열뿐만 아니라 `"CUBRID"` 등)
- 모든 char literal

**spec-3**: `fixedAnswer` 메서드에서는 null이 아닌 리터럴이 고정 답이므로 § 4.8의 CONSTANT_ANSWER가 먼저 적용된다. 이 절의 규칙은 그 밖의 메서드와 `return null`에 적용된다.

[ImplementationDetector.kt:589-598](../app/src/main/kotlin/com/jdbccoverage/detector/ImplementationDetector.kt:589)

### 4.6 Throw-only body 판정 (Bug 4)

본문의 바깥 단계에서 throw를 만나고 그 앞에 return이 없으면, 모든 경로가 throw로 끝난다고 판정 (PARTIAL이 아닌 stub). 예:

```java
public final ResultSet executeQuery(String sql) {
    if (logger.isLoggable(FINER)) logger.entering(...);  // setup
    MessageFormat form = new MessageFormat(...);          // setup
    Object[] msgArgs = {"executeQuery()"};                // setup
    throw new SQLServerException(this, form.format(msgArgs), null, 0, false);  // ← terminal
}
// → classifyThrow → THROWS_SQL_EXCEPTION (SQLServerException 매칭)
```

throw 앞에 `return`이 있으면 (어딘가에 정상 경로 존재) → PARTIAL로 fallback.

프로파일의 stubHelper 호출(§ 5.2)도 throw와 똑같이 본다. **spec-4**부터는 throw나 helper 호출 뒤에 붙은 문장을 보지 않는다. 실행되지 않기 때문이다:

```java
public Array getArray(int i) throws SQLServerException {
    SQLServerException.throwNotSupportedException(stmt.connection, stmt);
    return null;  // 컴파일을 위한 문장, 실행되지 않음
}
// → THROWS_SQL_EXCEPTION
```

`if` 안에 있는 helper 호출은 한 갈래일 뿐이므로 해당하지 않는다.

[ImplementationDetector.kt:388-406](../app/src/main/kotlin/com/jdbccoverage/detector/ImplementationDetector.kt:388)

### 4.7 검증 (Layer 3)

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

JDK 26 body의 판정: 예외를 던지는 32개는 THROWS_UNSUPPORTED, 빈 body 2개(beginRequest, endRequest)와 getLargeMaxRows의 `return 0`은 RETURNS_DEFAULT, DatabaseMetaData 3개(getMaxLogicalLobSize, supportsRefCursors, supportsSharding)는 CONSTANT_ANSWER, enquote 계열 위임 7개는 DELEGATES, Connection.enquoteIdentifier 1개와 Array, Blob, Clob, SQLXML의 close() 4개는 FULLY_IMPLEMENTED.

### 4.10 unusedParams (spec-3)

분류한 body(드라이버 body 또는 JDK 선언)가 이름으로 한 번도 참조하지 않는 인자 목록이다. 람다와 익명 클래스 안의 참조도 참조로 친다. FULLY_IMPLEMENTED, DELEGATES, PARTIAL에만 계산하고 그 밖은 빈 목록이다. 상태에는 영향을 주지 않는다.

CUBRID ab164c88에서는 36개 메서드에 붙는다. 생성 키 오버로드 6개(예: `executeUpdate(String,int[])`의 `columnIndexes`)처럼 인자를 버리는 결함과, 카탈로그 인자처럼 무시하는 게 정당한 경우가 섞여 있어서 표시로만 둔다.

### 4.11 잠금으로 감싼 본문 (spec-4)

드라이버마다 잠금을 거는 모양이 다르다. 본문이 잠금만 걸고 그 안에서 일하면, 잠금을 벗기고 안쪽 문장을 § 4.2의 트리로 분류한다. 인식하는 모양은 두 가지다.

```java
try (ResourceLock ignore = lock.obtain()) { … }        // 자원의 형식 이름이 Lock으로 끝남
lock.lock(); try { … } finally { lock.unlock(); }      // finally에 unlock()만 있음
```

`catch`가 있거나, 다른 자원을 열거나, `finally`에서 다른 일을 하는 `try`는 그 자체가 하는 일이 있으므로 벗기지 않는다.

[ImplementationDetector.kt:616-623](../app/src/main/kotlin/com/jdbccoverage/detector/ImplementationDetector.kt:616)

---

## 5. Driver Profile — 드라이버별 튜닝

5개 메이저 드라이버에 대해 사전 정의된 profile을 자동 적용하여 정확도 향상.

### 5.1 Profile 자동 감지

소스 파일들의 package 선언을 보고 매칭되는 번들 profile을 자동 적용. 매핑:

| Package prefix | Profile |
|---|---|
| `com.microsoft.sqlserver.jdbc` | mssql |
| `com.mysql.cj` | mysql |
| `org.postgresql` | pgjdbc |
| `org.mariadb.jdbc` | mariadb |
| `cubrid.jdbc` | cubrid |

[ProfileResolver.kt](../app/src/main/kotlin/com/jdbccoverage/profile/ProfileResolver.kt), 번들 YAML: [resources/profiles/](../app/src/main/resources/profiles/)

### 5.2 Profile의 영향

Profile은 두 가지로 분석 결과에 영향:

#### (a) `entryClasses` — Entry class 명시
자동 탐색을 override해서 특정 인터페이스의 entry class를 고정. 예 (mssql):
```yaml
entryClasses:
  java.sql.Connection: com.microsoft.sqlserver.jdbc.SQLServerConnection43
  java.sql.Statement:  com.microsoft.sqlserver.jdbc.SQLServerStatement
```

#### (b) `stubHelpers` — Throw helper 인식
driver-specific 헬퍼 메서드가 본질적으로 throw임을 알려줌. 예 (mssql):
```yaml
stubHelpers:
  - callPattern: "SQLServerException.throwNotSupportedException"
    classify: THROWS_SQL_EXCEPTION
```

본문의 바깥 단계에서 이 helper를 호출하고 그 앞에 return이 없으면 throw처럼 취급 → classify에 명시된 stub 분류 적용 (§ 4.6).

#### (c) `stubExceptionClasses` — 추가 stub exception
`classifyThrow()` 분류에서 인식할 driver-specific exception 클래스명 추가.

### 5.3 우선순위

```
--profile <name>        (번들 profile 이름 명시, 최우선)
    ↓
auto-detect             (package prefix 매칭)
    ↓
none                    (generic 분석만)
```

### 5.4 5개 번들 Profile 요약

| Profile | entry class 명시 | stubHelper | stubException |
|---|---|---|---|
| **mssql** | Connection→SQLServerConnection43, Statement/PreparedStatement/CallableStatement 각각, Wrapper (5개) | `SQLServerException`의 `throwNotSupportedException`, `throwFeatureNotSupportedException`, `makeFromDriverError` | 없음 |
| **mysql** | 14개 인터페이스 명시 (Wrapper 포함) | 없음 | `NotUpdatable`, `OperationNotSupportedException` |
| **pgjdbc** | 14개 인터페이스 명시 (Wrapper 포함) | 없음 | 없음 |
| **mariadb** | 12개 인터페이스 명시 (Wrapper 포함) | 없음 | 없음 |
| **cubrid** | 20개: 드라이버가 구현하는 인터페이스 전부 (Wrapper 포함) | 없음 | 없음 |

spec-3부터 5개 프로파일 모두 `java.sql.Wrapper`를 Connection 핀 클래스로 고정한다. 핀이 없으면 자동 탐지가 Wrapper를 구현하는 수많은 클래스 중 하나를 고른다(CUBRID에서는 `cubrid.jdbc.lb.LoadBalanceConnection`). CUBRID는 핀이 없던 나머지 9개(javax.sql 6개, Savepoint, XAResource, Xid)도 고정해, 소스가 바뀌어도 측정 클래스가 조용히 바뀌지 않게 했다.

---

## 6. 알려진 한계 (Known Limitations)

검증 과정에서 확인된 분석기의 한계와 영향 범위.

### 6.1 Enum 후보 미인식 (Bug 11)

**증상**: `enum X implements <JDBC interface>` 같은 enum 구현체가 entry-class 후보에서 빠짐.

**예시**: MySQL의 `com.mysql.cj.MysqlType` enum이 `java.sql.SQLType`을 구현하지만 인식 안 됨.

**영향**: 5드라이버 × 896 메서드 = 4,480 분류 중 **3건** (MySQL의 SQLType getName/getVendor/getVendorTypeNumber). 0.07%. (2026-05-21 검증 당시 스펙 896 메서드 기준; 현행 spec-1은 889)

**우회**: 해당 메서드를 NOT_FOUND로 보고. 실제 보고 시 별도 주석.

### 6.2 Helper 호출 + 리터럴 return 패턴 (Bug 10): spec-4에서 해결

helper를 호출하고 `return null;`을 붙인 메서드가 spec-3까지는 PARTIAL로 나왔다. spec-4부터 stub으로 분류한다(§ 4.6).

### 6.3 RowSet 계열 제외

§ 1.4 참조. 의도된 제외이며 알려진 한계로 명시.

### 6.4 SQLInput / SQLOutput SPI

`SQLInput`/`SQLOutput`은 user-defined type 처리용 SPI 인터페이스. 대부분 드라이버가 구현하지 않음 (5드라이버 모두 부분 또는 0). 우리 spec에 포함되어 있고, NOT_FOUND가 정상.

### 6.5 동시성/Thread 안전성

이 도구는 **정적 분석**만 수행. 메서드의 thread safety, 트랜잭션 동작, 실제 DB 연결 검증은 범위 밖.

### 6.6 영향 정량 종합

| 한계 | 영향 (4,480 분류 중) | 비중 |
|---|---|---|
| Enum 미인식 | 3 | 0.07% |
| Helper + literal return 패턴 (spec-4에서 해결) | ~40 | 0.9% |
| 기타 분류 모호 케이스 | ~20 | 0.45% |
| **합계 (보수적)** | **~63** | **~1.4%** |

→ 당시(2026-05) 분류 정의 기준으로 분석기 정확도 약 98.6%. 분류 정의 자체가 실제와 맞는지는 2026-12-22 감사에서 다시 쟀다(§ 6.7, § 9).

### 6.7 감사에서 남는 오판 유형 (spec-4)

2026-12-22 감사(CUBRID ab164c88, § 9)에서 spec-4 규칙으로도 실제와 다르게 나오는 27개의 유형이다. 규칙으로 막아도 효과가 작아 알려진 한계로 둔다.

| 유형 | 도구 판정 | 감사 판정 | 개수와 예 |
|---|---|---|---|
| 핵심 인자를 버리는 오버로드 | 구현 | 미구현 | 6개: 생성 키 `executeUpdate(String,int[])` 등. `unusedParams`가 모두 표시한다 |
| 쓰기 전용 필드 | 구현 | 미구현 | 4개: DataSource 계열 setLoginTimeout (저장하지만 아무도 읽지 않음) |
| 빈 결과 반환, 출력만 함 | 구현 | 미구현 | 2개: getVersionColumns, XAResource.forget |
| 규격이 허용하는 최소 동작 | 구현 | 미구현 (엄격 기준) | 7개: getClientInfo(), getPropertyInfo 등 |
| 개념이 없는 DB의 완전한 최소 동작 | 스텁 | 구현 | 8개: getCatalog, setCatalog, getCatalogSeparator 등 |

---

## 7. 결과의 의미 — 무엇을 보고 무엇을 보지 않는가

### 보는 것 ✓
- spec method가 source에 **존재하는지** (NOT_FOUND 여부)
- 존재한다면 **의미 있는 로직이 있는지** (stub vs implementation)
- 8단계로 **세부 분류** (FULLY/CONSTANT/DELEGATES/PARTIAL/UNSUPPORTED/SQL_EXCEPTION/DEFAULT)

### 보지 않는 것 ✗
- **메서드가 정확히 동작하는지** (정확성, 버그 유무)
- **고정 답이 맞는지** (예: supportsStoredProcedures() → false가 사실인지)
- **대표 클래스가 아닌 구현 클래스** (예: CUBRID의 메타데이터 ResultSet인 CUBRIDResultSetWithoutQuery, LB 계열 클래스)
- **인자를 버리는 구현**: `unusedParams`로 표시만 하고 상태는 바꾸지 않음
- **성능, 메모리, thread safety**
- **트랜잭션 의미론, isolation level 정합성**
- **SQL spec 호환성** (driver가 보낸 SQL이 정확한가)
- **에러 메시지 품질**

이 도구의 측정값은 "JDBC API 구현 완성도의 정량 지표" 한 가지로 해석해야 합니다. 절대적 품질 척도가 아닙니다.

---

## 8. Decision Flow 한 페이지 요약

```
┌─────────────────────────────────────────────────────────────┐
│ Input: JDBC driver source (package-root paths)              │
└─────────────────────┬───────────────────────────────────────┘
                      ▼
┌─────────────────────────────────────────────────────────────┐
│ 1. SPEC LOAD                                                │
│   - JDK 26 기반 34개 인터페이스, 889개 메서드               │
│   - RowSet 제외                                             │
└─────────────────────┬───────────────────────────────────────┘
                      ▼
┌─────────────────────────────────────────────────────────────┐
│ 2. PROFILE RESOLVE                                          │
│   --profile <name> > auto-detect                            │
│   → entry class 매핑 + stub helper 목록 확정                │
└─────────────────────┬───────────────────────────────────────┘
                      ▼
┌─────────────────────────────────────────────────────────────┐
│ 3. ENTRY CLASS 자동 탐색 (인터페이스별)                     │
│   concrete > top-level > clean > direct > primary > leaf    │
│   > most-methods 순으로 1개 선정                            │
└─────────────────────┬───────────────────────────────────────┘
                      ▼
┌─────────────────────────────────────────────────────────────┐
│ 4. 메서드 매칭 (spec method × 단계 3 entry class)           │
│   이름 정확 + 파라미터 type 정규화 매칭                     │
│   extends chain walking                                     │
│   매칭 실패 → jdkDefault 선언 분류, 없으면 NOT_FOUND        │
└─────────────────────┬───────────────────────────────────────┘
                      ▼
┌─────────────────────────────────────────────────────────────┐
│ 5. BODY 분류 (8단계)                                        │
│   body 분석으로 FULLY/CONSTANT/DELEGATES/PARTIAL/UNSUP/     │
│   SQL_EXC/DEFAULT 중 하나로 판정 (§ 4.2 결정 트리)          │
└─────────────────────┬───────────────────────────────────────┘
                      ▼
┌─────────────────────────────────────────────────────────────┐
│ Output: AnalysisReport                                      │
│   - 인터페이스별 + 버전별 + 전체 coverage                   │
│   - 메서드별 8단계 분류 + level/jdkDefault/unusedParams     │
│   - console / json / (dashboard — 별도 커맨드)              │
└─────────────────────────────────────────────────────────────┘
```

---

## 9. 신뢰성 근거 (검증 결과 요약)

| 검증 단계 | 측정 | 결과 |
|---|---|---|
| Layer 1 — Spec 완전성 | JDK 26 reflection ground truth vs 우리 spec | **100% 일치** (34/34, 889/889) |
| Layer 2 — Source Matching | 5드라이버 658 NOT_FOUND를 grep으로 cross-check | False NOT_FOUND **3 / 658 (0.46%)** |
| Layer 3: Classification (2026-05) | 독립 분류기와 4,480쌍 비교 | 동의율 **87.1%**, 진짜 오류 ~40건 |
| 감사 (2026-12-22) | CUBRID ab164c88의 889개 전수: 리플렉션, LLM 에이전트 5개의 블라인드 검토, 직접 판정 | 메서드 찾기 889/889 일치. MAIN 구현 여부 일치 spec-2 81.9%, spec-3 96.8%, spec-4 **97.1%** |
| 드라이버 간 확인 (2026-12-30) | 5개 드라이버의 구현 판정 전체를 독립 스크립트 두 개로 확인: 호출을 따라가 정상으로 돌아올 길이 있는지, 로그·검사·잠금을 걷어 내고 남는 일이 있는지 | 스텁인데 구현으로 센 메서드 spec-3 45개, spec-4 **0개** |

Layer 3과 예전에 적던 종합 정확도(~98.6%)는 그때의 분류 정의와 얼마나 일치하는지를 잰 수치였다. 2026-12-22 감사는 분류 정의가 실제 구현 여부와 맞는지를 쟀고, 그 결과로 spec-3 규칙을 정했다. 감사 자료와 재현 방법: [docs/audit/](audit/README.md).

검증 스크립트 (검증 스크립트는 리포 외부 아카이브에 보관):
- verification/scripts/JdbcSpecReflection.java — JDK 26 ground truth 생성
- verification/scripts/L1_compare_reflection.py
- verification/scripts/L2_source_matching.py
- verification/scripts/L3_independent_classifier.py
- verification/scripts/L3_compare.py

상세 결과: verification/REPORT.html / REPORT.pdf (리포 외부 아카이브에 보관)

---

## 10. 변경 이력 (분석 룰의 진화 — 누적 발견 버그)

| Bug# | 영역 | 수정 내용 |
|---|---|---|
| 1 | classifyThrow | `*SQLException` suffix regex로 PSQLException/SQLServerException 등 인식 |
| 2 | Resolver | inner class도 후보에 포함 (top-level 우선) — MariaDB XAResource 복구 |
| 3 | Resolver | leaf subclass 우선 — SQLServerConnection43 복구 |
| 4 | analyzeMethodBody | throw-only multi-statement body는 PARTIAL 아닌 stub로 분류 |
| 5 | Resolver | clean-name이 direct-implementor보다 우선 — MySQL StatementWrapper 회피 |
| 6 | Resolver | primary interface match — SQLServerCallableStatement가 Statement로 오선택 방지 |
| 7 | JSON 직렬화 | `THROWS_SQLEXCEPTION` → `THROWS_SQL_EXCEPTION` 키 일관성 |
| 8 | analyzeMethodBody | `validation_call(); return literal-default;` → RETURNS_DEFAULT |
| 9 | isLiteralExpression | `return true`/`return 100`/`return "CUBRID"` 등 모든 리터럴을 default로 인정 |
| 10 | (해결됨, 16번) | helper-call + literal return 패턴이 PARTIAL로 분류됨 |
| 11 | (알려진 한계) | enum 후보 미인식 (MysqlType) |
| 12 | analyzeMethodBody | spec-3: `fixedAnswer` 메서드의 상수 답 → CONSTANT_ANSWER (§ 4.8). Bug 9는 그 밖의 메서드에만 적용 |
| 13 | detect | spec-3: 재정의하지 않은 JDK 기본 메서드를 JDK 선언으로 분류하고 `jdkDefault: true` 기록 (§ 4.9) |
| 14 | 출력 | spec-3: 메서드마다 `level`, `jdkDefault`, `unusedParams` 기록 (§ 4.10) |
| 15 | Profile | spec-3: 5개 프로파일 Wrapper 핀, CUBRID는 구현하는 인터페이스 20개 전부 핀 (§ 5.4) |
| 16 | analyzeMethodBody | spec-4: 같은 스텁을 드라이버마다 다르게 세던 네 경우를 맞춤. 로그만 남기는 `if`(§ 4.4), 예외 helper 뒤의 return(§ 4.6), 잠금으로 감싼 본문(§ 4.11), 문장 3개 제한 폐지(§ 4.2) |
| 17 | Profile | spec-4: MSSQL stubHelper 2개 추가 (§ 5.4) |

---

*이 문서는 단일 참조 출처입니다. 분석기 동작에 의문이 생기면 이 문서의 룰과 검증 결과를 우선 확인하세요. 코드와 이 문서 사이에 불일치가 발견되면 [`docs/ANALYSIS_RULES.md`](./ANALYSIS_RULES.md)를 갱신해주세요.*
