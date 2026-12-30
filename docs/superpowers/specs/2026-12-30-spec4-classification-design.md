# spec-4 분류 개편 설계

- **작성일**: 2026-12-30
- **상태**: 구현과 검증 완료 (2026-12-31)
- **이전 설계**: `2026-12-22-spec3-classification-design.md`
- **감사 자료**: `docs/audit/`

## 1. 배경

드라이버마다 코드 쓰는 방식이 달라서, 하는 일이 같은데 판정이 다른 메서드가 있다. 아래는 모두 `ResultSet` 메서드이고, spec-3의 판정이다.

| 메서드 | 드라이버 | 본문 | 판정 |
|---|---|---|---|
| `clearWarnings()` | CUBRID | 상태 검사뿐 | 스텁 |
| `clearWarnings()` | MSSQL | `if (logger.isLoggable(...)) { ... }` 로그뿐 | **구현** |
| `rowInserted()` | PostgreSQL | `checkClosed(); return false;` | 스텁 |
| `rowInserted()` | CUBRID | 상태 검사 3개, `return false;` | **구현** |
| `getArray(int)` | CUBRID | `throw ...` | 스텁 |
| `getArray(int)` | MSSQL | `SQLServerException.throwNotSupportedException(...); return null;` | **구현** |

다섯 드라이버의 구현 판정 전체를 두 가지 방법으로 다시 확인했다(2026-12-30).

- 호출을 따라가며 "정상으로 돌아올 길이 있는가"를 봤다. 길이 없는데 구현으로 센 것이 36개다(MSSQL 28, PostgreSQL 7, MySQL 1).
- 로그, 상태 검사, 잠금을 걷어 냈을 때 남는 일이 있는가를 봤다. 남는 것이 없거나 상수 반환뿐인데 구현으로 센 것이 9개다(MSSQL 7, CUBRID 2).

## 2. 정한 것

- 하는 일이 같으면 판정도 같아야 한다. 위 45개를 모두 스텁으로 센다.
- 사용자에게는 처음에 "41개, CUBRID는 그대로"라고 보고했다. 그때 조사는 `rowInserted()`, `rowUpdated()` 4개(CUBRID 2, MSSQL 2)를 놓쳤다. 감사(엄격 기준)에서도 CUBRID의 두 메서드는 미구현이었다.

## 3. 규칙

spec-3 규칙에서 아래 네 가지만 바뀐다.

1. **로그만 남기는 `if`는 로그로 본다.** `else`가 없고 안에 검증·로깅 호출만 있는 `if`다. 예: `if (logger.isLoggable(FINER)) { logger.entering(...); }`
2. **잠금으로만 감싼 본문은 안쪽 코드로 판정한다.** 다섯 드라이버에서 쓰는 두 모양이다.
   - `try (ResourceLock ignore = lock.obtain()) { ... }`: 자원의 형식 이름이 `Lock`으로 끝나고 `catch`가 없다.
   - `lock.lock(); try { ... } finally { lock.unlock(); }`: `finally`에 `unlock()`만 있고 `catch`가 없다.
3. **항상 예외를 던지는 호출 뒤는 보지 않는다.** 본문의 첫 단계에서 `throw`나 프로필의 `stubHelpers` 호출을 만나고, 그 앞에 `return`이 없으면 예외 스텁이다. 뒤에 붙은 `return null;`은 실행되지 않는다. 호출이 `if` 안에 있으면 한 갈래일 뿐이므로 해당하지 않는다.
   - MSSQL 프로필에 `throwFeatureNotSupportedException`(THROWS_UNSUPPORTED)과 `makeFromDriverError`(THROWS_SQL_EXCEPTION)를 더한다.
4. **"문장 3개 이하" 제한을 없앤다.** 검증·로깅 호출만 하고 리터럴을 돌려주는 본문은 호출이 몇 개든 RETURNS_DEFAULT다. 고정 답 규칙에는 처음부터 이 제한이 없었다.

