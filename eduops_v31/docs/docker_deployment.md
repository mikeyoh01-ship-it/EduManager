# Docker 설치·배포·복구 가이드 V3.1
2026-12-07 | 구현 후 적용할 템플릿 | Rocky Linux 9 단일 서버 + 독립 백업

## 배포 전 회귀 검사

`eduops_v31`에서 `python ops/docker/recovery/test-compose-templates.py`를 실행하면 Docker Compose가 임시 디렉터리에서 실제 템플릿과 시험용 변수로 구성 JSON을 생성한다. 세 DB 변형별로 기본 실행, 마이그레이션, 알림 구성의 사전 검사 통과와 웹훅 중복 마운트 거부를 확인한다. 운영 .env와 비밀 파일을 복사하지 않으며 컨테이너를 시작하지 않는다.

프로젝트 루트에서 PowerShell로 실행한다. 아래 검사는 운영 DB에 연결하지 않는다. 로컬에 `postgres:17-bookworm` 이미지가 있어야 한다.

검수용 OpenBao와 ClamAV를 먼저 준비한다. OpenBao는 공식 2.7.4 이미지에 Alpine 패키지 갱신을 적용한다. ClamAV의 로컬 기본 검사는 공식 1.5.5 고정 이미지를 사용한다. CI는 같은 이미지를 기반으로 Alpine 패키지를 갱신한다. 운영 Compose의 이미지 선택은 별도다.

CI와 같은 방식으로 후보를 검증하려면 `eduops_v31`에서 다음 명령을 실행한다.

```powershell
docker build --pull --no-cache -f ops/docker/Dockerfile.clamav -t eduops-clamav:qa-v51 .
./ops/docker/verify-clamav.ps1 -Image eduops-clamav:qa-v51 -Refresh
./ops/docker/verify-clamav-reload.ps1 -Image eduops-clamav:qa-v51
```

2026-12-23 로컬 검수에서 libcurl 8.24.0-r0과 busybox, busybox-binsh, ssl_client 1.38.0-r13을 확인했다. Trivy 0.77.0은 Alpine 패키지 39개에서 공지 0건을 보고했다. Alpine 3.25 지원 종료 정보는 인식하지 못했다. 임시 컨테이너에서 daily 서명은 28210에서 28219로 갱신됐고 합성 서명 탐지, 정상 파일 검사, 공식 DB의 7일 기준을 통과했다. 이 갱신은 이미지에 저장되지 않는다.

`./ops/docker/verify-clamav.ps1`은 로컬에 준비된 고정 이미지를 네트워크 없이 실행한다. 엔진 1.5.5와 daily DB 정보를 확인하고 공식 DB와 시험용 서명을 함께 로드해 정상 파일 통과와 합성 문자열 탐지를 확인한다. 마지막으로 공식 DB만 사용해 7일 초과 시 실패하도록 검사한다. 7일은 ClamAV 경고에 맞춘 검수 기준이며 운영 허용 기간은 별도 승인한다.

`./ops/docker/verify-clamav.ps1 -Refresh`는 임시 컨테이너에서 외부 통신을 허용해 FreshClam으로 갱신 후 같은 검사를 수행한다. 갱신 실패 시 기존 DB로 수행한 탐지 결과만으로 통과 처리하지 않는다. 종료 시 갱신본도 삭제된다. 운영 승인 시에는 실제 호스트의 clamd가 사용하는 DB 버전과 갱신 실패 경보 수신을 별도로 확인한다.

2026-12-22 검수에서 내장 daily 28210(12월 13일)은 7일 초과로 차단됐다. 갱신한 daily 28218(12월 21일 UTC, 서명 355,843개)은 DB 검증과 7일 검사를 통과했다. 두 경우 모두 정상 파일은 OK, 합성 파일은 EduOps.Test.UNOFFICIAL FOUND였다. clamd를 실행하지 않아 FreshClam의 데몬 알림은 전달되지 않았다.

`./ops/docker/verify-clamav-reload.ps1`은 별도 임시 컨테이너에서 clamd를 실행하고 공식 서버에서 서명을 갱신한다. 주기적 자체 점검을 1시간으로 설정하고 직접 재시작이나 RELOAD 명령 없이 이미지의 FreshClam NotifyClamd 설정으로 갱신 전후 VERSION 응답을 비교한다. 더 새 버전이 없으면 재적용을 입증할 수 없어 실패로 끝난다.

이후 시험용 FreshClam 설정에서 로컬 미러 연결 실패를 유도한다. OnErrorExecute가 루프백 TCP 수신기에 `ClamAVUpdateFailed`를 전달하고 기존 데몬이 마지막 정상 버전으로 파일을 검사해야 한다. 이 수신기와 오류 처리 설정은 시험 전용이다. 운영 승인 전 별도로 실제 경보 경로와 담당자 수신을 확인한다.

2026-12-23 후보 이미지 `eduops-clamav:review-1223` 통합 시험에서 clamd는 재시작 없이 daily 28210에서 28219로 전환했다. 미러 연결 실패를 모의하자 FreshClam이 코드 11로 종료했고 로컬 수신기가 `ClamAVUpdateFailed`를 받았다. 이후 clamd는 28219를 유지했고 정상 파일 검사를 통과했다.

2026-12-22 통합 시험에서 clamd의 daily 버전이 28210에서 28218로 바뀌었다. 미러 연결 실패 시 FreshClam 종료 코드 11과 로컬 경보 수신을 확인했다. 이후에도 clamd는 28218을 유지했고 clamdscan으로 정상 파일을 검사한 결과는 OK였다. 전체 시험은 종료 코드 0으로 완료됐다.

```powershell
$clam = 'clamav/clamav:1.5.5@sha256:46eb6eaa5c37f92e472b9347090a5bb09f6d2ed57a0fce36af0843ddea98eddd'
docker pull $clam
docker build --no-cache --target bao -f ops/docker/Dockerfile.services -t eduops-bao:review-v51-p1 .
```

OpenBao 재빌드 시 Alpine 저장소의 시점에 따라 패키지 버전과 이미지 ID가 바뀔 수 있다. 아래 OS 점검 절차로 두 이미지를 다시 확인한다. `python ops/docker/check-alpine.py <Trivy-원본-JSON>`은 같은 폴더의 summary.json과 보고서 해시를 확인한 뒤 공식 Alpine main·community 보안 DB를 다운로드한다. 로컬 검수 이미지의 apk 도구로 수정 버전을 비교하며 미적용 항목이 있으면 종료 코드 1을 반환한다. 보안 DB에 수정 버전이 없는 항목이나 별도로 설치된 바이너리까지 검사하지는 않는다.

1. `./ops/docker/verify-upgrade.ps1`은 격리된 PostgreSQL에 V48까지 적용하고 가상 데이터를 넣은 다음 V49~V51 SQL을 순서대로 실행한다. 공급처 변경 전후 주문명, 기관별 부서 연결과 원문 보존, 엑셀 검증·등록 이력과 실행 계정의 변경 제한을 확인한다. 이어서 V51에서 [교재 결제 이관의 오류 처리와 재실행](migration_review.md)을 검사한다. 종료 시 임시 컨테이너를 정리한다.
2. `./ops/docker/verify-backend.ps1`은 별도 PostgreSQL과 ClamAV를 사용해 백엔드 테스트를 실행한다. 로컬 Maven 이미지와 의존성 캐시 볼륨, ClamAV 이미지가 필요하다.

업그레이드 검사는 합성 데이터에 대한 SQL 회귀 검사다. 운영 이관 전에는 백업 복구 환경에서 Flyway 이력과 실제 이관 전후 건수를 추가로 대조한다.

### 격리 HTTP 성능 검사

프로젝트 루트(eduops_v31)에서 아래 명령을 실행한다. 로컬에 PostgreSQL 17 Bookworm, Maven 3.9 Eclipse Temurin 21 이미지와 백엔드 검사용 Maven 캐시 볼륨(기본 eduops-m2)이 필요하다.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\ops\docker\verify-performance.ps1
```

기본 Bookworm 대신 로컬 Noble 후보를 시험할 때는 위 명령 끝에 `-DbImage eduops-db:noble-review-1216`을 추가한다. 2026-12-17 로컬 Noble 시험에서 JVM이 인식한 프로세서는 8개, 최대 힙은 512 MiB였다. 예열을 제외한 결과는 다음과 같다.

| 시험 | 요청 수 | 오류 | 중앙값 | p95 | 최댓값 |
|---|---:|---:|---:|---:|---:|
| 20명 동시 목록 조회 | 200 | 0 | 142.16 ms | 218.00 ms | 251.34 ms |
| 20명 동시 CSV 출력(각 99건) | 20 | 0 | 234.10 ms | 428.64 ms | 439.31 ms |

별도 단일 CSV 출력은 10,001건(300,140바이트)에 2.741초가 걸렸다. 이 구간의 JVM 힙은 시작 시 86.03 MiB, 관측 최대 93.42 MiB였다.

외부 네트워크와 공개 포트 없이 임시 DB와 시험용 서버를 실행한다. 가상 계정 20개로 로그인하고 교육현황 10,001건을 대상으로 예열 20회 후 20명씩 10회 동시 요청한다. 목록 p95가 2초를 넘거나 응답 내용, CSV 행 순서와 합계, 동시 출력 20건 또는 감사 건수 검증이 실패하면 종료 코드가 0이 아니다. 로그의 PERF 행에서 단일 대량 출력 시간과 JVM 힙 사용량을 확인한다. 힙은 서버와 부하 생성기를 포함하며 20ms 간격으로 측정한다. 운영과 같은 검수 환경에서 별도 실측이 필요하다.

CSV 출력은 서버 인스턴스별로 Hikari 최대 연결 수의 절반까지 동시에 처리한다. 독립 감사 기록에 추가 연결이 필요하므로 최대 연결 수는 2 이상으로 설정한다. 10초 대기 후에도 자리가 없으면 HTTP 503과 EXPORT_BUSY를 반환한다.

### 이미지 OS 패키지 점검

Python 3.11 이상과 Docker를 사용한다. 배포용 빌드에서는 캐시된 패키지 갱신 계층을 재사용하지 않도록 승인한 기반 이미지 다이제스트와 `--no-cache`를 사용한다. 아래 명령은 로컬 검수 이미지 예시다. 정식 검토에서는 사용할 앱·웹·DB·OpenBao·ClamAV·모니터링·백업 이미지를 모두 넣는다.

```powershell
$scanner = 'aquasec/trivy@sha256:6c905f47039ccead7e05e9c452b9a880e02d5a410d7eb6b70fa71fd9f7f54a36'
docker pull $scanner
docker run --rm -v eduops-review-trivy:/root/.cache/trivy $scanner image --download-db-only --no-progress
if ($LASTEXITCODE -ne 0) { throw 'Trivy DB update failed' }
python ops/docker/scan-images.py backend/target/os-review eduops-app:qa-v51 eduops-web:qa-v51 eduops-db:qa-v51
python ops/docker/export-image-review.py backend/target/os-report backend/target/os-review
```

스캔은 매번 새 폴더를 지정한다. 이미지 ID로 저장한 임시 아카이브를 읽기 전용으로 마운트하고 외부 네트워크 없이 검사한다. 가장 큰 이미지의 아카이브를 저장할 여유 공간이 필요하다. 원본 보고서는 내부 검토용으로 보관한다. 요약본의 complete가 true인지, DB 갱신 시각과 각 이미지 ID가 검토 대상과 일치하는지 확인한다. 내보내기는 원본 보고서의 SHA-256을 대조한다. 이전 결과와 재검사 결과를 함께 내보낼 때는 검사 폴더를 추가 인수로 준다.

검사 도구는 HIGH 또는 CRITICAL이 있으면 종료 코드 1을 반환한다. 보고서 생성 성공만으로 배포를 승인하지 않는다. 패키지별 수정 버전과 배포판 공지를 확인하고 새 이미지로 재검사한다. 잔여 위험과 예외 승인 근거를 기록한다. OS 패키지 외에 JRE·Apache·OpenBao 등 별도 설치된 바이너리와 앱 의존성은 각각 점검한다.

### 모니터링과 백업 도구 재검사

#### Prometheus 전용 Grafana 비교 검사

아래 OS 갱신본 `eduops-grafana:review-v51-1215`과 웹 강화 후보를 먼저 준비한다. 별도 이미지에서 번들 Tempo 플러그인을 제외하므로 Tempo 데이터 소스나 추적 조회를 사용하는 환경에는 적용하지 않는다. 이 검사는 내부 네트워크의 임시 Webhook 수신기만 사용한다.

```powershell
docker build -f ops/docker/Dockerfile.grafana-metrics-review -t eduops-grafana:metrics-v51 ops/docker
if ($LASTEXITCODE) { throw 'Grafana review build failed' }
./ops/docker/verify-openbao.ps1 -BaoImage eduops-bao:review-v51-p1
./ops/docker/verify-images.ps1 -AppImage eduops-app-review:migration-qa-v51 -WebImage eduops-web:roles-hardened-v51 -DbImage eduops-db:review-v51-1215 -Monitoring -GrafanaImage eduops-grafana:metrics-v51
```

`-GrafanaImage`를 생략하면 기존 전체 플러그인 이미지로 검증한다. 기본 Compose와 운영 설정은 유지한다.

#### 전체 플러그인 및 백업 도구 검사

12월 15일 [검수 후보](release_review_v51.md)는 운영 승인 전이다. eduops_v31에서 로컬 이미지와 검사 DB를 준비한 뒤 실행한다. 검사 폴더는 매번 새로 지정한다.

```powershell
docker run --rm -v eduops-trivy-1215:/root/.cache/trivy $scanner image --download-db-only --no-progress
docker build -f ops/docker/Dockerfile.restic-review -t eduops-restic:review-v51-1215 ops/docker
docker build -f ops/docker/Dockerfile.grafana-review -t eduops-grafana:review-v51-1215 ops/docker
$tools = @('restic/restic:0.18.0', 'restic/restic:0.20.0', 'eduops-restic:review-v51-1215',
           'prom/node-exporter:v1.13.1', 'prometheuscommunity/postgres-exporter:v0.21.1',
           'prom/prometheus:v3.17.0', 'grafana/grafana:13.4.0', 'eduops-grafana:review-v51-1215')
