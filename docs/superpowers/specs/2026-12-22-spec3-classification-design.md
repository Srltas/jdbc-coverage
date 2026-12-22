# spec-3 분류 개편 설계

- **작성일**: 2026-12-22
- **상태**: 구현 완료 (`spec-3` 브랜치, 구현 계획 `docs/superpowers/plans/2026-12-22-spec3-classification.md`)
- **요청**: CUBRID JDBC 4.2 추적 도구(jdbc-verification/docs/jdbc42, 이하 추적 도구)를 맡은 root 세션. 추적 도구는 이 도구의 gh-pages 결과(`latest/cubrid-jdbc.json`)를 읽어 항목별 진행을 보여 주려고 한다.
- **근거 자료**: `docs/audit/`. CUBRID ab164c88의 889개 메서드를 전수 감사한 결과다.
- **이전 설계**: `docs/superpowers/specs/2026-07-05-jdbc-checker-simplification-design.md`

## 1. 배경

root가 2026-12-17 결과에서 문제 세 가지를 찾았다.

1. **리터럴 반환을 모두 스텁(RETURNS_DEFAULT)으로 센다.**
   - DatabaseMetaData는 JDBC 4.2까지 176개 중 112개가 스텁으로 나온다.
   - getDatabaseProductName()처럼 상수가 곧 답인 메서드와, 자리만 채운 값을 구분하지 못한다.
   - 판정이 문법에 기댄다. 같은 값이라도 상수 이름으로 돌려주면 구현으로 센다.
2. **인터페이스 기본 메서드를 재정의하지 않으면 NOT_FOUND가 된다.** JDK 8 기본 동작으로 규격상 충분한 경우(supportsRefCursors → false)와, 예외를 던지는 경우(getLargeUpdateCount → UnsupportedOperationException)를 나눠야 한다.
3. **cubrid 프로필에 Wrapper 핀이 없다.** 그래서 cubrid.jdbc.lb.LoadBalanceConnection이 뽑힌다.

2026-12-22 감사(`docs/audit/README.md`)로 크기를 쟀다.

- 현재 규칙(spec-2)으로 CUBRID MAIN 메서드의 구현 여부가 실제와 맞는 비율은 81.9%다.
- spec-2가 RETURNS_DEFAULT로 센 130개 중 감사에서도 미구현으로 본 것은 13개(10%)뿐이다.
- 메서드를 찾았는지의 판정(NOT_FOUND 여부)은 컴파일 결과와 889개 모두 일치했다. 따라서 문제는 판정 규칙에 있다.

분류 규칙을 바꾸면 SPEC_VERSION을 올린다는 이 저장소의 규칙을 따른다.

## 2. 목표와 범위

목표:

- **G1. 고정 답**: 고정 답 메서드는 리터럴, 상수 이름, 상수식 중 무엇으로 답하든 구현으로 센다.
- **G2. JDK 기본 메서드**: 재정의하지 않은 JDK 기본 메서드는 JDK 본문으로 판정한다.
- **G3. 측정 클래스 고정**: Wrapper를 비롯해 CUBRID의 측정 클래스를 핀으로 고정한다.
- **G4. 지표 정의**: 지표가 무엇을 세는지 문서에 정확히 적고, 구현으로 세지만 인자를 버리는 메서드는 따로 표시한다.
- **G5. 소비자 안정성**: 추적 도구 같은 소비자가 상태 키 목록에 묶이지 않고 메서드별 진행을 읽을 수 있게 한다.
- **G6. 경계 표시**: spec이 바뀐 지점을 대시보드에서 진척과 구분해 보여 준다.

범위 밖(14장에 후속 과제로 정리):

- 고정 답이 맞는지 검증하는 일. 예를 들어 supportsStoredProcedures → false가 틀렸는지는 보지 않는다.
- 인터페이스 하나에 여러 클래스를 재는 일. CUBRIDResultSetWithoutQuery, LB 계열 클래스가 여기에 해당한다.
- CUBRID 밖 드라이버의 Wrapper 외 핀 보강, 리졸버 휴리스틱 제거.
- 감사에서 남는 오판 29개를 막는 규칙. 쓰기 전용 필드, 빈 컬렉션 반환 등이 여기에 해당한다.

