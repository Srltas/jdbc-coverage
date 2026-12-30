# CUBRID JDBC 분류 감사 (2026-12-22)

jdbc-coverage가 메서드마다 내린 판정이 실제 구현과 맞는지, CUBRID JDBC의 한 커밋에서 889개 메서드 전부를 확인한 결과입니다.

이 결과는 두 곳에 쓰입니다.

- spec-3 분류 개편의 근거입니다. 설계는 `docs/superpowers/specs/2026-12-22-spec3-classification-design.md`에 있습니다.
- 판정 규칙을 바꿀 때마다 결과를 검증하는 기준입니다. spec-4까지 대조했습니다.

| 파일 | 내용 |
|---|---|
| `2026-12-22-cubrid-ab164c88.tsv` | 메서드 889개의 판정과 근거 (한 줄에 메서드 하나) |
| `compare.py` | 분석 결과 JSON과 위 TSV를 대조하는 스크립트 (Python 표준 라이브러리만 사용) |

## 대상

- **드라이버**: CUBRID JDBC 커밋 `ab164c88af72cfd18a65b0640595bc3d270e0cfb`입니다. 2026-12-18에 APIS-1154(#124)가 병합된 커밋이고, 분석 경로는 `src/jdbc`입니다.
- **도구**: jdbc-coverage 2.0.0, spec-2입니다. gh-pages의 2026-12-20 결과와 메서드 889개의 상태와 클래스가 모두 같음을 로컬 재현으로 확인했습니다.
- **범위**: 스펙 메서드 889개 전부입니다(MAIN 816, PERIPHERAL 60, XA 13).

## 방법

1. **찾기 판정 대조**
   - 드라이버를 `javac --release 8`로 컴파일했습니다.
   - 메서드마다 리플렉션으로 실제 선언 클래스를 구해, 도구의 NOT_FOUND 판정과 비교했습니다.
   - 889개 모두 일치했습니다. 상위 클래스에서 물려받은 17개도 포함됩니다.
2. **블라인드 검토**
   - 드라이버 본문이 있는 메서드 738개를 인터페이스별로 다섯 묶음으로 나눴습니다.
   - 검토자 다섯(Claude 하위 에이전트)이 도구 판정을 보지 않고 본문을 읽었습니다. 위임은 호출 대상까지 따라가 6개 라벨 중 하나를 붙였습니다.
3. **나머지 151개**
   - 구현 클래스가 없는 119개는 MISSING입니다. 구현 클래스가 없다는 것은 리플렉션으로 확인했습니다.
   - JDK 기본 본문만 있는 32개는 JDK 26의 본문으로 판정했습니다.
4. **최종 판정**
   - 도구와 검토자가 다르거나 경계가 애매한 약 60개는 소스를 직접 읽고 아래 규칙으로 최종 라벨을 정했습니다.
   - 검토자의 원래 라벨은 `reviewer_label` 열에 남아 있습니다.

## TSV 열

| 열 | 뜻 |
|---|---|
| `interface`, `method` | 인터페이스 FQN과 matchKey (예: `executeUpdate(String,int[])`) |
| `since`, `group` | 메서드가 추가된 JDBC 버전, 지표 그룹 (MAIN, PERIPHERAL, XA) |
| `spec2_status` | 감사 시점에 도구(2.0.0, spec-2)가 낸 상태 |
| `spec3_expected`, `spec4_expected` | 각 규칙 버전에서 나와야 하는 상태. 둘은 `ResultSet.rowInserted()`와 `rowUpdated()`만 다릅니다. |
| `audit_label` | 최종 판정 |
| `reviewer_label` | 검토자의 원래 라벨. 직접 판정한 메서드는 `-` |
| `note` | 근거 한 줄. 줄 번호는 위 커밋 기준 |

## 라벨

| 라벨 | 뜻 | 구현으로 셈 |
|---|---|---|
| REAL | 계약대로 실제로 동작합니다. 실제 동작하는 코드로 위임하는 것도 포함합니다. | 예 |
| REAL_DEFECT | 실제로 동작하지만, 거르기나 세부 인자를 무시하는 결함이 있습니다. | 예 |
| PARTIAL | 일부 입력이나 경로만 지원하고, 나머지는 미지원 예외입니다. | 예 |
| FIXED_ANSWER | 드라이버나 DB의 고정 속성을 상수로 답합니다. DB에 개념이 없어 최소 동작이 곧 완전한 구현인 경우도 포함합니다. | 예 |
| SPEC_MINIMAL | 기능을 지원하지 않는다고, 규격이 허용하는 방식(빈 값, false, 경고만 추가)으로 답합니다. | 엄격: 아니오, 관대: 예 |
| PLACEHOLDER | 실제 동작이나 상태가 필요한데 기본값을 돌려주거나 아무것도 하지 않습니다. | 아니오 |
| NAME_ONLY | 이 오버로드를 구별하는 인자를 버리고 단순 오버로드처럼 동작합니다. | 아니오 |
| UNSUPPORTED | 인자와 상관없이 항상 예외를 던집니다. | 아니오 |
| MISSING | 구현 클래스나 메서드가 없습니다. | 아니오 |

## 판정 규칙

검토자 라벨은 다음 기준으로 바꿨습니다.

- **IGNORES_KEY_INPUT 31개**(검토자 라벨)
  - NAME_ONLY 6개: 오버로드를 구별하는 인자를 버린 경우입니다. 생성 키 `int[]`/`String[]` 오버로드(Connection.prepareStatement 2개, Statement.execute와 executeUpdate 4개)가 해당합니다.
  - REAL_DEFECT 25개: 거르기나 세부 인자만 무시한 경우입니다. 스키마 패턴, scale, targetSqlType, 결과셋 type과 concurrency가 해당합니다.
- **FIXED_ANSWER**: DB에 개념이 없어서 최소 동작이 완전한 구현인 경우입니다.
  - 카탈로그: getCatalog, setCatalog, getCatalogSeparator, getCatalogTerm, getCatalogs, ResultSetMetaData.getCatalogName
  - UDT: getUDTs, getAttributes, getSuperTypes, getTypeMap
  - 위치 지정 갱신: setCursorName
  - 스키마 전환: setSchema는 바꿀 수 없다는 경고를 남깁니다.
  - 그 밖: isDefinitelyWritable, isSearchable
- **SPEC_MINIMAL**: 드라이버가 기능을 지원하지 않기로 하고, 규격이 허용하는 답을 하는 경우입니다.
  - client info 5개: getClientInfo 2개, setClientInfo 2개, getClientInfoProperties
  - rowInserted, rowUpdated, getSearchStringEscape, getPropertyInfo
  - XAResource.getTransactionTimeout, setTransactionTimeout
  - JDK 기본 본문을 쓰는 beginRequest, endRequest

## 결과

| CUBRID MAIN 816 | spec-2 (도구 2.0.0) | spec-3 | spec-4 | 감사 |
|---|---:|---:|---:|---:|
| 구현율 | 55.8% | 70.7% | 70.5% | 69.5% (관대 70.8%) |
| MAIN ≤4.2 구현율 | 58.6% | 72.9% | 72.7% | 71.6% (관대 72.8%) |
| 메서드별 구현 여부 일치 | 81.9% | 96.8% | 97.1% | |

상태별로 맞는 비율 (전체 889개, 엄격 기준):

| 상태 | spec-2 | spec-3 | spec-4 |
|---|---:|---:|---:|
| THROWS_UNSUPPORTED | 140/140 | 156/156 | 156/156 |
| NOT_FOUND | 138/151 | 119/119 | 119/119 |
| CONSTANT_ANSWER | | 123/123 | 123/123 |
| FULLY_IMPLEMENTED | 393/412 | 385/404 | 385/402 |
| DELEGATES | 54/56 | 61/63 | 61/63 |
| RETURNS_DEFAULT | 13/130 | 16/24 | 18/26 |

spec-2의 RETURNS_DEFAULT 130개 중 117개는 정당한 고정 답이나 완전한 최소 동작입니다. spec-3의 고정 답 규칙이 이 문제를 해결합니다.

spec-4는 `rowInserted()`와 `rowUpdated()`를 스텁으로 바로잡았습니다. 상태 검사 3개 뒤에 `false`를 돌려주는 메서드라, 그때까지는 문장 수 제한 때문에 구현으로 셌습니다.

## spec-4에서도 남는 불일치 27개 (엄격 기준)

**구현으로 세지만 실제로는 미구현 19개**

- NAME_ONLY 6개: 생성 키 오버로드입니다. `unusedParams` 표시가 6개를 모두 잡습니다.
- PLACEHOLDER 6개
  - DataSource 계열 setLoginTimeout 4개: 필드에 저장하지만 아무도 읽지 않습니다.
  - getVersionColumns: 늘 빈 결과를 돌려줍니다.
  - XAResource.forget: 디버그 출력만 합니다.
- SPEC_MINIMAL 7개: getPropertyInfo, getClientInfo(), setClientInfo 2개, getClientInfoProperties, XAResource.getTransactionTimeout, setTransactionTimeout

**스텁으로 세지만 실제로는 완전한 구현 8개**

- getCatalog, setCatalog, getCatalogSeparator, getCatalogTerm, ResultSetMetaData.getCatalogName, setCursorName, isDefinitelyWritable, isSearchable

## 드라이버 쪽 부수 발견 (도구 범위 밖)

감사하다가 드러난 드라이버 자체의 문제입니다. jdbc-coverage는 이런 것을 판정하지 않습니다.

- **결함이 있는 구현 25개 (REAL_DEFECT)**
  - 스키마 패턴을 무시하는 메타데이터 메서드 11개: getTables, getColumns, getPrimaryKeys, getImportedKeys, getExportedKeys, getCrossReference, getIndexInfo, getBestRowIdentifier, getColumnPrivileges, getTablePrivileges, getSuperTables. 스키마를 지원하는 서버에서도 거르지 않습니다.
  - targetSqlType을 null과 OffsetDateTime 값에만 쓰는 setObject와 updateObject 8개
  - scale을 버리는 registerOutParameter 4개
  - type, concurrency, holdability를 무시하는 prepareCall 2개
- **다른 코드와 모순되는 고정 답 7건 (메서드 8개)**
  - supportsStoredProcedures는 false인데, getProcedures는 저장 프로시저를 조회합니다.
  - supportsNamedParameters는 false인데, CallableStatement의 이름 기반 메서드는 구현돼 있습니다.
  - supportsMultipleOpenResults는 true인데, getMoreResults(int)는 항상 미지원 예외를 던집니다.
  - getJDBCMajorVersion과 getJDBCMinorVersion이 3.0입니다.
  - jdbcCompliant는 true인데, 핵심 메서드 일부(nativeSQL 등)가 미지원입니다.
  - getProcedureTerm이 빈 문자열입니다.
  - supportsDataManipulationTransactionsOnly와 supportsDataDefinitionAndDataManipulationTransactions가 둘 다 true입니다.
- **부분 지원 14개 (PARTIAL)**: Blob/Clob입니다. createBlob/createClob으로 만든 LOB은 끝에 덧붙여 쓰기만 되고, 결과셋에서 읽은 LOB은 읽기만 됩니다.
- **버그 후보**
  - 코드로 확인: `CUBRIDResultSet.getCharacterStream`이 문자열을 기본 문자셋 바이트로 바꾼 뒤 ISO-8859-1로 다시 디코딩합니다. 그래서 비 ASCII 문자가 깨집니다(`CUBRIDResultSet.java:795-798`).
  - 코드로 확인: `CUBRIDStatement.setFetchDirection`이 forward-only 문장에서는 FETCH_FORWARD에도 예외를 던집니다(`CUBRIDStatement.java:454-455`).
  - 의심, 실행 확인 안 함: `getBestRowIdentifier`가 커서를 옮긴 뒤의 인덱스를 저장해, 다음 행부터 읽는 것으로 보입니다(`CUBRIDDatabaseMetaData.java:1612`, `:1647`).
  - 검토자 지적, 확인 안 함: `updateCharacterStream`이 문자열 컬럼에 hex 텍스트를 기록합니다.
- **측정하지 않는 구현 클래스**
  - DatabaseMetaData가 돌려주는 CUBRIDResultSetWithoutQuery
  - V13 미만 브로커에서 createBlob/createClob이 돌려주는 CUBRIDBfile, CUBRIDCfile
  - LB 계열 클래스 (LoadBalanceConnection, LBDatabaseMetaData, LBStatement, LBPreparedStatement)

## 검증에 쓰는 법

판정 규칙을 바꾼 뒤 감사한 커밋을 다시 분석해 대조합니다. 스크립트는 결과의 규칙 버전에 맞는 열(예: `spec4_expected`)과 비교합니다. 새 규칙 버전에는 새 열이 필요합니다.

```bash
git -C <cubrid-jdbc> checkout ab164c88af72cfd18a65b0640595bc3d270e0cfb
app/build/install/jdbc-coverage/bin/jdbc-coverage analyze <cubrid-jdbc>/src/jdbc -n "CUBRID JDBC" -o json:/tmp/cubrid.json
python3 docs/audit/compare.py /tmp/cubrid.json
```

- **기대 결과**: 정확 비교가 889/889로 맞아야 합니다. 그리고 MAIN의 엄격 기준 일치율이 97.1%여야 합니다(spec-3은 96.8%).
- **차이가 나면**: 구현 오류인지 예상 오류인지 가립니다. 예상 오류이면 그 버전의 열을 고치고 그 이유를 커밋 메시지에 남깁니다.
- **spec-2 결과를 볼 때**: `--no-expected`를 붙이면 정확 비교를 건너뜁니다.

## 한계

- 검토자는 LLM 에이전트이고, 메서드마다 한 명입니다. 도구와 검토자가 같은 판정을 낸 메서드는 다시 보지 않았습니다. 그래서 둘이 같은 방향으로 틀린 경우는 놓쳤을 수 있습니다.
- FIXED_ANSWER, SPEC_MINIMAL, PLACEHOLDER의 경계는 판단에 기댑니다. 경계에 있는 메서드는 위 판정 규칙에 모두 적었습니다.
- 한 드라이버의 한 커밋만 감사했고, 다른 드라이버는 감사하지 않았습니다. 다른 드라이버는 스텁을 구현으로 세지 않는지만 2026-12-30에 스크립트로 확인했습니다(`docs/ANALYSIS_RULES.md` 9장). 실행해서 동작을 확인하지는 않았습니다.