$scan = 'backend/target/review1215/tools-repeat'
python ops/docker/scan-images.py --go-tools --cache-volume eduops-trivy-1215 $scan @tools
python ops/docker/export-image-review.py --targets backend/target/review1215/tools-export $scan
./ops/docker/verify-recovery.ps1 -DbImage eduops-db:review-v51-1215 -ResticImage eduops-restic:review-v51-1215
```

Go 실행 파일의 패키지 목록이 없으면 검사가 중단된다. 심각 또는 높음 등급이 있으면 결과를 저장하고 1로 종료한다. 내보낼 때 완료 여부와 원본 해시를 검사한다. 버전이 보고되지 않은 행은 빈칸으로 유지한다. OS 미식별 이미지에서는 실행 파일 검사만 확인한다. UNKNOWN은 심각도 미분류로 별도 검토한다.

### 배포 이미지 기동 검사

프로젝트 루트의 PowerShell에서 다음 명령을 실행한다. 앞의 회귀 검사 절차에서 준비한 OpenBao와 ClamAV를 사용한다. 예시의 로컬 이미지 태그는 검증 전용이다.

```powershell
docker build -f ops/docker/Dockerfile.backend -t eduops-app:qa-v51 .
docker build -f ops/docker/Dockerfile.web -t eduops-web:qa-v51 .
docker build -f ops/docker/Dockerfile.db-bookworm -t eduops-db:qa-v51 .
./ops/docker/verify-images.ps1 -DbImage eduops-db:qa-v51
```

스크립트는 내부망에 임시 서비스를 만들고 합성 자격증명으로 V51 마이그레이션, 실행 계정의 DDL 제한, 준비 상태, Apache 화면과 CSRF 응답을 확인한다. 호스트 포트를 공개하지 않는다. 검증 후 임시 컨테이너와 네트워크를 정리하며 빌드한 이미지는 남긴다. [검사 범위와 인수 조건](release_review_v51.md)을 확인한다.

### 일반 배포 이미지의 업무 API 회귀 검사

`-ApiOnly`와 검사 종류 한 가지를 함께 지정한다. 매번 별도의 임시 DB가 생성된다. 일반 앱 이미지에 Python을 추가하지 않고 별도 클라이언트에서 합성 요청을 보낸다. 브라우저 조작과 HTTPS 검사는 별도 절차로 수행한다.

```powershell
docker pull python:3.12-bookworm
docker build -f ops/docker/Dockerfile.db-noble -t eduops-db:noble-transfer .
$images = @{
    AppImage = 'eduops-app:qa-v51'
    WebImage = 'eduops-web:qa-v51'
    DbImage = 'eduops-db:noble-transfer'
    BaoImage = 'eduops-bao:review-v51-p1'
}
foreach ($review in 'RoleReview','BusinessReview','PaymentReview','TaxReview','RenewalReview') {
    $mode = @{ $review = $true }
    ./ops/docker/verify-images.ps1 @images -ApiOnly @mode
}
```

각각 교육·출력 권한, 교재·강사·계약·지급 초안, 지급·정정 원장, 세무 검토·납부, 갱신 인계를 확인한다. 복귀 후보의 경우 `DbImage`에 해당 Bookworm 태그를 지정한다.

### 일반 배포와 이관 검토 이미지 분리

기본 Compose는 `eduops-app:${EDUOPS_TAG}`를 사용한다. 추가 구성은 같은 태그에서도 `eduops-app-review:${EDUOPS_TAG}`로 빌드한다. 기존에 이관 검토용으로 쓴 태그를 일반 배포에 재사용할 때는 기본 이미지를 다시 빌드하고 아래 검사로 확인한다. Dockerfile의 빌드 단계에서만 이관 소스를 읽을 수 있도록 BuildKit을 사용한다. 기본 이미지에서도 Flyway 스키마 변경은 동작한다.

같은 작업본에서 아래 두 후보를 빌드한다. `verify-runtime-split.ps1`은 Compose 설정과 이미지 내부 파일을 확인하며 서비스를 기동하지 않는다. 통합 검사는 앞서 준비한 웹 강화본, DB와 Grafana 검토본을 사용한다.

```powershell
docker build -f ops/docker/Dockerfile.backend -t eduops-app:runtime-qa-v51 .
if ($LASTEXITCODE) { throw 'Runtime build failed' }
docker build --build-arg MIGRATION_REVIEW=true -f ops/docker/Dockerfile.backend -t eduops-app-review:runtime-qa-v51 .
if ($LASTEXITCODE) { throw 'Review build failed' }
./ops/docker/verify-runtime-split.ps1 -RuntimeImage eduops-app:runtime-qa-v51 -ReviewImage eduops-app-review:runtime-qa-v51
./ops/docker/verify-images.ps1 -AppImage eduops-app:runtime-qa-v51 -WebImage eduops-web:roles-hardened-v51 -DbImage eduops-db:review-v51-1215 -Monitoring -GrafanaImage eduops-grafana:metrics-v51
./ops/docker/verify-images.ps1 -AppImage eduops-app-review:runtime-qa-v51 -WebImage eduops-web:roles-hardened-v51 -DbImage eduops-db:review-v51-1215 -MigrationReview
```

검토 종료 시 원본과 이력을 보존하고 이관 추가 구성을 제외한 기본 이미지로 앱을 다시 생성한다. 이전의 공용 태그에 남아 있는 이관용 이미지를 일반 서비스에 사용하지 않는다.

### 이관 검토 이미지 격리 검사

기존 검사에 쓰는 DB·OpenBao·ClamAV 이미지를 준비한다. 빌드 시 예시 설정의 기본 태그와 겹치지 않게 별도 태그를 지정한다. 아래 경로는 Compose 구문 검사용이며 실제 폴더를 연결하거나 Compose 서비스를 시작하지 않는다.

```powershell
$env:EDUOPS_TAG='migration-qa-v51'
$env:MIGRATION_REVIEW_DIR='/srv/eduops-test-fixtures'
docker compose --env-file ops/docker/.env.example -f ops/docker/compose.yaml -f ops/docker/compose.migration-review.yaml build app web
if ($LASTEXITCODE) { throw 'Image build failed' }
./ops/docker/verify-images.ps1 -AppImage eduops-app-review:migration-qa-v51 -WebImage eduops-web:migration-qa-v51 -DbImage eduops-db:review-v51-1215 -MigrationReview
```

검사기는 임시 Docker 볼륨에 가상 교육 13건과 지급 26건을 만든다. 앱에서 원본은 읽기만 가능하고 이력 폴더에는 쓸 수 있어야 한다. Apache를 경유해 비로그인·CSRF 누락 요청 차단, 반려와 재승인, 순번 충돌, 이력 및 감사 기록을 검사한다. 비교 결과는 전부 일치, 지급 1건·26원 누락, 잘못된 결과 파일의 세 경우로 확인한다. 검사 전용 클라이언트는 내부 HTTP에서만 쿠키를 메모리에 보관한다. 브라우저의 HTTPS 쿠키 처리와 대상 호스트의 SELinux 권한은 별도로 확인한다. [실제 배치 연결과 해제 절차](migration_review.md)를 참고한다.

### Chromium 관리자 업무 시나리오

앞에서 빌드한 검토용 이미지와 같은 DB·OpenBao·ClamAV를 사용한다. 프로젝트 루트에서 브라우저 검사 도구를 앱 의존성과 분리해 설치한다.

```powershell
npm.cmd install --ignore-scripts --no-audit --no-fund --no-save --prefix frontend/target/browser-qa playwright@1.65.2
node frontend/target/browser-qa/node_modules/playwright/cli.js install chromium --only-shell
./ops/docker/verify-images.ps1 -AppImage eduops-app-review:migration-qa-v51 -WebImage eduops-web:migration-qa-v51 -DbImage eduops-db:review-v51-1215 -BrowserReview
```

`-BrowserReview`는 별도의 가상 배치를 만들고 검사 중에만 Apache를 127.0.0.1의 임의 포트에 연결한다. 가상 계정으로 로그인할 수 있으므로 신뢰할 수 있는 단독 검증 PC에서 실행한다. 실제 원본이나 운영 서비스를 연결하지 않는다. 기본 API 검사는 별도로 `-MigrationReview`로 실행한다.

Chromium에서 관리자 메뉴 진입, 입력 누락 안내, 반려, 두 탭 간 중복 저장 차단 및 재조회, 재승인, 새로고침 후 상세 이력, 결과 일치·누락·파일 오류, 로그아웃을 확인한다. 각 비교 단계마다 별도 로그인하고 마지막에 DB의 성공 감사 기록을 대조한다. 화면은 `frontend/target/browser-qa/`에 저장하며 실패 시 `failure.png`를 확인한다. 임시 컨테이너와 볼륨은 종료 시 정리한다. 이 검사는 로컬 HTTP 환경에서 실행하므로 운영 HTTPS와 실제 사용자 인수 검사는 별도다.

### HTTPS 로그인과 세션 만료 검사

위 Chromium 검사와 같은 이미지와 도구를 준비한다. 아래 명령은 각각 새 배치와 임시 인증서를 만든다. 두 검사는 같은 이름의 검증 화면을 저장하므로 기록을 구분하려면 실행 사이에 화면을 별도 보관한다.

```powershell
$images = @{
    AppImage = 'eduops-app-review:migration-qa-v51'
    WebImage = 'eduops-web:migration-qa-v51'
    DbImage = 'eduops-db:review-v51-1215'
}
./ops/docker/verify-images.ps1 @images -HttpsReview -QuickSession
./ops/docker/verify-images.ps1 @images -HttpsReview
```

- 검사용 Apache가 로컬 임시 포트에서 TLS를 종료한다. 검사기는 127.0.0.1 인증서의 주소, 신뢰 여부와 발급한 인증서 일치를 확인한다. Chromium은 해당 임시 공개키에만 인증서 예외를 적용한다. 시스템 신뢰 저장소를 수정하지 않으며 검사 후 키 볼륨을 정리한다.
- 가상 슈퍼관리자로 로그인하고 이관 업무를 수행한다. 새로고침 후 인증 유지와 로그아웃 후 다른 탭의 재조회 거부를 확인한다. 유휴 상태가 끝난 뒤 첫 재조회에서 401과 로그인 화면을 확인하고 다시 로그인한다. 이 검사는 요청 없이 화면 자체가 잠기는지를 검사하지 않는다.
- `-QuickSession`은 검사용 앱 컨테이너에만 1분 제한을 적용한다. 35초 간격의 조회 두 번이 성공하고 이후 65초 동안 요청을 멈추면 재조회가 거부돼야 한다. 기본 검사는 서버 시간 설정을 변경하지 않고 15분 5초 동안 요청을 멈춘다.
- 실제 호스트 Apache와 Certbot 인증서 체인, 도메인, 갱신, 브라우저의 기본 신뢰 여부는 운영 인수 환경에서 별도 확인한다. 이 명령은 운영 호스트에 접속하지 않는다.

### 최신 웹 화면을 유지한 패키지 조정 검증

아래 역할 검사에 사용하는 `eduops-web:roles-qa-v51`을 먼저 준비한다. 검토용 Dockerfile의 기본 웹 태그는 이전 검수본이므로 입력 태그를 명시한다. 모듈을 사용하는 운영 설정이 있는지 별도 확인한다.

```powershell
docker build --target web --build-arg WEB_IMAGE=eduops-web:roles-qa-v51 -f ops/docker/Dockerfile.review -t eduops-web:roles-hardened-v51 ops/docker
if ($LASTEXITCODE) { throw 'Web review build failed' }
function Get-EduOpsWebManifest([string]$Image) {
    $files = docker run --rm --network none --entrypoint sh $Image -ec 'cd /usr/local/apache2; find htdocs conf -type f -exec sha256sum {} +'
    if ($LASTEXITCODE -or !$files) { throw 'Web manifest failed' }
    return $files
}
$before = Get-EduOpsWebManifest eduops-web:roles-qa-v51
$after = Get-EduOpsWebManifest eduops-web:roles-hardened-v51
if (Compare-Object $before $after -CaseSensitive) { throw 'Web files changed' }
$images = @{
    AppImage = 'eduops-app-review:migration-qa-v51'
    WebImage = 'eduops-web:roles-hardened-v51'
    DbImage = 'eduops-db:review-v51-1215'
}
./ops/docker/verify-images.ps1 @images -RenewalReview
./ops/docker/verify-images.ps1 @images -RoleReview
```

두 검사는 별도 임시 DB를 사용한다. 기존 웹으로 대조할 때는 `WebImage`만 `eduops-web:roles-qa-v51`로 되돌린다. 기본 Compose 설정과 운영 태그는 유지한다.

### HTTPS 역할별 메뉴와 조회 권한 검사

위 검토용 앱·DB 이미지와 Chromium을 준비하고 현재 소스에서 웹 이미지를 빌드한다.

```powershell
docker build -f ops/docker/Dockerfile.web -t eduops-web:roles-qa-v51 .
if ($LASTEXITCODE) { throw 'Image build failed' }
./ops/docker/verify-images.ps1 -AppImage eduops-app-review:migration-qa-v51 -WebImage eduops-web:roles-qa-v51 -DbImage eduops-db:review-v51-1215 -RoleReview
```

검사는 임시 DB에 기본 역할별 가상 계정을 만든다. 동일한 브라우저에서 로그아웃 후 다음 계정으로 전환하며 14개 메뉴를 대조한다. 교육 재무 집계, 엑셀 이력, 이관 검토, 직원, 역할, 감사 이력의 조회 응답을 확인하고 제한된 관리자 주소를 직접 열어 접근 거부 화면과 데이터 표 부재를 확인한다. 마지막으로 임시 DB의 조회 직원에게 엑셀 조회·실행 권한을 추가하고 슈퍼관리자 전용 제한을 다시 검사한다. 실제 권한표는 변경하지 않는다.

같은 `-RoleReview` 검사에서 가상 기관에 7개 계정의 조회 범위를 설정하고 교육 개설과 회차의 작업 권한을 확인한다. 검사용 `role-fixtures.sql`은 임시 DB 전용이다. Chromium에서 작업 버튼과 다운로드 파일을 확인하고 내부망의 별도 클라이언트가 각 역할로 로그인해 API의 처리 결과와 거부 응답을 대조한다.

| 기본 역할 | 교육 등록·수정 및 회차 추가·수정·삭제 | 교육 목록 CSV | 매출 열 CSV | 엑셀 양식 6종 |
|---|---|---|---|---|
| 슈퍼관리자 | 허용 | 허용 | 허용 | 허용 |
| 관리자 | 허용 | 허용 | 허용 | 차단 |
| 운영 직원 | 허용 | 허용 | 차단 | 차단 |
| 정산 담당 | 차단 | 허용 | 허용 | 차단 |
| 조회 직원·지급 승인·감사 담당 | 차단 | 차단 | 차단 | 차단 |

교육 개설 등록은 `COURSE_RUN:CREATE`, 교육 수정 및 회차 변경은 `COURSE_RUN:UPDATE`를 사용한다. 교육 개설 자체의 삭제 기능은 제공하지 않는다. 검사기는 작업별 성공 감사 기록을 대조하고 조회 직원에게 엑셀 권한을 추가해도 6종 양식 다운로드가 거부되는지 확인한다.

### 교재·강사·플랫폼·지급 초안 권한 검사

위 역할 검사와 동일한 이미지와 Chromium을 준비한 뒤 아래 명령을 별도로 실행한다.

```powershell
./ops/docker/verify-images.ps1 -AppImage eduops-app-review:migration-qa-v51 -WebImage eduops-web:roles-qa-v51 -DbImage eduops-db:review-v51-1215 -BusinessReview
```

임시 V51 DB에 가상 교재, 공급처, 강사 배정, 지급대상을 만든다. 내부망 클라이언트에서 7개 역할의 등록과 수정, 일반 열과 재무 열의 CSV 응답을 검사한다. 허용된 변경은 작업 종류와 계정별 성공 감사 이력에 대조한다. HTTPS Chromium에서 같은 가상 자료를 조회해 등록·수정 버튼과 CSV 파일 내용을 확인한다.

| 업무 | 등록 | 수정 | 일반 열 다운로드 | 재무 열 다운로드 |
|---|---|---|---|---|
| 교재 주문 초안 | 슈퍼관리자·관리자·운영·정산 | 등록과 동일 | 등록과 동일 | 슈퍼관리자·관리자·정산 |
| 강사 기본 정보 | 슈퍼관리자·관리자·운영 | 등록과 동일 | 등록과 동일 | 해당 없음 |
| 플랫폼 계약 | 슈퍼관리자·관리자·운영 | 등록과 동일 | 슈퍼관리자·관리자·운영·정산 | 슈퍼관리자·관리자·정산 |
| 강사료 지급 초안 | 슈퍼관리자·운영·정산 | 슈퍼관리자·정산 | 슈퍼관리자·정산·승인 | 일반 열과 동일 |

운영 직원의 플랫폼 매출과 지급 기본금액 입력은 별도 거부 사례로 확인한다. 실제 지급 승인·송금·세무 신고를 수행하지 않는다. 두 SQL 파일은 검사기 전용이며 운영 DB에서 실행하지 않는다.

### 강사료 지급 단계별 권한과 중복 처리 검사

앞의 역할 검사와 동일한 이미지, Chromium을 준비하고 아래 명령을 실행한다.

```powershell
./ops/docker/verify-images.ps1 -AppImage eduops-app-review:migration-qa-v51 -WebImage eduops-web:roles-qa-v51 -DbImage eduops-db:review-v51-1215 -PaymentReview
```

임시 DB에서만 요청자에게 승인 역할을 겸임시키고 정산 담당자에게 가상 지급대상 한 건의 계좌 버전 연결 권한을 준다. 검사용 앱에서만 `fixture-v27`을 허용한다. 계좌 버전은 모의 암호문이고 검토 금액은 동작 확인용이다. 실제 세무 정책이나 계좌 유효성을 검증하지 않는다.

내부망에서 요청자 제출, 재무 검토, 세무 결과와 계좌 버전 연결, 별도 승인자 승인, 부분·잔액 이체 확인 및 두 번의 취소를 실행한다. 두 세션에 같은 키를 쓰면 같은 처리 결과가 반환되고 서로 다른 키로 같은 버전을 처리하면 한 요청만 성공해야 한다. 이후 키와 본문이 일치하는 재시도, 변경된 본문, 이전 버전 요청도 확인한다.

검사기는 DB에서 승인 상태 복귀, 순지급액 0원, 이체 원본과 취소 기록, 작업별 감사 이력을 대조한다. HTTPS Chromium에서 정산 담당자·승인자·감사 담당자의 이체 확인 버튼과 이력 조회 범위를 확인한다. 가상 이체 기록만 처리하며 외부 금융기관과 통신하지 않는다. 검사 종료 시 임시 컨테이너와 데이터 볼륨을 정리한다.

### 세무 검토 금액과 원천징수 신고·납부 기록 검사

위 지급 검사와 같은 이미지와 Chromium을 준비한다. 프로젝트 루트에서 별도 실행한다.

```powershell
./ops/docker/verify-images.ps1 -AppImage eduops-app-review:migration-qa-v51 -WebImage eduops-web:roles-qa-v51 -DbImage eduops-db:review-v51-1215 -TaxReview
```

검사용 서버와 임시 DB에서만 가상 세무 버전 `fixture-v27`과 모의 계좌 버전을 사용한다. 검증 자료는 `ops/docker/check_tax.py`에 있다. 5개 유형의 입력 사례 9건으로 기본 강사료·교안비·기타 금액·실비의 합산과 부가세 포함·별도 처리, 총지급액에서 소득세와 지방소득세를 뺀 실지급액을 대조한다. 세액과 원천징수 기준액은 미리 정한 입력값이다. 세율, 과세 대상과 절사 기준의 적정성은 별도 승인이 필요하다.

가상 이체 확인 후 신고·납부 기록을 두 세션에서 동시에 저장하고 원장과 감사 이력을 대조한다. 납부 기록 후 이체 한 건을 취소해 재검토 표시와 추가 납부 차단을 확인한다. HTTPS 브라우저에서는 정산·승인·감사 역할로 신고 대기, 납부 완료, 재검토 필요, 기록 불가 상태의 표시와 저장 권한을 확인한다. 실제 신고, 세금 납부, 은행 이체는 수행하지 않는다.

### 플랫폼 계약 갱신 알림과 담당자 인계 검사

위 역할별 검사와 같은 이미지와 Chromium을 준비한다. 프로젝트 루트에서 실행한다.

```powershell
./ops/docker/verify-images.ps1 -AppImage eduops-app-review:migration-qa-v51 -WebImage eduops-web:roles-qa-v51 -DbImage eduops-db:review-v51-1215 -RenewalReview
```

검사용 앱에만 3초 주기를 지정한다. 임시 DB의 한국 날짜를 기준으로 가상 계약 7건을 만들고 실제 예약 작업이 업무를 생성할 때까지 기다린다. 업무를 직접 삽입하거나 운영 스케줄을 변경하지 않는다.

종료 60일 전 계약에는 1건, 30일 전에는 2건, 7일 전에는 3건이 생성돼야 한다. 61일 전, 종료일 경과, 취소, 종료일 미정 계약은 제외한다. Chromium에서 담당자가 **업무 체크리스트 → 내 담당만**으로 기한을 확인하고 7일 전 계약의 가장 이른 업무를 완료한다. 이후 임시 DB에서 해당 계약의 담당자를 변경한다. 다음 실행 후 기존 담당자에게 완료 업무가 남고 새 담당자에게 미완료 2건이 배정되는지 검사한다. 기한·중복·담당자와 완료 감사 기록은 DB에서 대조한다.

검증 화면은 `frontend/target/browser-qa/`의 `renewal-staff.png`, `handover-staff.png`, `handover-finance.png`에 저장한다. 실제 담당자 확인은 [사용자 매뉴얼](user_manual.md)의 플랫폼 도입현황 절차를 따른다.

### 격리 지표 수집과 경보 수신 검사

검수 이미지와 prom/prometheus:v3.17.0, prometheuscommunity/postgres-exporter:v0.21.1, eduops-grafana:review-v51-1215, maven:3.9-eclipse-temurin-21 및 아래 Alertmanager를 로컬에 준비한다. eduops_v31에서 실행한다.

```powershell
docker pull prom/alertmanager@sha256:4e3d029e69c7f61dd53a2b31a3dc427a2b81736cffca185c0854075e07969e36
./ops/docker/verify-images.ps1 -AppImage eduops-app:review-v51-1214-p1 -WebImage eduops-web:review-v51-1215 -DbImage eduops-db:review-v51-1215 -Monitoring
```

검수용 내부 네트워크에만 임시 계정과 수신기를 만든다. Grafana에서 Prometheus의 앱·Exporter 수집 상태와 DB 연결 지표를 조회한다. 임시 Exporter를 중지하고 경보가 도착하면 다시 생성한다. 수신한 발생·해제 알림의 업무명, 인스턴스와 시작 시각을 대조한다. 검수에서는 수집·평가 주기를 3초로 단축하며 1분 지속 조건은 유지한다. 실제 담당자에게 발송하지 않는다.

#### ClamAV 갱신 경보 검수

eduops_v31에서 `python ops/docker/monitoring/verify-clamav-alerts.py`를 실행한다. 위 Prometheus·Alertmanager·Maven 이미지와 고정 ClamAV 이미지, `prom/node-exporter:v1.13.1`, `python:3.12-bookworm`을 로컬에 준비한다. 외부 통신과 호스트 포트 공개 없이 임시 미러와 수신기를 사용한다.

앞에서 빌드한 CI 후보 이미지로 시험하려면 `python ops/docker/monitoring/verify-clamav-alerts.py --image eduops-clamav:qa-v51`을 실행한다. 이미지 지정 시에도 로컬 이미지만 사용한다. 임시 미러는 이미지에 포함된 서명을 제공하므로 최신성은 별도로 `verify-clamav.ps1 -Refresh`로 확인한다.

시험용 실행기는 FreshClam이 성공하면 0, 실패하면 1을 node_exporter의 textfile 수집기에 원자적으로 기록한다. Prometheus는 `eduops_clamav_update_failed`가 1분간 1이면 `EduOpsClamAVUpdateFailed` 경보를 보낸다. 정상 미러로 돌아온 뒤 Alertmanager의 발생·해제 웹훅에서 심각도, 대상, fingerprint와 시작 시각을 대조한다.

2026-12-23 `eduops-clamav:review-1223`으로 규칙 시험과 내부 웹훅 연동 시험을 통과했다. 갱신 실패, 기한 초과, 잘못된 결과 값, 지표 누락, 수집기 중단의 다섯 경우 모두 발생과 해제 알림의 fingerprint와 시작 시각이 일치했다. 운영 수신처에는 발송하지 않았다.

시험용 실행기는 같은 파일에 다음 확인 기한을 Unix 초 단위로 나타낸 `eduops_clamav_update_deadline_seconds`도 기록한다. 시험에서는 실행 후 1시간을 사용한다. 운영 적용 시 실제 실행 주기와 허용 지연에 맞춰 기한을 정하고 결과와 기한을 함께 기록해야 한다. Prometheus 작업 이름은 `clamav`로 지정한다.

| 1분간 지속된 상태 | 경보 | 복구 시험 |
|---|---|---|
| 수집 성공, 마지막 결과는 정상이나 다음 확인 기한 경과 | `EduOpsClamAVUpdateOverdue` | FreshClam 재실행 후 기한 갱신 |
| 수집 성공, 갱신 결과가 0(성공)과 1(실패) 이외의 값 | `EduOpsClamAVUpdateResultInvalid` | 지표 작성기의 종료 코드 변환을 확인하고 지표 재생성 |
| 수집 성공, 해당 인스턴스의 갱신 결과 또는 기한 지표 누락 | `EduOpsClamAVMetricMissing` | FreshClam 실행으로 지표 파일 다시 생성 |
| 수집기 중단으로 수집 실패 | `EduOpsTargetDown` | 동일한 node_exporter 재시작 |

수집기 중단 중에는 지표 누락 경보를 중복으로 보내지 않는다. 갱신 실패가 기록된 동안에는 기한 경과 경보를 별도로 보내지 않는다. Prometheus 설정에서 대상 자체가 삭제된 경우는 이 규칙의 감지 범위 밖이다.

내장 daily.cvd를 제공하는 미러로 통신 복구를 검증하므로 최신 서명 여부는 별도 검사한다. 운영 Compose에는 이 시험용 지표 작성기와 수집 대상을 추가하지 않았다. 운영 적용 전 실제 갱신 작업의 결과 지표, 수집 중단 감시 및 담당자 수신을 확인한다.

2026-12-23 검수에서 promtool 규칙 시험과 통합 시험이 통과했다. 갱신 실패 시험에서 FreshClam 종료 코드는 0 → 11 → 0이었다. 별도로 시험용 갱신 결과 지표에 11을 직접 기록해 잘못된 값에 대한 경보를 확인하고 FreshClam을 다시 실행해 정상 값을 복원했다. 임시 수신기에서 갱신 실패, 기한 경과, 잘못된 결과 값, 지표 누락, 수집기 중단에 대한 firing·resolved 알림 5쌍을 확인했다. 각 쌍의 fingerprint와 시작 시각이 일치했다.

Compose에서 prometheus.yml과 eduops.rules.yml을 함께 배치한다. 30초 주기로 평가하며 아래 상태가 1분간 지속되면 해당 경보가 발생한다. 운영 임계시간은 인수 시 조정한다.

| 경보 | 조건 | 점검 대상 |
|---|---|---|
| EduOpsTargetDown | 앱 또는 PostgreSQL Exporter 수집 실패 | 대상 프로세스와 내부 네트워크 |
| EduOpsPostgresUnavailable | Exporter 수집 성공, `pg_up=0` | DB 상태와 모니터링 계정 연결 |
| EduOpsPostgresMetricMissing | Exporter 수집 성공, 같은 인스턴스의 `pg_up` 누락 | Exporter 설정과 지표 노출 여부 |

### 관리자 장애 및 복구 알림

기본 구성은 외부 수신처를 등록하지 않는다. 승인된 수신처가 준비되면 [알림 추가 구성](../ops/docker/compose.alerts.yaml)을 사용한다. Alertmanager는 내부 metrics 망에서 알림을 받고 notifications 망으로 웹훅을 보낸다. 호스트에 관리 포트를 게시하지 않는다. 수신처는 Alertmanager 웹훅 JSON을 처리하고 성공 시 2xx로 응답해야 한다. 리디렉션을 따르지 않는다.

`notifications` 네트워크와 `alert_webhook` 시크릿은 Alertmanager만 사용한다. 시크릿은 한 번만 연결한다. 사전 검사는 같은 파일을 다른 시크릿이나 Compose 설정 파일로 연결하거나 해당 파일 또는 상위 디렉터리를 직접 바인드 마운트한 구성도 거부한다.

1. 운영 담당자가 승인한 HTTPS 주소 한 줄을 `ops/docker/secrets/alert_webhook`에 보관한다. Alertmanager 실행 계정이 파일을 읽을 수 있는지 확인한다. 주소를 Git, 명령행, .env 또는 검수 기록에 남기지 않는다. 실제 수신처와 통신 허용 범위를 별도 확인한다.
2. `ops/docker`에서 `sudo bash preflight.sh --alerts`를 실행한다. 이 검사는 URL 형식과 Compose 연결 설정을 확인하며 발송하지 않는다. 승인 다이제스트와 기존 Prometheus 이미지의 일치 여부를 확인한다.
3. 배포와 발송 승인 후에만 아래 명령으로 반영한다. 이후 전체 구성 갱신 시에도 알림 파일을 함께 지정한다. 기본 구성만으로 Prometheus를 다시 만들면 수신처 연결이 해제된다.

```bash
base=(docker compose --env-file .env -f compose.yaml -f compose.backup.yaml)
"${base[@]}" -f compose.alerts.yaml up -d --no-deps --no-build --pull never alertmanager prometheus
```

4. Prometheus의 활성 Alertmanager 대상과 수신 측의 장애·복구 한 쌍을 확인한다. 동일 fingerprint와 startsAt, alertname, job, instance를 대조한다. 운영 서비스 중단 없이 승인된 시험 경보를 사용한다. 반복 간격 4시간은 예시값이다. 당직자가 확인한 시각과 내부 증빙 번호를 남긴다.
5. 이전 기본 구성으로 복귀할 때는 같은 셸에서 `"${base[@]}" up -d --no-deps --no-build --pull never prometheus`로 알림 대상 마운트를 해제하고 `"${base[@]}" -f compose.alerts.yaml stop alertmanager`로 발송을 중지한다. 알림 상태 볼륨을 보존한다.

격리 시험은 검수용 임시 자격 증명과 내부 HTTP 수신기를 사용한다. Prometheus 수집과 평가 주기는 3초로 단축하고 장애 지속 기준은 1분으로 유지한다. 운영 HTTPS 경로, 실제 당직자 수신, 모니터링 서버 자체 중단은 별도 확인한다.

### OpenBao 실연동 검사

프로젝트 루트에서 PowerShell로 `./ops/docker/verify-openbao.ps1`을 실행한다. PostgreSQL과 Maven은 백엔드 검사와 같은 로컬 이미지와 캐시를 사용한다. 기본 OpenBao 테스트 이미지는 `eduops-bao:review-v51-p1`이다.

첫 연결 지연은 기본 검사 종료 후 `./ops/docker/verify-openbao.ps1 -HalfCpu`로 재검사한다. Maven과 테스트 JVM이 있는 컨테이너만 0.5 CPU로 제한한다. OpenBao와 PostgreSQL은 같은 방식으로 별도 실행한다. 두 모드 모두 운영 프로필과 동일하게 요청별 제한 시간 3,000ms를 적용한다. 로그의 `OpenBao first login and encrypt`는 새 클라이언트의 AppRole 로그인과 첫 암호화에 걸린 합산 시간이다. 개별 요청의 시간 제한과 직접 비교하지 않는다. 실패할 경우 테스트 종료 코드와 실패한 메서드를 함께 확인한다.

- 외부 네트워크와 호스트 포트를 열지 않는다. 일회용 OpenBao 개발 서버와 PostgreSQL을 사용하며, 테스트용 CA와 암호화·복호화 전용 AppRole 자격증명을 임시 볼륨에서 읽는다. 서버가 발급한 인증서를 검증하며 운영 비밀 파일을 연결하지 않는다.
- `OpenBaoLiveIT`를 별도로 실행한다. 지급대상·계좌 버전·필드·첨부파일 식별자가 달라지면 복호화를 거부하는지 확인한다. 두 필드에 같은 키를 지정해 필드 이름만 바뀌는 경우도 검사한다.
- 계좌 키를 교체하고 새 암호문의 버전과 기존 계좌의 복호화를 확인한다. 서버 프로세스를 일시 정지한 동안 상태 점검 실패, 저장·열람 요청의 HTTP 503 응답, 추가 저장 차단을 검사한다. 재개 후 재인증 열람과 캐시 금지, 계좌 및 감사 테이블의 가상 원문 잔존 여부를 검사한다.
- 테스트 종료 시 임시 컨테이너와 익명 볼륨을 정리한다. 운영 전에는 별도 환경에서 실제 발급 정책, 인증서와 SecretID 교체, 장기 토큰 갱신, Raft 백업 복원과 이전 키 복구를 검증한다. 개발 서버 설정은 운영에 사용하지 않는다.

### 격리 복구 훈련

테스트 전용 Docker 환경과 PowerShell을 사용한다. Maven 캐시 볼륨 `eduops-m2`와 `maven:3.9-eclipse-temurin-21` 이미지를 준비하고 프로젝트 루트에서 실행한다. 빌드와 이미지 다운로드 이후 훈련은 외부 네트워크 없이 진행한다.

```powershell
Get-Content ops/docker/Dockerfile.db-noble -Raw -Encoding utf8 | docker build -t eduops-db:restore-check -
docker image inspect eduops-bao:review-v51-p1 --format '{{.Id}}'
docker pull restic/restic:0.18.0
./ops/docker/verify-recovery.ps1
```

1. 예시 환경으로 Compose 기본 구성과 백업·마이그레이션 조합을 검사한다. 임시 마운트와 모의 Docker 명령으로 백업 경로가 루트이거나 미마운트 상태일 때, 실행 중인 DB가 다른 저장소를 참조할 때 백업이 중단되는지 확인한다.
2. 앱에서 가상 PNG를 등록한다. OpenBao가 TLS와 AppRole로 파일 키를 보호한다. 이 검사에서는 ClamAV 판정만 모의 처리한다. 첨부 등록 후 임시 PostgreSQL 17에 암호화된 pgBackRest 전체 백업을 만들고 이후 변경을 WAL로 보관한다.
3. 파일과 키가 바뀌지 않는 동안 OpenBao Raft 스냅샷을 만들고 restic으로 스냅샷과 암호화된 파일을 백업해 `check --read-data`를 실행한다. 가상 결제 900원을 저장한 후 복구 지점 `eduops_consistent`를 생성한다. 이후 77원을 추가하고 WAL 보관을 확인한다. 기존 임시 DB와 OpenBao를 중지한 뒤 restic으로 새 경로에 복원해 SHA-256을 비교한다.
4. 새 PostgreSQL에 지정 시점까지 복구해 900원 한 건과 첨부 메타데이터 한 건을 확인한다. 새 OpenBao에 스냅샷을 복원하고 최초 테스트 키로 봉인을 해제한다. Flyway가 꺼진 새 앱 프로세스에서 MockMvc로 로그인하고 복원 경로의 파일을 다운로드해 원본 바이트와 DB의 SHA-256을 대조한다.

성공 시 `RECOVERY_MS`에 단계별 경과 시간이 밀리초로 출력된다. `stopToVerifiedDownload`는 중지 요청부터 복원 후 앱 다운로드 테스트 종료까지의 전체 시간이다. 개별 단계와 중복 합산하지 않는다. Maven 테스트 기동과 Docker 명령 처리 시간도 포함한다.

첫 다운로드 검증 후 격리 DB에서 WAL 보관을 다시 켜고 pgBackRest 검사를 실행한다. 새 전체 백업을 만든 뒤 합성 결제 125를 입력하고 복구 지점 `eduops_after_recovery`를 지정한 다음 33을 추가한다. 새 DB로 두 번째 복원을 수행해 900과 125만 남고 첨부 메타데이터가 1건인지 확인한다. 이어서 앱을 다시 시작해 로그인, 첨부 복호화, 원본 바이트와 SHA-256 대조를 반복한다. 이때 첫 복원에서 되살린 OpenBao와 파일을 유지한다. 이 세 단계의 시간은 각각 `resumeArchiveAndBackup`, `secondDbRestoreAndVerify`, `secondAppDownloadTest`에 기록하며 첫 다운로드 시간에서 제외한다.

별도 검사 `./ops/docker/verify-db-restart.ps1 -DbImage eduops-db:check-ab508d6`는 Compose의 DB 재시작 정책을 독립된 임시 DB에 적용한다. 가상 금액 900을 커밋하고 다른 세션에서 77을 입력한 뒤 미확정 거래가 열린 상태를 확인하고 PostgreSQL을 즉시 종료한다. Docker가 한 번 재시작한 뒤 900만 남아야 한다. 새 금액 125를 저장하고 2건 합계 1,025를 확인할 때까지의 시간이 `DB_RESTART_MS`다. 이 검사는 DB 볼륨이 남아 있는 상황만 다룬다. 백업 복구는 담당자가 복구 지점을 정하고 별도 절차를 시작해야 한다.

정상 종료 시 임시 컨테이너와 익명 볼륨을 정리한다. 이 훈련에서는 일회용 자격증명, 단일 봉인 해제 키, 가상 데이터만 사용한다. 운영에서는 독립 백업 장치와 키의 별도 보관, 운영 인증서, 다인 봉인 해제, 실제 장애 알림과 RPO/RTO를 인수 환경에서 별도 검증한다. 운영 볼륨에 이 훈련의 복구 명령을 실행하지 않는다.

### 12-B 격리 시험 결과 읽기

`verify-recovery.ps1`은 단계별 `RECOVERY_MS`와 두 회차의 `RECOVERY_OBJECTIVES`를 출력한다. `coordinated`는 DB와 OpenBao 중단 후 파일·키·DB를 복원한 회차다. `databaseRestart`는 WAL 보관과 백업을 재개한 뒤 DB만 다시 복구한 회차다. 두 번째 회차도 최초 파일·키 백업 시점을 사용한다.

- `elapsedMs.database`, `files`, `keys`는 각 복구 지점 생성 작업을 시작하기 직전부터 중단 요청까지의 시간이다. 단일 경과 시간계로 측정하며 실제 지점 생성보다 일찍 측정을 시작해 간격을 보수적으로 계산한다. 두 번째 DB 측정에는 WAL 보관 재개와 전체 백업 시간도 포함된다.
- `elapsedMs.download`는 중단 요청부터 합성 자료의 복호화와 다운로드 검증이 끝날 때까지다. 사용자 로그인과 운영 서비스 재개 시간은 [운영 인수 기록](acceptance_v51.md#12-b-복구-시점과-서비스-재개)에서 따로 측정한다.
- 초기 목표는 `targetMs`, 초과한 항목은 `exceeded`에 기록한다. 하나라도 초과하면 시험은 실패한다. `withinTargets`는 격리 시험의 비교 결과이고 `deploymentApproved`는 항상 false다. 두 회차 결과가 모두 없으면 통과로 처리하지 않는다.

## 1. 배포 형태와 구성도
직접 설치 방식은 deployment_native.md에 유지한다. Docker 방식은 Docker Engine Community + Compose v2를 사용하며 Docker Desktop은 필요 없다. 호스트 Apache/Certbot/firewalld/SELinux/Fail2ban과 독립 백업 스케줄러는 그대로 유지한다. 호스트 Apache가 HTTPS를 종료하고 컨테이너 Apache가 정적 SPA 및 API 프록시를 수행한다. 기존 Apache를 재활용할 수 있는 하이브리드 구성이다. Kubernetes는 도입하지 않는다.

```mermaid
flowchart TD
 U[직원 브라우저] -->|HTTPS 443| H[호스트 Apache / Certbot]
 subgraph R[Rocky Linux 9 + Docker Engine]
 H -->|127.0.0.1:18080| W[web: Apache + React]
 W -->|edge /api| A[app: Java21 Spring Boot4]
 A -->|data| D[(db: PostgreSQL17 + pgBackRest)]
 A -->|transit / TLS| B[bao: OpenBao Transit]
 A -->|data| C[clamav]
 A --> F[(암호화 증빙 볼륨)]
 P[Prometheus] -->|metrics| A
 P --> E[Postgres exporter]
 E --> D
 G[Grafana OSS] --> P
 end
 D --> X[독립 백업 장치]
 F --> X
 B -->|Raft snapshot| X
