# Bookworm 복귀 DB 패키지 대조

2026-12-28 · 운영 전환 보류

## 12월 28일 대체 복구 후보 Ubuntu 26.04

기본 DB는 Noble로 유지하고 [Resolute 검토용 Dockerfile](../ops/docker/Dockerfile.db-resolute-review)로 PostgreSQL 17.12와 pgBackRest 2.60.2를 새로 빌드했다. [검사한 이미지](../../output/security-v51/1228-resolute/report/summary.json)는 `sha256:b52f11846d738df2217b099de6a5b89e919e21f859bc1fc1f7bed77b2714a384`다. 같은 Trivy DB로 OS 패키지를 검사한 결과이며, 배포판별 공지와 등급 기준은 다를 수 있다.

| 복구 후보 | 패키지 | Critical | High | Medium | Low | 미분류 |
|---|---:|---:|---:|---:|---:|---:|
| [Bookworm](../../output/security-v51/1228-db/bookworm-report/findings.csv) | 152 | 2 | 95 | 252 | 186 | 14 |
| [Resolute](../../output/security-v51/1228-resolute/report/findings.csv) | 130 | 0 | 0 | 54 | 7 | 0 |

V53 합성 데이터로 Noble → Resolute → Noble 논리 복원을 시험했다. 중간에 추가한 지급 건을 포함해 금액 그룹 18개, 테이블 67개, 열 권한 720개, 시퀀스 3개, 권한 검사 1,476개와 한글 정렬·검색이 양방향에서 일치했다. 별도 내부망 시험에서는 복원된 기관 목록 API의 검색·정렬·페이지 이동, Flyway 열 권한 거부, 실행 계정 DDL 제한과 Apache 프록시를 확인했다.

저장소 루트에서 아래 명령으로 [고지 ZIP](../../output/security-v51/1228-resolute/resolute-notices.zip)을 재검증할 수 있다. Docker와 원시 Trivy 파일은 필요하지 않다. 이 검사는 보관 보고서와 고지 자료를 대조하며 최신 취약점 검사나 운영 승인을 대신하지 않는다.

```sh
python -B eduops_v31/ops/resolute-notices.py output/security-v51/1228-resolute/report output/security-v51/1228-resolute/resolute-notices.zip --report
```

서로 다른 배포판 간에는 별도 클러스터에 논리 복원했다. Noble의 데이터 디렉터리나 물리 백업을 Resolute에서 직접 사용하지 않았다. Bookworm 복귀 설정은 유지했다.

### Noble에서 Resolute로 복원한 후 업무 API 검증

위 Resolute 이미지에 Noble의 V53 스키마와 합성 기관 27건을 논리 복원했다. [시험 스크립트](../ops/docker/verify-images.ps1)는 두 업무에 각각 새 클러스터를 사용한다. 기관 정렬 순서, Flyway 열 권한 거부, 실행 계정 DDL 제한과 Apache 경유 기관 검색·정렬·페이지 이동을 확인한 뒤 같은 복원 DB에서 업무 자료를 생성했다.

| 복원 후 시험 | 확인 결과 |
|---|---|
| 계약 갱신 | 예약 작업으로 6건 생성. 담당자 변경 후 완료 이력 포함 4건 유지, 미완료 2건 인계. 범위 밖 계정의 조회 제한과 감사 기록 확인 |
| 강사 지급 | 합성 지급 9건의 세무 검토와 신고·납부 2건의 동시 요청, 원장 및 감사 기록 대조 통과 |

저장소 루트에서 로컬 시험 이미지가 준비된 경우 아래 명령을 실행한다. GitHub CI의 `business-api` 작업은 CI에서 빌드한 이미지로 같은 두 시나리오를 실행한다.

```powershell
$images = @{
    RestoreSourceImage = 'eduops-db-noble:review-1228'
    DbImage = 'eduops-db-resolute-review:review-1228'
    AfterWorkloadDbImage = 'eduops-db-noble:review-1228'
    AppImage = 'eduops-backend:metrics-1228'
    WebImage = 'eduops-web:candidate-619d2ed-busybox'
    ClamImage = 'eduops-clamav:review-1223'
    BaoImage = '02d3c47ff969'
}
./eduops_v31/ops/docker/verify-images.ps1 @images -ApiOnly -RestoreReview -RenewalReview
./eduops_v31/ops/docker/verify-images.ps1 @images -ApiOnly -RestoreReview -TaxReview
```

두 명령 모두 Resolute에서 업무를 처리한 뒤 앱을 중지하고 별도 신규 Noble 클러스터에 논리 복원한다. 최초 Noble 클러스터는 덮어쓰지 않는다. 최종 Noble에서 V53과 실행 계정 권한을 확인하고 업무별 검증 SQL을 다시 실행했다. Resolute에서 업무 처리를 마친 시점과 최종 Noble 간에 아래 표의 업무 테이블과 기관 테이블의 행 수 및 SHA-256이 모두 일치했다. 갱신은 5개, 지급은 10개 테이블이다.

`-AfterWorkloadDbImage`를 지정하면 이력 대조가 끝난 뒤 JDBC 호스트를 `restored-db`로 바꿔 앱 컨테이너를 새로 기동한다. 기존 시험용 OpenBao, ClamAV와 Apache는 유지한다. 앱 준비 상태와 Apache 경유 SPA·CSRF 응답을 검사하고 복원 대상의 `pg_stat_activity`에서 `edu_app`의 TCP 연결을 확인한다. 이어 Apache를 통해 다시 로그인하고 업무 API를 조회한다.