## 3. 결정 요약

| 항목 | 결정 |
|---|---|
| 고정 답 경계 | (A) DatabaseMetaData의 boolean, int, long, String, RowIdLifetime 반환 메서드에서 상태를 묻는 6개를 빼고, Driver의 3개를 더한다. null만 스텁이다. |
| 상태 표현 | 새 상태 CONSTANT_ANSWER를 두고 구현으로 센다. |
| JDK 기본 메서드 | 스펙 YAML에 JDK 기본 선언을 넣고, 같은 규칙으로 분류한 뒤 `jdkDefault: true`로 표시한다. |
| 신뢰도 보강 | (1) 지표 정의와 한계를 문서에 적는다. (2) `unusedParams`를 표시하되 상태는 바꾸지 않는다. |
| JSON | 메서드마다 `level`, `jdkDefault`, `unusedParams`를 항상 기록한다. |
| 핀 | 5개 프로필의 Wrapper를 각자의 Connection 핀 클래스로 고정한다. CUBRID는 자동 선택되던 10개를 모두 고정한다. |
| 버전 | SPEC_VERSION을 spec-3으로, TOOL_VERSION을 2.1.0으로 올린다. |
| 대시보드 | spec 경계에서 선을 끊고, 점선 세로선과 라벨을 그린다. 그래프 아래에 지표 정의를 한 줄 둔다. |
| 감사 자료 | `docs/audit/`에 TSV, README, compare.py를 둔다. 구현 검증 기준으로 쓴다. |
| 브랜치 | `spec-3` 브랜치에 커밋한다. push는 사용자가 한다. |

## 4. 분류 규칙

### 4.1 상태 (8단계)

| 상태 | level | 변화 점수 | 뜻 |
|---|---|---:|---|
| NOT_FOUND | NOT_FOUND | 0 | 구현 클래스나 메서드가 없음 |
| THROWS_UNSUPPORTED | STUB | 1 | 미지원 예외 |
| THROWS_SQL_EXCEPTION | STUB | 1 | 미지원을 뜻하는 SQLException 계열 |
| RETURNS_DEFAULT | STUB | 1 | 기본값 반환 또는 아무것도 하지 않음 |
| DELEGATES | IMPLEMENTED | 2 | 다른 메서드로 위임 |
| PARTIAL | IMPLEMENTED | 3 | 일부 경로만 미지원 |
| **CONSTANT_ANSWER** (신규) | IMPLEMENTED | 3 | 고정 답 메서드가 상수로 답함 |
| FULLY_IMPLEMENTED | IMPLEMENTED | 4 | 그 밖의 구현 |

- 변화 점수는 DiffEngine이 개선과 퇴보를 가르는 데만 쓴다. CONSTANT_ANSWER를 FULLY_IMPLEMENTED보다 낮게 둔 이유가 있다. 고정 답 메서드가 나중에 서버 상태로 계산하는 답으로 바뀌면 "개선"으로 보이게 하려는 것이다.
- 표시 이름은 "Constant Answer"다. 기존 상태와 같은 방식으로 `fromKey`, `isImplemented`, `toLevel1`에 넣는다.

### 4.2 고정 답 메서드

**대상**: 스펙 YAML에서 `fixedAnswer: true`가 붙은 147개다. 경계 (A)를 적용해 한 번 생성하고, spec-3의 일부로 YAML에 고정한다.

- DatabaseMetaData 144개(≤4.2는 143개): 반환형이 boolean, int, long, String, RowIdLifetime인 메서드다. 단, 연결이나 서버 상태를 묻는 6개(getURL, getUserName, getDatabaseProductVersion, getDatabaseMajorVersion, getDatabaseMinorVersion, isReadOnly)는 뺀다. `supportsConvert(int,int)`처럼 인자를 받는 메서드도 포함한다.
- Driver 3개: getMajorVersion, getMinorVersion, jdbcCompliant