```

| 서비스 | 역할 | 호스트 포트 |
|---|---|---|
| 호스트 Apache | HTTPS/ACME | 80/443 |
| web | SPA + API proxy | 127.0.0.1:18080 |
| app | REST / actuator | 없음 |
| db | PostgreSQL 17 | 없음 |
| bao | TLS/Transit | 없음 |
| clamav | 파일 검사 | 없음 |
| prometheus / postgres-exporter | 지표 | 없음 |
| grafana | 관리자 모니터링 | 127.0.0.1:13000 (SSH 터널) |

OpenBao는 앱과 공유하는 내부망 `transit`에만 연결한다. `data`와 `edge`, `metrics`는 별도 내부망으로 유지하고 ClamAV 업데이트에는 전용 외부 연결을 사용한다. app의 관리 포트는 컨테이너 내부 다른 네트워크에서도 접근 가능할 수 있으므로 actuator SecurityFilterChain으로 수집자만 허용하고 민감 endpoint는 비활성화한다. Docker published port는 호스트 방화벽 규칙을 우회할 수 있으므로 loopback bind, Docker 방화벽 정책, 외부 실측을 함께 검증한다. 내부 네트워크와 loopback publish 호환성은 선정 Engine 버전에서 확인한다. 필요 시 web에 전용 비내부 ingress 네트워크를 추가하고 외부 포트는 loopback 유지한다.

## 2. 사전 준비 및 설치
실제 도메인, 서버 IP, 백업 마운트, 내부 CA, 이미지 버전은 운영 담당자가 결정한다. 기존 서버에서 무조건 실행하지 않는다. Rocky Linux 9에서 CentOS/RHEL 호환 저장소 이용 가능 여부 및 패키지 서명을 공식 문서와 실서버에서 확인한다.
```bash
sudo dnf install -y dnf-plugins-core
sudo dnf config-manager --add-repo https://download.docker.com/linux/centos/docker-ce.repo
sudo dnf install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo systemctl enable --now docker
sudo docker version
sudo docker compose version
getenforce
```
Docker 그룹은 사실상 root 수준이므로 일반 업무 직원에게 권한을 주지 않는다. SELinux enforcing 유지, Docker daemon 원격 TCP 노출 금지, privileged 및 docker.sock 마운트 금지. swap은 암호화 또는 OpenBao에 대해 비활성화하고 cgroup 제한을 실제 검증한다. 16GB 서버에서 DB/JVM/ClamAV/모니터링의 메모리를 측정 후 제한을 확정한다.

## 3. 파일 준비와 이미지 고정
프로젝트 루트에서 실행한다. `backend/`, `frontend/` 실제 소스 및 테스트가 구현된 이후에만 빌드한다. ops/docker/.env.example을 .env로 복사하고 REPLACE_APPROVED_TAG 및 모든 base image를 승인된 패치 태그/다이제스트로 고정한다. 빌드 OS, apt 패키지, Java/Node 버전도 SBOM에 기록한다. Dockerfile은 실제 Maven 단일 실행 JAR 산출물 이름과 frontend dist 경로를 확인 후 조정한다. Dockerfile.db에 포함된 pgBackRest 버전이 PG17을 지원하는지 확인한다.
```bash
cd ops/docker
umask 077
test ! -e .env && cp .env.example .env || exit 1
mkdir -p secrets/app secrets/bao-tls
# 아래는 신규 비밀 생성 예시. 기존 비밀번호 덮어쓰기 금지.
for f in db_admin grafana_admin monitor_password; do
  test -e "secrets/$f" || openssl rand -hex 32 > "secrets/$f"