- 갱신은 업무 6건의 ID와 기한을 인계 전 기록과 비교하고 역할별 조회 범위, 담당자와 완료 상태를 확인한다.
- 지급은 합성 지급 9건을 같은 ID로 다시 조회한다. 검토 단계 5건은 임시 볼륨에 저장한 세무 검토 결과와 대조한다. 이체 처리 4건은 검토 편집 API가 HTTP 409로 접근을 거부하는지 검사하고 신고·납부 API에서 납부 완료, 이체 취소 후 재검토, 신고 불가, 신고 대기 상태를 각각 확인한다.

두 복원 방향 모두 지급 이력 대조 후 복원 대상에만 합성 초안을 추가한다. 동일한 멱등 키로 두 번 등록하고, 재무 담당자의 두 세션이 버전 0에 서로 다른 기본 강사료를 동시에 저장한다. 한 요청은 HTTP 204, 다른 요청은 HTTP 409(`INSTRUCTOR_PAYMENT_STALE`)여야 한다. 목록에서 초안이 한 건이고 버전이 1이며 성공한 요청의 금액과 일치하는지 확인한다. DB에서 등록자와 수정자의 성공 감사 기록도 각각 한 건인지 대조한다. 이어서 요청자가 제출하고 재무 담당자가 검토한다.

세무 검토 결과 또는 계좌 연결이 빠진 상태의 승인 시도는 HTTP 409, 요청자 본인과 재무 담당자의 승인 시도는 HTTP 403으로 거부되어야 한다. 승인 담당자의 두 세션에서 같은 멱등 키로 동시에 승인하면 모두 승인 상태와 버전 6을 반환해야 한다. 요청 버전을 바꿔 같은 키를 다시 쓰면 HTTP 409가 발생해야 한다. `check-restored-approval.sql`은 제출·검토·승인 전환 3건의 처리자와 이전 버전, 성공 감사 기록 7건의 작업과 처리자, 최종 금액과 미이체 상태를 대조한다. 세액은 합성 시험용 고정값이다.

승인 직후의 미이체 상태를 확인한 다음, 외부 송금이나 실제 세무 신고 없이 합성 이체와 신고·납부 이력을 등록한다. 잔액 초과, 이체 참조 중복, 중복 취소와 권한 없는 요청은 거부되어야 한다.

| 처리 단계 | 지급 상태와 버전 | 신고·납부 API 검증 |
|---|---|---|
| 50,000원 부분 이체 | PARTIAL 7 | UNAVAILABLE, 신고 거부 |
| 실지급 예정액의 잔액 이체 | PAID 8 | PENDING → FILED → PAID. 동일 키로 신고를 동시에 요청하고 서로 다른 키로 납부를 동시에 요청해 각 단계가 한 번만 기록되는지 확인 |
| 잔액 이체 취소 | PARTIAL 9 | REVIEW_REQUIRED, 기존 귀속월·세액·신고일·납부일 유지, 새 신고와 납부 거부 |
| 최초 이체 취소 | APPROVED 10 | REVIEW_REQUIRED 유지, 기존 기록 보존과 새 신고·납부 거부 재확인 |

`check-restored-transfers.sql`은 신규 지급 건의 이체 2건과 취소 2건을 연결해 배분액과 취소액의 차이가 0원인지 확인한다. 전액 취소 후에도 세무 원장에는 납부 완료 기록 1건과 지급 버전 8의 신고·납부 이벤트가 각각 1건씩 남아야 한다. 합성 소득세는 2,000원, 지방소득세는 1,000원이다. 성공 감사 기록은 승인까지 7건, 이체 확인 2건, 신고·납부 2건, 이체 취소 2건으로 총 13건이다. 마지막으로 `check-tax-ledger.sql`을 다시 실행해 기존 지급 9건의 세무 검토와 신고·납부 기록을 대조한다.

#### 신규 지급 처리 후 재백업과 재복원

`-TaxReview`와 `-AfterWorkloadDbImage`를 함께 지정하면 두 취소를 마친 뒤 앱을 중지한다. 복원 대상과 같은 이미지로 빈 클러스터를 하나 더 만들고, 기존 대상에서 읽은 `pg_dump -Fc` 아카이브를 새 컨테이너의 임시 볼륨에 저장한다. `pg_restore --single-transaction --exit-on-error`로 복원하며 시험 종료 시 아카이브도 제거된다.

- Noble 왕복 경로에서는 새 Noble에 13개 테이블을, Resolute 직접 복원 경로에서는 새 Resolute에 12개 테이블을 대조한다. 최초 비교 대상에 `payable`, `payment`, `payment_allocation`을 추가한다. 기관 테이블은 왕복 경로에만 포함된다.
- 앱 재기동 전에 각 테이블의 행 수와 SHA-256, V53 권한, 기존 세무 원장 및 신규 지급·취소·납부 원장과 감사 기록을 검사한다.
- 앱을 새 클러스터에 연결하고 실행 계정 세션을 확인한 뒤 재로그인한다. 지급 ID, 예정액, 승인 상태와 버전 10, 이체 취소 이력 2건, 세무 재검토 응답을 확인한다.

#### pgBackRest 물리 백업과 시점 복구

위 지급 시험은 `recovery/payment-pitr.sh`로 다음 절차도 실행한다. 각 경로에서 물리 백업과 복구는 같은 PostgreSQL 17 이미지 안에서만 진행한다. Noble과 Resolute 사이의 이관은 논리 복원을 사용한다.