**판정**: `fixedAnswer` 메서드의 본문이 아래 모양이면 CONSTANT_ANSWER다. 이 판정은 기존 규칙보다 먼저 적용한다.

```
(검증·로깅 호출)*  return <고정 값>;
```

- **검증·로깅 호출**: ANALYSIS_RULES §4.4의 정의를 그대로 쓴다. 이름이 check, assert, verify, log, trace, debug, warn으로 시작하거나, info, fine, finer, finest, entering, exiting, severe인 호출이다. 이 규칙에는 문장 수 상한을 두지 않는다.
- **고정 값**: 아래 셋 중 하나다.
  - null이 아닌 리터럴
  - static 필드 참조
    - 맨 이름: 대문자 상수 이름(`[A-Z][A-Z0-9_]*`)이거나, 진입 클래스와 그 상위 클래스(파싱한 소스에 있는 것)에 선언된 static 필드
    - `this.X`: X가 위와 같은 static 필드인 경우
    - `Type.X`, `pkg.Type.X`: 형식 이름으로 한정한 필드. 한정자 텍스트가 `([a-z]\w*\.)*[A-Z]\w*`와 맞으면 형식 이름으로 본다. 예: `Connection`, `java.sql.Connection`, `CUBRIDDriver`
  - 위 둘로만 된 식: 괄호, 단항, 형 변환, 이항(문자열 연결 포함)
- **고정 값이 아닌 것**: 메서드 호출, 인스턴스 필드, 조건식(`?:`), 객체 생성, null.
  - `return null`은 지금처럼 RETURNS_DEFAULT다.
  - 그 밖의 모양은 기존 규칙을 따른다. 예를 들어 `checkIsOpen(); return con.isSchemaSupported();`와, 서버 버전에 따라 값을 고르는 조건식은 FULLY_IMPLEMENTED다. 검증 호출 없이 `return con.isSchemaSupported();` 한 문장이면 DELEGATES다.
- **`fixedAnswer`가 아닌 메서드는 규칙이 바뀌지 않는다.** 리터럴 반환은 RETURNS_DEFAULT, 상수 이름 반환은 FULLY_IMPLEMENTED 그대로다. 2026-12-18에 다른 4개 드라이버에서 상수 이름을 돌려주는 비고정 메서드 15개를 조사했는데, 모두 정상 구현이었다(getHoldability, getParentLogger 등).

CUBRID 예:

| 본문 | spec-2 | spec-3 |
|---|---|---|
| `checkIsOpen(); return "CUBRID";` (getDatabaseProductName) | RETURNS_DEFAULT | CONSTANT_ANSWER |
| `checkIsOpen(); return CUBRIDDriver.version_string;` (getDriverVersion) | FULLY_IMPLEMENTED | CONSTANT_ANSWER |
| `checkIsOpen(); return (SQL_MAX_CHAR_LITERAL_LEN / 8);` (getMaxBinaryLiteralLength) | FULLY_IMPLEMENTED | CONSTANT_ANSWER |
| `checkIsOpen(); return null;` (getCatalogSeparator) | RETURNS_DEFAULT | RETURNS_DEFAULT |
| `checkIsOpen(); return con.isSchemaSupported();` (supportsSchemasInDataManipulation) | FULLY_IMPLEMENTED | FULLY_IMPLEMENTED |

### 4.3 JDK 기본 메서드

**스펙 데이터**: JDK가 기본 구현을 둔 메서드 50개에 `jdkDefault`를 붙인다.

- 값은 JDK 26 소스의 메서드 선언 전체다. 시그니처와 본문을 넣고, Javadoc과 애너테이션은 뺀다.
- 본문만이 아니라 선언 전체를 넣는 이유는 인자 이름이 있어야 `unusedParams`를 계산할 수 있어서다.
- 50개 중 JDBC 4.2 이하의 27개는 JDK 8 본문과 글자까지 같음을 확인했다.

**판정**:

- 진입 클래스가 있고, 그 클래스와 상위 클래스 어디에도 메서드가 없고, 스펙에 `jdkDefault`가 있는 경우다.
- 이때는 JDK 선언을 파싱해 드라이버 본문과 똑같은 규칙(4.2의 고정 답 규칙 포함)으로 분류하고, 결과에 `jdkDefault: true`를 기록한다.
- 진입 클래스가 없으면 지금처럼 NOT_FOUND다. 예를 들어 CUBRID는 SQLInput을 구현하지 않는다.
- 드라이버가 재정의했으면 드라이버 본문으로 판정하고 `jdkDefault: false`다.

CUBRID(ab164c88)에서 NOT_FOUND이던 32개는 이렇게 바뀐다.

| 메서드 | JDK 본문 | spec-3 |
|---|---|---|
| Statement: getLargeUpdateCount, setLargeMaxRows, executeLargeBatch, executeLargeUpdate(String); PreparedStatement.executeLargeUpdate() | UnsupportedOperationException | THROWS_UNSUPPORTED |
| Statement.executeLargeUpdate(String,int), (String,int[]), (String,String[]) | SQLFeatureNotSupportedException | THROWS_UNSUPPORTED |
| Statement.getLargeMaxRows | `return 0;` (fixedAnswer 아님) | RETURNS_DEFAULT |
| DatabaseMetaData: getMaxLogicalLobSize, supportsRefCursors, supportsSharding | `return 0;`, `return false;` | CONSTANT_ANSWER |
| Connection: setShardingKey 2개, setShardingKeyIfValid 2개; DataSource 계열 빌더 4개 | SQLFeatureNotSupportedException | THROWS_UNSUPPORTED |
| Connection: beginRequest, endRequest | 빈 본문 | RETURNS_DEFAULT |
| Statement 4.3: enquoteLiteral, enquoteIdentifier, isSimpleIdentifier, enquoteNCharLiteral | 위임 | DELEGATES |
| Connection 4.5: enquoteLiteral, isSimpleIdentifier, enquoteNCharLiteral | 위임 | DELEGATES |
| Connection 4.5: enquoteIdentifier | 두 문장 | FULLY_IMPLEMENTED |
| Blob.close, Clob.close (4.5) | `free();` | FULLY_IMPLEMENTED |

JDBC 4.2 이하에서는 11개가 바뀐다. 예외를 던지는 8개, getLargeMaxRows, 그리고 supportsRefCursors와 getMaxLogicalLobSize다.

### 4.4 unusedParams

- **정의**: 분석한 본문(드라이버 본문 또는 JDK 선언)이 이름으로 한 번도 참조하지 않는 인자의 이름 목록이다. 람다나 익명 클래스 안에서 참조한 것도 참조로 친다.
- **계산 대상**: FULLY_IMPLEMENTED, DELEGATES, PARTIAL만 계산하고, 그 밖의 상태는 빈 목록이다. 예외를 던지는 스텁이 인자를 안 쓰는 것은 당연하므로 뺀다.
- 상태에는 영향을 주지 않는다. 사람과 소비자가 볼 표시일 뿐이다.
- **감사 결과**: CUBRID에서는 36개에 붙는다. JDK 기본 선언으로 판정하는 메서드는 인자를 모두 쓰므로 더해지는 것이 없다.
  - 20개는 감사에서 결함으로 본 메서드다: NAME_ONLY 6개(생성 키 오버로드 전부), REAL_DEFECT 14개(스키마 인자, scale, prepareCall의 type과 concurrency).
  - 5개는 감사에서 미구현으로 본 메서드다: PLACEHOLDER 2개, SPEC_MINIMAL 3개.
  - 11개는 무시하는 게 정당한 경우다: 카탈로그 인자, UDT가 없는 DB의 getUDTs 계열 등.
  - REAL_DEFECT 25개 중 나머지 11개는 인자를 어딘가에서 참조하므로 이 표시로 잡히지 않는다.

## 5. 출력 형식 (JSON)

`interfaces[].methods[]`의 각 항목에 필드 세 개를 추가한다. 기존 필드와 그 의미는 바뀌지 않는다.