done
```
별도로 `secrets/app/spring.datasource.password`, OpenBao AppRole credential 파일, `bao-ca.crt`, `secrets/bao-tls/server.crt`, `server.key`, `ca.crt`를 보안 담당자가 공급한다. TLS 인증서 SAN에 bao를 포함한다. 실제 컨테이너 UID/GID에 최소 읽기 권한 부여, 상위 폴더 접근 및 SELinux :Z 확인. 앱 UID 10001에 appfiles 쓰기 권한 초기화, 임시 파일 암호화 디스크 및 swap 정책 적용. Compose secrets는 로컬 파일 마운트이며 자체 암호화 저장소가 아니다. 파일과 백업 접근 통제를 별도로 한다. 비밀값을 .env, Git, 명령행 인수, 이미지 레이어에 기록하지 않는다.

### 신규 설치와 기존 DB 전환

신규 설치는 `.env.example`의 `DB_VARIANT=noble`을 사용한다. 기존 설치에서 변수가 없으면 Compose 해석이 중단된다. 기존 환경 파일을 덮어쓰거나 변수만 추가해 서비스를 재기동하면 빈 DB에 연결될 수 있다. 전환 전까지 기존 배포본과 백업 작업을 함께 유지한다. 셸에 별도 `DB_VARIANT`를 설정하지 않는다.

| 구분 | DB_VARIANT | 기본 프로젝트의 데이터 볼륨 | BACKUP_DIR 아래 저장소 |
|---|---|---|---|
| 신규 기본 | noble | eduops_pgdata_noble | pgbackrest-noble |
| 역이관 대상 | bookworm | eduops_pgdata_bookworm | pgbackrest-bookworm |
| 격리 복귀 시험 전용 | resolute-review | eduops_pgdata_resolute-review | pgbackrest-resolute-review |

Ubuntu 26.04 후보를 시험할 때는 분리된 검수 프로젝트와 백업 장치를 사용한다. 검수용 환경 파일에만 `DB_VARIANT=resolute-review`를 설정한다. 셸 변수로 운영 환경 파일을 덮어쓰지 않는다. Compose가 선택하는 이미지는 `eduops-db-resolute-review:${EDUOPS_TAG}`다. 로컬 검수 태그 `eduops-db:resolute-review-1221`와 이름이 다르므로 같은 이미지 ID를 가리키는지 확인한다. 새로 빌드했다면 보안 및 고지 검사를 다시 수행한다. [후보 검수 기록](bookworm_review_v51.md)을 확인하고, 기존 클러스터의 데이터 볼륨과 WAL은 연결하지 않는다.

1. 기존 `eduops_pgdata`와 `pgbackrest` 저장소를 보존한다. 기존 DB에 쓰는 앱과 배치를 중지하고 최종 논리 덤프, 역할, OpenBao 키 및 파일 백업의 기준 시점을 기록한다.
2. 대상 볼륨과 백업 경로가 새 위치인지 확인한다. 이전 시험 데이터가 있으면 중단한다. 사전 검사 후 승인된 이미지로 DB만 기동한다. 이미지 태그는 `eduops-db-${DB_VARIANT}:${EDUOPS_TAG}`이며 자동으로 가져오지 않는다. 빌드가 필요하면 `docker compose --env-file .env -f compose.yaml -f compose.backup.yaml build db`를 사용하고 배포할 이미지의 다이제스트와 검사 결과를 확인한다.
3. 백업 저장소와 WAL 보관을 초기화하고 역할 및 데이터를 논리 복원한다. [금액 대조](acceptance_v51.md#v51-복원-전후-금액-대조), 권한·시퀀스·한글 정렬, 첨부 복호화 및 복원 후 전체 백업을 확인한다. 승인 후 앱과 배치를 연결한다.
4. 복귀 시 Noble에 쓰기가 있었다면 최신 덤프를 다시 만들고 `DB_VARIANT=bookworm`으로 새 대상에 역이관한다. 보안 차단 해소 또는 유효한 예외 승인과 위 검증이 필요하다. 배포판 간 물리 볼륨, WAL, pgBackRest 저장소를 공유하지 않는다.

## 4. 초기 DB/OpenBao 및 배포 절차

신규 설치에서는 OpenBao 컨테이너를 시작하기 전에 빈 Raft 볼륨의 소유권을 승인된 이미지의 실행 UID/GID에 맞춘다. 아래 명령은 프로젝트의 `.env`에 지정한 이미지와 Compose가 생성한 볼륨을 사용한다. 기존 데이터가 있는 볼륨은 복구 절차에 따라 확인한다.

```bash
# ops/docker 디렉터리에서
sudo docker compose create bao
bao_container=$(sudo docker compose ps --all --quiet bao)
bao_image=$(sudo docker inspect --format '{{.Config.Image}}' "$bao_container")
bao_volume=$(sudo docker inspect --format '{{range .Mounts}}{{if eq .Destination "/openbao/data"}}{{.Name}}{{end}}{{end}}' "$bao_container")
bao_uid=$(sudo docker run --rm --entrypoint id "$bao_image" -u)
bao_gid=$(sudo docker run --rm --entrypoint id "$bao_image" -g)
sudo docker run --rm --user 0 --network none --cap-drop ALL --cap-add CHOWN \
  --mount "type=volume,source=$bao_volume,target=/qa" --entrypoint chown \
  "$bao_image" "$bao_uid:$bao_gid" /qa