1. 최초 논리 복원 후 앱을 시작하기 전에 pgBackRest 전체 백업을 만든다. 시험 전용 볼륨에 암호화된 저장소와 임의 키를 담은 설정 파일을 둔다. 운영용 키 보관과 복구는 이 시험에 포함되지 않는다.
2. 신규 지급의 승인·이체·신고·납부·취소를 마치고 앱을 중지한다. 논리 재복원 검증 후 원본에 `eduops_payment_reversed` 복구 지점을 만들고, 그 뒤 `postgres` DB에 표시용 테이블을 생성한다. 원본에서 표시 행을 확인하고 WAL 보관을 검사한다.
3. 빈 데이터 디렉터리에 저장소를 읽기 전용으로 연결해 지정한 지점까지 WAL을 재생한다. 승격 후 표시용 테이블이 없어야 한다. 복구 직후에는 WAL 재보관을 끈다.
4. 원본과 행 수 및 SHA-256을 대조하고 권한·원장·감사 기록을 검사한다. 앱을 복구 DB에 연결해 지급과 이체 취소 이력, 세무 재검토 응답을 다시 확인한다. 시험 종료 시 임시 저장소를 제거한다.

2026-12-29 로컬 Docker 시험에서 두 경로 모두 복구 지점 이후의 표시용 테이블이 제외됐다. 물리 복구 후 Noble은 13개, Resolute는 12개 테이블의 행 수와 SHA-256이 일치했다. 두 경로 모두 복구 DB에서 원장·감사 검사와 앱 재연결 후 지급·취소·세무 재검토 조회가 통과했다.

#### 승격 후 신규 지급과 두 번째 시점 복구

첫 복구가 끝나면 이전 원본 DB를 중지한다. 승격된 클러스터는 첫 저장소를 읽기 전용으로 유지하고, 별도 임시 볼륨에 새 키로 암호화한 pgBackRest 저장소를 만든다. PostgreSQL을 재시작해 새 저장소로 WAL 보관을 재개하고 전체 백업을 완료한다.

1. 전체 백업 **이후** 앱으로 합성 지급 `QA-Followup`을 등록하고 재무 담당자가 기본 강사료 140,000원을 저장한다. 요청자가 제출한 뒤 앱을 중지한다.
2. `eduops_payment_submitted` 복구 지점을 만들고 표시용 테이블을 생성한다. 두 번째 빈 클러스터에는 새 저장소만 읽기 전용으로 연결한다. WAL 재생 후 제출 건은 남고 표시용 테이블은 없어야 한다.
3. 업무 테이블의 행 수와 SHA-256, 기존 지급·세무 원장, 권한과 감사 기록을 다시 대조한다. `check-followup-payment.sql`로 추가 지급의 제출 상태와 버전 2, 상태 전환 1건, 등록·수정·제출 성공 감사 기록 각 1건을 검증한다.
4. 앱을 두 번째 복구 DB에 연결한다. 기존 요청 6건과 신규 제출 요청을 원래 키로 재전송하고 지급 ID와 금액, 상태, 감사 건수가 유지되는지 확인한다. 신규 지급은 제출 단계에서 종료한다.

2026-12-29 로컬 Docker에서 두 번째 시점 복구까지 실행했다. Noble 13개, Resolute 12개 테이블이 각각 일치했고 두 경로 모두 목표 지점 이후의 표시용 테이블이 제외됐다. 제출 재시도 후에도 지급 버전 2, 제출 전환 1건과 성공 감사 기록 3건이 유지됐다.

#### 복구 후 중복 요청 검증

시험용 임시 볼륨의 `payment-history.json`에 합성 지급 요청의 멱등 키·요청 본문·성공 응답을 보관한다. 논리 재복원과 물리 시점 복구 직후 각각 새 재무 세션으로 이체 2건, 신고·납부 각 1건, 이체 취소 2건을 다시 요청한다.

- 원본과 같은 키와 본문이면 최초 처리 시점의 상태와 버전을 반환해야 한다.
- 같은 키에서 요청 버전만 바꾸면 HTTP 409와 `IDEMPOTENCY_KEY_REUSED`가 반환되어야 한다.
- 재요청 후 이체 취소 내역, 세무 재검토 응답과 신규 지급 원장을 다시 대조한다. 지급 버전은 10이고 성공 감사 기록은 13건이어야 한다.

운영 트래픽 전환은 미검증이다. 운영 DB와 Bookworm 복귀 설정은 유지한다.

### Noble에서 생성한 업무 이력의 Resolute 복원 검증

별도의 격리 시험에서 Noble에 먼저 합성 업무를 생성하고 앱을 중지했다. 새 Resolute 클러스터로 논리 복원한 뒤 대상 테이블마다 행 수와 전체 행의 SHA-256을 비교했다. DB 안에서 UTC로 시각을 통일하고 각 행을 JSONB 텍스트로 변환한 후 UTF-8 바이트 순으로 정렬했다. 비교 결과에 원본 행을 출력하지 않는다.

| 시험 | 대조한 테이블 | 복원 후 검사 결과 |
|---|---|---|
| 갱신 | 계약, 업무, 사용자, 감사 이력 4개 | 모두 일치. 갱신 업무 6건의 기한·담당자·상태와 완료 감사 기록 확인 |
| 지급 | 지급, 세무 검토, 상태 전환, 이체 확인·취소, 신고·납부 원장과 이벤트, 사용자, 감사 이력 9개 | 모두 일치. 지급 9건과 신고·납부 2건의 원장 및 감사 기록 확인 |

앞 절의 `$images`를 설정한 뒤 다음 명령으로 재현한다. `-AfterWorkloadDbImage`는 업무 처리 **후** 복원할 대상을 지정한다. 여기서는 `-RestoreReview`를 사용하지 않는다.