| 필드 | 값 | 뜻 |
|---|---|---|
| `level` | `IMPLEMENTED`, `STUB`, `NOT_FOUND` | 상태에서 계산한다. 상태 키가 늘어도 소비자는 이 값만 읽으면 된다. |
| `jdkDefault` | `true` / `false` | JDK 기본 선언으로 판정했는지 |
| `unusedParams` | 문자열 목록 | 4.4의 정의를 따른다. |

- 세 필드는 값이 `false`나 `[]`여도 항상 기록한다.
- YAML 전용 속성(`fixedAnswer`, `jdkDefault` 선언 텍스트)은 분류에만 쓰고 `specMethod`로 내보내지 않는다.
- `statusDistribution`에 "Constant Answer" 항목이 생긴다.
- 리포트 수준 필드는 버전 값(7장)만 바뀐다.

예: CUBRID `Statement.executeUpdate(String,int[])`

```json
{
  "specMethod": { "matchKey": "executeUpdate(String,int[])", ... },
  "status": "FULLY_IMPLEMENTED",
  "level": "IMPLEMENTED",
  "jdkDefault": false,
  "unusedParams": ["columnIndexes"],
  "implementingClass": "cubrid.jdbc.driver.CUBRIDStatement",
  "sourceLocation": null
}
```

## 6. 프로필 핀

5개 프로필 모두 `java.sql.Wrapper`를 각자의 Connection 핀 클래스로 고정한다.

| 프로필 | 지금 자동으로 뽑히는 클래스 | 핀 |
|---|---|---|
| cubrid | cubrid.jdbc.lb.LoadBalanceConnection | cubrid.jdbc.driver.CUBRIDConnection |
| pgjdbc | org.postgresql.jdbc.PgResultSet | org.postgresql.jdbc.PgConnection |
| mysql | com.mysql.cj.jdbc.result.ResultSetMetaData | com.mysql.cj.jdbc.ConnectionImpl |
| mariadb | org.mariadb.jdbc.DatabaseMetaData | org.mariadb.jdbc.Connection |
| mssql | com.microsoft.sqlserver.jdbc.SQLServerResultSet | com.microsoft.sqlserver.jdbc.SQLServerConnection43 |

- 5개 드라이버 모두 구현 수가 바뀌지 않음을 측정으로 확인했다(CUBRID는 ab164c88, 나머지 4개는 2026-12-17 커밋).
- 상태 세부까지 바뀌는 것은 pgjdbc의 isWrapperFor 하나다(DELEGATES에서 FULLY_IMPLEMENTED로).

CUBRID는 핀 없이 자동으로 고르던 나머지 9개도 지금 뽑히는 클래스로 고정한다. 모두 `cubrid.jdbc.driver` 패키지다.

| 인터페이스 | 핀 |
|---|---|
| javax.sql.CommonDataSource | CUBRIDDataSource |
| javax.sql.DataSource | CUBRIDDataSource |
| javax.sql.ConnectionPoolDataSource | CUBRIDConnectionPoolDataSource |
| javax.sql.XADataSource | CUBRIDXADataSource |
| javax.sql.PooledConnection | CUBRIDPooledConnection |
| javax.sql.XAConnection | CUBRIDXAConnection |
| java.sql.Savepoint | CUBRIDSavepoint |
| javax.transaction.xa.XAResource | CUBRIDXAResource |
| javax.transaction.xa.Xid | CUBRIDXid |

- 이렇게 하면 추적 도구가 읽는 CUBRID 결과의 측정 클래스가 소스 변화와 상관없이 고정된다.
- 대가도 있다. 핀한 클래스가 소스에서 사라지면 분석이 일부러 실패하므로(`JdbcInterfaceResolver`가 IllegalStateException을 던진다), CUBRID를 리팩터링할 때 프로필도 함께 고쳐야 한다.
- javax.sql과 javax.transaction.xa 인터페이스 핀은 지금까지 쓴 적이 없다. 구현할 때 리졸버가 이 키를 받아들이는지 테스트로 확인한다.

## 7. 버전, 히스토리, 대시보드

**버전**

