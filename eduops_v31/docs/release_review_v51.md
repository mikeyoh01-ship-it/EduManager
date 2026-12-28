# V51 배포 전 점검 및 공정률

2026-12-17 · 검토 대상 `a04a995` · 운영 반영 보류

**개발 38/40점(95%), 전체 48/60점(80%) 유지.** [메뉴 점검](menu_review_v31.md)에서 14개 경로를 대조했다. [최신 CI](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49986164934)는 11개 중 7개가 통과했다. [운영 승인 체크리스트](release_approval_v51.md)에 이미지 4개가 차단된 이유와 승인 조건을 기록했다. CI 통과율과 공정률은 별도로 산정한다.

## 산정 기준

[개발계획서 14~16절](education_management_plan_v31.md)의 12주 배분을 기준으로 이번 점검에서 주차마다 확인 항목 5개를 선정했다. 한 항목은 1점이며 일부만 확인된 항목은 0점이다. 프로그램 개발은 2~9주차 38/40점(95.0%), 전체 공정은 1~12주차 48/60점(80.0%)이다. 두 지표는 같은 작업을 포함한다. 계획서에 공식 가중치가 없어 이 비율은 점검용 추정치다. 시간 소진율과 실제 남은 작업 기간은 별도로 관리한다.

| 주차 | 범위 | 확인한 항목 | 미완료 또는 추가 확인 | 점수 |
|---|---|---|---|---:|
| 1 | 요구·데이터 | 업무 범위 문서, 이관 후보 분류 | 원본 매핑 승인, 세무 정책 승인, 권한표 승인 | 2/5 |
| 2 | 기반 | DB 마이그레이션, 로그인, 권한 검사, 감사 이력, 공통 목록 | — | 5/5 |
| 3 | 마스터 | 기관, 부서·담당자, 과정 버전, 강사, 지급대상 연결 | — | 5/5 |
| 4 | 교육 | 교육 개설, 복제, 일정 충돌 처리, 강사 배정, 업무 자동 생성의 날짜 경계·중복 방지 검증 | — | 5/5 |
| 5 | 교재·플랫폼 | 도서·공급처, 주문·배송, 반품·결제, 계약·청구 | 갱신 알림의 실제 담당자 수신 확인 | 4/5 |
| 6 | 지급 | 지급 초안, 세무 검토 이력, 요청자·승인자 분리, 차수 승인 | 확정 정책에 따른 지급 예시 5종과 절사 예외 검증 | 4/5 |
| 7 | 정산 | 부분 이체, 정정, 신고·납부 기록, 정산 지연 조회, 동시 배분 상한과 원장 중복 집계 대조 | — | 5/5 |
| 8 | 보안·파일 | TLS·AppRole, 계좌 재인증, 키 회전, 장애 시 차단, ClamAV 연동 | — | 5/5 |
| 9 | 통계·업로드 | 대시보드, 6종 양식 검증, 일괄 등록·취소, 업로드 이력, 공통 목록 출력·필터·권한별 합계 검수 | — | 5/5 |
| 10 | 이관 | 참조본 428행 및 과정 후보 대조, 가상 결제 이관 재실행 | 원본 시트·차수 대조, 미매칭·증빙 승인, 실제 이관 전후 금액 대조 | 2/5 |
| 11 | 품질 | 백엔드 회귀, 프런트엔드 회귀, V48~V51 업그레이드, 격리 환경 20명 동시 조회와 대량 출력 성능 | 보안·라이선스 종합 검토 | 4/5 |
| 12 | 인수 | 배포 이미지 기동, DB·키·첨부파일 격리 복구 | 운영 호스트·인증서·경보 검수, 운영 RPO/RTO 측정, 현업 UAT 승인 | 2/5 |

## 확인 근거

### 2026-12-17 구현 범위와 남은 검증

2~9주차 중 기반·마스터·교육·정산·보안 및 파일·통계 및 업로드는 각각 5/5, 교재·플랫폼과 지급은 각각 4/5다. 5/5는 선정한 기능 확인 점수다. 보안 및 파일의 기능 점수와 11주차 이미지 보안·라이선스 판정을 구분한다. 아래 두 건은 기능이 없는 것으로 분류하지 않고 인수 근거를 기다린다.

| 항목 | 현재 구현 | 남은 판정 |
|---|---|---|
| 05-A 갱신 | [스케줄러](../backend/src/main/java/kr/co/eduinsoft/eduops/platform/PlatformRenewalScheduler.java)는 기본 서울 08시에 업무를 생성한다. | 실제 담당자의 목록 수신과 인계 후 중복·누락을 R01~R02로 확인한다. |
| 06-A 지급 | [검토 서비스](../backend/src/main/java/kr/co/eduinsoft/eduops/payment/InstructorPaymentReviewService.java)는 입력된 규칙 버전, 총액, 원천징수와 실지급액, VAT 내역의 일관성을 검사한다. | 승인된 계산표와 지급 유형 5종 및 절사 경계값을 T01~T06으로 대조한다. 입력값의 일관성 검사만으로 세무 계산의 정확성을 확정하지 않는다. |

이관 검토 화면은 매핑 승인·반려와 사후 대조를 지원한다. [검토 도구](../ops/migration/review_batch.py)는 운영 DB에 원본을 적재하지 않는다. 실제 적재 수단과 실행 책임자를 배치별로 확인하고 별도 검수 환경에서 재실행과 복귀를 검증해야 한다. 자동 이체와 자격증 시행 일정은 계획 범위에서 제외한다.

