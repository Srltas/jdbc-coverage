# JDBC Coverage

JDBC 드라이버의 **소스 코드**를 정적 분석하여 JDBC API 구현 비율을 측정하는 CLI 도구입니다.
CUBRID JDBC의 스펙 확장(→ JDBC 4.2, 이후 4.3+) 진행률을 매일 추적하고, 다른 오픈소스
드라이버(MySQL/MariaDB/PostgreSQL/MSSQL)와 비교하는 것이 목적입니다.

- 메서드 본문을 분석해 8단계로 분류하고(구현/스텁/부재), 스텁(`throw UnsupportedOperationException`,
  기본값만 반환 등)은 구현으로 치지 않습니다. 분류 규칙: [docs/ANALYSIS_RULES.md](docs/ANALYSIS_RULES.md)
- 스펙은 JDK 26 기준 34개 인터페이스 **889 메서드로 동결**(`spec-4`)되어 있습니다. 대표 커버리지는
  **주력 JDBC 816개** 기준이고, **주변부 60개**·**XA/JTA 13개**는 별도 지표로 병기합니다 —
  선별·분류 기준은 [측정 스코프](#측정-스코프)를 참조하세요. 스펙이나 분류 규칙이 바뀌면
  히스토리 전체의 의미가 변하므로, 변경 시 spec 버전을 올려야 합니다.
- 모든 스냅샷에 spec 버전·도구 버전·소스 git commit이 각인됩니다.

## 빌드 (JDK 21+)

```bash
./gradlew :app:installDist
export PATH="$PWD/app/build/install/jdbc-coverage/bin:$PATH"
```

## 사용법

```bash
# 분석 (소스 디렉터리는 패키지 루트여야 함 — 예: src/main/java)
jdbc-coverage analyze ~/src/cubrid-jdbc/src/jdbc -n "CUBRID JDBC"

# JSON 저장 + JDBC 4.2까지만 측정
jdbc-coverage analyze ~/src/cubrid-jdbc/src/jdbc --jdbc-version 4.2 -o console -o json:report.json

# 히스토리 기록 (전일 대비 델타 계산 + history/*.jsonl 추가 + latest/*.json 갱신)
jdbc-coverage analyze ~/src/cubrid-jdbc/src/jdbc -n "CUBRID JDBC" --history ./reports

# 트렌드 대시보드 렌더링 (자기완결 HTML)
jdbc-coverage dashboard ./reports -o ./reports/index.html
```

| `analyze` 옵션 | 설명 | 기본값 |
|------|------|--------|
| `<source-dir>...` | 패키지 루트 디렉터리 (1개 이상) | (필수) |
| `-o console\|json:<path>` | 출력 (반복 가능) | `console` |
| `-n <name>` | 드라이버 표시 이름 | 경로에서 자동 감지 |
| `--profile <name>` | 번들 프로파일 (`cubrid` `mysql` `mariadb` `pgjdbc` `mssql`) | 패키지명 자동 감지 |
| `--entry-class <iface>=<class>` | 구현 클래스 수동 고정 (반복 가능) | 프로파일/자동 탐지 |
| `--allow-missing-pins` | 고정한 클래스가 소스에 없어도 그 고정만 건너뛰고 분석. 그 클래스가 생기기 전의 과거 소스를 잴 때만 사용 | 분석 실패 |
| `--jdbc-version <ver>` | 스펙 상한 (예: `4.2`) | 전체 스펙 |
| `--history <dir>` | 히스토리 디렉터리에 기록 | — |

**드라이버 프로파일**: 구현 클래스 자동 탐지가 어려운 드라이버(예: MySQL)의 인터페이스→클래스
매핑과 드라이버 관용구(예: MSSQL의 throw 헬퍼)를 담습니다. 패키지명으로 자동 적용되며,
프로파일이 고정한 클래스가 소스에 없으면 **분석이 실패**합니다(숫자가 조용히 바뀌는 것 방지 —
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
  주력 JDBC 816개에서 메서드별 구현 여부가 감사와 97.1% 일치했습니다. 감사로 잰 구현율은 69.5%,
  도구 값은 70.5%입니다.
- **읽는 법**: 같은 spec 버전 안에서 한 드라이버의 추이는 믿을 만합니다. spec-4부터 같은 스텁은
  어느 드라이버에서나 똑같이 셉니다. 그래도 절대값과 드라이버 간 비교는 참고치입니다. 전수 감사를
  한 드라이버는 CUBRID뿐이기 때문입니다.
- **메서드별 `status`는 보조 신호입니다.** 완료 판정은 이슈, PR, 테스트로 하세요.

## 매일 자동 실행 (GitHub Actions)

`.github/workflows/daily.yml`이 매일 5개 드라이버를 분석해 `gh-pages` 브랜치에 히스토리를
쌓고 대시보드를 게시합니다. 수동 실행: Actions 탭 → daily-coverage → Run workflow.

- 드라이버마다 따로 잽니다. 하나가 실패해도 나머지는 기록하고 게시하며, 작업은 마지막에 실패로 끝납니다.
- 재지 못한 드라이버는 마지막 값이 남고, 대시보드의 이름 옆에 `as of` 날짜가 붙습니다.
- 기록의 날짜는 한국 시간입니다. 이 방식으로 바꾸기 전의 행은 UTC 날짜라서 하루씩 겹치거나 빈 곳이 있습니다.

대시보드의 Method map은 표준 메서드 하나를 칸 하나로 그려, 드라이버마다 어떤 메서드가 구현, 스텁,
없음인지 보여 줍니다. 같은 메서드는 드라이버와 날짜가 달라도 늘 같은 자리에 있습니다. Recent changes는
메서드의 상태가 바뀐 날을 새 것부터 보여 줍니다.

### 지난 기록 다시 재기

판정 규칙이나 스펙을 바꾸면 이전 숫자와 비교할 수 없어 그래프의 선이 끊깁니다. 아래 스크립트는 기록된
커밋을 모두 지금 규칙으로 다시 재서, 지난 기록까지 한 기준으로 맞춥니다.

```bash
git worktree add ../coverage-site gh-pages
python3 scripts/remeasure_history.py ../coverage-site app/build/install/jdbc-coverage/bin/jdbc-coverage ../coverage-drivers ../coverage-remeasured
```

끝나면 `gh-pages`의 `history/`와 `latest/`를 `../coverage-remeasured`의 것으로 바꾸고,
`jdbc-coverage dashboard`로 `index.html`을 다시 그려 함께 커밋합니다.

## 측정 스코프

"DB 벤더가 구현하는 JDBC API를 얼마나 구현했는가"를 재는 것이 목적이므로, 세는 메서드는
다음 **두 조건을 모두** 만족하는 인터페이스의 것으로 한정합니다.

1. **패키지**가 `java.sql` 또는 `javax.sql`일 것 (= JDBC API)
2. **구현 주체가 JDBC 드라이버**일 것 (애플리케이션·JDK·커넥션 풀/앱서버·트랜잭션 매니저가
   구현하는 인터페이스는 제외)

**기준(source of truth)**: JDK 26 (Temurin 26.0.1)의 `java.sql`+`javax.sql`. "정의된 메서드"는
각 인터페이스에 **직접 선언된(declared) public 메서드** — Javadoc의 *Method Summary*에 해당하며
상속 메서드("Methods inherited from …")는 제외합니다. 리플렉션으로 34개 인터페이스 전부 대조
검증했습니다(YAML과 1:1 일치).

### 그룹 (총 889 = JDBC 876 + XA 13)

측정 대상을 세 그룹으로 분류합니다. **주력 JDBC**(816)를 대표 커버리지로 삼고, **주변부**(60)와
**XA/JTA**(13)는 별도 지표로 병기합니다 — 핵심 완성도가 옵션·비JDBC 기능의 미구현에 희석되지
않도록.

| 그룹 | 계층 | 인터페이스 | 메서드 |
|---|---|---|---:|
| **주력 JDBC**<br>(816) | 코어 실행·메타데이터 | Driver, Connection, Statement, PreparedStatement, CallableStatement, ResultSet, DatabaseMetaData, ResultSetMetaData, ParameterMetaData, Savepoint | 704 |
|  | 데이터 타입 객체 | Blob, Clob, Array, Struct, Ref, RowId, SQLXML | 59 |
|  | 베이스 계약 | Wrapper | 2 |
|  | 커넥션 프로비저닝 | CommonDataSource, DataSource, ConnectionPoolDataSource, XADataSource, PooledConnection, XAConnection, ConnectionBuilder, ShardingKeyBuilder, PooledConnectionBuilder, XAConnectionBuilder | 51 |
| **주변부**<br>(60) | UDT 커스텀 매핑 스트림 | SQLInput, SQLOutput | 56 |
|  | 벤더 타입 마커 | SQLType | 3 |
|  | 드라이버 콜백 | DriverAction | 1 |
| **XA / JTA**<br>(13) | 분산 트랜잭션 — JDBC 아님(`javax.transaction.xa`) | XAResource, Xid | 13 |

> **주변부**는 드라이버가 구현할 수 있으나 대다수가 지원하지 않는(UDT 스트림) 옵션 API,
> **XA/JTA**는 패키지부터 `javax.transaction.xa`라 애초에 JDBC(`java.sql`/`javax.sql`)가 아닙니다.
> 그래서 헤드라인 수치에 섞지 않고 별도로 표시합니다. (`Xid`는 트랜잭션 매니저가 생성하므로
> 드라이버가 구현조차 하지 않지만, XA 표면을 함께 보기 위해 이 그룹에 포함합니다.)

### 제외 (측정하지 않음)

두 조건을 통과하지 못해 스펙 집합에서 아예 빠진 것들:

| 인터페이스 | 제외 이유 |
|---|---|
| `java.sql.SQLData` | **애플리케이션**이 구현 (UDT ↔ Java 클래스 매핑). 드라이버는 이 객체에 넘길 `SQLInput`/`SQLOutput`만 구현 |
| `javax.sql.ConnectionEventListener`, `StatementEventListener` | **커넥션 풀/앱서버**가 구현 (드라이버의 `PooledConnection`이 콜백) |
| `javax.sql.rowset.*` (RowSet, CachedRowSet …) | 클라이언트측 컨테이너 API. 5개 주요 드라이버 모두 구현 0 |
| `java.sql.NClob`, `java.sql.ShardingKey` | 고유 선언 메서드 0개 (각각 Clob 상속 / 마커) — 메서드 커버리지에 기여 없음 |
| `javax.naming.Referenceable`(JNDI), `java.io.Serializable`(직렬화) | JDBC 패키지 밖 (조건 1 탈락). DataSource 구현체가 실제로 구현하더라도 JDBC API가 아님 |

스코프(포함 인터페이스·분류·상한)를 바꾸면 히스토리 수치의 의미가 달라지므로 반드시
`JdbcSpecLoader.SPEC_VERSION`을 올리세요.

## 스펙 관리

번들 스펙(`app/src/main/resources/jdbc-spec/*.yaml`)은 JDK 소스의 `@since` 태그에서
추출되었고 JDK 26 리플렉션 대조로 검증되었습니다(누락 0). 재추출 도구(`extract-spec`)는
v2.0.0에서 제거되었습니다 — 필요 시 git 히스토리의 `spec/extractor` 패키지를 참조하세요.
스펙을 갱신하면 `JdbcSpecLoader.SPEC_VERSION`을 반드시 올리세요.

spec-3부터 YAML에 분류용 속성이 두 가지 있습니다. `fixedAnswer: true`는 상수가 곧 답인 고정 답
메서드 147개(DatabaseMetaData 144, Driver 3)에, `jdkDefault`는 JDK 26이 기본 구현을 둔 메서드
50개에 붙습니다(값은 JDK 26의 메서드 선언). 둘 다 분류에만 쓰고 JSON으로 내보내지 않습니다.
기준은 [docs/ANALYSIS_RULES.md](docs/ANALYSIS_RULES.md)의 4.8절과 4.9절에 있습니다.

## 라이선스

Apache License 2.0