```powershell
$preserve = $images.Clone()
$preserve.AfterWorkloadDbImage = $preserve.DbImage
$preserve.DbImage = $preserve.RestoreSourceImage
$preserve.Remove('RestoreSourceImage')
./eduops_v31/ops/docker/verify-images.ps1 @preserve -ApiOnly -RenewalReview
./eduops_v31/ops/docker/verify-images.ps1 @preserve -ApiOnly -TaxReview
```

전체 행을 메모리에 모아 비교하므로 소규모 합성 자료 전용이다. 운영 데이터와 실사용자 접근, 외부 키·첨부파일은 이 시험에 포함하지 않는다.

## 12월 28일 PostgreSQL 17.12 후보 재빌드와 논리 복원

`eduops-db-noble:review-1228`과 `eduops-db-bookworm:review-1228`을 별도로 빌드했다. [패키지 변경](../../output/security-v51/1228-db/versions.json)은 Noble 12개, Bookworm 1개다. 두 이미지에서 pgBackRest가 2.60.1에서 2.60.2로 변경됐다. Noble은 glibc, Kerberos, Perl 계열 11개 패키지의 최소 버전을 빌드에서 검사한다.

[Noble 검사](../../output/security-v51/1228-db/noble-report/summary.json)는 140개 패키지에서 Medium 54건, Low 10건으로 통과했다. [Bookworm 검사](../../output/security-v51/1228-db/bookworm-report/summary.json)는 152개 패키지에서 Critical 2건, High 95건, Medium 252건, Low 186건, 미분류 14건으로 차단됐다. [Critical·High 97행](../../output/security-v51/1228-db/bookworm-report/findings.csv)은 고유 공지 34개이며 Trivy가 수정 버전을 제시하지 않았다. 이전 스캔과 같은 DB를 사용했다.

격리한 테스트 환경에서 아래 명령으로 V53 Bookworm → Noble → Bookworm 양방향 논리 복원을 통과했다. 중간에 추가한 지급 건을 포함해 테이블 67개, 금액 그룹 18개, 시퀀스 3개, 열 권한 720개, 권한 검사 1,476개와 한글 정렬·검색을 비교했다. 기존 데이터 디렉터리를 공유하지 않았다.

```powershell
& ./eduops_v31/ops/docker/verify-alpine-import.ps1 -SourceImage eduops-db-bookworm:review-1228 -TargetImage eduops-db-noble:review-1228 -SchemaVersion 53 -RoundTrip
```

## 12월 24일 DB 이미지 보관 보고서 재검증

DB 후보 태그별로 Debian 12, Ubuntu 24.04, Ubuntu 26.04와 PostgreSQL 17의 버전을 검사한다. 12월 21일 Resolute 검토 태그도 CSV 생성 시 배포판 버전 정보를 보존한다.

### 이미지 ID로 보관한 DB 검사

SHA-256 이미지 ID로 조회할 때 PostgreSQL 서버 패키지가 있으면 예상 후보(`db-bookworm`, `db-noble`, `db-resolute-review`)를 종료 코드 앞에 지정한다. 후보를 지정하면 요약의 이미지 ID 일치 여부와 서버 패키지 존재 여부도 검사한다. 패키지가 누락된 보고서까지 검증하려면 DB 검사 시 항상 후보를 명시한다.

12월 22일 Resolute 원본에서 다시 생성한 패키지 130행과 탐지 93행의 대조가 통과했다. 심각·높음·미분류는 0행이었다. 아래 명령은 저장소 루트에서 실행하며 Git에서 제외된 로컬 원본이 필요하다.

```sh
report=$(mktemp -d)
python3 -B eduops_v31/ops/docker/export-image-review.py --targets "$report" output/security-v51/1218-artifact-check/resolute-1222/raw
python3 -B eduops_v31/ops/github/check-security.py image "$report" sha256:f5f5c830878fcf37a24ccda006235e881df43f9a56feadc43802b73f195f208a db-resolute-review 0
```

원본이 없는 환경에서는 저장소 루트에서 아래 명령으로 합성 보고서를 검증할 수 있다. CSV 생성부터 판정까지 실행해 Ubuntu 패키지의 전체 버전이 유지되는지 확인한다. 중간 등급만 있으면 0, 높음 등급이 있으면 1, DB 후보를 지정했는데 서버 패키지가 누락되면 2를 기대한다.

```sh
python3 -B -m unittest discover -s eduops_v31/ops/github/tests -p test_security.py -k pinned_postgres
```

### 12월 18일과 21일 태그별 검사

기존 CSV에는 패키지 버전의 배포판 정보가 빠져 있어 설치 버전과 직접 대조할 수 없었다. 로컬 Trivy 원본의 SHA-256을 확인하고 `export-image-review.py --targets`로 임시 CSV를 재생성해 대조했다. 신규 스캔은 수행하지 않았다.

| 보관본 | 패키지 | 탐지 행 | 심각 | 높음 | 미분류 |
|---|---:|---:|---:|---:|---:|
| 12월 18일 Bookworm | 152 | 543 | 2 | 84 | 49 |
| 12월 18일 Noble | 140 | 63 | 0 | 0 | 0 |
| 12월 21일 Resolute | 130 | 93 | 0 | 0 | 0 |

Bookworm의 차단 대상 86행은 공지 32개에 해당한다. 보관 보고서에 수정 버전이 기재된 행은 없었다.

## Ubuntu 26.04 복귀 후보 시험

기존 Alpine 후보는 혼합 기관명 정렬 차이, Trixie 후보는 심각·높음 탐지로 보류했다. [별도 검수용 Dockerfile](../ops/docker/Dockerfile.db-resolute-review)로 Ubuntu 26.04 기반 PostgreSQL 17.12, pgBackRest 2.60.1을 빌드했다. 이미지 ID는 `sha256:f5f5c830878fcf37a24ccda006235e881df43f9a56feadc43802b73f195f208a`다. 아래 시험은 모두 이 ID를 사용했다.