로컬에서 이관 Python 테스트 30건과 Node 테스트 4건이 통과했다. 참조본 428행의 해시와 지급 검토 건수를 재확인했다. 원본 매핑·현업 수신·세무 정책 및 운영 환경의 증빙은 추가되지 않아 [잔여 승인 12건](acceptance_v51.md#잔여-승인-12건)을 그대로 유지한다.

### 2026-12-16 갱신·지급 API 및 보안 보고서 재검증

[e1bdbb9 원격 실행](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49690858635)은 9개 중 7개 통과했다. DB와 OpenBao는 차단 상태다. 로컬 검사기는 수정 버전이 있는 행 수를 심각도별로 대조하고 차단 대상의 고유 공지 수도 출력한다. 회귀 시험 9건과 원격 5개·로컬 9개 보고서 재판정이 통과했다. DB는 고유 공지 29개, 차단 대상 80행 중 수정 버전 표시 0행이다. OpenBao는 고유 공지 1개, 2행 중 1행에 수정 버전이 표시됐다. 판정 기준은 유지했다.

일반 앱 이미지에서 아래 명령으로 두 시험을 다시 실행해 통과했다. 저장소 루트에서 실행하며 Python 3.12 Bookworm, OpenBao 검토본과 고정 ClamAV 이미지를 로컬에 준비한다. 기존 브라우저 검증은 그대로 두고 API만 검사할 때는 호스트에 포트를 열지 않는다. [CI 워크플로](../../.github/workflows/ci.yml)의 business-api 작업은 동일한 절차를 새로 빌드한 이미지로 실행하도록 추가했다. 위 e1bdbb9 실행에는 이 작업이 포함되지 않았다.

```powershell
$images = @{ AppImage='eduops-app:runtime-qa-v51'; WebImage='eduops-web:curl-check-1216'; DbImage='eduops-db:ci-parity-1216' }
& ./eduops_v31/ops/docker/verify-images.ps1 @images -ApiOnly -RenewalReview
& ./eduops_v31/ops/docker/verify-images.ps1 @images -ApiOnly -TaxReview
```

- [갱신](../ops/docker/check_renewals.py)에서 3초 주기 스케줄러가 만든 6건을 대조했다. 가상 업무 담당자와 재무 담당자에게 각각 6·0건에서 4·2건으로 인계됐다. 업무 ID와 기한, 완료 업무와 감사 이력이 유지됐다. 범위 밖 조회 0건, 권한 없는 변경 403, 이전 버전 재사용 409를 확인했다.
- [지급](../ops/docker/check-tax-ledger.sql)에서는 가상 정책 5종 9건의 원장과 검토 이력을 대조했다. 검토자, 증빙 참조, 정책 버전, 세무 유형, 기준액, 세액, 공급가액, 부가세, 총액과 실지급액이 일치했다. 신고·납부 동시 요청과 이체 정정 후 재검토 상태도 통과했다.
- 실제 담당자 수신과 확정 세무 정책 대조는 [검수표](acceptance_v51.md)에 별도로 기록한다. 운영 서비스와 DB 스키마 변경은 없다. 원복은 시험 스크립트와 검사기 변경을 되돌리면 된다.

### 2026-12-16 GitHub Actions 실행 및 로컬 후속 검증

최종 결과는 프런트엔드 포함 9개 작업 중 6개 통과, 3개 실패다.

[1b02759 실행](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49688910194)에서 백엔드, 배포 사전점검, 앱·웹·ClamAV 이미지 검사가 통과했다. [이미지 5종과 수정본 비교](../../output/security-v51/1216-local/ci-49688910194.json)는 원격 아티팩트의 SHA-256과 CSV 행 수를 검증한 결과다. OpenBao 높음 2행, Bookworm DB 심각 3행·높음 82행으로 차단됐다. npm 266개는 보고된 항목이 없었지만 Maven Central HTTP 429로 상위 POM을 받지 못해 원격 Maven 검사는 미완료다.

로컬 Bookworm 빌드에서 기존 검토본의 SQLite 제거 절차를 적용했다. 예상한 5개 외의 패키지가 제거될 경우 중단한다. 패키지 152개가 기존 검토본과 일치했고 67개 테이블 이관과 혼합 이름 정렬을 확인했다. 심각 2행·높음 78행으로 배포는 계속 차단한다. 새 DB 이미지에서 통합 복구를 다시 실행하지 않았다. 기본 DB 계열과 DB 스키마는 유지했다. 원복 시 Dockerfile.db를 이전 빌드 설정으로 되돌린다.

[애플리케이션 검토용 고지문](../../output/security-v51/1216-local/application-notices-v51.zip)은 아래 로컬 JAR 기준이다. 내장 파일 137개, 원문 5개, 출처 기록, 웹 고지문과 명세 등을 합쳐 148개 파일을 검증했다. 웹 고지문은 dist와 일치하며 두 번 생성한 ZIP의 SHA-256이 같았다. [생성 절차와 범위](github_workflow.md)를 참고한다. 로컬 수정분은 위 원격 실행에 포함되지 않았다.

### 2026-12-16 라이선스 근거 대조와 배포 사전점검

로컬 검증본 ci-deps-1216/app.jar의 SHA-256은 `c15062d3e2732a77c0cf074fdbf0c85c6c5ab57d05c3721ca04752464e57576f`다. Maven 라이브러리 90개의 내장 고지 목록을 다시 추출해 검증본의 backend-notices.json과 대조했다. 내장 고지 파일이 있는 71개와 별도 출처 검토 대상 19개를 확인했다. [소스 대조표](../../output/security-v51/1215/source-review.json)의 19개 모두 현재 JAR의 바이너리 해시 및 선언과 일치했다. 별도 원문 5개의 해시도 일치했다.

| 검토 그룹 | 수 | 남은 확인 |
|---|---:|---|
| Logback classic·core | 2 | 복수 선언 중 적용 조건과 배포 형태 |
| curvesapi | 1 | Graph Builder 고지와 Crossing.java의 개별 표기 반영 |
| Prometheus | 6 | LICENSE·NOTICE와 내장 Protobuf 출처 및 고지 범위 |
| SparseBitSet | 1 | 태그의 LICENSE를 최종 고지 묶음에 반영 |
| LatencyUtils | 1 | 공개 도메인 및 CC0 표기 보존 |
| HikariCP, Jakarta Validation, Flyway PostgreSQL, JBoss Logging, JSpecify, MyBatis 2개, SnakeYAML | 8 | Apache 표기와 개별 NOTICE 포함 여부 대조 |

[CI 검사](../ops/github/check-security.py)의 로컬 회귀 시험 8건이 통과했다. [배포 사전점검](docker_deployment.md#운영-호스트-사전점검)은 임시 Python 3.12 컨테이너의 모의 Compose 구성에서 정상 설정 통과, DB 및 OpenBao 값 중복 4종과 공백 값 차단, 가상 비밀값 미출력을 확인했다. 실제 운영 호스트와 GitHub에서의 실행은 남아 있다. 최종 고지 묶음과 배포 조건은 승인 전이다. 운영 설정 및 DB 변경은 없다. 원복 시 검사기와 대응 시험을 함께 이전 버전으로 복구한다.

### 2026-12-16 DB 및 OpenBao 영향 검토

[공지별 검토표](security_impact_v51.md)에 Trixie DB 20개와 OpenBao 1개의 공식 근거, 로컬 구성 요소 확인 결과 및 운영 확인 항목을 기록했다. 심각·높음 차단은 유지한다. 운영 승인과 보안·라이선스 종합 검토가 남아 공정률은 동일하다.

### 2026-12-16 Trixie와 pgBackRest 통합 검증

**운영 전환 보류.** PostgreSQL 17.12와 pgBackRest 2.60.1을 사용했다. Trivy 0.77.0의 동일한 DB(12월 16일 04:06 KST 갱신)로 OS 패키지를 비교했다. 심각·높음 열은 패키지별 공지 행이다.

| 후보 | 심각 | 높음 | 심각·높음 고유 공지 | 전체 백업 | 중지부터 다운로드 확인까지 |
|---|---:|---:|---:|---:|---:|
| [Bookworm 기준](../../output/security-v51/1216-local/db/summary.json) | 2 | 78 | 29 | — | — |
| [Trixie](../../output/security-v51/1216-local/db-trixie/summary.json) | 1 | 72 | 22 | 25.631초 | [72.786초](../../output/security-v51/1216-local/db-trixie/recovery.json) |
| [Trixie OpenSSL 갱신](../../output/security-v51/1216-local/db-trixie-ssl/summary.json) | 1 | 66 | 20 | 29.581초 | [71.871초](../../output/security-v51/1216-local/db-trixie-ssl/recovery.json) |

OpenSSL 패키지 3개를 3.5.9에서 3.5.10으로 갱신해 높음 6행, 중간 18행, 낮음 15행이 사라졌다. [최종 검사](../../output/security-v51/1216-local/db-trixie-ssl/findings.csv)에서 libxml2의 CVE-2026-6653은 심각으로 남았다. 고유 우선 공지 20개 중 12개는 Bookworm과 공통이며 8개는 추가로 검토해야 한다. 두 Trixie 후보 모두 검사 종료 코드 1이다.

두 후보에서 합성 데이터로 [통합 복구](../ops/docker/verify-recovery.ps1)를 각각 1회 실행했다. AES-256-CBC 전체 백업과 WAL로 결제 900만 복원하고 이후 77은 제외했다. restic 저장소 검사, 파일 및 Raft 스냅샷 해시 대조, OpenBao 복구와 앱 다운로드가 통과했다. 별도 논리 이관에서 67개 테이블, 한영 정렬, 결제 및 배분 합계도 일치했다. 측정값은 운영 복구 목표 판정에 사용하지 않는다.

저장소 루트에서 아래 절차로 로컬 후보를 비교한다. 패키지 저장소 상태에 따라 재빌드 결과가 달라지므로 이미지 ID를 대조한다. 운영 이미지 및 스키마 변경이 없어 원복 작업은 없다.

```powershell
$base = 'postgres:17-trixie@sha256:97fb53376be3e4fb1a8a61421daa69dcc3bf2fa39bda3259f5245f9a455af1a9'
docker build --build-arg "POSTGRES_BASE=$base" -f eduops_v31/ops/docker/Dockerfile.db-bookworm -t eduops-db:trixie-review-1216 eduops_v31/ops/docker
docker build -f eduops_v31/ops/docker/Dockerfile.db-trixie-review -t eduops-db:trixie-ssl-1216 eduops_v31/ops/docker
foreach ($tag in 'eduops-db:trixie-review-1216','eduops-db:trixie-ssl-1216') {
    & ./eduops_v31/ops/docker/verify-recovery.ps1 -DbImage $tag -ResticImage eduops-restic:review-v51-1215
    & ./eduops_v31/ops/docker/verify-alpine-import.ps1 -TargetImage $tag
}
```

### 2026-12-16 Trixie 정렬 호환성 및 복원 후 기관 목록

Bookworm의 기본 정렬을 유지할 후보로 PostgreSQL 17.12 Trixie를 추가 시험했다. [이관 시험](../ops/docker/verify-alpine-import.ps1)에서 67개 테이블 내용과 결제 합계, 혼합 이름 7개의 기본 정렬 순서가 일치했다. Alpine 후보는 계속 차단한다.

별도 [복원 시험](../ops/docker/verify-images.ps1)에서는 Bookworm에 앱으로 Flyway V51을 적용하고 [합성 기관 27개](../ops/docker/restore-organizations.sql)를 등록했다. 격리 네트워크에서 Trixie로 논리 복원 후 원본과 정렬 순서를 대조했다. 앱의 스키마 생성 권한이 없음을 확인하고 Apache를 통해 로그인과 기관 조회를 실행했다. [API 검사](../ops/docker/check-migration.py)의 응답을 [React 컴포넌트 시험](../frontend/src/features/organization/OrganizationMasterPanel.test.tsx)에 전달했다. 첫 페이지 20개와 다음 페이지 7개의 표시 순서, ‘가온’ 검색 후 첫 페이지 복귀와 4개 결과가 일치했다. Vitest 5건과 타입 검사가 통과했다.

저장소 루트에서 로컬 이미지와 프런트엔드 의존성을 준비한 뒤 재현한다.

```powershell
$target = 'postgres:17-trixie@sha256:97fb53376be3e4fb1a8a61421daa69dcc3bf2fa39bda3259f5245f9a455af1a9'
& ./eduops_v31/ops/docker/verify-alpine-import.ps1 -TargetImage $target
& ./eduops_v31/ops/docker/verify-images.ps1 -RestoreReview -DbImage $target -AppImage eduops-app:review-tools-qa-v51 -WebImage eduops-web:curl-check-1216
```

표본 검증 범위는 jsdom의 컴포넌트 표시까지다. 브라우저 직접 조작과 실제 자료 검증은 남아 있다. Trixie는 공식 기본 이미지로만 비교했으며 pgBackRest 포함 빌드, 보안 검사, 백업 복구가 필요하다. 운영 DB, 기본 이미지, 정렬 SQL에는 변경이 없다.

### 2026-12-16 V51 논리 이관과 정렬 비교

**Alpine DB 전환 보류.** [격리 이관 시험](../ops/docker/verify-alpine-import.ps1)은 Bookworm에서 V1~V51을 적용하고 합성 교재 결제와 한글 기관명을 생성한 뒤 pg_dump와 pg_restore로 별도의 PostgreSQL 17.12 후보에 복원한다. [비교 스크립트](../ops/docker/check-alpine-import.sh)로 edu 스키마 67개 테이블의 행 수와 행 내용 해시가 같은 것을 확인했다. 결제 합계 150, 배분 합계 125, 교재 결제 연결 2건 및 한글 부분·접두어 검색 결과가 일치했다.

한글만 있는 표본은 가온교육, 나래교육, 한빛교육 순으로 일치했다. 양쪽 모두 en_US.utf8을 표시했지만 한영 혼합 표본 7개는 기본 정렬 첫 항목이 기존 가온교육에서 후보 B교육으로 바뀌었다. en-US-x-icu를 명시하면 양쪽 모두 a교육이 먼저 나와 기존 순서를 보존하지 못한다. 목록 페이지 경계가 바뀔 수 있으므로 기본 정렬 불일치는 셸 종료 코드 43으로 차단한다. 운영 정렬 정책과 SQL은 변경하지 않았다.

[백엔드 검증](../ops/docker/verify-backend.ps1)에 -DbImage eduops-db:alpine-review-1216을 지정했다. 별도 신규 DB와 ClamAV를 연결해 60건 통과, 실패·오류·건너뜀 0건, JAR 빌드 성공을 확인했다. 실제 업무 데이터 및 복원본의 화면 시험은 포함하지 않았다. 기본 검증 이미지와 배포 설정은 유지하므로 원복용 DB 변경은 없다.

### 2026-12-16 DB 대체 후보와 OpenBao 검증

기본 DB와 CI는 Bookworm을 유지한다. [Debian의 MiniZip 설명](https://security-tracker.debian.org/tracker/CVE-2023-45853)과 기존 이미지의 zlib1g 설치 파일 목록을 대조했다. /usr 검색에서도 MiniZip 파일명이 나오지 않았다. [libxml2 공지](https://security-tracker.debian.org/tracker/CVE-2026-6653)는 Bookworm에서 미해결이다. 검사 예외는 추가하지 않았다.

[별도 후보](../ops/docker/Dockerfile.db-alpine-review)는 PostgreSQL 17.12와 pgBackRest 2.60.1을 사용한다. 기존과 같은 Trivy DB에서 [OS 패키지 53행, 공지 0행](../../output/security-v51/1216-local/db-alpine/summary.json)을 확인했다. Alpine 3.25의 지원 종료 목록 경고가 있었고 OS 검사 범위 밖의 바이너리는 별도 검토한다. apk가 설치한 PostgreSQL 17 외에 공식 이미지의 /usr/local/bin/postgres 17.12가 우선 실행된다. libpq 패키지는 19.0-r1이다.

검증용 태그 eduops-db:alpine-review-1216으로 빌드하고 [격리 복구 시험](../ops/docker/verify-alpine-db.ps1)을 실행했다. AES-256-CBC 전체 백업을 새 데이터 볼륨에 복구해 결제 900과 첨부 메타데이터 1행이 남고 이후 결제 77이 제외됨을 확인했다. 합성 테이블만 사용했다. 시스템 로캘 경고가 있어 한글 정렬, 기존 DB의 논리 이관, 사용자 ID와 백업 경로 권한, 전체 앱 통합 복구는 미검증이다. 기존 데이터 볼륨에 후보 이미지를 연결하지 않는다. 후보를 제외하면 기존 구성으로 유지되며 DB 마이그레이션은 없다.

[OpenBao 릴리스](https://github.com/openbao/openbao/releases/latest) 조회 결과는 v2.7.3이었다. 기존 후보에서 OpenBaoLiveIT 2건이 통과했다. 암복호화 및 역할 분리 시험으로 go-jose 공지의 해소 여부를 판단할 수 없으므로 높음 2행은 계속 차단한다.

### 2026-12-16 로컬 이미지 재검사

Trivy 0.77.0, DB 갱신 12월 16일 04:06 KST. 웹만 새로 빌드하고 나머지는 로컬에 보관한 이미지를 검사했다. OpenBao는 OS와 Go 라이브러리, 그 외는 OS 패키지만 검사했다. 수치는 패키지별 공지 행 수다. 12월 15일 승인 자료의 11종 합계는 별도의 기록이다.

| 대상 및 검사 기록 | 패키지 행 | 심각 | 높음 | 판정 |
|---|---:|---:|---:|---|
| [웹 갱신 후](../../output/security-v51/1216-local/web-patched/summary.json) | 41 | 0 | 0 | 통과 |
| [DB](../../output/security-v51/1216-local/db/summary.json) | 152 | 2 | 78 | 차단 |
| [OpenBao](../../output/security-v51/1216-local/bao/summary.json) | 320 | 0 | 2 | 차단 |
| [앱](../../output/security-v51/1216-local/app/summary.json) | 140 | 0 | 0 | 통과 |
| [ClamAV](../../output/security-v51/1216-local/clamav/summary.json) | 39 | 0 | 0 | 통과 |

5종의 심각·높음 82행은 고유 공지 30개에 해당한다. 앱에는 중간 89행과 낮음 12행, ClamAV에는 중간 6행과 낮음 6행이 남았다. [검사 자료 체크섬](../../output/security-v51/1216-local/SHA256SUMS)은 웹 갱신 전후를 포함한다.

[웹 갱신 전](../../output/security-v51/1216-local/web/findings.csv)과 비교해 libcurl만 8.23.0-r0에서 8.24.0-r0으로 변경됐다. 중간 6행과 낮음 6행이 모두 사라졌다. 두 이미지에서 httpd -t가 통과했다. Trivy가 Alpine 3.25의 지원 종료 정보를 확인하지 못했으므로 지원 기간은 별도 확인한다. 웹 변경을 되돌리려면 Dockerfile.web에서 libcurl 갱신 단계를 제거하고 재빌드한다. DB 변경은 없다.

DB의 심각 공지 CVE-2023-45853과 CVE-2026-6653이 남아 있고 DB 보고서의 수정 버전 열은 비어 있다. OpenBao의 높음 2행과 함께 해결 여부를 재검증하기 전까지 운영 배포는 보류한다.

### 2026-12-16 보안 검사 자동화 점검

- 이미지 검사에서 빈 CSV, 잘못된 열 이름, 중복 열, 잘린 패키지 행이 정상으로 판정되는 문제를 재현하고 수정했다. 보고서 형식이 잘못되면 종료 코드 2로 차단한다. 정상 헤더가 있고 취약점이 0건인 결과는 허용한다. 로컬 회귀 시험 7건이 통과했고, 12월 15일 저장한 이미지별 보고서 16건을 다시 판정해 기존 심각도 기준과 모두 일치함을 확인했다. 새 이미지 검사는 별도로 필요하다.
- 기존 커밋 `7b152e6`의 [GitHub Actions 기능 검사](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49573924087)에서 295건이 통과했다. 이번에 추가한 보안 작업은 로컬에서 검증했으며 원격 실행은 남아 있다.
- 기존 앱 JAR의 Maven 라이브러리 90개와 개발용을 포함한 npm 의존성 266개에서 조회된 취약점은 0건이었다. 실행 의존성 170개 모두 라이선스 선언이 있었고 내장 고지문이 없는 19개는 별도 검토 대상이다.
- 새 Trivy DB로 `eduops-app:runtime-qa-v51`의 OS 패키지 140개를 검사했다. 심각·높음은 0건, 중간 89건, 낮음 12건이었다. 기존 OpenBao 후보 보고서의 높음 2건은 차단 판정을 확인하기 위해 사용했다.
- 배포 이미지 5종의 원격 검사와 차단 항목 해소 여부 확인 전까지 운영 배포는 보류한다. 변경을 되돌릴 때는 CI 설정과 검사 스크립트를 이전 버전으로 복구한다. DB 변경은 없다.

### 12월 15일 GitHub CI 구성 및 로컬 사전 검증

[워크플로](../../.github/workflows/ci.yml)와 [실행 범위](github_workflow.md)를 추가했다. GitHub에 푸시하거나 원격 실행한 기록은 아직 없다. 승인 대상 커밋에서 세 작업의 성공을 확인하기 전까지 배포 승인은 보류한다.

| 확인 항목 | 로컬 결과 |
|---|---|
| 문법 및 설정 | actionlint 1.7.12, 두 Bash 스크립트 구문, 비테스트 DB 주소 거부 확인 |
| 백엔드 | Java 21·Python 격리 환경에서 Maven 기본 시험 60건과 MigrationBridgeIT 1건 통과. 실패·오류·건너뜀 0건 |
| ClamAV | 호스트 루프백 자동 할당 포트에서 준비 응답 확인. 격리 Maven 시험은 별도 포트 13310으로 실행 |
| 결과 판정 | Surefire가 이관 시험 이름에 붙인 `(Path)`를 처리했다. 실제 보고서에서 필수 시험 2건을 확인하고 정상·오류 모의 사례 6건을 검증했다. |
| 배포 전 검사 | Windows 예시 경로로 Compose 구성 4종 확인. Python 3.12 임시 컨테이너에서 사전점검 회귀 시험 통과 |

로컬 Maven 검증은 캐시와 임시 이미지로 실행했다. GitHub 호스팅 환경의 Maven Wrapper 다운로드, Node 24 의존성 설치와 전체 작업 연결은 미검증이다. 프런트엔드·이관 도구·DB 업그레이드는 아래의 기존 로컬 결과를 참고한다. 운영 데이터 변경과 이미지 발행은 없었다.

### 12월 15일 프런트엔드 병렬 실행 및 자동 품질 검사

최종 로컬 실행에서 **37개 파일 200건이 한 번에 통과**했다. Vitest 실행 시간은 670.86초다. Git에 등록한 테스트 파일과 Vitest가 선택한 목록을 대조해 중복·누락이 없음을 확인했다. 테스트 제한 시간은 유지했고 자동 재시도는 사용하지 않았다.

- 일반 파일 35개를 최대 두 작업자로 실행한 후 교육 개설과 강사 지급 파일은 순서대로 실행한다. jsdom에서 지원하지 않는 스크롤바 가상 요소 조회만 별도 처리한다.
- 첫 조정 후 197건이 통과했다. 강사 지급의 세무구분, 정렬, 미확인 금액 사례에서 모의 응답의 화면 반영을 기다린 뒤 표 본문 셀의 역할과 표시 여부를 검증하도록 수정했다.
- 다음 실행에서는 로그인 후 교육 목록 표시 1건이 실패했다. 로그인 처리와 지연 로딩 완료를 기다리도록 변경했다. 이후 실행에서 남은 교육 페이지 이동 시간 초과 1건은 다음 버튼의 검색 범위를 줄이고 페이지 갱신을 기다리는 방식으로 조정했다.
- [실행 절차](../README.md)의 `npm run verify`에서 타입 검사와 전체 테스트가 통과했다. Windows의 기존 `dist/assets` 갱신 권한 오류로 빌드 단계에서 중단돼 쓰기 권한을 확보한 뒤 `npm run build`와 `npm run check:bundles`를 개별 실행해 통과했다. 최대 단일 JS는 374,782바이트이며 고지문 SHA-256은 이전 검증본과 일치했다.

원격 CI와 백엔드 동시 부하 조건에서의 반복 재현은 미확인이다. 업무 화면 구현, DB 스키마, 운영 설정은 변경하지 않았다.

### 12월 15일 배포 전 회귀 검사

**로컬 회귀 검사 통과 · 운영 반영 보류.** 같은 작업본에서 별도 코드 수정이나 테스트 제한 시간 변경 없이 재검증했다.

| 구분 | 결과 | 실행 범위 |
|---|---|---|
| 백엔드 | 60건 통과, 실패·오류·건너뜀 0건 | `ops/docker/verify-backend.ps1`, 오프라인 Maven verify, 임시 PostgreSQL 및 합성 서명을 사용하는 ClamAV |
| 프런트엔드 순차 재검사 | 37개 파일 200건 통과 | 9개 파일 89건과 28개 파일 111건을 각각 `npm run test:ci -- --maxWorkers=1`에 파일 목록을 지정해 실행 |
| 이관 도구 | Python 30건, Node.js 4건 통과 | `python -B -m unittest discover -s ops/migration/tests`, `node --test ops/migration/tests/check-candidates.test.mjs` |
| DB | V48 → V51 통과 | `ops/docker/verify-upgrade.ps1`에서 교재 결제 이관 시험 포함 |
| 프런트엔드 빌드 | 타입 검사, 배포 빌드, 번들 검사 통과 | 초기 JS 374,782바이트, gzip 122,225바이트. 최대 단일 JS 374,782바이트. 지연 로딩 및 고지문 검사 통과 |

첫 프런트엔드 실행은 다른 검사와 동시에 작업자 2개로 수행해 173건 통과, 27건 실패했다. 시간 초과, 요소 조회·표시 및 모의 응답 오류가 기록됐다. 백엔드 종료 후 실패 파일 전체와 나머지 파일 전체를 작업자 1개로 각각 재실행했다. 두 목록이 겹치지 않고 Git에 등록된 37개 파일과 일치했다. 병렬 실패 원인은 확정되지 않았다. 승인할 커밋에서 기본 병렬 설정으로 CI 재현 여부를 확인한다.

이번 집계는 기본 회귀 시험 범위다. 별도 실연동·성능 시험인 OpenBaoLiveIT, MigrationBridgeIT, RecoveryLiveIT, GridPerformanceIT는 이번 실행에서 다시 수행하지 않았다. 기존 격리 시험 기록과 운영 인수 결과는 구분한다. DB 변경은 합성 시험 환경에만 적용했으며 이번 결과 기록에 운영 스키마 변경이나 롤백은 필요 없다.

### 12월 15일 DB 자동 재시작 및 통합 복구 실측

[격리 훈련 절차](docker_deployment.md#격리-복구-훈련)에 따라 `eduops-db:review-v51-1215`, `eduops-bao:review-v51-p1`, `eduops-restic:review-v51-1215`를 사용했다. 각 시험은 로컬 Docker에서 합성 데이터로 한 번 실행했다.

**DB 볼륨 유지** — PostgreSQL 즉시 종료 요청 후 Docker의 `unless-stopped` 정책으로 한 번 재시작했다. 복구 종료 상태와 커밋된 900원 한 건을 다시 확인하기까지 22.095초가 걸렸다.

**새 컨테이너에 백업 복원** — 훈련 스크립트가 백업을 완료한 뒤 기존 임시 DB와 OpenBao를 중지했다. 중지 요청부터 복원된 첨부파일 다운로드 검증 종료까지 **247.447초**가 걸렸다. 이 절차는 담당자가 시작한다.

| 단계 | 경과 시간(초) | 확인 내용 |
|---|---:|---|
| pgBackRest 전체 백업 | 81.115 | 가상 PNG 등록 후 DB 전체 백업 |
| OpenBao Raft 스냅샷 | 3.605 | 키 저장소 스냅샷 생성 |
| restic 백업 및 전량 읽기 | 18.792 | 스냅샷과 암호화 첨부파일 백업·검사 |
| 복구 지점 설정 및 WAL 확인 | 2.927 | 지점 전 900원, 지점 후 77원, 원본 합계 977원 |
| 기존 컨테이너 중지 | 9.507 | 복구 전체 시간 측정 시작 |
| restic 복원 및 해시 확인 | 8.538 | 새 경로의 스냅샷과 파일 대조 |
| DB 복원 및 조회 | 36.379 | 900원 한 건, 첨부 메타데이터 한 건, 이후 77원 제외 |
| Raft 복원 및 봉인 해제 | 28.927 | 원래 훈련용 키로 해제 |
| 앱 다운로드 시험 | 164.094 | Maven 및 앱 기동, MockMvc 로그인, 원본 바이트와 DB의 SHA-256 일치 |

백업 3단계 합계는 103.512초이며 복구 지점 생성과 WAL 확인은 별도다. 복구 전체 시간은 독립 타이머로 측정해 밀리초 단위 단계 합과 소폭 차이가 있다. 앱 업로드·다운로드 테스트는 각 1건 통과했다. 단일 훈련 키, 모의 ClamAV 판정, 로컬 임시 저장소를 사용했다. 장애 탐지, 담당자 대응, 운영 데이터 규모와 실제 외부 접속은 포함하지 않았다. 운영 RPO·RTO 및 인수 승인은 미확인으로 유지한다.

### 12월 15일 일반 배포와 이관 검토 이미지 분리 검증

같은 소스에서 일반 후보 `eduops-app:runtime-qa-v51`과 이관 후보 `eduops-app:review-tools-qa-v51`을 빌드했다. 두 이미지의 앱 JAR SHA-256은 이전 검증본과 동일한 `c15062d3e2732a77c0cf074fdbf0c85c6c5ab57d05c3721ca04752464e57576f`다. [분리 검사](docker_deployment.md#일반-배포와-이관-검토-이미지-분리)에서 UID 10001, 일반 후보의 Python 및 이관 스크립트 부재, 이관 후보의 스크립트 4개 쓰기 제한을 확인했다. Compose 설정에서는 이관 전용 이미지 이름을 `eduops-app-review`로 구분했다.

| OS 검사 대상 | 패키지 | 심각 | 높음 | 중간 | 낮음 |
|---|---:|---:|---:|---:|---:|
| 일반 배포 | 140 | 0 | 0 | 90 | 12 |
| 이관 검토 | 149 | 0 | 0 | 114 | 12 |

[같은 검사 DB](../../output/security-v51/1215/runtime-split/summary.json)로 [패키지 목록](../../output/security-v51/1215/runtime-split/packages.csv)과 [공지 목록](../../output/security-v51/1215/runtime-split/findings.csv)을 대조했다. 일반 후보에서 Python 관련 7개와 media-types, netbase가 빠졌다. 중간 등급 차이 24행은 Python 고유 공지 6개에 해당한다.

두 후보 모두 강화 웹과 기존 검토용 DB에서 V51 스키마 변경, 실행 계정 DDL 제한, 준비 상태, SPA와 CSRF 프록시 검사를 통과했다. 일반 후보는 Grafana 지표 조회 및 장애·복구 알림을, 이관 후보는 합성 데이터의 권한, 승인·반려, 충돌, 결과 대조 및 감사 이력을 검증했다. 운영 서비스는 변경하지 않았다. DB 등 다른 구성 요소의 잔여 공지와 고지 승인 과제가 있어 11주차는 4/5를 유지한다.

### 12월 15일 Java 실행환경과 Python 이관 도구

`eduops-app:migration-qa-v51`의 이미지 ID를 기존 OS 검사와 대조했다. [파일 해시와 예외 기록](../../output/security-v51/1215/java-python/manifest.json), [고지문 186개](../../output/security-v51/1215/java-python/notices.zip)를 별도로 보관했다. 앞선 앱 OS 집계에 포함된 Python 공지는 중복 가산하지 않는다.

#### Temurin 21.0.13.1+2

- [공식 배포본](https://github.com/adoptium/temurin21-binaries/releases/tag/jdk-21.0.13.1%2B2)의 압축 파일 SHA-256을 기존 출처 기록과 대조했다. 링크 대상 내용을 포함한 257개 파일 경로 중 256개가 일치했다. 고지문 179개가 모두 일치했다.
- 차이가 난 `lib/server/classes.jsa`는 이미지 빌드 이력에 `java -Xshare:dump` 단계가 있다. `java -Xshare:on -version`으로 공유 캐시를 사용한 기동을 확인했다. 별도 기반 이미지가 로컬에 없어 캐시 자체의 독립 비교는 하지 못했다.
- OpenJDK의 [10월 20일](https://openjdk.org/groups/vulnerability/advisories/2026-10-20), [10월 21일](https://openjdk.org/groups/vulnerability/advisories/2026-10-21), [10월 24일](https://openjdk.org/groups/vulnerability/advisories/2026-10-24), [11월 17일](https://openjdk.org/groups/vulnerability/advisories/2026-11-17) 공지에 명시된 Java 21 영향 버전 상한은 각각 21.0.12.1, 21.0.13, 21.0.13.0.2, 21.0.13.0.3이다. 검증본은 네 범위 밖이다. 이 비교는 해당 공지에 한정한다.

#### Ubuntu 26.04 Python 3.14.4

- [관련 패키지 7개](../../output/security-v51/1215/java-python/packages.csv)의 저작권 원문을 확보했다. 패키지 검증에서 문서와 매뉴얼 일부가 생략됐으며 그 외 차이는 보고되지 않았다. 이미지의 이관 스크립트 4개가 작업본과 일치했고 격리 모드에서 추가 Python 배포 패키지가 조회되지 않았다. 읽기 전용 컨테이너에 합성 테스트만 연결해 30건 모두 통과했다.
- [중간 등급 24행](../../output/security-v51/1215/java-python/findings.csv)은 4개 패키지에 반복된 6개 공지다. Ubuntu의 resolute용 python3.14 상태는 [0864](https://ubuntu.com/security/CVE-2026-0864), [11940](https://ubuntu.com/security/CVE-2026-11940), [12345](https://ubuntu.com/security/CVE-2026-12345), [19445](https://ubuntu.com/security/CVE-2026-19445), [19553](https://ubuntu.com/security/CVE-2026-19553), [7210](https://ubuntu.com/security/CVE-2026-7210) 모두 `needed`였다. 설치 버전과 저장소 후보는 모두 `3.14.4-1ubuntu0.2`였다.
- 일반 배포는 기존 빌드 기본값 `MIGRATION_REVIEW=false`를 유지하고 최종 이미지에서 Python 제외 여부를 확인한다. 이관 검증본은 수정 패키지 배포 후 재빌드·재검사한다. 실제 입력에 대한 영향 검토와 배포 고지 승인 전까지 운영 반영은 보류한다.

### 12월 15일 OpenBao·Grafana·Alertmanager 호환성 재검증

GitHub 최신 정식 릴리스 조회 결과는 [OpenBao 2.7.3](https://github.com/openbao/openbao/releases/tag/v2.7.3), [Grafana 13.4.0](https://github.com/grafana/grafana/releases/tag/v13.4.0), [Alertmanager 0.35.1](https://github.com/prometheus/alertmanager/releases/tag/v0.35.1)로 검토본과 같았다. 제품 버전은 유지했다. OpenBao와 Alertmanager는 [기존 검사 이미지 ID](../../output/security-v51/1215/current/summary.json)와 일치해 공지 집계를 재사용했다.

| 검증 대상 | 심각 | 높음 | 확인 결과 |
|---|---:|---:|---|
| OpenBao | 0 | 2 | Transit 왕복 및 역할 분리·필드 바인딩 통합 검사 2건 통과 |
| Grafana OS 갱신본 → Tempo 제외 후보 | 0 → 0 | 2 → 0 | Prometheus의 두 up 지표와 pg_up 조회 성공 |
| Alertmanager | 0 | 2 | 임시 수신기에서 장애 발생과 복구 알림의 시작 시각 일치 |

[Grafana 후보 검사](../../output/security-v51/1215/metrics/summary.json)는 이전과 같은 Trivy 이미지와 DB를 사용했다. [패키지](../../output/security-v51/1215/metrics/packages.csv)는 1,983행에서 1,906행으로, [공지](../../output/security-v51/1215/metrics/findings.csv)는 147행에서 136행으로 줄었다. 제외된 행은 모두 Tempo 실행 파일에 속한다. 중간 15행과 미정 121행이 남았다. [검증 절차](docker_deployment.md#prometheus-전용-grafana-비교-검사)는 Prometheus만 연결한다. 운영에서 Tempo가 필요하면 기존 전체 이미지를 유지한다.

[OpenBao 의존성](https://github.com/openbao/openbao/blob/v2.7.3/go.mod)의 go-jose v3.0.5와 v4.1.4, [Alertmanager 의존성](https://github.com/prometheus/alertmanager/blob/v0.35.1/go.mod)의 x/net v0.61.0에 대해 [높음 4행](../../output/security-v51/1215/current/priority.csv)이 남았다. 관련 공지는 CVE-2026-116587과 CVE-2026-78661이다. 수정본 반영 여부를 후속 릴리스에서 재검토한다. 실제 경보 수신처와 운영 데이터 소스는 검증 범위 밖이며 운영 반영은 보류한다.

### 12월 15일 최신 웹 화면을 포함한 강화 후보 재검증

기존 11개 이미지 점검의 웹 태그를 기준으로 별도 후보 `eduops-web:roles-hardened-v51`을 만들었다. 아래 종합 점검과 같은 Trivy 이미지와 DB를 사용했다. [검사 기록](../../output/security-v51/1215/hardened/summary.json), [패키지 목록](../../output/security-v51/1215/hardened/packages.csv), [공지별 결과](../../output/security-v51/1215/hardened/findings.csv)를 보관했다.

| OS 검사 대상 | 심각 | 높음 | 중간 | 낮음 | 미정 |
|---|---:|---:|---:|---:|---:|
| 웹 조정 전 | 1 | 59 | 110 | 132 | 16 |
| 웹 조정 후 | 0 | 53 | 101 | 128 | 16 |
| DB 재검사 | 2 | 77 | 200 | 183 | 21 |

웹은 login.defs와 passwd를 갱신하고 mod_proxy_html, mod_xml2enc 및 libxml2를 제거했다. [정적 파일 49개와 Apache 설정 29개의 SHA-256](../../output/security-v51/1215/hardened/web-files.sha256)이 전후 일치했다. Apache 구성 검사와 [격리 검증](docker_deployment.md#최신-웹-화면을-유지한-패키지-조정-검증)에서 V51 이관, 실행 계정 DDL 제한, SPA 및 CSRF 프록시, HTTPS 갱신 알림 6건과 인계 후 4건·2건 배분, 7개 역할 검사와 추가 권한 계정의 XLSX 양식 6종 차단을 확인했다.

DB는 동일 이미지에서 패키지 152행과 공지 483행이 그대로였다. 임시 컨테이너의 Bookworm 저장소 조회에서 libxml2와 zlib1g 모두 설치 버전이 후보 버전과 같았다. PostgreSQL 17과 pgBackRest가 두 패키지 모두에 의존하므로 유지했다. 웹에서 해소한 libxml2 공지도 DB에 남아 고유 심각 공지는 여전히 2개다.

**운영 반영 보류.** 검사는 완료됐고 심각·높음 잔여 항목으로 종료 코드는 1이다. 운영 Apache 모듈 사용 여부와 DB 수정본 또는 예외 승인 근거를 확인해야 한다. 기본 Compose와 운영 태그는 변경하지 않았다.

### 12월 15일 검증 이미지 및 오픈소스 종합 점검

**운영 반영 보류 · 11주차 4/5 유지.** 로컬 검증 이미지 5개를 검사하고 백업·모니터링 후보 6개는 로컬 이미지 ID, Trivy 실행 이미지와 DB 버전이 일치하는 기존 결과를 사용했다. Trivy 0.77.0의 DB 갱신 시각은 12월 14일 19시 30분 UTC다. 운영 배포 조합은 미확정이다.

| 대상 | 검사 범위 | 심각 | 높음 |
|---|---|---:|---:|
| 앱 migration-qa-v51 | OS | 0 | 0 |
| 웹 roles-qa-v51 | OS | 1 | 59 |
| DB review-v51-1215 | OS | 2 | 77 |
| ClamAV 1.5.5 | OS | 0 | 0 |
| OpenBao review-v51-p1 | OS 및 내장 라이브러리 | 0 | 2 |
| Grafana 및 Alertmanager | OS 및 내장 라이브러리 | 0 | 4 |
| restic, Prometheus, 노드·PostgreSQL 내보내기 도구 | OS 및 내장 라이브러리 | 0 | 0 |

[이미지별 집계](../../output/security-v51/1215/current/summary.json)와 [패키지 3,634행](../../output/security-v51/1215/current/packages.csv)을 대조했다. [전체 결과 1,155행](../../output/security-v51/1215/current/findings.csv) 중 [우선 검토 145행](../../output/security-v51/1215/current/priority.csv)은 심각 3행과 높음 142행이다. 이미지·패키지·바이너리에 걸쳐 반복된 공지 ID를 한 번씩 세면 심각 2개와 높음 44개다.

1. 웹과 DB의 libxml2(CVE-2026-6653), DB의 zlib1g(CVE-2023-45853)는 검사 결과에 수정 버전이 없다. 아래 12월 15일 패키지 조정에서 심각 0행을 기록한 웹 후보는 이전 화면을 담고 있다. 최신 화면을 포함해 같은 조정을 재검증하고 DB는 배포판 판정 및 예외 승인 근거를 남긴다.
2. 높음 중 수정 버전 표시가 있는 5행은 OpenBao의 go-jose/v4, Grafana의 Tempo 플러그인 2행, Alertmanager와 amtool의 x/net이다. 상위 제품의 갱신 후보를 확인하고 OpenBao의 go-jose/v3도 별도로 재검사한다.
3. ClamAV의 Alpine 버전에 대해 검사 도구가 지원 종료 목록과 저장소 정보 관련 경고를 냈다. 등급 미정 항목, JRE와 이관용 Python 도구의 별도 점검, 최종 이미지 재검사와 잔여 위험 승인도 남아 있다.

앱 JAR에서 확인한 [Maven 90개 OSV 조회](../../output/security-v51/1215/current/osv.json)와 [잠금 파일 기준 npm 266개 감사](../../output/security-v51/1215/current/npm-audit.json)에서 보고된 항목은 각각 0건이다. [실행 의존성 명세](../../output/security-v51/1215/current/application.cdx.json) 170개에 라이선스 선언이 있고 웹 실행 의존성 80개는 이미지 고지문에서 대조했다.

[고지 검토용 자료](../../output/security-v51/1215/current/notices.zip)에 백엔드 71개의 내장 고지 파일 137개와 별도 소스 검토 기록, 웹 고지문, OS 저작권 원문 및 기존 비교 후보 자료를 모았다. 내장 파일은 [해시 목록](../../output/security-v51/1215/current/backend-notices.json)과 일치했다. 나머지 19개는 소스 검토 당시 패키지 식별자와 JAR 해시가 일치했다. 라이선스 필드가 빈 OS 21행은 저작권 원문을 확보했고 Go 3,097행은 모듈 중복 제거와 고지 의무 검토가 남아 있다. 배포용 고지문은 최종 구성에 맞춰 확정한다. [점검 파일 SHA-256](../../output/security-v51/1215/current/SHA256SUMS)으로 자료를 검증할 수 있다.

### 12월 28일 플랫폼 갱신 알림 사전 대조

한국 시간 오전 8시 동기화가 끝난 뒤 [조회 전용 SQL](../ops/check-renewal-delivery.sql)을 계약과 업무를 조회할 수 있는 계정으로 실행한다. 예를 들어 저장소 루트에서 접속 대상이 설정된 psql로 다음 명령을 사용한다.

```powershell
psql -X -v ON_ERROR_STOP=1 -c "BEGIN READ ONLY" -f eduops_v31/ops/check-renewal-delivery.sql -c "COMMIT"
```

현재 계약 종료일을 기준으로 기한이 도래한 60·30·7일 전 업무를 구분한다. 종료 7일 전 계약은 세 행에 각각 한 번씩 포함된다. 출력은 업무일과 기한별 건수로 제한한다. 각 업무는 아래 순서에서 처음 해당하는 항목에 한 번만 집계한다.

| 결과 | 확인할 내용 |
|---|---|
| missing | 현재 종료일에 맞는 알림이 없음. 동기화 실행과 계약 변경 시각 확인 |
| wrong_date | 업무 기한과 종료일 기준 계산값 불일치 |
| completed | 완료 이력. 담당자 변경 후에도 이전 담당자를 유지 |
| other_status | 자동 인계 대상 외 상태. 처리 경위 확인 |
| unassigned | 계약 또는 업무의 담당자가 비어 있음 |
| wrong_owner | 미완료 업무와 계약 담당자가 다름 |
| assigned | 미완료 업무의 담당자와 기한 일치 |

운영 자료는 조회하지 않았다. [격리 PostgreSQL 시험](../ops/docker/verify-renewal-delivery.py)에서 빈 목록과 합성 계약 9건을 검증했다. [회귀 테스트](../ops/github/tests/test_renewal_delivery.py)는 제외 상태, 인계 상태와 기한 목록을 실제 매퍼와 대조한다. 집계는 계정의 화면 접근과 실제 수신을 증명하지 않는다. 대상 0건도 수신 확인으로 인정하지 않는다. 담당자 확인 전까지 5주차 4/5를 유지한다.

### 12월 15일 플랫폼 계약 갱신 알림 및 인계

[격리 예약 작업 검사](docker_deployment.md)에서 검증 서버의 실행 간격을 3초로 설정했다. 임시 DB의 계약 7건 중 종료 60일·30일·7일 전 계약에 각각 1·2·3건의 업무가 생성됐다. 61일 전·종료일 경과·취소·종료일 미정 계약에는 생성되지 않았다. 여러 차례 실행 후에도 6건의 기한과 담당자가 일치했다.

TLS 1.3 Chromium에서 가상 담당자가 본인 업무 6건을 조회하고 1건을 완료했다. 종료 7일 전 계약의 담당자를 임시 DB에서 변경한 뒤 기존 담당자에게는 완료 건을 포함한 4건이 남았고 새 담당자에게 미완료 2건이 표시됐다. 완료 감사 기록 1건을 대조했다. 기관 범위가 없는 조회 계정의 계약과 업무는 모두 0건이었다.

운영 DB, 스키마와 기본 실행 시각은 변경하지 않았다. 운영 환경에서 오전 8시 실행 후 [실제 담당자의 수신 확인](user_manual.md)이 남아 있어 5주차 4/5, 전체 48/60, 프로그램 38/40을 유지한다.

### 12월 15일 세무 검토 금액과 신고·납부 검증

[격리 세무 검사](docker_deployment.md)에서 개인 2종, 부가세 별도·포함, 면세의 가상 입력 9건을 저장하고 재조회했다. 실지급액 ±1원 오류 18건과 총지급액 과다 입력 9건을 모두 거부했다. 미승인 규칙, 원 미만 세액, 공급가액 누락, 면세 유형의 부가세 입력도 차단했다.

가상 지급 2건에서 동일 키 동시 신고와 서로 다른 키 동시 납부를 검증했다. 신고 전 납부, 귀속월 불일치, 미래 처리일, 증빙 미확인, 미지급 및 원천징수액 0원인 건의 신고가 거부됐다. 신고·납부 원장 2건과 처리 이력 4건, 성공 감사 기록 4건을 대조했다. 납부 기록 후 이체 취소 시 기존 기록이 보존되고 재검토가 필요하다고 표시됐다. TLS 1.3 Chromium에서 정산·승인·감사 역할별 화면 검사도 통과했다.

검사 설정과 가상 자료만 추가했다. 운영 DB 변경이나 복구 작업은 없다. 담당자가 입력한 금액의 정합성을 검증했으며 확정 세율과 절사 예외에 대한 현업 승인은 남아 있다. 6주차 4/5, 전체 48/60, 프로그램 38/40을 유지한다.

### 12월 15일 강사료 지급 권한 분리와 동시 처리

[격리 지급 검사](docker_deployment.md)에서 본인 외 제출, 요청자의 자기 승인, 세무 검토·계좌 버전 누락 상태의 승인, 승인자의 이체 확인·취소가 거부됐다. 요청자에게 승인 역할을 함께 부여한 상태에서도 자기 승인이 차단됐다.

두 세션이 동시에 요청한 7개 단계 중 제출·승인·부분 이체·최종 취소는 동일 키로 같은 결과를 반환했다. 검토·잔액 이체·첫 취소는 서로 다른 키로 한 건만 성공했다. 7개 단계 모두 원래 키의 동일 요청 재시도는 성공하고 변경된 요청과 이전 버전의 새 요청은 거부됐다.

가상 이체 확인 50,000원과 67,000원을 각각 취소한 뒤 순지급액은 0원이고 지급 건은 승인 상태로 복귀했다. 원장에 원본 2건과 취소 2건이 남았고 성공 감사 기록 11건의 작업과 계정이 일치했다. TLS 1.3 Chromium에서 정산·승인·감사 담당자의 버튼과 이력 노출 검사를 통과했다.

검사용 설정과 데이터만 추가했고 운영 DB 스키마는 변경하지 않았다. 실제 금융기관 송금·취소와 확정 세무 정책 검증은 포함하지 않는다. 전체 48/60, 프로그램 38/40을 유지한다.

### 12월 15일 교재·강사·플랫폼·지급 초안 권한

[격리 검사](docker_deployment.md)의 가상 계정 7개로 교재 주문 초안, 강사 기본 정보, 플랫폼 계약, 강사료 지급 초안을 검사했다. 등록·수정 56건 중 25건이 성공해 계정별 감사 기록과 일치했고 31건은 차단됐다. 운영 직원이 플랫폼 매출 또는 지급 기본금액을 포함해 등록한 2건도 차단됐다.

일반 열 4종과 재무 열 3종의 CSV 요청 49건 중 23건이 허용되고 26건은 거부됐다. 총 API 판정 107건이 예상과 일치했다. 별도로 TLS 1.3 환경의 Chromium에서 권한별 등록·수정 버튼과 다운로드 동작을 확인했다. 운영 직원이 내려받은 파일에 가상 재무 금액이 포함되지 않았다.

검사 스크립트와 가상 데이터만 추가했다. 운영 DB 스키마와 권한표 변경은 없다. 원복 시 추가 검사 옵션을 사용하지 않으면 된다. 실제 지급 승인·송금과 현업 권한표 승인은 포함하지 않았다. 전체 48/60, 프로그램 38/40을 유지한다.

### 12월 15일 교육 변경과 파일 다운로드 권한

[역할별 격리 검사](docker_deployment.md)에서 기본 7개 역할로 교육 개설 등록·수정 및 회차 추가·수정·삭제를 실행했다. 35건 중 슈퍼관리자·관리자·운영 직원의 15건이 성공해 감사 기록과 일치했고 나머지 20건은 403으로 거부됐다. 회차 삭제는 교육 수정 권한을 사용한다. 교육 개설 자체를 삭제하는 API는 없다.

교육 목록의 과정명·매출 열 CSV 14건 중 7건이 허용되고 7건이 거부됐다. XLSX 양식 6종은 슈퍼관리자에게만 제공됐다. 기본 7개 역할에 엑셀 권한을 추가한 조회 직원 조합까지 총 48건 중 6건을 내려받아 파일 구조를 검사하고 42건의 차단을 확인했다. Chromium에서 작업 버튼 노출, 실제 CSV와 교육 XLSX 다운로드, 운영 직원 CSV의 가상 매출액 제외를 확인했다.

검증용 데이터와 스크립트만 변경했다. 운영 권한 및 DB 스키마 변경은 없다. 교재·강사·플랫폼·지급 등 다른 업무의 변경 권한과 현업 승인 여부는 이 결과에 포함하지 않는다.

### 12월 15일 역할별 화면과 조회 권한

V51 기본 7개 역할과 엑셀 조회·실행 권한을 추가한 조회 직원 1개 조합으로 [HTTPS 브라우저 검사](docker_deployment.md)를 실행했다. 8개 조합의 메뉴 14개와 조회 API 6개를 대조했다. 제한된 관리자 주소 직접 접근 30건에서 403 안내를 확인했고 데이터 표가 나타나지 않았다. 슈퍼관리자 로그아웃 뒤 조회 직원으로 전환해 가상 지급 합계와 이관 검토 대상이 화면에 남지 않는지 확인했다.

엑셀 권한을 임의로 부여했을 때 일반 역할에 업로드 화면이 열릴 수 있어 프런트엔드의 공통 권한 검사에 슈퍼관리자 조건을 추가했다. 서버의 기존 역할 제한은 유지했다. 수정 후 임시 조회 직원에게 두 권한을 추가해도 엑셀 업로드와 이관 검토 메뉴가 숨겨졌으며 두 화면과 조회 API 모두 접근을 거부했다. 타입 검사와 관련 프런트엔드 테스트 19건이 통과했다. DB 변경은 없고 이전 웹 이미지로 복귀할 수 있다. 실제 역할별 업무 승인과 전체 쓰기·다운로드 권한 검사는 별도다.

### 12월 15일 관리자 이관 검토 연동

슈퍼관리자 화면에서 행별 승인·반려, 증빙 ID와 이력 조회, 이관 전후 비교를 연결했다. 백엔드 회귀 60건, 화면 테스트 5건, Python 회귀 30건이 통과했다. 별도 격리 환경에서 Java가 실제 Python 도구를 호출해 가상 배치의 승인 저장과 비교를 수행한 통합 테스트 1건도 통과했다. 프런트엔드 타입 검사·빌드·번들 검사와 Compose 설정 검사를 마쳤다.

### 12월 15일 이관 검토 Docker 이미지 기동과 API 검사

추가 Compose 설정으로 앱·웹 이미지를 빌드하고 로컬 `migration-qa-v51` 태그로 [격리 검사](docker_deployment.md)를 실행했다. PostgreSQL V51 적용과 실행 계정 DDL 제한, OpenBao·ClamAV 연동 환경의 준비 상태, Apache 웹·API 응답을 확인했다. 가상 배치 전용 볼륨에서 앱의 원본 쓰기가 차단되고 이력 쓰기가 허용됐다.

비로그인 요청 401, CSRF 누락 403, 중복 순번 409를 확인했다. 반려 후 재승인 이력과 각 성공 감사 기록을 확인했다. 교육 13건·지급 26건 일치, 지급 1건·26원 누락, 잘못된 결과 파일 구분 검사가 통과했다. 새 DB 마이그레이션은 없다.

### 12월 15일 Chromium 관리자 업무 검증

로컬 HTTP에서 Chromium 159.0.8154.6으로 [브라우저 검사](docker_deployment.md)를 실행했다. 가상 슈퍼관리자 로그인과 메뉴 진입, 증빙·기관 누락 안내, 반려, 두 번째 탭의 중복 저장 차단과 재조회, 재승인, 새로고침 후 2차 승인 매핑 확인, 로그아웃이 통과했다. DB에서 반려와 승인 성공 기록을 각각 1건 확인했다. 별도 로그인으로 교육·지급 모두 차이 0건·0원, 지급 26번 1시트 2행 누락 시 −1건·−26원, 잘못된 결과 파일 경고를 확인했다.

### 12월 15일 HTTPS 세션 유지와 만료

[HTTPS 검사](docker_deployment.md)에서 임시 인증서와 TLS 1.3 연결을 확인했다. Chromium에서 새로고침 후 로그인이 유지됐고 로그아웃 후 두 번째 탭의 재조회는 401로 거부됐다. 1분으로 단축한 검사에서 35초 간격 조회 두 번이 성공하고 65초 유휴 후 재조회가 거부됐다. 별도 환경에서 기본 15분 설정으로 15분 5초 대기 후 첫 조회가 401로 거부되고 로그인 화면으로 전환됐다. 두 경우 모두 재로그인, 이관 검토와 감사 기록 검사가 통과했다. 요청 없이 열린 화면이 즉시 잠기는지는 검증 범위에서 제외했다.

운영 도메인과 인증서 체인·갱신, 운영 호스트의 바인드 마운트·SELinux 권한, 실제 원본·증빙 대조와 현업 승인은 남아 있다. 10주차 2/5, 전체 48/60, 프로그램 38/40을 유지한다. [검토 환경 설정과 중단 절차](migration_review.md)를 참고한다.

### 12월 15일 미매칭 결정 등록과 이관 결과 대조

[오프라인 검토 도구](migration_review.md)에 가상 교육 13행과 지급 26행을 입력해 반려 후 재승인, 증빙 식별자 누락, 승인 순번 충돌, 원본 및 승인 이력 변경을 검사했다. 지급액 1원과 2원을 맞바꾼 경우 합계가 같아도 두 행의 차이를 검출했다. 26원 지급 한 건을 누락하면 지급 차이는 −1건·−26원이고 교육 집계는 그대로였다. 신규 8건을 포함해 Python 30건과 Node 4건이 통과했다.

검토 파일에 기록된 승인자의 실권한·증빙 확인과 운영 DB 내역 추출은 별도 절차다. 실제 원본과 이관 결과를 대조하지 않았으며 10주차는 2/5로 유지한다. DB 스키마 변경은 없다. 이전 검사기만 사용할 경우 새 도구 실행을 중지하고 검토 이력은 보관한다.

### 12월 15일 이관 행 분류와 매칭 후보 검증

[행 분류 및 대조 절차](migration_review.md)에 따라 합성 파일에서 합계·메모·특강, 미매칭, 동명이인, 복수 강사, 과정 버전 충돌, 반복 헤더, 병합·수식 셀을 검사했다. 한 행에 문제가 여러 개 있어도 검토 행 수는 한 번만 집계했다. 신규 10건과 기존 원본 검사 12건, 참조본 대조 4건이 통과했다. 실제 시트 양식과 승인 마스터는 대조하지 않았다. DB 및 스키마 변경은 없으며 10주차는 2/5로 유지한다.

### 12월 15일 원본 시트 및 강사료 차수 검사

[읽기 전용 원본 검사](migration_review.md)에서 합성 XLSX·ZIP 테스트 12건과 기존 참조본 대조 단위 테스트 4건이 통과했다. 시트 13개와 파일 26개의 수량이 일치해도 누락과 중복이 함께 있는 경우, 같은 그룹의 중복 차수, 파일명 차수 불일치 및 재압축 사본을 검출했다. 기준 목록 없이 실행하면 검토 대기로 남긴다. 실제 원본과 승인 목록은 대조하지 않았으므로 10주차는 2/5를 유지한다. 운영 DB와 스키마 변경은 없다.

### 12월 15일 교재 결제 이관 검증

[가상 원본 매핑 검증](migration_review.md)에서 합계가 같은 행별 금액 오류, 원본 합계 차이, 저장 도중 이력 누락을 검출했다. V48~V51 업그레이드 및 결제 이관 검사와 후보 대조 단위 테스트 4건이 통과했다. 신규 결제 연결에는 원본 금액 열이 필요하다. 기존 적용 배치는 원래 매핑으로 재실행할 수 있다. 영구 스키마 변경은 없다. 실제 원본·차수, 미매칭 증빙 승인 및 실데이터 이관 전후 금액 대조는 남아 있어 10주차는 2/5로 유지한다.

### 12월 15일 모니터링 경보 연동과 잔여 항목 검토

[격리 연동 검사](docker_deployment.md#격리-지표-수집과-경보-수신-검사)가 통과했다. 14일 앱 p1, 15일 DB·웹·Grafana 검수본을 사용했다. 첫 실행에서는 검수 쿼리의 PromQL 합집합이 같은 대상의 두 지표 중 하나를 제외했다. 지표명 선택자로 변경한 뒤 Grafana 프록시를 통해 앱 up, Exporter up, pg_up이 각각 1임을 확인했다. 임시 Exporter 중지 후 Alertmanager에서 내부 웹훅으로 firing을 전달했고 재기동과 지표 복귀 후 같은 시작 시각의 resolved를 수신했다. promtool에서 규칙 두 개의 문법, 일시적인 수집 중단, DB 연결 실패, 중복 억제 및 정상 복귀 사례를 검증했다.

실제 운영 수신 경로와 외부 장애 감시, 운영 담당자의 수신 확인은 남아 있다. 운영 서버나 DB 스키마는 변경하지 않았다. 검수용 Alertmanager는 운영 후보로 승인하지 않았다. 11주차와 12주차 점수는 각각 4/5와 2/5로 유지한다.

- Grafana 내장 Tempo의 bcfe9f230c1d와 수정 릴리스 [v2.10.2](https://github.com/grafana/tempo/compare/v2.10.2...bcfe9f230c1d), [v2.10.3](https://github.com/grafana/tempo/compare/v2.10.3...bcfe9f230c1d)는 모두 이력이 갈라져 있었다. 공급사의 Tempo 서버 공지와 내장 플러그인의 실제 영향 범위를 구별해야 한다. 수정 포함 여부를 확정할 수 없어 높음 2건을 유지했다.
- [Alertmanager 0.35.1 검사](../../output/security-v51/1215/alertmanager/findings.csv)는 Go 실행 파일 2개에서 높음 2행, 중간 2행, 미분류 18행을 보고했다. 높음은 동일한 CVE-2026-78661이 alertmanager와 amtool 양쪽에 집계됐다. 검사기는 golang.org/x/net 0.61.0의 수정 버전으로 0.62.0을 표시했다. 검사 종료 코드는 1이다. [버전별 라이선스와 고지](../../output/security-v51/1215/alertmanager/licenses.json)를 별도로 보관했다.
- [미분류 검토표](../../output/security-v51/1215/go-unknown.csv)는 OS 갱신본 Grafana·restic, Prometheus, 두 Exporter와 시험용 Alertmanager의 190행을 공지 7개, 패키지·버전 조합을 포함한 19행으로 정리했다. [Go 릴리스 기록](https://go.dev/doc/devel/release)과 [Go 보안 공지](https://pkg.go.dev/vuln/GO-2026-5932)를 참고해 수정 의존성이 포함된 공식 이미지로 재검사한다. 심각도 미분류를 해결로 간주하지 않는다. DB·웹 OS 항목은 이 표에 포함하지 않았다.

### 12월 15일 JRE·모니터링·백업 검수

**운영 반영 보류.** 모니터링 이미지 태그가 미정이어서 공식 릴리스에서 로컬 비교 후보를 선정했다. 운영 Compose, 호스트 설치본, DB 및 기존 백업 저장소는 변경하지 않았다. [재검사 절차](docker_deployment.md#모니터링과-백업-도구-재검사)와 [검사 DB 시각 및 이미지 ID](../../output/security-v51/1215/runtime/summary.json)를 기록했다. Trivy 0.77.0의 12월 14일 19:30 UTC DB로 집계한 [패키지](../../output/security-v51/1215/runtime/packages.csv)와 [발견 내역](../../output/security-v51/1215/runtime/findings.csv)은 실행 파일마다 행이 생기므로 같은 공지가 반복될 수 있다. 미분류는 UNKNOWN이다.

| 이미지 | 심각 | 높음 | 중간 | 낮음 | 미분류 |
|---|---:|---:|---:|---:|---:|
| restic 0.18.0 | 7 | 80 | 116 | 39 | 9 |
| restic 0.20.0 | 0 | 7 | 11 | 10 | 9 |
| restic 0.20.0 OS 갱신본 | 0 | 0 | 0 | 0 | 9 |
| Prometheus 3.17.0 | 0 | 0 | 0 | 0 | 16 |
| Node Exporter 1.13.1 | 0 | 0 | 0 | 0 | 9 |
| PostgreSQL Exporter 0.21.1 | 0 | 0 | 0 | 0 | 9 |
| Grafana 13.4.0 | 0 | 9 | 27 | 10 | 129 |
| Grafana 13.4.0 OS 갱신본 | 0 | 2 | 16 | 0 | 129 |

8개 이미지의 패키지 4,833행과 발견 내역 653행을 원본 집계와 대조했다. 버전 미표시 79행은 빈칸으로 남겼다. [체크섬 21건](../../output/security-v51/1215/runtime/SHA256SUMS)은 runtime 디렉터리 기준이다. 기존 OS 전용 내보내기도 263개 패키지와 780개 발견 내역, 요약 파일이 이전 결과와 바이트 단위로 일치했다.

Grafana의 높음 등급 2건은 내장 Tempo 데이터 소스의 Go 모듈에 연결된다. 공급사 [CVE-2026-21728](https://grafana.com/security/security-advisories/cve-2026-21728/) 및 [CVE-2026-28377](https://grafana.com/security/security-advisories/cve-2026-28377/) 공지의 대상은 Tempo다. 플러그인에 포함된 코드의 실제 영향은 미확정이다. 예외 처리하지 않았으며 갱신본 검사 종료 코드는 1이다. 미분류 항목과 함께 정식 후보에서 재검토한다. 11주차는 4/5로 유지한다.

#### JRE와 백업

- 앱 p1의 [Temurin 21.0.13.1+2](https://adoptium.net/news/2026/11/eclipse-temurin-8u514-110331-170211-210131-25051-27011-available)는 공식 Linux x64 JRE 다운로드의 공개 SHA-256을 검증한 뒤 실행 파일, JVM, 모듈 및 release 파일을 [대조](../../output/security-v51/1215/runtime/licenses/jre-origin.json)했다. 4개 모두 일치했다. 49개 모듈의 LICENSE 경로, [GPL 및 Classpath 예외](../../output/security-v51/1215/runtime/licenses/JRE-LICENSE.txt), [조립 예외](../../output/security-v51/1215/runtime/licenses/JRE-ASSEMBLY_EXCEPTION.txt)를 확인했다. 해시 비교는 배포본 일치 확인용이며 JRE 자체의 모든 보안 공지 검토는 남았다.
- 검수 DB의 pgBackRest 2.60.1은 [설치 패키지 고지](../../output/security-v51/1215/runtime/licenses/pgbackrest-copyright.txt)에 MIT가 명시돼 있다. 기존 DB 패키지 검사에서 pgbackrest 이름으로 보고된 행은 없었다. 공유 라이브러리의 잔여 항목은 DB 평가에 포함한다.
- 기존 restic 0.18.0의 Alpine 3.21.3은 검사기가 지원 종료로 표시했다. 0.20.0은 실행 파일 해시를 유지하고 Alpine 패키지를 갱신했다. 공식 0.20.0과 갱신본 모두 별도 합성 저장소에서 전체 데이터 검사, 파일 복원, pgBackRest 시점 복구, OpenBao Raft 복원 및 앱 다운로드를 통과했다. 기존 저장소의 업그레이드 호환성은 미확인이다.

#### 모니터링과 라이선스

Prometheus 설정은 promtool 문법 검사를 통과했다. 두 Exporter와 Prometheus는 OS가 식별되지 않아 Go 실행 파일 범위만 확인했다. 실제 호스트의 Node Exporter, 지표 수집 및 경보 발송은 미검증이다. Grafana 갱신본은 UID 472로 기동했고 격리 환경의 상태 API에서 데이터베이스 정상 응답을 확인했다.

[공식 버전별 원문과 해시](../../output/security-v51/1215/runtime/licenses/licenses.json)에 Prometheus와 Exporter 두 종의 Apache-2.0 및 NOTICE, restic 두 버전의 BSD-2-Clause, Grafana의 [기본 AGPL-3.0-only와 디렉터리별 예외](../../output/security-v51/1215/runtime/licenses/grafana-v13.4.0-LICENSING.md.txt)를 보관했다. 전이 의존성과 배포 고지 승인은 남아 있다.

### 12월 15일 DB·웹 패키지 조정 및 소스 고지 대조

14일 검수 이미지에서 파생한 로컬 후보만 변경했다. 동일한 Trivy 0.77.0과 12월 14일 07:10 UTC DB로 비교했다. [이미지 ID와 집계](../../output/security-v51/1215/images/summary.json), [패키지 263행](../../output/security-v51/1215/images/packages.csv), [발견 내역 780행](../../output/security-v51/1215/images/findings.csv)을 보관했다. OS 패키지 범위이며 수정 버전 표시가 없는 심각·높음 항목 때문에 검사 종료 코드는 1이다.

| 대상 | 심각 | 높음 | 조치 |
|---|---:|---:|---|
| 웹 | 1 → 0 | 59 → 53 | login.defs와 passwd 갱신, 사용하지 않는 mod_proxy_html·mod_xml2enc 및 libxml2 제거 |
| DB | 3 → 2 | 81 → 77 | libsqlite3-0과 이에 의존하는 gnupg·gpg·gpg-wks-client·gpg-wks-server 제거. gpgv 유지 |

DB의 libxml2는 PostgreSQL 17과 pgBackRest 양쪽에 필요하다. 현재 저장소의 설치 후보와 기존 버전이 같다. [libxml2](https://security-tracker.debian.org/tracker/CVE-2026-6653)와 [zlib](https://security-tracker.debian.org/tracker/CVE-2023-45853)은 심각 등급으로 남겨 두었다. 운영에서 별도 GPG 작업이나 제거한 Apache 모듈을 사용하는지 확인하기 전에는 교체하지 않는다. 14일 앱 p1과 새 후보의 격리 검수에서 V51 이관, 실행 계정 DDL 제한, 기동, Apache 화면과 CSRF 프록시를 확인했다. 15일 앱·화면 변경은 이 이미지에 포함되지 않는다. 기본 Compose와 운영 데이터는 변경하지 않았다.

합성 데이터 통합 복구 검사도 통과했다. pgBackRest 복구 지점 이후의 지급 건이 제외됐고 OpenBao Raft 및 첨부파일 복원 후 앱에서 다운로드를 확인했다. 운영 RPO/RTO는 측정하지 않았다.

#### 소스 고지 19개

[대조표](../../output/security-v51/1215/source-review.json)에 Maven Central 동일 버전 소스 JAR 19개와 SHA-256, Java 파일 1,308개의 첫 4,000바이트에서 찾은 표기와 예시 경로를 기록했다. 파일명이나 문자열만으로 재배포 권한을 판정하지 않는다.

- Prometheus 6개는 [v1.4.3 LICENSE](../../output/security-v51/1215/client_java-LICENSE.txt)와 [NOTICE](../../output/security-v51/1215/client_java-NOTICE.txt)를 확보했다. exposition-formats 내부에 Protobuf 4.33.0 경로의 클래스 755개가 있다. [별도 원문](../../output/security-v51/1215/protobuf-LICENSE.txt)을 보관했다. 해당 Maven 좌표의 OSV 응답은 0건이었다. 내부 코드와 원본 바이너리의 동일성은 미확인이다.
- curvesapi는 [Graph Builder 고지](../../output/security-v51/1215/curvesapi-BSD.txt)가 있는 78개 파일과 Apache 표기가 있는 Crossing.java를 구분했다. SparseBitSet은 [버전 태그의 LICENSE](../../output/security-v51/1215/SparseBitSet-LICENSE.txt)를 확보했다.
- Logback 2개는 복수 라이선스 선언을 유지한다. LatencyUtils는 공개 도메인 표기를 확인했다. HikariCP, Jakarta Validation, Flyway PostgreSQL, JBoss Logging, JSpecify, MyBatis 2개, SnakeYAML은 소스에서 Apache 표기를 확인했다. 개별 파일 전체와 전이 구성요소의 검토, 최종 고지 묶음 및 배포 조건 승인은 남아 있다.

재현 시 eduops_v31에서 14일 로컬 태그와 기록된 ID가 일치하는지 먼저 확인한다. 이전 검수 조합은 기존 태그를 다시 지정해 사용할 수 있다. 새 검사 출력은 비어 있는 별도 경로를 사용한다.

```powershell
docker build --target db -f ops/docker/Dockerfile.review -t eduops-db:review-v51-1215 ops/docker
docker build --target web -f ops/docker/Dockerfile.review -t eduops-web:review-v51-1215 ops/docker
python ops/docker/scan-images.py backend/target/review1215/os-images-repeat eduops-web:review-v51-1215 eduops-db:review-v51-1215
./ops/docker/verify-images.ps1 -AppImage eduops-app:review-v51-1214-p1 -WebImage eduops-web:review-v51-1215 -DbImage eduops-db:review-v51-1215
./ops/docker/verify-recovery.ps1 -DbImage eduops-db:review-v51-1215
```

### 12월 15일 애플리케이션 재검사와 배포 이미지 검토

운영 반영은 보류한다. 현재 작업본으로 3.1.0-SNAPSHOT JAR과 웹을 다시 빌드했다. 이번 패키징은 테스트를 생략했고 웹 번들 검사는 통과했다. [체크섬 58건](../../output/security-v51/1215/SHA256SUMS)은 eduops_v31 기준이며 검수 빌드는 로컬 target/review1215에 있다.

- [OSV 결과](../../output/security-v51/osv.json)는 Maven 90개 중 보고된 항목 0건이다. [npm audit](https://docs.npmjs.com/cli/v11/commands/npm-audit/)의 [잠금 파일 검사](../../output/security-v51/npm-audit.json)는 개발용 포함 266개 중 보고된 항목 0건이다. 두 결과와 [실행 의존성 170개](../../output/security-v51/application.cdx.json)는 14일 자료와 JSON 내용이 같아 기존 파일을 참조한다. 웹 고지 파일의 SHA-256도 동일하다.
- 백엔드 90개 모두 라이선스 선언이 있다. [동봉 파일 색인](../../output/security-v51/1215/backend-notices.json)에서 71개 라이브러리의 관련 파일 137개를 확인했다. 나머지 19개는 embeddedSha256이 비어 있다. 파일명 기준 집계이며 원문과 배포 조건의 검토가 남았다. 재검사 시 기존 review-dependencies.py 명령에 `--notices`를 추가한다. JAR 누락과 해시 변조를 모의한 검사에서 각각 색인 생성을 거부했다.
- 14일 [앱 p1·DB p1·웹](../../output/security-v51/images/packages.csv) 및 [OpenBao p1·ClamAV 1.5.5](../../output/security-v51/services/packages.csv)의 OS 패키지 476행 중 17행에서 라이선스 열이 비어 있었다. 기록된 이미지 ID로 네트워크를 차단하고 읽기 전용으로 확인한 결과 앱 9건, DB 5건, 웹 3건 모두 /usr/share/doc/패키지명/copyright 파일의 SHA-256을 읽을 수 있었다.

아래는 [14일 이미지 검사](../../output/security-v51/images/findings.csv)의 심각 등급 4행을 Debian 공지와 대조한 결과다. 이미지를 새로 스캔하지 않았으며 원래 등급과 건수를 유지했다.

| 대상 | 항목 | 검토 결과 |
|---|---|---|
| DB·웹 | [libxml2](https://security-tracker.debian.org/tracker/CVE-2026-6653) | Bookworm과 Trixie 모두 설치 버전이 취약으로 표시된다. 수정 버전 확인 후 재검사가 필요하다. |
| DB | [SQLite](https://security-tracker.debian.org/tracker/CVE-2025-7458) | Bookworm 3.40.1-2+deb12u2는 취약으로 표시된다. Trixie 수정판을 현 이미지에 적용한 것으로 간주하지 않는다. |
| DB | [zlib](https://security-tracker.debian.org/tracker/CVE-2023-45853) | Debian은 Bookworm zlib에서 해당 minizip 코드를 빌드하지 않는다고 명시한다. DB p1 목록에도 minizip 패키지가 없다. 별도 설치물 확인 전에는 예외를 확정하지 않는다. |

DB 84행과 웹 60행의 심각·높음 항목은 이미지별 고유 공지 33개와 25개에 해당한다. 높은 등급의 개별 영향 검토, JRE·별도 바이너리·모니터링·백업 도구 확인, 정식 이미지 재검사와 배포 고지 승인이 남아 11주차 점수는 4/5를 유지한다.

### 12월 15일 강사료 검토 금액의 원 단위 검증

세무 검토 화면에서 지방소득세로 300.4를 입력하고 다른 칸으로 이동하면 300으로 바뀌는 현상을 재현했다. 금액 7개 항목은 입력한 문자열을 유지하고 소수 금액의 저장을 차단하도록 변경했다.

격리 DB에서 백엔드 테스트 59건이 통과했다. 지급 유형 5종을 포함한 가상 검토 결과 9건에 대해 실지급 예정액을 각각 1원 늘리거나 줄이면 저장이 거부됐다. 금액 7개 항목에 각각 소수를 입력한 요청도 거부됐다. 다음 세 건은 계약 금액 100만 원에 별도 실비를 더한 테스트 자료다. 단위는 원이다.

| 실비 | 과세대상 | 소득세 | 지방소득세 | 총지급액 | 실지급 예정액 |
|---:|---:|---:|---:|---:|---:|
| 333 | 1,000,333 | 30,009 | 3,000 | 1,000,333 | 967,324 |
| 334 | 1,000,334 | 30,010 | 3,001 | 1,000,334 | 967,323 |
| 334 | 1,000,000 | 30,000 | 3,000 | 1,000,334 | 967,334 |

위 검사는 입력된 세액과 과세대상의 보존 및 차감 결과를 확인한다. 회계 승인본의 실비별 과세 여부, 세목별 절사 단위와 적용 순서, 경계 전후의 기대 금액은 아직 대조하지 않았다. 6주차 점수는 4/5로 유지한다.

### 12월 15일 플랫폼 갱신 업무 담당자 조회

격리 DB에서 가상 담당자의 ‘내 담당만’ 조회 결과가 3건임을 확인했다. 7일 전 업무를 완료하고 담당자를 변경해 두 번 동기화한 뒤 새 담당자에게는 60일·30일 전 업무 2건, 기존 담당자에게는 완료 이력 1건이 조회됐다. 백엔드 59건과 프런트엔드 체크리스트 재시도 테스트 1건이 통과했다.

실제 담당자 확인은 남아 있다. 검수 시 오전 8시(한국 시간) 동기화 후 대상 계약의 담당자 계정으로 체크리스트에서 ‘내 담당만’을 선택하고 ‘지연만’을 해제한다. 서비스명으로 검색해 계약 종료일 기준 해당 기한과 담당자가 맞는지 확인하고 검수일과 결과를 기록한다. 확인 전까지 5주차 점수는 4/5로 유지한다.

### 12월 14일 OpenBao 초기 연결 지연 재현

패치된 OpenBao를 사용해 임시 소스 복사본에서 응답 상태, 소요 시간, 예외 유형만 수집했다. 기본 환경에서 별도 JVM 3회의 첫 AppRole 요청은 878ms, 431ms, 1,043ms에 성공했다. 테스트 컨테이너만 0.5 CPU로 제한한 경우 아래와 같이 달라졌다.

| 요청별 제한 | 첫 AppRole 인증 결과 |
|---|---|
| 기존 검사 1,500ms | 2,400ms에 HttpConnectTimeoutException 관측. HTTP 응답 수신 전 연결 시간 초과 |
| 배포 설정 3,000ms | 2,588ms에 HTTP 200 수신. 이어진 암호화와 복호화, 필드 바인딩과 권한 분리 검사 통과 |

제한된 CPU에서 기존 테스트의 짧은 연결 제한으로 첫 인증 실패를 재현했다. 이전 실패 로그에는 하위 예외가 없어 모든 실패가 같은 원인이었다고 단정할 수 없다. OpenBaoLiveIT의 요청별 제한만 배포 설정에 맞췄다. 운영 클라이언트, 자격증명, 재시도 정책과 권한 설정은 변경하지 않았다. [재검사 방법](docker_deployment.md#openbao-실연동-검사)을 참고한다.

최종 검사는 기본 환경과 0.5 CPU에서 각각 2건 모두 통과했다. 실패·오류·건너뜀은 없었다. 새 클라이언트의 첫 로그인과 암호화 합산 시간은 각각 2,629ms, 2,080ms였다. 키 교체 전후 복호화, 장애 시 HTTP 503과 추가 저장 차단, 재개 후 재인증 열람을 함께 확인했다. 환경별 1회 측정이므로 성능 우열 판단이나 운영 응답 시간 보장에 사용하지 않는다.

### 12월 14일 패치 후 통합 복구 재검증

검수 DB `eduops-review-1214-p1-db:latest`와 OpenBao `eduops-bao:review-v51-p1`, restic 0.18.0으로 [격리 복구 훈련](docker_deployment.md#격리-복구-훈련)을 다시 실행했다. DB와 OpenBao 이미지 ID는 각각 [DB 재검사](../../output/security-v51/images/summary.json)의 9c37ed46102b, [OpenBao 재검사](../../output/security-v51/services/summary.json)의 16c9a91af300으로 시작한다.

| 단계 | 확인 결과 |
|---|---|
| 백업 | 백업 마운트·저장소 보호 검사 통과. pgBackRest 전체 백업과 WAL 보관 후 가상 PNG와 파일 키의 암호문을 저장했다. |
| 시점 복구 | 결제 합계 977원에서 지정 시점 eduops_consistent로 복구했다. 900원 1건이 남고 이후 77원은 제외됐다. 첨부 메타데이터 1건이 보존됐다. |
| 키와 첨부파일 | restic 전체 데이터 검사와 복구 파일 해시 검증이 통과했다. 새 OpenBao에 Raft 스냅샷을 복구하고 원래 가상 키로 봉인을 해제했다. |
| 앱 확인 | 업로드와 다운로드 테스트 각 1건 통과. 복구한 DB에 Flyway를 다시 실행하지 않고 앱에서 내려받은 파일의 전체 바이트와 DB의 SHA-256을 대조했다. |

PowerShell 실행부터 임시 환경 정리까지 175.6초가 걸렸다. 빌드와 합성 자료 생성이 포함되며 ClamAV 판정은 모의 처리했다. 같은 패치 버전 간의 격리 복구이다. 기존 운영 키 이전과 운영 규모의 RPO·RTO 실측은 남아 있다. 12주차의 기존 격리 복구 점수는 중복 가산하지 않는다.

### 12월 14일 OpenBao·ClamAV 패치 후보

[OpenBao 2.7.3](https://github.com/openbao/openbao/releases/tag/v2.7.3)과 [ClamAV 1.5.5](https://github.com/Cisco-Talos/clamav/releases/tag/clamav-1.5.5)를 격리 검수했다. 아래는 동일한 Trivy 0.77.0 DB로 검사한 linux/amd64 OS 패키지별 발견 건수다. 기존 이미지와 새 후보는 OS와 패키지 구성이 다르다.

| 이미지 | OS | 심각 | 높음 | 중간 | 낮음 |
|---|---|---:|---:|---:|---:|
| OpenBao 2.5.0 | Alpine 3.23.3 | 2 | 30 | 32 | 42 |
| OpenBao 2.7.3 공식 | Alpine 3.24.4 | 0 | 7 | 11 | 10 |
| OpenBao 2.7.3 OS 갱신본 | Alpine 3.24.4 | 0 | 0 | 0 | 0 |
| 기존 ClamAV Debian | Debian 13.8 | 1 | 64 | 134 | 154 |
| ClamAV 1.5.5 공식 | Alpine 3.25.0 | 0 | 0 | 0 | 0 |

- [이미지 ID와 검사 DB](../../output/security-v51/services/summary.json), [패키지 목록](../../output/security-v51/services/packages.csv), [발견 내역](../../output/security-v51/services/findings.csv)을 보관했다. 발견 내역 28행은 모두 OS 갱신 전 OpenBao 2.7.3 공식 이미지에 해당한다. 갱신본에서 실행 파일 버전은 2.7.3으로 유지됐다.
- Trivy가 Alpine 3.25의 지원 종료 정보를 인식하지 못했다. 공식 Alpine main·community 보안 DB의 수정 버전을 apk로 추가 대조했다. [OpenBao 17개 소스 패키지](../../output/security-v51/services/openbao-alpine.json)에서 76회, [ClamAV 27개 소스 패키지](../../output/security-v51/services/clamav-alpine.json)에서 164회 비교했고 미적용 수정 버전은 없었다. 별도 설치 바이너리와 미공개 취약점은 포함하지 않는다.
- 공식 ClamAV의 Alpine 갱신 시 추가 변경이 없어 공식 다이제스트를 사용했다. 합성 시그니처와 격리 PostgreSQL을 사용한 백엔드 59건이 모두 통과했다. 갱신한 OpenBao와 공식 ClamAV 조합으로 V51 이관, 앱 계정 DDL 제한, 준비 상태, Apache 화면과 CSRF 프록시 검사가 통과했다. 운영 시그니처 자동 갱신과 실제 네트워크는 검증하지 않았다.
- OpenBao 검사에서 임시 PostgreSQL 초기화 서버가 종료되는 동안 접속한 오류를 확인해 TCP 준비 대기를 추가했다. 이후 공식 이미지 병행 검사에서 2건이 실패했다. OS 갱신본에서도 첫 AppRole 인증 중 오류가 간헐적으로 발생했다. 진단용 복사본의 권한 분리 검사는 1.5초와 배포 설정 3초에서 통과했다. 마지막으로 원본 테스트를 1.5초 설정 그대로 실행해 2건 모두 통과했다. 암복호화, 역할·필드 분리, 키 교체, 장애 시 저장 차단과 재개를 확인했다. 초기 인증 오류 원인은 미확정이며 부하 상태에서 재현 검증이 필요하다.
- 운영 배포는 보류한다. 운영용 다이제스트, 잔여 앱·웹·DB 및 모니터링·백업 도구 검토, 기존 운영 키를 보존하는 업그레이드와 복구 승인이 필요하다. 검수 기본값만 변경했다. 운영 Compose, 스키마와 영속 데이터는 변경하지 않았다. 검수 환경은 이미지 인수로 이전 조합을 지정할 수 있다. 운영 키 저장소의 버전 하향 호환은 가정하지 않는다.

### 12월 14일 배포 이미지 OS 및 기동 점검

**정식 릴리스 보류.** 미커밋 작업본으로 검수용 이미지를 빌드했다. [로컬 검사 절차](docker_deployment.md#이미지-os-패키지-점검)를 사용했다. [검사 요약과 이미지 ID](../../output/security-v51/images/summary.json), [OS 패키지 목록](../../output/security-v51/images/packages.csv), [패키지별 발견 내역](../../output/security-v51/images/findings.csv)에 최초 검사와 재검사를 분리해 기록했다. 원본 Trivy JSON은 backend/target/review51 아래에 보관한다.

- Trivy 0.77.0의 2026-12-14 07:10 UTC DB로 linux/amd64 이미지의 OS 패키지를 점검했다. 등급은 검사 도구의 판정이며 수치는 보안 공지와 패키지 조합의 건수다. 실행 중인 서비스에 대한 공격 가능성은 검증하지 않았다.
- 웹 이미지의 libxml2는 Trivy에서 CRITICAL로 분류됐다. [Debian 공지](https://security-tracker.debian.org/tracker/CVE-2026-6653)는 해당 배포판에서 경미한 문제로 평가한다. 검사 당시 수정 버전은 표시되지 않았고 결과에서 제외하지 않았다.
- 웹 이미지의 고지 파일 SHA-256은 기존 검증본과 일치했다. 앱 이미지에서 추출한 JAR의 라이브러리 90개와 클래스·리소스 436개가 앞선 로컬 빌드와 항목별로 일치했다. 패키지 갱신 전후 이미지 속 JAR의 SHA-256은 모두 `f1f654c581df67ee7ef5aeeddc1e0c3f197857e234b5ce91f63bc48056183f4c`이다. DB 이미지의 pgBackRest는 2.60.1이다.
- 운영용 OpenBao·ClamAV 이미지와 모니터링·백업 도구의 버전 및 다이제스트는 미승인이다. 검수에 쓴 OpenBao 2.5.0과 ClamAV Debian latest는 운영 대상으로 확정하지 않았다. 수정된 후보로 재검사하고 운영과 같은 환경에서 백업·복구를 재확인해야 한다. JRE 및 별도 설치 바이너리 검토도 남아 있다.
- 추가 DB 마이그레이션은 없다. 패키지 변경을 되돌릴 때는 호환되는 이전 승인 이미지를 사용한다. 미수정 패키지가 다시 포함될 수 있어 이전 이미지도 점검한다. 운영 데이터, 태그 및 외부 레지스트리는 변경하지 않았다.

| 검수 이미지 | CRITICAL | HIGH | 수정 버전이 표시된 잔여 CRITICAL·HIGH |
|---|---:|---:|---:|
| 앱 최초 → 갱신 | 0 → 0 | 4 → 0 | 0 |
| DB 최초 → 갱신 | 3 → 3 | 101 → 81 | 0 |
| 웹 | 1 | 59 | 0 |
| OpenBao | 2 | 30 | 32 |
| ClamAV | 1 | 64 | 9 |

앱과 DB는 p1 태그가 재검사 대상이다. DB 재검사 첫 실행은 중단돼 캐시를 분리하고 동일 ID로 다시 검사했다. 수정 버전 미표시는 위험 해소를 뜻하지 않는다. 앱은 MEDIUM 90건, LOW 12건이 남았다. DB는 CRITICAL과 HIGH가 남아 검사 종료 코드가 1이다. 원본과 요약의 체크섬 및 7개 이미지별 패키지 842행과 발견 내역 2,186행의 집계를 대조했다. 불완전한 검사와 원본 해시 불일치는 내보내기 도구에서 거부했다.

갱신 전후 모두 격리 환경에서 V51 이관, 실행 계정 DDL 제한, 준비 상태, Apache 화면과 CSRF 프록시 검사가 통과했다. 다음 단계는 수정 버전이 있는 OpenBao·ClamAV 후보 검증과 잔여 항목의 배포판별 영향 평가다.

### 12월 14일 애플리케이션 보안·라이선스 점검

로컬 작업본으로 생성한 [CycloneDX 목록](../../output/security-v51/application.cdx.json), [OSV 결과](../../output/security-v51/osv.json), [npm 감사 결과](../../output/security-v51/npm-audit.json), [배포 고지](../../output/security-v51/THIRD-PARTY-NOTICES.txt), [SHA-256 목록](../../output/security-v51/SHA256SUMS)을 보관했다. 체크섬 경로는 eduops_v31 기준이다. JAR, 웹 빌드 파일 48개, 잠금 파일과 검토 자료 4개를 합쳐 54개를 재검증했다.

| 범위 | 점검 결과 |
|---|---|
| 백엔드 | Temurin 21과 Maven 3.9로 오프라인 패키징했다. 실행 JAR의 BOOT-INF/lib 90개에 대해 [OSV](https://google.github.io/osv.dev/api/post-v1-querybatch/) 일괄 조회에서 해당 버전의 알려진 취약점이 보고되지 않았다. POM 및 상위 POM을 확인했고 Spring Boot Jarmode Tools는 내장 LICENSE를 확인했다. |
| 프런트엔드 | npm audit에서 개발용 포함 266개 의존성에 대한 보고 건수는 0건이다. 잠금 파일의 운영 의존성 80개는 MIT 77개, Apache-2.0, 0BSD, BSD-3-Clause 각 1개다. 실제 번들에 일부만 들어가더라도 운영 목록 전체를 고지한다. |
| 라이선스 | 170개 모두 선언이 있다. 유료 전용 선언은 발견되지 않았다. HdrHistogram, jakarta.annotation-api, logback-classic, logback-core는 복수 선언을 유지했다. 배포 시 적용 조건과 소스 제공 범위는 승인 단계에서 확인한다. |
| 서버 설정 | prod 프로필의 세션 쿠키 Secure·HttpOnly·SameSite=Lax, 15분 만료, 관리 포트 로컬 바인딩, API 인증과 CSRF 설정, Compose의 웹·Grafana 루프백 포트 공개를 확인했다. Git 추적 중인 backend/src, frontend/src, ops에서 개인키 헤더와 일부 AWS·GitHub 토큰 형태를 검색한 결과 일치한 파일이 없었다. 이력 전체와 다른 비밀값 형식은 검사 범위 밖이다. |

웹 빌드에 THIRD-PARTY-NOTICES.txt를 추가했다. 패키지에 원문이 없는 [Ant Design Icons](https://github.com/ant-design/ant-design-icons/blob/master/LICENSE)와 [toggle-selection](https://github.com/sudodoki/toggle-selection/blob/master/LICENSE)은 확인한 버전에 한해 원저작자 표시와 MIT 본문을 넣는다. ECharts NOTICE와 D3 고지를 포함한다. 빌드와 번들 검사가 통과했다. 이전 웹 빌드로 복귀하면 자동 고지가 빠지므로 고지 파일을 별도 제공한다. DB 변경은 없다.

재검사 시 frontend에서 `npm ci`, `npm audit --package-lock-only --ignore-scripts --json`, `npm run build`, `npm run check:bundles`를 실행한다. 백엔드 패키징에 사용한 Maven 저장소를 준비하고 eduops_v31에서 `python ops/review-dependencies.py <실행-JAR> <Maven-repository> --osv`를 실행한다. JAR과 같은 폴더에 목록과 조회 결과를 쓴다. 매번 새 산출물 폴더에서 실행하고 종료 코드와 결과를 함께 확인한다. 외부 조회에는 공개 의존성 이름과 버전이 사용된다.

**11주차 종합 검토는 보류한다.** 현재 JAR은 3.1.0-SNAPSHOT이다. 승인할 정식 버전과 이미지 다이제스트를 확정한 후 OS·JRE·기반 이미지와 부속 서비스까지 SBOM 및 취약점 검사를 확대하고 배포 고지와 체크섬을 다시 확인한다. 이번 검사는 개발용 빌드의 의존성과 설정 일부를 대상으로 했다. 백엔드 회귀 검사는 직전 작업에서 59건 통과했고 이번 패키징에서는 생략했다.

### 12월 14일 동시 조회와 대량 출력

[격리 HTTP 성능 검사](docker_deployment.md#격리-http-성능-검사)에서 PostgreSQL 17, Java 21, JVM 인식 CPU 8개, 최대 힙 512MiB로 교육현황을 측정했다. 가상 계정 20개의 로그인과 예열 20건을 제외했다.

| 검증 | 수정 후 결과 |
|---|---|
| 20명 × 10회 목록 조회 | 200건 성공, p50 339.56ms, p95 524.75ms, 최대 592.90ms. p95 2초 목표 충족 |
| 단일 CSV 10,001행, 3열 | 5.28초, 300,140바이트, 행 순서와 매출 합계 1,000,100원 일치. JVM 힙 시작 76.16MiB, 관측 최대 93.16MiB |
| 20명 동시 CSV 각 99행 | 20건 성공, p95 535.42ms. 단일 출력을 포함해 감사 기록 21건 확인 |

최초 동시 출력 시 DB 연결 10개가 모두 사용 중인 상태에서 감사용 연결을 추가로 요청해 14건이 실패했다. 권한 검사 후 조회 트랜잭션을 시작하기 전에 출력 수를 제한해 독립 감사 기록을 유지했다. 이 변경을 되돌리면 동시 출력 시 연결 대기가 재발할 수 있다.

단일 메뉴의 로컬 HTTP 결과이며 힙은 같은 JVM의 시험 클라이언트를 포함한다. 대량 출력 시간과 메모리는 별도 합격 기준이 없어 관측값만 기록했다. 운영망, TLS, 다른 메뉴, 대량 파일 20건 동시 출력은 측정하지 않았다.

### 12월 14일 목록 출력 점검

- [메뉴별 점검 기록](menu_review_v31.md)에서 12개 메뉴의 조회와 출력 범위를 구분했다. 공통 목록의 인쇄 권한과 조회 조건 표시를 수정했다. 기관별 이력 4개 탭은 원본·이력 다운로드 권한과 재무 조회 권한을 독립적으로 바꿔 확인했다.
- 감사 이력 CSV를 500행씩 읽는 방식으로 변경했다. 한국 날짜 경계, 결과 필터, 정렬, 열 순서, 수식 문자 처리, 권한과 10,001번째 행까지 확인했다. 백엔드 58건이 모두 통과했다.
- 프런트엔드 최초 실행에서 175건 중 163건이 통과했다. 시간 초과 11건과 지급 상태 문구 조회 실패 1건은 단일 작업자로 제한 시간을 늘려 다시 실행해 모두 통과했다. 이후 추가한 기관별 이력 4건도 통과했다. 타입 검사·빌드·번들 크기 검사도 통과했다.
- 후속 작업으로 업무 목록 CSV 8종을 추가했다. 백엔드 59건과 프런트엔드 공통 목록·다운로드 관련 19건이 통과했다. 8개 경로의 권한 및 응답, 교육 101건의 마지막 행·정렬·전체 합계와 미확인 건수, 실제 지급액이 모두 미확인인 검색 결과를 대조했다. 프런트엔드 타입 검사·빌드·번들 검사도 통과했다. CSV 변경 후 프런트엔드 전체 테스트는 재실행하지 않았다.
- 9주차 출력 검수는 기본 권한표에서 인쇄를 지원하는 공통 목록 9종을 기준으로 했다. 기존 권한·필터·합계 검증과 함께 Chrome 158에서 A4 PDF 11쪽을 검토했다. 180행의 순서, 첫 열과 마지막 열, 출력 범위와 합계 반복을 확인했다. 프런트엔드 관련 테스트 28건, 타입 검사와 빌드가 통과했다. 실제 프린터와 다른 브라우저는 미검증이다.
- DB 변경은 없다. 목록 출력 변경 전 버전으로 복귀하면 업무 CSV 기능이 사라지고 감사 CSV의 10,000행 제한과 기존 인쇄 동작이 복원된다.

### 12월 14일 정산 대조

격리된 PostgreSQL 17에서 가상 자료로 기존 통합 테스트 3건을 확장했다. 백엔드 58건이 모두 통과했다. 두 요청의 동시 처리 결과를 검증했으며 20명 부하 시험은 11주차에 별도로 진행한다.

| 영역 | 검증 결과 |
|---|---|
| 플랫폼 | 정정 후 청구 2건에 서로 역순으로 동시 배분했다. 1건만 성공했고 유효 배분액은 각각 80원과 45원이었다. 계약액 9,999원과 별도로 청구 190원, 입금 125원, 미수 65원을 확인했다. |
| 교재 | 동시 배분 후 원장 합계 160원을 확인했다. 정정·취소 후 첫 주문의 유효 결제액 100원에서 1원 추가 배분을 거부했다. 세 주문의 비용 합계는 300원이었다. |
| 강사료 | 부분 이체 2건을 정정·취소하고 1건으로 재지급한 전후에 유효 이체액과 지급 목록 모두 117,000원이었다. 교육 목록과 대시보드에는 매출 300,000원과 세전 계약 강사료 120,000원이 각각 한 번만 반영됐다. |

### 12월 14일 기타 점검

- 12월 14일 강사료 검증 변경 후 백엔드 58건이 모두 통과했다. `verifyTaxExamples`에서 계약 금액 100만 원에 대한 계획서의 5종 실지급 예정액과 VAT 별도·실비 15,000원 사례를 가상 검토 결과로 저장·조회했다. 총액과 실지급액 동시 과다 입력, 면세 VAT, 소수 세액을 거부하고 검토 후 기본 강사료 변경 시 승인을 차단했다. 세율 산출과 절사 정책은 검증 범위에서 제외했다. 6주차 점수는 회계 승인본의 과세 실비·절사 경계값 대조 전까지 유지한다.
- 12월 14일 플랫폼 갱신 업무의 담당자 변경을 수정한 뒤 백엔드 58건이 다시 통과했다. 테스트 계정으로 체크리스트 API에서 새 담당자 이름, 반복 실행 시 버전 유지, 완료 업무의 기존 담당자 보존과 계약 기간 변경 후 조회 범위를 확인했다. 5주차 인수 시 실제 담당자가 검수 환경에서 동기화 후 체크리스트를 열어 대상 기관·서비스, 갱신 시점, 기한과 본인 이름을 확인하고 결과를 기록해야 한다.
- 12월 14일 `ops/docker/verify-backend.ps1`로 PostgreSQL 17과 ClamAV를 사용한 백엔드 58건이 모두 통과했다. `concurrentEducationTasksRespectYearBoundariesAndLeapDay`에서 동기화를 두 번 동시에 실행해 연초·연말·윤년의 당일 교육 3건에 각각 9종의 업무가 정확한 기한으로 한 번씩 생성되고 버전이 0으로 유지됨을 확인했다.

### 12월 13일 배포 점검 기록

- [메뉴별 검토](menu_review_v31.md), [이관 대조표](migration_review.md), [배포·복구 절차](docker_deployment.md)를 기준으로 했다. 앞선 실행에서 백엔드 57건, 프런트엔드 174건, OpenBao 실연동 2건, 이관 도구 4건이 통과했다. 이번 점검에서 전체 회귀 시험을 재실행하지 않았다.
- 이번 실행에서 V51 앱과 웹 이미지를 빌드하고 임시 DB에 전용 계정으로 마이그레이션 51개를 적용했다. 일반 앱 계정의 edu 스키마 CREATE 권한 부재, 준비 상태, Apache 설정, 첫 화면과 CSRF API 응답을 확인했다.
- 검증용 내부망에서 DB·OpenBao·ClamAV는 루프백을 공유한다. OpenBao는 임시 TLS 인증서와 첨부파일용 테스트 정책을 사용한다. 운영용 DNS, 실제 인증서, 최신 악성코드 서명, 전체 역할별 로그인과 업무 처리는 이번 이미지 검사 범위 밖이다.
- 배포 호스트 점검 도구는 임시 마운트와 모의 Compose 명령으로 정상·오류 처리를 검증했다. 실제 Compose 구성은 별도로 예시 환경 파일로 확인했다. 작업공간에는 운영용 .env와 secrets가 없어 대상 호스트의 설정을 확인할 수 없다.

## 배포 판단과 후속 순서

1. `a04a995`의 이미지 보안 차단을 처리하고 재검사한다. 최종 후보의 소스 버전, 이미지 다이제스트, CI 실행 번호, 라이선스 검토 기록 및 릴리스 태그를 연결한다.
2. 원본 자료는 승인된 보안 환경에서 대조한다. 지급 금액 검토 12건과 이체 증빙 확인 대상 22건은 중복될 수 있다. 세무·권한·보존 정책을 승인받는다.
3. 운영과 같은 검수 환경에서 일반 목록 20명 동시 사용 시 p95 2초 이내 목표와 대량 출력 자원 사용량을 측정한다. 실제 호스트에서 백업 마운트, 인증서 갱신, SELinux, 재부팅 후 봉인 해제, 장애 알림을 검증한다.
4. 목표 복구 지점(DB 15분, 파일·키 24시간)과 복구 시간(4시간)을 실측하고 현업 승인 후 배포한다. 장애 시 호환되는 직전 이미지와 별도 복구 환경을 사용한다. 운영 볼륨에 시험 데이터를 덮어쓰지 않는다.

12월 14일 변경에는 갱신 업무 동기화 SQL, 지급 금액 검증과 조회 SQL, 통합 테스트, 문서가 포함된다. 추가 DB 마이그레이션이나 운영 데이터 변경은 없다. 배포 전 기존 지급 건의 항목 합계와 검토 총액을 대조한다. 불일치 시 승인·이체 확인·신고 및 납부 기록이 제한될 수 있다. 이전 버전으로 복귀하면 추가 금액 검증이 해제되고 이미 갱신한 담당자와 버전은 유지된다.