- `JdbcSpecLoader.SPEC_VERSION`을 `spec-2`에서 `spec-3`으로 올린다.
  - KDoc에 있던 "YAML 집합, 범위, 그룹이 바뀔 때만 올린다"는 문장도 고친다. 분류 규칙이 바뀔 때도 올린다는 이 저장소의 규칙을 함께 적는다.
- `TOOL_VERSION`을 `2.0.0`에서 `2.1.0`으로 올린다. 상태 키와 필드를 추가만 하고, 기존 필드는 그대로이기 때문이다.

**히스토리**: 지금 동작을 그대로 쓴다.

- spec-3 첫 실행에서는 `specChanged: true`를 기록하고, 메서드별 변화(changes)는 기록하지 않는다.
- `history/*.jsonl`의 형식은 바뀌지 않는다.

**대시보드**

- 그래프 데이터의 각 점에 spec 버전을 넣는다(`{date, percent, spec}`).
- 경계는 이웃한 두 점의 spec 버전을 비교해 찾는다. `specChanged` 플래그는 쓰지 않는다. 실제 히스토리에서 spec-2 첫 행(2026-07-06)은 `specChanged: false`로 기록돼 있다.
- 드라이버마다 spec 구간별로 선을 따로 그린다. 그래서 spec 경계에서 선이 끊긴다.
  - 점이 하나뿐인 구간은 작은 점으로 그린다. 히스토리의 spec-1 구간은 2026-07-05 하루뿐이다.
- 새 spec의 첫 날짜에 점선 세로선을 긋고, 위쪽에 spec 이름 라벨을 붙인다.
  - 2026-07-06의 spec-1에서 spec-2로 넘어간 경계에도 같은 표시가 생긴다.
  - 세로선과 라벨은 기존 축 색(`--text-2`)을 쓴다. 마우스를 올리면 나오는 십자선도 같은 색의 점선(`3,3`)이므로, 경계선은 점선 간격을 달리해 구분한다. 구현할 때 dataviz 기준으로 점검한다.
- 변경 당일의 "Spec version changed" 메모는 그대로 둔다.
- Today 표의 "vs prev"는 직전 실행의 spec이 다르면 `-`로 표시한다. spec 경계를 넘는 차이는 진척이 아니기 때문이다.
- 그래프 아래에 지표 정의를 영어로 한 줄 둔다. ANALYSIS_RULES.md(GitHub `main`)로 가는 링크를 단다.
  - 예: "Coverage counts spec methods whose body in the measured driver class is not a recognized stub. It does not check correctness."

## 8. 문서

**README**

- 상태 표를 7단계에서 8단계로 늘리고, spec-2 표기를 spec-3으로 바꾼다.
- 새 JSON 필드 세 개를 설명한다.
- "이 수치가 뜻하는 것" 절을 새로 둔다.
  - 인터페이스마다 대표 클래스 하나의 본문 모양을 보는 지표이고, 정확성은 보지 않는다.
  - 감사 결과: CUBRID MAIN 메서드별 일치 96.8%, 감사 구현율 69.5%.
  - 같은 spec 안에서 한 드라이버의 추이는 믿을 만하다. 절대값과 드라이버 간 비교는 참고치다.
  - 메서드별 status는 보조 신호다. 완료 판정은 이슈, PR, 테스트로 한다.

**ANALYSIS_RULES.md**

- §4: 제목과 표를 8단계로 바꾼다. 의사결정 흐름에 고정 답과 JDK 기본 분기를 넣는다. 새 절 세 개(고정 답 메서드, JDK 기본 메서드, unusedParams)를 추가한다. §4.5의 리터럴 정의 옆에는 고정 답 메서드에서 달라지는 점을 적는다.
- §5.4: 핀 표를 갱신한다.
- §6: 감사에서 남는 오판 유형을 알려진 한계로 추가한다.
  - 쓰기 전용 필드
  - 빈 컬렉션 반환
  - 규격이 허용하는 최소 동작
  - 핵심 인자를 버리는 오버로드
  - 개념이 없는 DB의 완전한 최소 동작
- §7: "보지 않는 것"에 항목 셋을 추가한다.
  - 고정 답이 맞는지
  - 대표 클래스가 아닌 구현 클래스
  - 인자를 버리는 구현(표시만 함)