| 검사 | 결과 |
|---|---|
| [OS 패키지 130개](../../output/security-v51/1218-artifact-check/resolute-1221/scan/summary.json) | Trivy 0.77.0, 12월 21일 01:14 UTC DB 기준 심각 0, 높음 0, 중간 86, 낮음 7. 수정 버전 표시 없음 |
| [V51 왕복](../../output/security-v51/1218-artifact-check/resolute-1221/roundtrip-51.log) | 열별 권한 714건 일치 |
| [V53 왕복](../../output/security-v51/1218-artifact-check/resolute-1221/roundtrip-53.log) | 열별 권한 720건 일치. 정산 상태 수정 권한 1개와 목록 조회 권한 5개 확인 |
| [후보 자체 시점 복구](../../output/security-v51/1218-artifact-check/resolute-1221/restore.log) | 암호화 전체 백업과 WAL로 별도 볼륨에 복원. 결제 900원 및 첨부 메타데이터 1행 유지, 이후 결제 77원 제외. peer·SCRAM 인증과 승격 후 쓰기 확인 |

두 스키마 모두 Noble → 후보 → 새 Noble 순서로 합성 자료를 논리 복원했다. 각 덤프 직전과 비교해 테이블 67개 내용, 시퀀스 3개, 권한 검사 1,476건, 금액 집계 18개가 일치했다. 한글 검색과 혼합 이름 7개의 기본·ICU 정렬이 일치했다. 후보에서 추가한 기관과 결제 1원, 시퀀스 증가분도 역이관 후 유지됐다. 시점 복구는 별도 합성 테이블로 시험했다. 첫 시도의 peer 인증 실패는 자료 입력 명령을 postgres OS 계정으로 실행해 해결했다.

저장소 루트에서 아래 명령으로 로컬 후보를 재검증한다. 기존 검수용 저장소 이미지 `eduops-restic:review-v51-1215`가 필요하다. 재빌드하면 패키지 버전과 이미지 ID가 바뀔 수 있으므로 새 검사 경로를 사용한다.

```powershell
docker build -f eduops_v31/ops/docker/Dockerfile.db-resolute-review -t eduops-db:resolute-review-1221 eduops_v31
if ($LASTEXITCODE) { throw 'Build failed' }
$candidate = docker image inspect eduops-db:resolute-review-1221 --format '{{.Id}}'
$noble = 'sha256:e562c56ed450cf2366ad161bcdb2804a15532f3394941c3b0f8de40123fd62ed'
python -B eduops_v31/ops/docker/scan-images.py --refresh-db ./resolute-scan eduops-db:resolute-review-1221
if ($LASTEXITCODE) { throw 'Review scan findings before proceeding' }
foreach ($version in 51,53) {
    & ./eduops_v31/ops/docker/verify-alpine-import.ps1 -SourceImage $noble -TargetImage $candidate -RoundTrip -SchemaVersion $version
}
& ./eduops_v31/ops/docker/verify-alpine-db.ps1 -TargetImage $candidate
```

### Ubuntu 26.04 패키지 고지 검증

동일한 이미지에서 [DB 고지 ZIP](../../output/security-v51/1218-artifact-check/resolute-1221/resolute-notices.zip)을 수집했다. SHA-256은 `39584546a38308b6f8c108e0383e4a4a6bf1bbbcd0bffe3c11dfc89617537d47`이다. PostgreSQL 17과 pgBackRest를 포함한 130개 패키지별 copyright 파일, 공통 라이선스 17개, inventory.json 및 SHA256SUMS가 들어 있다.

[검사 도구](../ops/resolute-notices.py)는 Trivy 원본 JSON의 해시와 검사 완료 여부를 확인하고 이미지 ID로 로컬 이미지를 지정한다. dpkg 설치 패키지의 이름·전체 버전·아키텍처와 Trivy의 패키지 ID·아키텍처를 대조한다. 기존 ZIP은 덮어쓰지 않는다. 아래 명령은 위에서 만든 원본 검사 폴더를 사용한다. 두 번째 명령은 Docker 없이 실행할 수 있다.

```powershell
python -B eduops_v31/ops/resolute-notices.py ./resolute-scan ./resolute-notices.zip --collect
python -B eduops_v31/ops/resolute-notices.py ./resolute-scan ./resolute-notices.zip
```

고지 수집 범위는 dpkg 패키지다. 별도 복사한 PostgreSQL 시작 스크립트와 저장소 키의 출처·배포 조건 및 소스 제공 범위는 추가 검토한다. 재검사 시 별도 보관한 ZIP 해시와도 대조한다. 기존 Bookworm 승인 조건과 Compose 설정은 유지한다.

### Ubuntu 26.04 백엔드 연동

[시험 기록](../../output/security-v51/1218-artifact-check/resolute-1221/backend-check.log)에서 위 후보 이미지 ID를 확인했다. 네트워크를 격리하고 로컬 peer, 호스트 SCRAM 인증을 적용했다. 백엔드 후보 이미지에서 추출한 JAR을 test 프로필로 실행했다. 빈 DB에 V53까지 적용했고 health와 readiness 모두 UP이었다.

별도 시험 DB에서 작업 트리의 백엔드로 Maven clean verify를 실행했다. 인증·권한 통합 45건, Python 이관 연동 1건 및 나머지 19건 모두 통과했다. 합성 서명을 사용한 실제 ClamAV 검사도 포함했다. 실패·오류·생략은 모두 0건이다. 재빌드 JAR의 SHA-256은 기동한 후보와 동일한 `c8b2fe54e5141148dd6a0b8ea46f3d1d05447c5279bb15ca181a853d533e393c`이다.