```

```bash
# ops/docker에서 6절의 독립 백업 장치와 설정 파일을 준비한 뒤 실행
sudo bash ./preflight.sh || exit 1
compose=(sudo docker compose --env-file .env -f compose.yaml -f compose.backup.yaml)
"${compose[@]}" config --quiet
"${compose[@]}" build db
"${compose[@]}" up -d db bao clamav
"${compose[@]}" exec db pg_isready -U postgres -d eduops
"${compose[@]}" exec bao bao status
```
Migration runs once through `ops/docker/migrate.sh` using the dedicated `edu_migrate` account; app startup keeps Flyway disabled. Operators still create initial roles and prepare the protected credentials.

OpenBao는 dev 모드 금지. 신규 빈 볼륨에서만 `bao operator init`, 분산 보관한 share로 `bao operator unseal` 수행. 초기 root token은 보안 콘솔에서만 사용하고 일상 운영 금지. Transit 키, AppRole 단기 토큰, 최소 정책은 native 가이드 §3 및 통합 명세 §11을 따르며 실제 앱 설정 키와 CA trust를 구현한다. 암호화 키 백업/복구 완료 후 실제 민감정보 등록 가능. 컨테이너 재기동 시 sealed 상태를 확인하고 unseal 완료 후 readiness를 통과해야 한다. 앱은 키 장애 시 평문 fallback 금지. ClamAV DB 최신성 및 PING 검사 후 업로드 허용.
```bash
# migration 및 키/스캔 초기화 성공 이후
"${compose[@]}" build app web
"${compose[@]}" up -d
"${compose[@]}" ps
"${compose[@]}" logs --tail=100 app web
curl -I http://127.0.0.1:18080/
```
Compose gates app startup on healthy DB, unsealed OpenBao, and healthy ClamAV. The app readiness endpoint checks readiness state, DB, OpenBao TLS health, and ClamAV PING. Sensitive account writes/reveals call Transit and return 503 on crypto failure. Runtime unhealthy dependencies turn readiness down, but Compose does not stop an already-running app. Excel upload validation and registration stream the file to ClamAV before parsing and require a clean result. Do not publish app or management ports. Validate profile precedence, secure cookies, and proxy headers on the deployment host.

웹과 Grafana는 각각 별도의 호스트 접속용 브리지 네트워크에 연결하고 포트는 `127.0.0.1`에 게시한다. 백엔드 연결과 지표 수집에는 내부 네트워크를 사용한다.

## 5. 호스트 Apache HTTPS
기존 직접 설치 가이드의 Certbot, 방화벽 및 SELinux 설정을 유지하되 HTTPS VirtualHost의 백엔드를 아래로 변경한다. 기존 설정과 중복 ProxyPass 금지. 호스트에서 전달 헤더를 재설정하고 신뢰 프록시만 허용한다.
```apache
# 기존 SSL VirtualHost 내부에 추가 (실제 도메인/인증서 별도)
ProxyRequests Off
ProxyPreserveHost On
RequestHeader unset X-Forwarded-For
RequestHeader unset X-Forwarded-Host
RequestHeader set X-Forwarded-Proto "https"
RequestHeader set X-Forwarded-Port "443"
ProxyPass / http://127.0.0.1:18080/
ProxyPassReverse / http://127.0.0.1:18080/
```
mod_proxy/mod_proxy_http/mod_headers 사용, `apachectl configtest` 후 reload, 필요 시 승인된 SELinux httpd_can_network_connect 정책 사용. 80 ACME/리다이렉트, 443 HTTPS. 실제 SSL 갱신 dry-run과 외부 포트 스캔 수행. Grafana는 관리망 SSH 터널에서만 접속: `ssh -L 13000:127.0.0.1:13000 admin@서버` 후 브라우저 localhost:13000. 공개 프록시 금지. node_exporter는 호스트 native 설치 후 내부 수집 경로/ACL 구성; 현재 Compose에는 미포함. Fail2ban은 호스트 Apache 접근 로그 및 앱의 안전한 인증 실패 로그를 연계하고 신뢰 IP 추출을 검증한다.

### 운영 호스트 사전점검

DB 관리자, 앱, 마이그레이션 계정의 비밀번호 파일은 서로 다른 값을 사용한다. OpenBao 암호화·복호화 역할 간에는 RoleID와 SecretID를 각각 비교한다. 검사기는 각 파일의 앞뒤 공백과 줄바꿈을 제외한 뒤 값이 없거나 같은 그룹에서 중복되면 배포 준비 검사를 실패로 처리한다. 값과 해시를 출력하지 않는다. 이 검사는 파일에 한정되며 운영 계정의 실제 권한 분리와 로그인 성공 여부는 별도 확인한다.

`ops/docker`에서 `sudo bash ./preflight.sh`를 실행한다. 호스트의 Python 3 표준 라이브러리와 같은 폴더의 `check-compose-preflight.py`를 사용한다. 일반 앱 이미지에는 Python이 필요 없다. 파일을 변경하거나 서비스를 기동하지 않는다. 설정 누락, 미교체 예시 값, 일부 비밀 환경변수, 백업 마운트, 저장소 암호화 설정, OpenBao 인증서의 신뢰 체인·호스트 이름·키 일치를 검사한다.

기본·백업 구성과 DB 변경용 추가 구성을 각각 `docker compose config --format json`으로 해석한다. 결과는 검사기에 직접 전달한다. 전체 설정이나 비밀값을 로그에 저장하지 않는다.

| 검사 항목 | 통과 조건 |
|---|---|
| 게시 포트 | 웹은 127.0.0.1의 TCP 18080에서 8080으로, Grafana는 TCP 13000에서 3000으로만 연결한다. 나머지 서비스에는 게시 포트가 없고 모든 서비스에서 network_mode 재정의를 사용하지 않는다. |
| 내부망 | edge, data, metrics, transit은 내부망이다. DB는 data에만, OpenBao는 transit에만 연결한다. transit에는 앱과 OpenBao만 연결한다. |
| OpenBao | BAO_ADDR은 https://bao:8200, BAO_CACERT는 /openbao/tls/ca.crt이며 secrets/bao-tls와 openbao.hcl을 지정한 위치에 읽기 전용으로 연결한다. |
| 설정 파일 | openbao.hcl, application-container.yml, prometheus.yml, eduops.rules.yml이 모두 읽을 수 있는 파일이며 비어 있지 않다. |
| 비밀번호 분리 | DB 관리자·앱·마이그레이션·모니터링 계정과 Grafana 관리자 비밀번호는 앞뒤 공백을 제외한 값이 모두 달라야 한다. |
| 인증 파일 형식 | 위 비밀번호와 OpenBao 역할 ID·시크릿 ID는 한 줄로 저장한다. 마지막 LF 또는 CRLF는 허용한다. 공백뿐인 값, NUL 문자, 앞뒤 공백 제거 후 `REPLACE_`로 시작하는 값은 차단한다. |
| 백업 | DB의 실제 쓰기 경로가 점검한 `BACKUP_DIR/pgbackrest-${DB_VARIANT}`와 일치하고 pgBackRest 설정 파일은 읽기 전용 |
| 일반 앱 | `eduops-app` 이미지, 이관 검토 빌드·루트·전용 마운트 제외, 읽기 전용 루트, 권한 상승 방지 및 추가 권한 없음 |
| 일반 실행 | `secrets/app` 읽기 전용, DB 계정과 Flyway 초기 SQL에 마이그레이션용 재정의 없음 |
| DB 변경 | `secrets/migrate` 읽기 전용, `edu_migrate` 계정과 `SET ROLE edu_owner` 설정 |

`BLOCK` 또는 비정상 종료 시 해당 구성을 수정하고 재검사한다. 환경변수로 백업 위치가 덮어써졌다면 실제 마운트와 `.env`가 가리키는 경로를 먼저 대조한다. 정상 종료 후에도 [배포 승인 체크리스트](release_approval_v51.md)에 따라 이미지 내용과 승인 여부, 실행 계정의 파일 접근 권한, 물리적 백업 장치 분리 및 실제 연결을 별도 확인한다.

Linux에서 `eduops_v31`을 기준으로 `bash ops/github/verify-compose.sh`를 실행하면 Compose 설정을 확인한 뒤 배포 전 점검과 백업 저장소 회귀 시험을 각각 별도의 임시 컨테이너에서 실행한다. 두 시험 모두 모의 Docker 명령을 사용하며 실제 저장소에 백업하지 않는다. 아래 명령은 배포 전 점검 시험만 실행한다.

```bash
# ops/docker
docker run --rm --pull=never --network none --read-only --user 0 \
  --tmpfs /tmp:rw,exec,nosuid,nodev --tmpfs /mounted \
  -v "$PWD/check-repository.awk:/check-repository.awk:ro" \
  -v "$PWD/preflight.sh:/preflight.sh:ro" \
  -v "$PWD/check-compose-preflight.py:/check-compose-preflight.py:ro" \
  -v "$PWD/recovery/preflight-test.sh:/test.sh:ro" \
  --entrypoint bash eduops-app-review:runtime-qa-v51 /test.sh