- §9: 근거가 없어진 "종합 정확도 ~98.6%"를 감사 수치로 바꾼다.
  - Layer 1, 2는 그대로 둔다.
  - Layer 3과 "종합 정확도"는 이번 감사 이전의 분류 정의로 잰 수치라고 밝힌다.
- §10: spec-3 변경 이력을 적는다.

## 9. 검증 기준

- **단위 테스트**: 13장의 테스트를 추가한다. 기존 테스트는 모두 통과해야 한다.
- **감사 대조** (`docs/audit/README.md`의 "검증에 쓰는 법"):
  - CUBRID ab164c88을 분석해 `compare.py`로 대조한다.
  - 정확 비교가 889/889로 맞고, MAIN 엄격 기준 일치율이 96.8%여야 한다.
  - 차이가 나면 구현 오류인지 예상 오류인지 가려서 고친다.
- **5개 드라이버 실행**: CUBRID는 ab164c88, 나머지 4개는 2026-12-17 커밋으로 돌려 10장의 예상치와 비교한다.
  - 예상치는 근사치이므로, 차이가 1%p를 넘으면 원인을 확인한다.
  - Wrapper 핀으로 구현 수가 바뀌지 않는지도 함께 본다.
- **대시보드**: 히스토리 사본에 spec-3 점을 더해 렌더링한다. 선이 끊기고 세로선과 라벨이 그려지는지 확인한다.

## 10. 예상 수치

| 드라이버 (분석 커밋) | MAIN spec-2 | MAIN spec-3 | ≤4.2 spec-2 | ≤4.2 spec-3 |
|---|---:|---:|---:|---:|
| CUBRID (ab164c88) | 55.8% | 70.7% | 58.6% | 72.9% |
| PostgreSQL (12-17) | 57.4% | 73.4% | 60.3% | 75.5% |
| MySQL (12-17) | 75.9% | 89.0% | 78.7% | 92.0% |
| MariaDB (12-17) | 74.6% | 89.6% | 77.8% | 92.5% |
| MSSQL (12-17) | 77.1% | 92.6% | 80.2% | 95.1% |

- 모든 드라이버가 13~16%p 오르고, 순위는 그대로다.
- CUBRID DatabaseMetaData의 ≤4.2 구현은 57/176(32.4%)에서 167/176(94.9%)으로 바뀐다.
- CUBRID 수치는 감사 TSV의 `spec3_expected` 열과 같다. 다른 드라이버 수치는 scratch 추정치이고, 감사하지 않았다.

## 11. 소비자 안내 (추적 도구)

- **구현 여부**: `level`로 읽는다. 상태 키 목록을 코드에 넣지 않는다.
- **CONSTANT_ANSWER**: 고정 답 메서드가 상수로 답했다는 뜻이고, 구현으로 센다. 답이 맞는지는 보지 않는다. 그래서 DatabaseMetaData 답의 정확성(31번 항목)과 getJDBCMajorVersion(64번)은 이 상태로 판단할 수 없다.
- **jdkDefault: true**: 드라이버가 JDK 기본 구현에 기대고 있다는 뜻이다. Large API(47번 항목)의 미구현이 THROWS_UNSUPPORTED로 보인다.
- **unusedParams**: 생성 키 int[]/String[] 오버로드(29번 항목)에 `columnIndexes`, `columnNames` 등이 붙는다. 구현으로 나오지만 인자를 버린다는 표시다.
- **24번 항목**: getClientInfo(String) → null은 RETURNS_DEFAULT로 남는다. 규격이 허용하는 답이라서(감사 라벨 SPEC_MINIMAL), 항목에 주석으로 다룬다.
- **spec-3 첫날**: 모든 값이 한 번에 오르고, 그날은 메서드별 변화가 기록되지 않는다.
- **판정의 성격**: 메서드별 status는 보조 신호다. 완료 판정은 지금처럼 Jira, PR, TC로 한다.
- **드라이버 쪽 발견**: 감사하다가 드러난 드라이버 자체의 문제(결함 25개, 모순되는 고정 답, 버그 후보)는 `docs/audit/README.md`에 있다.