### 복귀 후보 통합 고지와 Compose 검증

[후보 ZIP](../../output/security-v51/1218-artifact-check/resolute-1221/candidate-resolute.zip) SHA-256은 `e3c4f57cbdb67d89f9cdb12cc5f042620987472a976d8210b7da8186bd729082`다. 기존 앱·OpenBao·pq·Snowflake 고지와 앱·Noble OS 고지 각 140개를 유지했다. OS ZIP의 Bookworm 경로와 이미지 목록 항목을 제거하고 별도 resolute-notices.zip에 후보 130개 패키지의 고지를 포함했다. 원본 ZIP 두 개는 변경하지 않았다.

저장소 루트에서 실행한다. 생성 시 새 파일명을 지정하고 기존 결과만 검증할 때는 마지막 명령만 실행한다. 이 조합은 12월 21일 검토한 두 입력 ZIP의 SHA-256에 고정된다. 새 입력은 해시와 구성 검토가 필요하다.

```powershell
$root = 'output/security-v51/1218-artifact-check'
$db = "$root/resolute-1221"
$base = "$root/candidate-619d2ed/candidate-notices.zip"
python -B eduops_v31/ops/resolute-notices.py "$db/raw" "$db/resolute-notices.zip" --base $base --bundle "$db/candidate-resolute.zip"
python -B eduops_v31/ops/resolute-notices.py "$db/raw" "$db/resolute-notices.zip" --base $base --verify-bundle "$db/candidate-resolute.zip"
```

[Compose 설정](docker_deployment.md)에서 noble, bookworm, resolute-review 각각 일반 실행과 마이그레이션 구성을 해석하고 사전 검사를 통과했다. 후보에 Noble 데이터 볼륨 또는 Bookworm 백업 경로를 잘못 지정한 구성은 거부됐다. 모의 백업 시험에서 두 기존 경로를 모두 거부하고 후보 전용 경로에서 전체 백업 명령을 확인했다. 이 단계에서 운영 Compose를 기동하거나 운영 복귀 대상을 변경하지 않았다.

### 12월 21일 복원 DB 서비스 기동 및 권한 검증

[서비스 시험 기록](../../output/security-v51/1218-artifact-check/resolute-1221/services.log) · 외부 포트를 열지 않은 내부망에서 Noble에 이관 계정으로 V53까지 적용하고 합성 기관 27개를 넣었다. 후보 DB로 논리 복원한 후 prod,container 프로필의 백엔드, Apache, OpenBao와 합성 서명을 사용한 ClamAV를 함께 실행했다. 준비 상태, SPA, CSRF 프록시, 로그인과 기관 목록 두 페이지의 순서 및 중복 여부를 확인했다. 가온 검색은 4건이었다. 브라우저 조작은 포함하지 않았다.

[권한 검사](../ops/docker/check-runtime-grants.sql)는 시험용 edu_app으로 직접 접속한다. 세 역할의 관리자 권한 부재, edu_owner 로그인 금지, edu_migrate의 명시적 역할 전환과 비상속, edu_app의 역할 멤버십 부재를 확인했다. 앱의 DB·스키마 생성 권한, edu 테이블 소유·TRUNCATE 권한, Flyway 이력 쓰기 및 감사 로그 수정·삭제 권한이 없고 감사 로그 추가, 정산 상태 수정과 청구 상태 조회 권한이 있음을 확인했다.

12월 22일 아래 `-RestoreReview -ApiOnly` 시험을 다시 실행했다. 복원 DB에서 동일한 세션 권한 전환 방식으로 정상 상태를 확인한 뒤, 별도 트랜잭션에서 각각 `edu_app`에 Flyway 이력의 `description` 열만 INSERT 또는 UPDATE할 수 있도록 허용했다. 두 경우 모두 권한 검사가 초과 권한을 감지했다. 각 트랜잭션은 롤백했다. 서비스 준비 상태, Apache SPA·CSRF 프록시, 복원한 기관의 페이지 조회·검색·정렬도 통과했다.

저장소 루트에서 아래 두 시험을 독립 실행한다. 같은 검수 이미지가 로컬에 있어야 한다.

```powershell
$db = 'sha256:f5f5c830878fcf37a24ccda006235e881df43f9a56feadc43802b73f195f208a'
$bao = 'sha256:02d3c47ff969828f1e5731a54ccedfa1ee1156692a0b9204c251bee19f4ebe2d'
$images = @{
    DbImage = $db
    BaoImage = $bao
    RestoreSourceImage = 'sha256:e562c56ed450cf2366ad161bcdb2804a15532f3394941c3b0f8de40123fd62ed'
    AppImage = 'sha256:d593b43c1eabd5fce9d2b8c73472c6904d9fd4a23ac8f3e768ab41b3aed0e4b7'
    WebImage = 'sha256:6dc36050edeac9bbf64200697d2848c32294544ffbdff206166c75e9da04b143'
}
& ./eduops_v31/ops/docker/verify-images.ps1 @images -RestoreReview -ApiOnly
& ./eduops_v31/ops/docker/verify-recovery.ps1 -DbImage $db -BaoImage $bao -ResticImage eduops-restic:review-v51-1215
```

### DB·키·첨부파일 연계 복구

[연계 시험 기록](../../output/security-v51/1218-artifact-check/resolute-1221/coordinated.log) · 첫 실행에서 OpenBao 봉인 해제 직후 활성 노드가 없어 Transit 초기화가 실패했다. 초기화와 Raft 복원 시 로컬 노드가 리더가 된 것을 확인하도록 수정한 뒤 전체 과정을 다시 수행했다.