```

### 지급 정책 버전 확인

`.env`의 `EDUOPS_PAYMENT_TAX_APPROVED_VERSIONS`는 [01-B 승인 기록](acceptance_v51.md#01-b-세무-정책-승인-기록)을 확인한 뒤 설정한다. 빈 목록으로도 기동할 수 있으며 지급 승인은 차단된다. `preflight.sh`는 Compose가 해석한 목록에서 시험용 `fixture-v27`, `REPLACE_`로 시작하는 값, 제어문자 또는 API 길이 제한을 초과하는 식별자를 차단한다. 이 검사는 회계 승인 여부를 확인하지 않는다.

## 6. 영속성, 백업, 복구

교육 증빙은 V47 적용 후 `appfiles` 볼륨의 `course-evidence` 디렉터리에 암호문으로 저장한다. 기존 볼륨은 UID 10001의 읽기·쓰기 권한을 확인한다. 웹 컨테이너에는 이 볼륨을 연결하지 않는다. OpenBao에 `attachment-dek` 키를 `aes256-gcm96`으로 생성하고 암호화 역할에는 `transit/encrypt/attachment-dek`, 복호화 역할에는 `transit/decrypt/attachment-dek`에 대한 update 권한만 각각 추가한다.

운영 인수 때 합성 파일을 등록하고 복구한 DB의 `edu.attachment.id`와 파일명을 대조한다. 해당 키 버전도 복구한 뒤 다운로드한 파일의 SHA-256을 원본과 비교한다. 중단 시 남은 파일은 DB 백업과 대조하기 전 삭제하지 않는다. 보존 기한과 파기 절차를 확정하기 전에는 실제 개인정보가 포함된 파일을 등록하지 않는다.
볼륨 pgdata, baodata, appfiles, grafdata, promdata는 배포와 독립 유지. `docker compose down -v`, `docker volume prune` 운영 금지. 서로 다른 배포 방식 간 DB 데이터 디렉터리를 직접 복사하지 않는다. 백업 마운트가 없으면 작업 중단하고 로컬 디스크에 대체 저장 금지. `compose.backup.yaml`은 pgBackRest overlay로 기본 구성에 추가한다. `BACKUP_DIR`를 실제 독립 마운트로 지정하고 postgres UID 권한 및 SELinux 확인. pgbackrest.conf.example을 secrets/pgbackrest.conf로 복제 후 암호화 패스프레이즈 별도 설정. 최초 기동 전에 overlay를 적용하고 모든 이후 명령에 동일 -f 옵션 사용한다. 새 stanza 초기화 후 WAL 아카이빙 성공 확인 전 운영 데이터 입력 금지.
최초 기동 전에 `.env`의 `BACKUP_DIR` 아래에 DB 종류에 맞는 실제 디렉터리 `pgbackrest-noble` 또는 `pgbackrest-bookworm`을 준비한다. 복귀 후보 시험에는 `pgbackrest-resolute-review`를 별도로 사용한다. 백업 장치가 마운트된 상태에서 PostgreSQL 계정의 쓰기 권한을 확인한다. Compose는 누락된 저장소와 설정 파일을 자동 생성하지 않는다. 아래 예시는 기본 마운트 경로를 사용한다.

`backup.sh`는 실행 중인 DB 컨테이너의 저장소를 조회하기 전후에 Linux 호스트의 저장소 경로를 확인한다. 세 번 조회한 장치 번호와 inode가 모두 일치하고 호스트 경로가 심볼릭 링크가 아닌 디렉터리일 때만 pgBackRest 검사를 시작한다. 불일치하면 마운트 상태와 DB 컨테이너의 연결 경로를 점검한다. 검사 이후에도 백업이 끝날 때까지 저장소를 교체하거나 마운트를 해제하지 않는다.

```bash
# 별도 백업 장치 마운트 및 권한 확인 후
mountpoint -q /mnt/eduops-backup || exit 1
test -d /mnt/eduops-backup/pgbackrest-noble || exit 1  # 신규 Noble 설치
sudo docker compose -f compose.yaml -f compose.backup.yaml up -d db
sudo docker compose -f compose.yaml -f compose.backup.yaml exec -u postgres db pgbackrest --stanza=eduops stanza-create
sudo docker compose -f compose.yaml -f compose.backup.yaml exec -u postgres db pgbackrest --stanza=eduops check
sudo bash ./backup.sh full
```
주 1회 full, 매일 diff, WAL 지속. 호스트 systemd timer로 실행하며 백업 실패 경보를 연결한다. restic은 호스트에서 독립 저장소에 암호화된 appfiles의 일관된 export, OpenBao Raft snapshot, 설정 파일을 백업한다. OpenBao snapshot은 별도 최소 권한 토큰으로 `bao operator raft snapshot save` 실행 후 안전한 경로로 추출(운영 키를 CLI 로그/컨테이너 레이어에 남기지 않음). appfiles는 쓰기 중지/일관성 스냅샷을 사용하고 임시 export는 제한된 암호화 경로에서 파기한다. 백업 암호와 unseal share는 별도 오프라인 관리. 키 순환 시 즉시 snapshot. 파일/DB/키 백업 세대와 복구 지점의 정합성 대조. 월 1회 격리 서버에서 pgBackRest PITR, OpenBao 복구/unseal, 파일 복원 후 샘플 복호화까지 검증. 실제 데이터 복구는 운영 볼륨에 직접 덮어쓰지 않는다. RPO/RTO는 V3.0 목표 유지, 실측 확정.

### 예약 백업 실패와 복구 검증

`preflight.sh`와 `backup.sh`는 같은 폴더의 `check-repository.awk`를 사용한다. 배포할 때 세 파일을 함께 복사한다. 예제와 같은 형식으로 `[global]`에 `repo1-cipher-type=aes-256-cbc`와 `repo1-cipher-pass`가 각각 한 번 있어야 한다. 중복 설정, 다른 섹션에 지정한 값, 빈 암호와 `REPLACE_` 예시 값은 차단한다. 백업 실행 시 호스트와 DB 컨테이너의 설정 파일도 장치 번호와 inode가 일치해야 한다. 실제 복호화는 복구 훈련에서 확인한다.

| 장애 | 대응 및 재개 조건 |
|---|---|
| 설정 또는 저장소 불일치 | 예약 작업의 실패 경보를 유지한다. 마운트 상태와 최근 설정 교체 이력을 확인한다. 기존 저장소와 암호를 보존하고 승인된 절차로 DB 마운트를 바로잡은 후 사전 점검과 백업을 다시 수행한다. |
| pgBackRest check 또는 backup 실패 | 마지막 정상 백업 시각과 WAL 보관 상태, 장치 여유 공간, 쓰기 권한을 확인한다. WAL 누적과 복구 목표 초과 위험을 운영 담당자에게 알린다. 원인 해소 후 실패한 단계부터 전체 결과를 확인한다. |
| info 실패 | 백업 생성 여부가 미확인 상태다. 저장소 접근 복구 후 info에서 최신 백업의 완료 시각과 유형을 확인하고 누락 시 재실행한다. |
| 복구 시험 실패 | 전환을 보류하고 원본과 백업 세대를 보존한다. 격리 볼륨에서 DB 복구 지점, Raft 스냅샷, 파일 세대를 대조하고 첨부파일 복호화까지 다시 검증한다. |

격리 훈련의 두 DB 복구 지점에서 각각 승격 후 시험 테이블을 만들어 행을 기록하고 트랜잭션을 취소한다. 테이블이 남거나 쓰기가 실패하면 훈련을 중단한다. 이 검사는 PostgreSQL 관리자 권한으로 실행하며 앱 계정의 쓰기 권한은 별도 인수 항목이다. 장애 기록에는 실패 단계와 시각, 마지막 정상 복구 지점, 재검증 결과만 남기고 암호와 설정 원문은 제외한다.

## 7. 버전 교체 및 롤백

### PostgreSQL 17 초기 인증과 기존 볼륨 점검

신규 Compose DB는 Unix 소켓에 peer, 루프백 포함 TCP에 SCRAM-SHA-256을 적용한다. 컨테이너 내부 점검과 백업은 OS 계정 postgres로 실행한다. 관리 암호는 기존 파일 경로로 전달한다. [initdb 설정](https://www.postgresql.org/docs/17/app-initdb.html)은 새 데이터 디렉터리에만 적용된다.

기존 볼륨은 재기동만으로 바뀌지 않는다. 승인된 운영 환경에서 다음 읽기 전용 조회로 정책과 다른 규칙 수를 확인한다.

```sh
docker compose --env-file .env -f compose.yaml -f compose.backup.yaml exec -T -u postgres db \
  psql -XAtqw -v ON_ERROR_STOP=1 -U postgres -d eduops -c \
  "SELECT count(*) FROM pg_hba_file_rules WHERE error IS NOT NULL OR auth_method IS DISTINCT FROM CASE WHEN type='local' THEN 'peer' ELSE 'scram-sha-256' END;"