## 12. 구현 위치

| 영역 | 파일 | 변경 |
|---|---|---|
| 상태 | `model/ImplementationStatus.kt` | ConstantAnswer 추가, isImplemented, score, toLevel1, fromKey 반영 |
| 스펙 | `jdbc-spec/*.yaml`, `spec/JdbcSpecLoader.kt` | fixedAnswer 147개와 jdkDefault 50개 추가 및 파싱, SPEC_VERSION, KDoc |
| 분류 | `detector/ImplementationDetector.kt` | 고정 답 규칙, JDK 기본 선언 분류, unusedParams 계산. detect가 상태와 함께 jdkDefault, unusedParams를 돌려준다. |
| 결과 | `model/AnalysisResult.kt`, `cli/Main.kt` | MethodResult에 필드 3개 추가, TOOL_VERSION |
| 프로필 | `profiles/*.yaml` | Wrapper 핀 5개, CUBRID 핀 9개 |
| 대시보드 | `report/dashboard/DashboardRenderer.kt` | 점의 spec, 구간별 선, 경계선과 라벨, 지표 정의 한 줄 |
| 문서 | `README.md`, `docs/ANALYSIS_RULES.md` | 8장 |

## 13. 테스트

- **ImplementationStatus**: CONSTANT_ANSWER의 key 왕복, level, 점수.
- **고정 답 규칙**
  - 구현으로 판정할 것: 리터럴, 대문자 상수, static 필드, `Type.X`, 문자열 연결, 괄호식
  - 그대로 두어야 할 것: null, 조건식, 메서드 호출, 인스턴스 필드, fixedAnswer가 아닌 메서드의 리터럴
  - 검증 호출을 여러 개 앞세운 경우
- **JDK 기본 선언**
  - 판정: throw, 빈 본문, 고정 답 리터럴, 비고정 리터럴, 위임, 여러 문장
  - 진입 클래스가 없을 때의 NOT_FOUND
  - 드라이버가 재정의했을 때 드라이버 본문을 쓰는지
- **unusedParams**: 미사용 인자, 사용한 인자, 람다 안에서의 참조, 스텁에서 빈 목록.
- **JSON**: 세 필드가 항상 기록되는지, 예전 결과 파일(필드 없음)을 읽을 수 있는지.
- **스펙 로더**: fixedAnswer 147개와 jdkDefault 50개를 읽는지, 그리고 SPEC_VERSION.
- **프로필**: 5개 프로필의 Wrapper 핀, javax.sql과 javax.transaction.xa 키의 핀.
- **대시보드**: 점에 spec이 들어가는지, spec이 바뀌면 선이 끊기고 경계 표시가 렌더링되는지, 점 하나짜리 구간이 그려지는지, spec이 다른 직전 실행과 "vs prev"를 비교하지 않는지.

## 14. 후속 과제 (이번 범위 밖)

- 인터페이스마다 여러 클래스 측정: 메타데이터 ResultSet, CUBRIDBfile과 CUBRIDCfile, LB 계열.
- 고정 답과 기능 메서드의 모순 점검: 예를 들어 supportsNamedParameters와 CallableStatement 이름 기반 메서드.
- 감사에서 남은 오판 유형의 규칙화: 쓰기 전용 필드, 빈 컬렉션 반환.
- CUBRID 밖 드라이버의 핀 보강과 리졸버 휴리스틱 제거: 기존 후속 과제.
- 다른 드라이버의 표본 감사.
- 상태가 같은 필드 변화의 기록: 히스토리의 changes는 상태만 비교하므로, `jdkDefault`나 `unusedParams`만 바뀐 경우(예: CUBRID가 `columnIndexes`를 쓰기 시작)는 나오지 않는다.
- 일일 실행의 실패 범위: 다섯 드라이버의 analyze가 한 step에서 돌므로, 핀한 클래스 하나가 소스에서 사라지면 그날 다섯 드라이버의 게시가 모두 멈춘다. 드라이버별 step 분리를 검토한다.