pgBackRest 시점 복구, restic 파일 복원과 해시 검사, OpenBao Raft 복원과 기존 시험 키 봉인 해제를 통과했다. 첫 복구에서 결제 900원만 유지됐다. WAL 보관과 백업을 재개한 뒤 두 번째 복구에서 900원과 125원이 유지되고 이후 33원은 제외됐다. 두 회차 모두 peer·SCRAM 인증, 합성 민감정보 세 필드 복호화, 다른 대상·이력·필드에 대한 복호화 거부, 첨부 다운로드 및 SHA-256 일치를 확인했다.

원본 DB·OpenBao 중지 요청부터 첫 다운로드 검증까지 130.254초였다. 이 시험은 별도의 test 프로필과 MockMvc, 시험 DB 관리자 계정 및 모의 ClamAV를 사용했다. 실제 서비스 이미지 기동과 권한은 위 논리 복원 시험에서 따로 검증했다. 실제 운영 계정의 권한 및 원본 대조, 운영 호스트의 복구 목표 충족 여부, 복귀 절차 승인과 이미지 고정은 별도 검증 대상이다.

#### 12월 22일 연계 복구 재시험

위 `verify-recovery.ps1` 명령을 로컬 격리 환경에서 다시 실행했다. 원본 중지 요청부터 첫 다운로드 검증 완료까지 **89.055초**가 걸렸다. 합성 자료로 한 번 측정한 값이며 운영 복구 목표 충족 여부는 미정이다.

| 단계 | 소요 시간 | 확인 결과 |
|---|---:|---|
| restic 복원 및 검증 | 3.046초 | 첨부파일과 Raft 스냅샷 해시 일치 |
| 첫 DB 복구 | 38.863초 | 900원만 유지, peer·SCRAM 인증 성공 |
| OpenBao 복원 및 봉인 해제 | 22.342초 | 기존 시험 키 사용, 리더 확인 |
| 첫 다운로드 시험 | 19.420초 | RecoveryLiveIT 통과 |
| WAL 보관 및 백업 재개 | 21.017초 | 새 복구 시점 확보 |
| 두 번째 DB 복구 | 20.250초 | 900원·125원 유지, 33원 제외 |
| 두 번째 다운로드 시험 | 18.331초 | RecoveryLiveIT 통과 |

첫 다운로드까지의 측정값에는 원본 중지 시간(5.383초)이 포함된다. 이후 백업 재개와 두 번째 복구는 별도로 측정했다. 업로드 1회와 다운로드 2회 모두 실패·오류·생략이 없었다.

## 기존 Bookworm 검사 대상

PostgreSQL 17.12 및 pgBackRest 2.60.1이 설치된 Debian 12.15 이미지 `sha256:0c21ed327b23f5d49d4003631133d6b1fe8a1b3fe2c2fc111e0882cebb9931b4`를 검사했다. [Trivy 결과](../../output/security-v51/1218-artifact-check/candidate-619d2ed/db-bookworm-xml/findings.csv)의 심각 2행과 높음 84행을 CVE로 묶으면 32개다. 이 중 15개가 krb5 바이너리 패키지 네 개에 각각 집계됐다. 중간·낮음·미분류는 이 표에서 제외했다.

## 패키지 갱신 가능성

DB를 기동하지 않은 임시 컨테이너에서 APT 목록만 갱신했다. Bookworm, updates, security, PGDG 저장소가 응답했다. [로컬 조회 기록](../../output/security-v51/1218-artifact-check/candidate-619d2ed/bookworm-audit.txt)의 dpkg 설치 버전, Trivy 버전, apt-cache policy 후보 버전이 23개 패키지 모두 일치했다. 검사기가 지정한 수정 버전도 없다. 이 상태에서 갱신 대상 목록만 확대해도 해당 버전은 바뀌지 않는다.

각 행의 설치 버전은 연결한 Debian 보안 추적기의 Bookworm 또는 Bookworm security 소스 패키지 표에서 vulnerable로 확인했다. 마지막 열은 Bookworm별 처리 메모다. 대시는 별도 메모를 확인하지 못한 경우다. 메모와 실제 바이너리 영향 여부를 구분하고 모든 원본 탐지를 유지한다.