```

오류가 있거나 결과가 0이 아니면 전환을 보류한다. 파일 조회만으로 현재 연결에 적용된 규칙은 확정할 수 없다. 기존 관리 세션과 복구 가능한 설정 사본을 유지하고, 승인된 변경 창에서 서비스 계정의 SCRAM 호환성, 별도 신규 연결, 백업과 모니터링 접속을 확인한다. 접속 실패 시 기존 설정으로 복귀한다. 인증 변경을 위해 기존 데이터 볼륨을 삭제하지 않는다.

### Noble DB 단독 배포 후보

[독립 Compose 구성](../ops/docker/compose.noble.yaml)은 PostgreSQL 17만 실행한다. 신규 설치의 기본 DB도 Noble이다. 기존 구성과 병합하거나 운영 데이터 디렉터리, 비밀번호, 백업 저장소를 연결하지 않는다. 후보는 전용 내부 네트워크와 새 볼륨을 사용하며 호스트 포트를 열지 않는다. 앱 연결과 WAL 보관은 이 구성의 검증 범위에서 제외한다.

검사한 로컬 이미지가 있는 환경에서 `eduops_v31` 기준으로 다음 명령을 실행한다. 예시 태그는 실제 검사한 이미지에 맞춘다.

```powershell
python -IB ops/docker/verify-noble-compose.py --image eduops-db:noble-review-1216
```

검증기는 임의 프로젝트와 일회용 비밀번호를 만들고 Ubuntu Noble, PostgreSQL 17, 시간대, 인증 규칙, TCP 로그인, pgBackRest 설치 및 컨테이너 재생성 후 데이터 보존을 검사한다. 종료 시 해당 시험 프로젝트의 볼륨까지 정리한다. CI에서는 이미지 검사와 장애 복구 시험을 통과한 같은 후보를 사용한다.

수동 검수로 데이터를 유지하려면 별도 프로젝트 이름과 새 비밀번호 파일을 준비한다. `NOBLE_DB_IMAGE`는 검사한 로컬 이미지 참조로, `NOBLE_DB_SECRET`은 저장소 밖에서 관리하는 후보 전용 비밀번호 파일의 절대 경로로 설정한다. 이미지 자동 다운로드는 비활성화되어 있다. 아래 명령은 `eduops_v31/ops/docker`에서 실행한다.

```powershell
docker compose --env-file .env.example -p eduops-noble -f compose.noble.yaml config --quiet
docker compose --env-file .env.example -p eduops-noble -f compose.noble.yaml up -d --wait
docker compose --env-file .env.example -p eduops-noble -f compose.noble.yaml ps
```

검수가 끝나면 `docker compose --env-file .env.example -p eduops-noble -f compose.noble.yaml down`으로 중지한다. 이때 `eduops-noble_noble_data`는 유지된다. 새 검수는 사용한 적 없는 프로젝트 이름으로 시작한다. 비밀번호 파일 변경만으로 기존 볼륨의 DB 비밀번호가 바뀌지 않는다. 운영 전환은 아래 왕복 이관과 실제 자료 대조, 백업·복구 검증 및 승인 후 별도로 진행한다.

#### Noble 앱 연동과 시점 복구 검증

아래 명령은 `eduops_v31`에서 실행한다. 먼저 현재 소스로 빌드한 앱 이미지를 지정한다. 12월 13일 빌드된 로컬 `eduops-app:qa-v51`은 총액 검증 추가 전 버전으로, 총액 불일치 요청을 204로 처리했다. 같은 태그라도 빌드 출처를 확인한다.

```powershell
./ops/docker/verify-images.ps1 -ApiOnly -TaxReview -DbImage eduops-db:noble-review-1216 -AppImage eduops-app:noble-check-c118f6e -WebImage eduops-web:roles-hardened-v51
./ops/docker/verify-recovery.ps1 -DbImage eduops-db:noble-review-1216 -ResticImage eduops-restic:review-v51-1215
```

두 검사는 단독 Compose와 같은 Noble 이미지를 각각 새 임시 DB로 기동한다. 첫 검사는 컨테이너 앱의 업무 API와 원장·감사를 대조한다. 둘째 검사는 현재 소스의 Spring 통합 테스트로 두 복구 지점에서 첨부 다운로드를 검증한다. 운영 비밀번호 분실, 실데이터 복구 시간, 운영 백업 장치와의 연동은 별도 확인한다.

### PostgreSQL 17 Bookworm과 Noble 간 전환 리허설

2026-12-17에는 DB를 peer·SCRAM으로 초기화하고 두 방향에서 테이블 67개 외에 시퀀스 3개의 마지막 값과 호출 여부, 객체 소유자 및 권한 1,476건을 대조했다. 대상에서 과정 코드 시퀀스를 한 번 전진시켜 복귀 시 상태가 보존되는지도 확인했다. 검사 대상은 edu 스키마의 테이블·뷰·시퀀스에 대한 edu_owner, edu_migrate, edu_app의 유효 권한이다. 운영 계정의 별도 역할 멤버십, 함수·열 단위 권한과 실제 데이터는 별도로 대조한다.

CI의 business-api 작업은 두 DB 이미지를 직접 빌드하고 `-SourceImage eduops-db:qa-v51 -TargetImage eduops-db:noble-transfer -StorageImage python:3.12-bookworm -RoundTrip`으로 같은 검사를 실행하도록 구성했다. 아래 로컬 명령은 기존 임시 저장용 restic 이미지를 사용한다. 두 배포판에 같은 보안 판정 기준을 적용한다.

저장소 루트에서 다음 명령으로 격리된 임시 DB 세 개를 사용한다. [후보 이미지 빌드 절차](security_impact_v51.md)를 먼저 확인한다.

```powershell
& ./eduops_v31/ops/docker/verify-alpine-import.ps1 -TargetImage eduops-db:noble-review-1216 -RoundTrip
```

2026-12-16 PostgreSQL 17.12에서 Bookworm → Noble → 새 Bookworm 순으로 논리 복원했다. Noble에 가상 기관 한 건을 추가한 뒤 두 번째 덤프를 만들었다. 양방향에서 각각 직전 덤프 기준 67개 테이블의 행 수와 내용 해시가 일치했다. 복귀 후 추가 기관 한 건, 결제 150, 배분 125, 교재 결제 연결 2건과 한글 검색 및 혼합 정렬을 확인했다.

운영 전환 승인 전에는 다음 항목을 내부 검수표에 기록한다.

1. 소스와 대상 이미지 식별자, DB 버전, 확장, 역할·권한, 로캘, 콜레이션, 여유 공간, 복구 지점과 실제 복원 시간을 대조한다. 새 볼륨을 준비하고 원본 볼륨은 보존한다.
2. 쓰기와 예약 작업을 중단한 기준 시점에 원본 건수와 금액을 확정한다. 별도 DB 복원 후 원본과 대조하고 시퀀스, 권한, 한글 검색과 페이지 순서, 신규 등록, 백업·복구를 검수한다.
3. 쓰기 개방 전 대조가 실패하면 후보 연결을 차단하고 원본 상태를 확인한 뒤 원래 연결로 복귀한다. 양쪽에 동시에 쓰지 않는다.
4. 쓰기 개방 후에는 새 기록이 있으므로 과거 원본으로 바로 연결하지 않는다. 쓰기를 다시 중단하고 최신 후보 데이터를 별도 Bookworm DB에 역이관한다. 추가·변경·삭제 내역, 이체·정정 및 첨부 참조까지 대조하고 담당자 승인 후 연결한다. 불일치 시 양쪽 자료를 보존하고 개방을 보류한다.

### 앱과 웹 교체
GitHub 승인 태그에서 소스를 내려받아 동일 compose project name/볼륨 유지. 이전 이미지 digest와 DB migration 기록, 백업 완료 및 호환성 검증 후 app/web만 재배포. DB·OpenBao 메이저 변경은 별도 작업. GHCR에서 받은 이미지 사용 시 compose의 app/web image를 private GHCR 경로와 digest로 override하고 build 항목 제거 또는 `--no-build`로 적용한다. DB 이미지 및 나머지 인프라는 동일 승인 버전 유지. 이전 이미지 롤백은 스키마 호환 시만 가능하며 destructive migration은 별도 복구 승인 필요. `docker compose down`은 점검 시만; 무중단 보장 없음.

### 승인된 로컬 앱·웹 이미지 교체

[교체 도구](../ops/docker/release.py)는 Linux의 기존 Compose 배포에서 앱과 웹만 교체한다. 두 버전 모두 현재 스키마와 설정에 호환되며 백업과 원복 승인을 확보한 경우에 사용한다. DB 변경, 최초 설치, GHCR 직접 참조, 다른 Compose 프로젝트로의 이전은 지원하지 않는다. 교체 중 서비스가 중단될 수 있다.

1. 현재와 대상 버전의 로컬 이미지 쌍을 각각 eduops-app, eduops-web 저장소에 준비한다. 현재 실행 버전은 일반 파일인 `.env`에 따옴표 없이 `EDUOPS_TAG=현재태그` 한 줄로 유지한다. 셸의 태그 재정의는 해제한다.
2. `ops/docker`에서 `sudo python3 -IB release.py 대상태그`로 사전 점검을 수행한다. 출력된 현재 및 대상 이미지 ID를 승인한 로컬 이미지와 대조하고 레지스트리 다이제스트는 별도로 확인한다. 대상 버전의 보안 검사와 승인 여부는 운영 담당자가 판단한다.
3. 승인 후 같은 경로에서 `sudo python3 -IB release.py 대상태그 --apply`를 실행한다. 작업 중 다른 배포나 태그·설정 변경을 중단한다. 도구는 다운로드와 빌드 없이 앱·웹만 재생성한다. DB 준비 상태를 포함한 앱 readiness, Apache 설정, 웹 첫 화면과 CSRF 프록시 응답을 확인한 뒤에만 .env 태그를 교체한다.
4. 종료 코드 0은 요청한 점검 또는 교체 성공이다. 1은 사전 점검 실패, 2는 교체 실패 후 직전 버전 복귀 확인, 3은 복귀 미확인이다. 3 또는 호스트 중단 시 추가 교체를 멈추고 실행 이미지와 .env, 서비스 상태를 대조한다. DB 자동 복원은 수행하지 않는다. 정상 교체 후 수동 복귀가 필요하면 직전 호환 태그를 대상으로 같은 절차를 따른다.

### 격리 복귀 시험

저장소 루트에서 `./eduops_v31/ops/docker/verify-images.ps1 -RollbackReview -DbImage eduops-db:check-ab508d6 -BaoImage eduops-bao:check-ab508d6`를 실행한다. 로컬에 qa-v51과 review-v51-1214 앱·웹 쌍, 검수용 DB·OpenBao·ClamAV 이미지 및 Python 3가 필요하다. 격리 프로젝트에서 첫 교체 후 두 번째 교체의 웹 기동 실패를 유도하고 이전 이미지와 결제 합계를 확인한다. 운영 설정 파일은 사용하지 않는다.

## 8. 개발 완료 체크리스트
- 실제 Dockerfile 빌드 및 정확한 단일 JAR 확인, compose config/healthcheck, 실행 UID와 SELinux 검증
- Verify Transit/AppRole key recovery, ClamAV scan-to-upload wiring, and backup restore rehearsals in operations
- 실제 이미지 버전·다이제스트, 보안 스캔/SBOM 및 공급망 승인
- native/container 동일 API/UI/보안/엑셀/정산 회귀, HTTPS/포트/로그/복구 검증
- GitHub CI 및 릴리스 워크플로 활성화 후 실제 테스트

Docker Compose templates define health checks and startup dependencies for PostgreSQL, OpenBao, ClamAV, and the app. An isolated Docker test with PostgreSQL 17.12 and pgBackRest 2.60.1 verified an AES-256-CBC full backup, WAL archiving, and recovery to a named restore point. The restored database contained the expected rows through the target and accepted writes after promotion. A separate restic test passed repository verification with `check --read-data` and restored synthetic files byte for byte.

An isolated OpenBao 2.7.3 test restored a Raft snapshot into fresh storage over TLS with certificate verification. The original unseal key opened the restored instance, and the restored decrypt-only AppRole decrypted the pre-snapshot Transit ciphertext. OpenBao rejected altered associated data and encryption performed using the decrypt-only AppRole. Validate the production backup mount and certificates, coordinated recovery of files and keys, monitoring alerts, and end-to-end recovery on the deployment host.

The Excel upload API passed an isolated test against ClamAV 1.5.5. Clean workbooks could be validated and registered. Files matching a harmless test signature and requests made while the scanner was unreachable were rejected by both endpoints, with no rows written. To repeat the test, configure a disposable ClamAV instance on port 3310 with an NDB signature for the ASCII marker `EDUOPS_CLAMAV_FIXTURE_SIGNATURE_V1`. Set `EDUOPS_TEST_CLAMAV_HOST` to that instance and run `mvn -Dtest=AuthAndRbacIntegrationTest#excelImportRequiresCleanVerdictsFromLiveClamAv test` against a disposable PostgreSQL test database.