ANALYSIS_RULES 6.2절에 "Bug 10"으로 적어 둔 한계가 3번으로 없어진다.

## 4. 결과

2026-12-30의 드라이버 소스에 두 규칙을 돌려 비교한 값이다. MAIN 816개 기준이다.

| 드라이버 | spec-3 | spec-4 | 구현에서 스텁으로 | 이름만 바뀜 |
|---|---:|---:|---:|---|
| CUBRID | 70.7% | 70.5% | 2 | 0 |
| MariaDB | 89.6% | 89.6% | 0 | 0 |
| MSSQL | 92.6% | 88.4% | 35 | 3 (Driver의 고정 답 3개가 CONSTANT_ANSWER로) |
| MySQL | 89.0% | 88.8% | 1 | 1 (`PooledConnection.getConnection()`이 DELEGATES로) |
| PostgreSQL | 73.4% | 72.5% | 7 | 0 |

- 스텁에서 구현으로 바뀌는 메서드는 없다.
- 감사와의 일치율(CUBRID ab164c88, MAIN, 엄격 기준)은 96.8%에서 97.1%로 오른다.

## 5. 버전과 기록

- **SPEC_VERSION**: `spec-3`에서 `spec-4`로 올린다. 메서드 889개와 그룹은 그대로다.
- **TOOL_VERSION**: `2.1.0`에서 `2.2.0`으로 올린다. JSON 형식은 바뀌지 않는다.
- **지난 기록**: spec-3 때처럼 7월 5일부터 모든 날을 새 규칙으로 다시 잰다. 그래프에 규칙 경계가 생기지 않는다. 다시 재는 스크립트는 `scripts/remeasure_history.py`로 저장소에 넣는다.
- **과거 소스의 핀**: 핀한 클래스가 소스에 없으면 분석이 실패한다. 이 원칙은 그대로 두고, 과거 소스를 잴 때만 쓰는 옵션 `--allow-missing-pins`를 더한다. CUBRID에는 7월 27일까지 `CUBRIDSavepoint`가 없어서, 그날까지는 `Savepoint`의 메서드 2개를 NOT_FOUND로 센다. spec-3 때의 재측정과 같다.

## 6. 추적 도구가 볼 것

- 결과 JSON의 형식과 필드는 그대로다.
- CUBRID에서는 `ResultSet.rowInserted()`와 `ResultSet.rowUpdated()`의 `level`이 IMPLEMENTED에서 STUB으로 바뀐다. 나머지 887개는 같다.

## 7. 검증

- **단위 테스트**: 네 규칙마다 스텁이 되는 모양과 되지 않아야 할 모양.
- **전체 비교**: 다섯 드라이버의 spec-3 결과와 비교해 바뀐 메서드가 4장과 정확히 같은지 본다.
- **독립 확인**: 1장의 두 가지 확인을 새 결과에 다시 돌려 남은 것이 0개인지 본다.
- **감사 대조**: TSV에 `spec4_expected` 열을 더하고 889개가 모두 맞는지 본다.
- **재측정**: 날마다 기록된 커밋과 행의 수, 날짜가 그대로인지 본다.
- **결과**: 드라이버마다 152개 행의 날짜와 커밋이 그대로였고, 모든 날에 spec-3과 판정이 다른 메서드는 4장의 것뿐이었다. 감사 대조는 889개가 모두 맞았다. 독립 확인에서 남은 것은 8장에 적은 빈 컬렉션 반환 4개뿐이다.

## 8. 이번에 넣지 않는 것

- 감사에서 남는 27개(생성 키 오버로드, 쓰기 전용 필드 등): 드라이버마다 다르게 세는 문제가 아니다.
- 빈 컬렉션 반환(`getTypeMap()` 등): CUBRID와 MariaDB를 똑같이 구현으로 센다.
- 도우미 메서드가 항상 예외를 던지는지 소스를 따라가 알아내기: 지금은 프로필에 적은 이름으로 충분하고, 따라가서 찾은 것과 결과가 같다.