| Debian 원문 | Trivy | 소스 | 설치 및 APT 후보 버전 | 해당 바이너리 패키지 | 메모 |
|---|---|---|---|---|---|
| [CVE-2026-54369](https://security-tracker.debian.org/tracker/CVE-2026-54369) | 높음 | acl | 2.3.1-3 | libacl1 | postponed |
| [CVE-2026-154195](https://security-tracker.debian.org/tracker/CVE-2026-154195) | 높음 | cryptsetup | 2:2.6.1-4~deb12u2 | libcryptsetup12 | — |
| [CVE-2026-154197](https://security-tracker.debian.org/tracker/CVE-2026-154197) | 높음 | cryptsetup | 2:2.6.1-4~deb12u2 | libcryptsetup12 | — |
| [CVE-2026-91094](https://security-tracker.debian.org/tracker/CVE-2026-91094) | 높음 | dpkg | 1.21.23 | dpkg | postponed |
| [CVE-2026-41992](https://security-tracker.debian.org/tracker/CVE-2026-41992) | 높음 | gzip | 1.12-1 | gzip | postponed |
| [CVE-2026-107364](https://security-tracker.debian.org/tracker/CVE-2026-107364) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-112315](https://security-tracker.debian.org/tracker/CVE-2026-112315) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-112316](https://security-tracker.debian.org/tracker/CVE-2026-112316) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-112317](https://security-tracker.debian.org/tracker/CVE-2026-112317) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-112318](https://security-tracker.debian.org/tracker/CVE-2026-112318) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-112319](https://security-tracker.debian.org/tracker/CVE-2026-112319) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-112320](https://security-tracker.debian.org/tracker/CVE-2026-112320) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-112321](https://security-tracker.debian.org/tracker/CVE-2026-112321) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-112322](https://security-tracker.debian.org/tracker/CVE-2026-112322) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-112323](https://security-tracker.debian.org/tracker/CVE-2026-112323) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-118380](https://security-tracker.debian.org/tracker/CVE-2026-118380) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-119079](https://security-tracker.debian.org/tracker/CVE-2026-119079) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-137717](https://security-tracker.debian.org/tracker/CVE-2026-137717) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-71199](https://security-tracker.debian.org/tracker/CVE-2026-71199) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-71200](https://security-tracker.debian.org/tracker/CVE-2026-71200) | 높음 | krb5 | 1.20.1-2+deb12u5 | libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 | — |
| [CVE-2026-6653](https://security-tracker.debian.org/tracker/CVE-2026-6653) | 심각 | libxml2 | 2.9.14+dfsg-1.3~deb12u6 | libxml2 | postponed |
| [CVE-2026-74860](https://security-tracker.debian.org/tracker/CVE-2026-74860) | 높음 | libxml2 | 2.9.14+dfsg-1.3~deb12u6 | libxml2 | postponed |
| [CVE-2026-86138](https://security-tracker.debian.org/tracker/CVE-2026-86138) | 높음 | libxml2 | 2.9.14+dfsg-1.3~deb12u6 | libxml2 | postponed |
| [CVE-2026-86140](https://security-tracker.debian.org/tracker/CVE-2026-86140) | 높음 | libxml2 | 2.9.14+dfsg-1.3~deb12u6 | libxml2 | postponed |
| [CVE-2026-86142](https://security-tracker.debian.org/tracker/CVE-2026-86142) | 높음 | libxml2 | 2.9.14+dfsg-1.3~deb12u6 | libxml2 | postponed |
| [CVE-2026-86143](https://security-tracker.debian.org/tracker/CVE-2026-86143) | 높음 | libxml2 | 2.9.14+dfsg-1.3~deb12u6 | libxml2 | postponed |
| [CVE-2026-86144](https://security-tracker.debian.org/tracker/CVE-2026-86144) | 높음 | libxml2 | 2.9.14+dfsg-1.3~deb12u6 | libxml2 | postponed |
| [CVE-2025-69720](https://security-tracker.debian.org/tracker/CVE-2025-69720) | 높음 | ncurses | 6.4-4 | libncursesw6, libtinfo6, ncurses-base, ncurses-bin | no-dsa |
| [CVE-2023-2953](https://security-tracker.debian.org/tracker/CVE-2023-2953) | 높음 | openldap | 2.5.13+dfsg-5 | libldap-2.5-0 | no-dsa |
| [CVE-2026-9538](https://security-tracker.debian.org/tracker/CVE-2026-9538) | 높음 | perl | 5.36.0-7+deb12u4 | libperl5.36, perl, perl-base, perl-modules-5.36 | postponed |
| [CVE-2026-16742](https://security-tracker.debian.org/tracker/CVE-2026-16742) | 높음 | systemd | 252.39-1~deb12u2 | libsystemd-shared, libsystemd0, libudev1, systemd | postponed |
| [CVE-2023-45853](https://security-tracker.debian.org/tracker/CVE-2023-45853) | 심각 | zlib | 1:1.2.13.dfsg-1+deb12u1 | zlib1g | ignored |

## 영향 판단과 재검사 조건

- **zlib1g** · [Debian 메모](https://security-tracker.debian.org/tracker/CVE-2023-45853)는 Bookworm의 zlib에서 해당 MiniZip을 빌드하지 않는다고 설명한다. zlib1g 파일 목록에서 MiniZip이 확인되지 않았고 패키지 이름과 /usr·/lib 파일명 검색도 일치 항목이 없었다. 별도 번들·정적 포함 여부까지 판정하지 않았으므로 비해당 검토 대상으로만 기록한다.
- **libxml2** · [Debian 판정](https://security-tracker.debian.org/tracker/CVE-2026-6653)은 수정 보류다. pg_config에서 libxml 지원을 확인했고 postgres가 libxml2.so.2를 로드한다. 백엔드 리소스 및 이관 스크립트에서 XMLPARSE, XPATH, XMLTABLE, XML_IS_WELL_FORMED 호출과 ::xml 변환을 검색했으나 발견하지 못했다. 동적 SQL과 복원 대상 데이터의 XML 처리 가능성은 남아 있다. 라이브러리를 임의 제거하지 않는다.
- **krb5·OpenLDAP** · PostgreSQL은 GSSAPI와 LDAP를 지원하며 실제 연결 라이브러리에도 포함된다. [복구 시험](../ops/docker/recovery/db.sh)은 로컬 peer와 호스트 SCRAM 인증을 검사한다. 이 설정만으로 관련 라이브러리 전체의 비해당을 판정하지 않는다.
- **재검사** · Bookworm 수정판이 공급되면 설치 버전·후보 버전을 다시 대조하고 별도 태그로 재빌드한다. Trivy 재검사 후 PostgreSQL·pgBackRest 기동, Noble에서 별도 Bookworm 클러스터로 논리 복원, 금액·권한·시퀀스 대조를 반복한다. 다른 배포판의 패키지를 혼합하거나 Noble 데이터 볼륨을 복귀 DB에 연결하지 않는다.