The backend image build packages a single executable JAR. Run Maven `verify` separately with the PostgreSQL test service before publishing images. In an isolated Docker network, the built backend image applied all 39 migrations as the dedicated migration account, then ran as UID 10001 and reported ready with PostgreSQL and ClamAV. This smoke test disabled OpenBao, which was tested separately. The built web image passed `httpd -t`, served the SPA at its root and a deep link, and proxied the authentication API.

공식 참고: https://docs.docker.com/engine/install/centos/ ; https://docs.docker.com/engine/network/packet-filtering-firewalls/ ; https://docs.docker.com/compose/ ; https://openbao.org/docs/install/ ; https://openbao.org/docs/configuration/ ; https://pgbackrest.org/ ; https://restic.net/ .

## 9. Migration, readiness, and backup commands
The app readiness probe checks the readiness state and database connection at `/actuator/health/readiness`. Compose starts `web` only after the app reports healthy. OpenBao initialization/unseal and database role creation remain separate operator steps.

Flyway is disabled during normal app startup. After preparing the database roles and the dedicated migration password file at `secrets/migrate/spring.datasource.password`, run the one-shot migration with the same app image:
```bash
cd ops/docker
docker compose --env-file .env -f compose.yaml -f compose.backup.yaml up -d db bao clamav
bash ./migrate.sh
docker compose --env-file .env -f compose.yaml -f compose.backup.yaml up -d
```
The runtime `edu_app` role must not receive DDL privileges. The migration overlay mounts the dedicated migration secret, connects as `edu_migrate`, and runs `SET ROLE edu_owner` when each migration connection opens. Grant `edu_owner` to `edu_migrate` with permission to set the role. Prepare the roles and secrets and complete the migration before starting the app.

Mount the independent backup device and prepare `BACKUP_DIR`, `secrets/pgbackrest.conf`, repository encryption settings, and ownership. Create and verify the stanza once, then run backups:
```bash
cd ops/docker
docker compose --env-file .env -f compose.yaml -f compose.backup.yaml up -d db
docker compose --env-file .env -f compose.yaml -f compose.backup.yaml exec -u postgres db pgbackrest --stanza=eduops stanza-create
bash ./backup.sh full
bash ./backup.sh diff
```
`backup.sh` stops unless `BACKUP_DIR` is a mounted filesystem and accepts only `full`, `diff`, or `incr`. Schedule `bash ./backup.sh diff` with a host systemd timer and connect failure alerts. Rehearse restores on an isolated recovery host and volume. Do not restore directly into the production DB volume; record the PITR target, service stop, verification, and rollback plan in the approved operations procedure. Back up OpenBao snapshots, appfiles, and configuration/certificates separately and verify their coordinated recovery.

The container profile's Transit adapter uses the configured keys `payee-rrn`, `payee-account`, and `payee-holder`. Provision these as existing `aes256-gcm96` Transit keys before using crypto operations; the application has update-only encrypt/decrypt calls and does not create keys. The config tree must contain `bao-ca.crt` plus `eduops.bao.encryption-role-id`, `eduops.bao.encryption-secret-id`, `eduops.bao.decryption-role-id`, and `eduops.bao.decryption-secret-id`. Keep RoleID and SecretID in protected files and provision separate encrypt-only and decrypt-only AppRole policies, including `auth/token/renew-self` for renewable tokens with a token TTL of 24 hours or less. Never distribute a root token to the app.

`OpenBaoTransitClient` binds authenticated data to payee UUID, secure-record UUID, and field name using Transit `associated_data`. The payee API persists only ciphertext for account number and holder; reveal requires role permission, an explicit per-user/per-payee/action grant, current-password reauthentication, an allowlisted purpose code, audit, and no-store. `PAYEE_SECURE_SCOPE:MANAGE` manages grants; the access table starts empty and no role receives this permission by default. Revisions are immutable and use the caller-supplied secure-record UUID for retry idempotence. RRN is excluded pending lawful-basis approval. `EDUOPS_PAYEE_SECURE_ENABLED` defaults to false; enabling requires operators to explicitly assign role permissions and scoped grants.

For `migrate.sh`, `secrets/migrate` must contain `spring.datasource.password` for `edu_migrate`. The one-shot migration command disables OpenBao client/readiness beans; Transit credentials and CA are not needed for Flyway itself. Do not place database or AppRole credentials in `.env`.
