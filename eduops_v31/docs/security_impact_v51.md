# V51 앱·DB 및 OpenBao 보안 영향 검토

2026-12-21 · **운영 전환 보류**

## 12월 21일 Bookworm 복귀 DB

[패키지별 검토표](bookworm_review_v51.md)에서 심각·높음 86행을 CVE 32개로 대조했다. 관련 바이너리 패키지 23개 모두 설치 버전과 APT 후보 버전이 같았다. zlib1g의 MiniZip 비해당 가능성을 별도 기록하고 libxml2를 포함한 전체 차단을 유지했다.

## 12월 18일 수정 버전 대조

[Ubuntu 수정 공지](https://ubuntu.com/security/CVE-2026-150246)에 따라 앱의 login.defs·passwd는 1:4.17.4-2ubuntu3.2, Noble DB의 login·passwd는 1:4.13+dfsg1-4ubuntu3.4 이상인지 빌드 중 검사한다. 격리 컨테이너에서 각 버전이 해당 하한과 일치했다. [로컬 검사](release_approval_v51.md)에서 두 이미지의 심각·높음 탐지는 없었다.

[OpenBao 2.7.4](https://github.com/openbao/openbao/releases/tag/v2.7.4)로 검수 이미지의 다이제스트를 갱신했다. 실행 버전을 확인했으며 [잔여 높음 1건](../../output/security-v51/1218-current/bao/findings.csv)은 go-jose/v3 v3.0.5의 CVE-2026-116587이다. Trivy가 Alpine 3.25의 지원 종료 정보를 확인하지 못했다.

[Bookworm](../../output/security-v51/1218-current/db-bookworm/findings.csv)은 캐시 없이 다시 빌드했다. 심각 2건은 zlib1g의 CVE-2023-45853과 libxml2의 CVE-2026-6653이다. 높음은 직전 CI보다 2행 늘었다. 두 차단 이미지의 심각·높음 항목에 검사기가 표시한 수정 버전은 없다. 실제 영향과 공급자 판정은 별도 검토한다.

### 12월 18일 Bookworm 추가 재빌드

기존 갱신 목록에서 빠졌던 libxml2를 Dockerfile.db-bookworm의 `--only-upgrade` 대상에 추가했다. [재검사 자료](../../output/security-v51/1218-current/db-bookworm-xml/)에서 152개 패키지 중 심각 2행·높음 84행·미분류 49행으로 차단 상태가 유지됐다.

- [CVE-2026-6653](https://security-tracker.debian.org/tracker/CVE-2026-6653)는 재빌드 후에도 Debian이 취약으로 분류한 libxml2 2.9.14+dfsg-1.3~deb12u6이다. PostgreSQL 17 실행 파일이 libxml2.so.2에 직접 연결되므로 라이브러리를 제거하지 않았다.
- [CVE-2023-45853](https://security-tracker.debian.org/tracker/CVE-2023-45853)는 Debian이 Bookworm zlib에서 contrib/minizip을 빌드하지 않는다고 명시했다. 재검사 패키지 목록에 MiniZip은 없다. 번들 여부와 예외 승인 검토 전까지 탐지를 유지한다.

## 12월 17일 OpenBao JSON 처리 및 접근 경로 점검

[Go 공지 GO-2026-7038](https://pkg.go.dev/vuln/GO-2026-7038)에 따르면 CVE-2026-97050은 일부 JSON 오류 처리에서 입력 크기에 비해 과도한 CPU와 메모리를 사용할 수 있는 문제다. 1.27 계열의 수정 기준은 1.27.5다. 확인 시점의 [OpenBao 정식판 2.7.3](https://github.com/openbao/openbao/releases/tag/v2.7.3)을 기반으로 다시 빌드한 로컬 이미지 ID는 `sha256:87439dcbd251f60209ec43b3694acf4ed48e6266a587b42672bb22afc9e6a8ca`다.

Trivy 0.77.0의 12월 17일 01:08 UTC 자료로 OS와 Go 실행 파일을 검사했다. 심각 0행, 높음 10행(고유 공지 7개)으로 차단됐다. Go 1.27.4 표준 라이브러리 6행, x/net 0.62.0 2행, go-jose v3.0.5와 v4.1.4 각 1행이다. v3만 수정 버전이 표시되지 않았다. 운영체제 패키지 갱신으로 실행 파일에 내장된 모듈은 바뀌지 않았다. 실제 요청별 취약 코드 도달 여부는 미확인이다.

Compose에서 OpenBao를 앱 전용 내부망 `transit`으로 분리했다. 같은 내부망 구성을 복제하고 모의 TCP 8200 포트로 시험했을 때 앱만 연결됐고 DB, ClamAV, postgres-exporter, 웹에서는 이름과 IP로 모두 연결되지 않았다. 앱을 통해 전달되는 요청과 호스트 관리자의 접근은 이 시험 범위에서 제외한다. 기존 배포에 적용할 때 앱과 OpenBao를 함께 갱신하고 봉인 해제, TLS, AppRole 및 기존 암호문 복호화를 확인한다. 수정 이미지가 나오면 내장 모듈, 전체 이미지 보안 판정 및 Raft 복구를 다시 검증한다.

## 12월 17일 앱과 Noble의 CVE-2026-150246 대응

[Ubuntu 공지](https://ubuntu.com/security/CVE-2026-150246)는 shadow의 로컬 권한 상승 문제를 높음으로 분류한다. 확인 당시 Ubuntu 26.04와 24.04 모두 평가 중이다. [Red Hat 설명](https://access.redhat.com/security/cve/cve-2026-150246)에 따르면 권한이 있는 서비스가 신뢰할 수 없는 입력을 usermod에 전달하는 경로가 관련된다.

[CI 49979137538](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49979137538) 이후 두 Dockerfile에서 계정 생성이 끝나면 `/usr/sbin/usermod`를 제거하고 `/usr` 아래 usermod와 accounts-daemon이 없는지 검사한다. DB Compose에 앱과 같은 `no-new-privileges`를 적용했다. 패키지 메타데이터와 보안 차단 기준은 유지했다. 이 조치는 실행 경로를 줄이며 공급자 수정 또는 예외 승인을 대신하지 않는다.

Trivy 0.77.0의 2026-12-17 01:08 UTC 자료로 재빌드한 로컬 이미지의 OS 패키지를 검사했다. 두 이미지 모두 AccountsService 미설치와 usermod 부재를 확인했다. 아래 SHA-256은 로컬 이미지 ID이며 배포용 레지스트리 다이제스트와 구분한다.

| 이미지 | 이미지 ID | 높음 등급 패키지 | 수정 버전 | 판정 |
|---|---|---|---|---|
| 앱 26.04 | `sha256:da9b2672c42ad8d435783b2341730545044a79d6c2dae60d0257e8bb9877c775` | login.defs, passwd (1:4.17.4-2ubuntu3.2) | 미표시 | 차단 |
| Noble 24.04 | `sha256:62a6896240c9a4830ead7f64d0ed7ad8cacc186275316f7dddec608a2ee88c00` | login, passwd (1:4.13+dfsg1-4ubuntu3.2) | 미표시 | 차단 |

아래 전일 및 당일 초기 검사 수치는 각 시점의 기록이다. Ubuntu 판정이 갱신되면 두 이미지를 새 패키지로 다시 빌드하고 실행 파일, 기동·복구, 업무 API, 전체 보안 검사를 반복한다. 운영 호스트의 서비스와 추가 마운트는 별도 검토한다.

## 12월 17일 OpenBao 후보 검토

확인 시점의 [최신 정식판](https://github.com/openbao/openbao/releases/tag/v2.7.3)은 현재 이미지와 같은 2.7.3이다. [개발 브랜치의 go.mod](https://github.com/openbao/openbao/blob/d0d9e5976764ee588dc5fda6b8758a605e36f295/go.mod)에 go-jose/v4 4.1.9와 x/net 0.63.0이 선언돼 있다. x/net은 보고서의 수정 기준 0.64.0에 미달한다. 이 파일만으로는 실행 파일에서 v3가 제거됐는지 또는 Go 1.27.5로 빌드됐는지 판단할 수 없다. 이미지 고정을 유지한다.

[CI 판정기](../ops/github/check-security.py)는 다음 OpenBao 후보부터 실행 파일의 네 구성 요소별 버전과 차단 행 수, 수정 버전이 표시된 행 수를 요약한다. 아래 CI 보고서로 재검증한 차단 행은 표준 라이브러리 5개, x/net 2개, go-jose/v4와 v3 각 1개다. v3만 수정 버전이 표시되지 않았다. 목록에 없는 모듈은 제거 여부를 별도로 확인한다. 전체 이미지 차단 기준은 유지한다.

## 12월 17일 GitHub Actions 검사

커밋 `8adb3f2`의 [CI 실행 49939654940](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49939654940)에서 받은 보고서 3개의 ZIP 파일을 GitHub가 제공한 SHA-256과 대조했다. Trivy 자료 갱신 시각은 12월 17일 04:08 KST다. 심각·높음 행을 심각도, 공지 ID, 패키지, 설치 버전, 수정 버전별로 비교한 결과 아래 로컬 검사와 중복 행 수까지 일치했다. 두 검사의 건수를 합산하지 않는다.

| CI 보고서 | 심각 | 높음 | 고유 차단 공지 | 수정 버전 표시 행 | 판정 |
|---|---:|---:|---:|---:|---|
| [Bookworm](../../output/security-v51/ci-49939654940/image-review-db/findings.csv) | 2 | 82 | 30 | 0 | 차단 |
| [Noble](../../output/security-v51/ci-49939654940/image-review-db-noble-review/findings.csv) | 0 | 0 | 0 | 0 | 통과 |
| [OpenBao](../../output/security-v51/ci-49939654940/image-review-bao/findings.csv) | 0 | 9 | 6 | 8 | 차단 |

## 12월 17일 로컬 이미지 비교

Trivy 0.77.0의 새 캐시 `eduops-review-v51-1217`에 12월 17일 04:08 KST 자료를 내려받았다. 기존 캐시를 사용한 첫 실행은 시간 초과로 집계에서 제외했다. 세 이미지의 정제 보고서를 각각 기존 CI 판정기로 검사했다.

| 대상 | 심각 | 높음 | 고유 차단 공지 | 수정 버전 표시 행 |
|---|---:|---:|---:|---:|
| [Bookworm](../../output/security-v51/1217-current/db/findings.csv) | 2 | 82 | 30 | 0 |
| [Noble](../../output/security-v51/1217-current/db-noble/findings.csv) | 0 | 0 | 0 | 0 |
| [OpenBao](../../output/security-v51/1217-current/bao/findings.csv) | 0 | 9 | 6 | 8 |

전일 CI와 비교하면 Bookworm의 CVE-2026-137717에 libgssapi-krb5-2, libk5crypto3, libkrb5-3, libkrb5support0 네 행이 추가됐다. 로컬 이미지와 CI 빌드는 별개이며 배포판별 OS 검사 범위도 다르다. Noble의 검사 통과만으로 실제 이관 또는 운영 승인을 확정하지 않는다. [OpenBao 정식 릴리스](https://github.com/openbao/openbao/releases/latest)는 확인 당시 2.7.3이며 운영 이미지 교체를 보류한다.

## 12월 16일 07:07 UTC 검사 자료 갱신

[CI 실행 49760217964](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49760217964)의 커밋 `12e5ebe`에서 생성한 정제 보고서 3개를 내려받아 `check-security.py image`로 재판정했다. 아래 수치는 패키지별 탐지 행 수다. 이전 01:11 UTC 자료와 합산하지 않는다.

| 이미지 | 심각 | 높음 | 고유 차단 공지 | 수정 버전 표시 행 |
|---|---:|---:|---:|---:|
| [Bookworm DB](../../output/security-v51/ci-49760217964/image-review-db/findings.csv) | 2 | 78 | 29 | 0 |
| [Noble DB 후보](../../output/security-v51/ci-49760217964/image-review-db-noble-review/findings.csv) | 0 | 0 | 0 | 0 |
| [OpenBao](../../output/security-v51/ci-49760217964/image-review-bao/findings.csv) | 0 | 9 | 6 | 8 |

OpenBao의 기존 go-jose v3.0.5와 v4.1.4 두 행에 Go 표준 라이브러리 5행과 x/net 2행이 추가됐다. 후속 정식 이미지에서 실제 `usr/bin/bao`의 다음 항목을 재검증한다.

| 구성 요소 | 설치 버전 | 보고서에 표시된 수정 기준 | 공지 |
|---|---|---|---|
| go-jose/v3 | 3.0.5 | 수정판 미표시. 제거 또는 공급자 조치 확인 | CVE-2026-116587 |
| go-jose/v4 | 4.1.4 | 4.1.6 | CVE-2026-116587 |
| golang.org/x/net | 0.62.0 | 0.64.0 | CVE-2026-97044, 97047 |
| Go 표준 라이브러리 | 1.27.4 | 같은 계열 1.27.5 | CVE-2026-97044, 97047, 97048, 97049, 97053 |

수정 버전 표시는 해당 모듈의 정보다. 공식 OpenBao 이미지의 반영 여부는 별도로 확인한다. 후보 재검사에서 전체 심각·높음 판정을 유지하고 AppRole 권한, 키 순환, Raft 복원 및 기존 첨부 복호화를 재시험한다.

## 12월 16일 격리 재검증 및 CI 변경

기존 Bookworm 검사를 유지하고 CI에 `db-noble-review`를 별도 추가했다. OpenBao 검사는 `--require-bao`로 실제 `/usr/bin/bao`의 Go 패키지 목록이 없으면 중단한다. Linux에서 검사·배포 도구 테스트 20건과 셸 문법 검사를 통과했다. 원격 CI는 아직 실행하지 않았다.

Trivy 0.77.0과 01:11 UTC 자료로 로컬 이미지를 재검사했다. Noble DB(`f2a1b0aae304`)는 OS 패키지 140개에서 심각·높음 0건, 중간 62건, 낮음 10건이다. OpenBao(`cec49670fbc6`)는 OS 28개와 bao의 Go 패키지 292개를 확인했고 높음 2건이 남아 배포 차단을 유지한다.

위 두 이미지와 `eduops-app:runtime-qa-v51`, `eduops-web:curl-check-1216`으로 `verify-images.ps1 -ApiOnly`의 RenewalReview와 TaxReview를 각각 실행했다. 가상 담당자의 갱신 업무 6건이 인계 후 4건과 2건으로 나뉘고 조회 전용 계정에는 0건이었다. 가상 지급 정책 5종 9건의 원장과 감사 기록이 일치했다. 실제 수신 확인과 확정 세무 정책의 절사 검증은 남아 있다.

## 대체 구성 검토

### Ubuntu 24.04 기반 PostgreSQL 17

[비교용 Dockerfile](../ops/docker/Dockerfile.db-noble)은 Ubuntu 24.04에서 PGDG 서명 키를 지정하고 PostgreSQL 17과 pgBackRest를 설치한다. 공식 PostgreSQL 이미지의 초기화 스크립트를 사용한다. postgres의 UID와 GID는 모두 999다. 운영 호스트는 변경하지 않았다. 신규 Compose 설치는 Noble을 기본으로 한다.

| 12월 16일 로컬 OS 검사 | 패키지 행 | 심각 | 높음 | 중간 | 낮음 | 미분류 |
|---|---:|---:|---:|---:|---:|---:|
| [Bookworm](../../output/security-v51/1216-recheck/db/summary.json) | 152 | 2 | 78 | 199 | 183 | 73 |
| [Noble](../../output/security-v51/1216-recheck/db-noble/summary.json) | 140 | 0 | 0 | 62 | 10 | 0 |

Trivy 0.77.0의 동일한 01시 11분 UTC 데이터와 기존 CI 판정기를 사용했다. 두 배포판의 추적 범위가 달라 경고 감소 수가 실제 수정 개수와 일치하지 않을 수 있다. PGDG 제공 패키지의 개별 공지 및 기반 이미지 외 구성 요소는 추가 검토한다.

Noble에서 dpkg로 확인한 libxml2는 `2.9.14+dfsg-1.3ubuntu3.10`이다. [Ubuntu의 CVE-2026-6653 수정 버전](https://ubuntu.com/security/CVE-2026-6653) 이상인지 빌드 중 검사한다. zlib1g는 `1:1.3.dfsg-3.1ubuntu2.3`이며 [Ubuntu의 CVE-2023-45853 판정](https://ubuntu.com/security/CVE-2023-45853)은 Noble 영향 없음이다.

[검사 파일 체크섬](../../output/security-v51/1216-recheck/db-noble/SHA256SUMS)과 별도로 격리 이관을 확인했다. Bookworm의 V51 합성 DB를 pg_dump로 내보내고 Noble의 PostgreSQL 17.12에 논리 복원했다. 67개 테이블의 행 수 및 내용 해시, 결제 150·배분 125·교재 결제 연결 2건과 한글 검색 결과가 일치했다. 한영 혼합 기관명 7개의 기본 정렬과 ICU 정렬도 각각 일치했다. 운영 데이터 전체의 정렬은 미확인이다.

pgBackRest 2.60.1 통합 시험 첫 실행은 다른 검사와 동시에 진행했고, 백업 전 합성 첨부 업로드에서 앱이 OpenBao 암호화 오류로 HTTP 503을 반환했다. 원인은 미확정이다. 동일 설정의 단독 재시험은 업로드, restic 검사, 결제 900 복원 및 77 제외, Raft 복원·봉인 해제, 앱 다운로드 및 원본 대조까지 통과했다. 원본 중지 요청부터 다운로드 검증까지 141.019초였다. WAL 보관 재개와 재백업에 37.113초, 두 번째 복원에 28.936초가 걸렸다. 두 번째 지점에서 900과 125만 남고 33은 제외됐다. 운영 전 동시 부하에서 암호화 응답과 실패 원인을 확인한다.

저장소 루트에서 아래 순서로 별도 후보를 검증한다. 기존 PostgreSQL 데이터 볼륨을 붙이지 않는다. 패키지 저장소가 바뀌면 새로 빌드한 이미지의 ID와 검사 결과를 함께 기록한다.

```powershell
$tag = 'eduops-db:noble-review-1216'
docker build -t $tag -f eduops_v31/ops/docker/Dockerfile.db-noble eduops_v31/ops/docker
$raw = Join-Path $env:TEMP ([guid]::NewGuid().ToString('N'))
python eduops_v31/ops/docker/scan-images.py --refresh-db $raw $tag
$status = $LASTEXITCODE
python eduops_v31/ops/docker/export-image-review.py --targets "$raw/report" $raw
python eduops_v31/ops/github/check-security.py image "$raw/report" $tag $status
if ($LASTEXITCODE) { throw 'Image review required.' }
& ./eduops_v31/ops/docker/verify-alpine-import.ps1 -TargetImage $tag
& ./eduops_v31/ops/docker/verify-recovery.ps1 -DbImage $tag -BaoImage eduops-bao:check-ab508d6 -ResticImage eduops-restic:review-v51-1215
```

### Noble 회귀 및 OpenBao 동시 요청 시험

Noble과 격리 ClamAV를 사용한 백엔드 회귀는 변경 후 60건 통과, 실패·오류·건너뜀 0건이다. 별도 OpenBao 2.7.3 실연동 시험은 임시 TLS 서버와 합성 키를 사용했다. 20개 작업이 각각 첨부 키를 암호화하고 다시 풀어 원본과 대조했다. 같은 클라이언트로 3회 반복했다. 각 HTTP 요청의 제한 시간은 3초이며 아래 시간은 인증 및 대기 시간을 포함한 작업 단위 p95다.

| 시험 조건 | 1회차 | 2회차 | 3회차 | 실패 |
|---|---:|---:|---:|---|
| 변경 전 새 연결, 다른 회귀 시험과 동시 실행 | 11,757ms | 343ms | 263ms | 첫 회 로그인 1건·복호화 2건 시간 초과 |
| 변경 전 새 연결, 백엔드 전체 시험 종료 후 | 9,989ms | 176ms | 197ms | 첫 회 로그인 2건 시간 초과 |
| 변경 후 동일 연결 풀의 준비 상태 UP 확인 후 | 499ms | 81ms | 128ms | 60건 모두 정상 |

기존 준비 상태 검사와 암호화 요청은 각각 별도 HTTP 클라이언트를 사용했다. [준비 상태 검사](../backend/src/main/java/kr/co/eduinsoft/eduops/common/integration/OpenBaoHealthIndicator.java)가 [Transit 클라이언트](../backend/src/main/java/kr/co/eduinsoft/eduops/common/integration/OpenBaoTransitClient.java)의 연결 풀로 상태를 조회하도록 변경했다. 시험에서 첫 상태 조회는 668ms에 UP이었다. 암호화 요청의 재시도나 제한 시간 연장은 적용하지 않았다. 의도적으로 OpenBao를 정지한 경우 ENCRYPT_TIMEOUT을 확인했고 오류 응답은 기존 503을 유지했다. 키·토큰·응답 본문을 진단 정보에 보관하지 않는다.

OpenBao 실연동 3건은 통과했다. 첫 두 시험은 준비 조회 없이 시작했고 호스트 부하도 달라 표의 차이를 변경 효과로만 해석할 수 없다. 이전 복구 훈련의 503에는 단계별 진단이 없어 같은 원인인지 확정할 수 없다. 다음 훈련에서 업로드·다운로드 실패 시 RecoveryLiveIT의 OpenBao recovery failure 코드를 확인한다. 준비 상태 검사 전 요청이나 장시간 유휴 후 재연결은 추가 확인 대상이다.

```powershell
& ./eduops_v31/ops/docker/verify-backend.ps1 -DbImage eduops-db:noble-review-1216
& ./eduops_v31/ops/docker/verify-openbao.ps1 -DbImage eduops-db:noble-review-1216 -BaoImage eduops-bao:check-ab508d6
```

### OpenBao 릴리스 후보 판정

12월 16일 조회한 [최신 정식 버전 2.7.3](https://github.com/openbao/openbao/releases/tag/v2.7.3)의 [go.mod](https://github.com/openbao/openbao/blob/v2.7.3/go.mod)와 [실행 파일 검사](../../output/security-v51/1216-recheck/bao/findings.csv)는 go-jose v3.0.5 및 v4.1.4를 포함한다. [개발 커밋 ea93649](https://github.com/openbao/openbao/blob/ea9364914181875d2408e94690246684626a58f1/go.mod)의 루트 go.mod·go.sum, sdk 및 api의 go.mod에는 v4.1.9가 있고 v3 항목은 없다. 개발 커밋은 운영 후보로 채택하지 않았다.

후속 정식 이미지의 다이제스트를 확정한 뒤 `scan-images.py --go-tools`로 실제 bao 실행 파일을 검사한다. [제작사 공지](https://github.com/go-jose/go-jose/security/advisories/GHSA-mgcc-cww5-fp2q)에 따른 v3 제거 또는 수정, v4 수정 여부와 전체 심각·높음 항목을 확인한다. 이후 AppRole 권한 분리, 키 순환, 기존 Raft 스냅샷 복구와 첨부 복호화를 다시 검증한다.

## CI 기본 후보 재검토

2026-12-16 10시 11분(KST)에 갱신된 취약점 DB와 Trivy 0.77.0으로 로컬에서 CI의 두 이미지 검사를 재실행했다. 원격 워크플로는 재실행하지 않았다. 두 검사 모두 종료 코드 1로 차단됐다. [검사 파일 6개의 SHA-256](../../output/security-v51/1216-recheck/SHA256SUMS)은 이 기록과 함께 보관한다.

| 검사 대상 | 심각 | 높음 | 고유 차단 공지 | 수정 버전이 표시된 차단 행 |
|---|---:|---:|---:|---:|
| [DB Bookworm](../../output/security-v51/1216-recheck/db/summary.json) | 2 | 78 | 29 | 0/80 |
| [OpenBao 2.7.3](../../output/security-v51/1216-recheck/bao/summary.json) | 0 | 2 | 1 | 1/2 |

같은 날 이전 로컬 기록과 공지·심각도·패키지·설치 버전·수정 버전을 대조했다. [DB 결과](../../output/security-v51/1216-recheck/db/findings.csv)에서 미분류 CVE-2026-150246 두 행만 빠졌다. [OpenBao 결과](../../output/security-v51/1216-recheck/bao/findings.csv)는 동일했다. [공식 최신 릴리스](https://github.com/openbao/openbao/releases/latest)는 조회 당시 2.7.3이다. [go-jose 공지](https://github.com/go-jose/go-jose/security/advisories/GHSA-mgcc-cww5-fp2q)의 v4 수정판 4.1.6은 현재 bao 실행 파일에 포함되지 않았다. 운영체제 패키지 갱신만으로 내장 모듈을 교체할 수 없다. 후속 이미지에서 v3와 v4를 각각 재확인한다.

`ab508d6`의 DB 기본 이미지는 Bookworm이다. 새로 빌드한 이미지의 임시 컨테이너에서 패키지 색인을 갱신했다. `apt list --upgradable` 결과가 비었고 PostgreSQL 17.12 및 pgBackRest 2.60.1의 설치 버전과 저장소 후보가 같았다. 두 실행 파일 모두 libz와 libxml2를 연결한다.

| 심각 공지 | 설치 버전과 저장소 후보 | 판단 근거와 후속 조치 |
|---|---|---|
| [CVE-2023-45853](https://security-tracker.debian.org/tracker/CVE-2023-45853) | zlib1g 1:1.2.13.dfsg-1+deb12u1 | Debian은 소스 패키지를 영향 대상으로 표시하지만 Bookworm에서 해당 MiniZip을 빌드하지 않는다고 명시한다. 이미지에서 zlib1g의 설치 파일 목록과 /usr 아래 파일명 검색에 MiniZip이 없었다. 해당 패키지의 비영향 검토 근거로만 사용한다. 별도 번들·확장 여부와 최종 판단은 보안 담당자가 확인한다. |
| [CVE-2026-6653](https://security-tracker.debian.org/tracker/CVE-2026-6653) | libxml2 2.9.14+dfsg-1.3~deb12u6 | Debian은 Bookworm 수정을 연기했다. 현재 저장소에서 상위 버전을 제공하지 않는다. 수정판이 나오면 다시 빌드하고 DB 기동·이관·시점 복구를 확인한다. |

## 이전 Trixie 및 OpenBao 후보 비교

[PostgreSQL 17.12 및 pgBackRest 2.60.1](../../output/security-v51/1216-local/db-trixie-ssl/summary.json)의 심각 1행과 높음 66행은 고유 공지 20개다. [OpenBao 2.7.3](../../output/security-v51/1216-local/bao/summary.json)의 높음 2행은 고유 공지 1개다. 21개 모두 미종결이다. 다른 이미지와 중간·낮음·미분류 항목은 이번 검토 범위 밖이다.

## 배포 판단

1. **DB의 XML 처리 경로를 먼저 검토한다.** [Debian](https://security-tracker.debian.org/tracker/CVE-2026-6653)은 설치된 libxml2 2.12.7+dfsg+really2.9.14-2.1+deb13u3을 영향 버전으로 분류한다. 배포판의 낮은 우선순위와 Trivy의 심각 판정을 함께 기록하고 기존 차단 기준을 유지한다. PostgreSQL은 XML 지원 빌드다. 두 실행 파일에서 libxml2 연결을 확인했다. 백엔드 매퍼·마이그레이션·Java 소스에서 XMLPARSE, XMLTABLE, XPath, XML 형변환 등 직접적인 SQL 사용은 찾지 못했다. [백업 설정 예시](../ops/docker/pgbackrest.conf.example)는 로컬 저장소를 쓴다. 실제 DB 함수·확장, 관리용 쿼리, 백업 저장소와 외부 입력 경로는 미확인이다. 수정 패키지 반영 후 이관, 정렬, 암호화 백업 및 시점 복구를 재시험한다.
2. **OpenBao의 내장 모듈 두 계열을 모두 확인한다.** [제작사 공지](https://github.com/go-jose/go-jose/security/advisories/GHSA-mgcc-cww5-fp2q)는 RSA 키가 포함된 JWK 처리 시 과도한 CPU 사용 가능성을 설명한다. [검사 결과](../../output/security-v51/1216-local/bao/findings.csv)의 v3.0.5와 v4.1.4가 모두 해당한다. v4는 4.1.6에서 수정됐고 v3 수정 버전은 공지에 없다. 조회한 [OpenBao 배포 버전](https://github.com/openbao/openbao/releases/tag/v2.7.3)은 현재 후보와 동일하다. [앱 클라이언트](../backend/src/main/java/kr/co/eduinsoft/eduops/common/integration/OpenBaoTransitClient.java)는 AppRole 로그인과 Transit 암복호화를 호출한다. [격리 시험](../ops/docker/verify-openbao.ps1)은 AES 키와 역할별 권한을 사용한다. 운영 JWT·OIDC 인증 방식, JWK 처리 플러그인 및 접근 권한은 설정 예시만으로 확인할 수 없다. 제품 공급자의 영향 판정 또는 두 모듈의 수정·제거 근거를 확보하고 역할 분리와 키 복구를 재시험한다.
3. **나머지 공지는 설치 상태와 사용 경로를 구분한다.** 도구나 모듈이 있는 경우 실제 운영 작업·유지보수 스크립트에서 사용되는지 확인한다. 파일이 보이지 않은 경우에도 운영 이미지, 추가 설치 파일, 마운트와 동적 로딩을 확인해야 한다. [Compose](../ops/docker/compose.yaml)에서 DB는 data, OpenBao는 transit 내부망에 있고 호스트 포트를 게시하지 않는다. 실제 배포의 접근 범위는 미검증이다.

## 공지별 근거

[DB 공지 원본](../../output/security-v51/1216-local/db-trixie-ssl/findings.csv)을 [Bookworm](../../output/security-v51/1216-local/db/findings.csv)의 심각·높음 공지 ID와 비교했다. 추가 8개는 두 검사 결과의 차이다. 각 공지 링크는 해당 배포판 또는 제작사 판정이다. Debian 추적기에서 20개 모두 Trixie의 영향 항목으로 표시됐다.

| 공식 공지 | Trivy | 행 수 | Bookworm 대비 | 관련 구성 요소 | 로컬 확인 |
|---|---|---:|---|---|---|
| [CVE-2026-6653](https://security-tracker.debian.org/tracker/CVE-2026-6653) | 심각 | 1 | 공통 | libxml2 · XML 내부 선언 처리 | 연결 확인 |
| [CVE-2025-69720](https://security-tracker.debian.org/tracker/CVE-2025-69720) | 높음 | 4 | 공통 | ncurses · infocmp | 도구 설치 |
| [CVE-2026-119373](https://security-tracker.debian.org/tracker/CVE-2026-119373) | 높음 | 1 | 추가 | SQLite · FTS5 병합 | 연결 미확인 |
| [CVE-2026-119374](https://security-tracker.debian.org/tracker/CVE-2026-119374) | 높음 | 1 | 추가 | SQLite · FTS5 삭제 | 연결 미확인 |
| [CVE-2026-119379](https://security-tracker.debian.org/tracker/CVE-2026-119379) | 높음 | 1 | 추가 | SQLite · 세션 변경 집합 | 연결 미확인 |
| [CVE-2026-16742](https://security-tracker.debian.org/tracker/CVE-2026-16742) | 높음 | 4 | 공통 | systemd · systemd-homed | 대상 파일 미발견 |
| [CVE-2026-24882](https://security-tracker.debian.org/tracker/CVE-2026-24882) | 높음 | 7 | 추가 | GnuPG · tpm2daemon | 대상 파일 미발견 |
| [CVE-2026-54369](https://security-tracker.debian.org/tracker/CVE-2026-54369) | 높음 | 1 | 공통 | libacl · 경로 기반 ACL 처리 | 연결 미확인 |
| [CVE-2026-74860](https://security-tracker.debian.org/tracker/CVE-2026-74860) | 높음 | 1 | 공통 | libxml2 · Python 바인딩 | 대상 파일 미발견 |
| [CVE-2026-76642](https://security-tracker.debian.org/tracker/CVE-2026-76642) | 높음 | 9 | 추가 | util-linux · 마운트 후처리 | 도구 설치 |
| [CVE-2026-78408](https://security-tracker.debian.org/tracker/CVE-2026-78408) | 높음 | 9 | 추가 | util-linux · nsenter | 도구 설치 |
| [CVE-2026-78409](https://security-tracker.debian.org/tracker/CVE-2026-78409) | 높음 | 9 | 추가 | util-linux · 하위 디렉터리 마운트 | 도구 설치 |
| [CVE-2026-78410](https://security-tracker.debian.org/tracker/CVE-2026-78410) | 높음 | 9 | 추가 | util-linux · 제한된 바인드 마운트 | 도구 설치 |
| [CVE-2026-86138](https://security-tracker.debian.org/tracker/CVE-2026-86138) | 높음 | 1 | 공통 | libxml2 · 한정 이름 사전 | 연결 확인 |
| [CVE-2026-86140](https://security-tracker.debian.org/tracker/CVE-2026-86140) | 높음 | 1 | 공통 | libxml2 · 요소 유효성 검사 | 연결 확인 |
| [CVE-2026-86142](https://security-tracker.debian.org/tracker/CVE-2026-86142) | 높음 | 1 | 공통 | libxml2 · XPointer | 연결 확인 |
| [CVE-2026-86143](https://security-tracker.debian.org/tracker/CVE-2026-86143) | 높음 | 1 | 공통 | libxml2 · 출력 처리 | 연결 확인 |
| [CVE-2026-86144](https://security-tracker.debian.org/tracker/CVE-2026-86144) | 높음 | 1 | 공통 | libxml2 · XInclude | 연결 확인 |
| [CVE-2026-91094](https://security-tracker.debian.org/tracker/CVE-2026-91094) | 높음 | 1 | 공통 | dpkg · dpkg-source | 대상 파일 미발견 |
| [CVE-2026-9538](https://security-tracker.debian.org/tracker/CVE-2026-9538) | 높음 | 4 | 공통 | Perl · Archive::Tar | 모듈 설치 |
| [CVE-2026-116587](https://github.com/go-jose/go-jose/security/advisories/GHSA-mgcc-cww5-fp2q) | 높음 | 2 | 별도 | OpenBao · go-jose v3·v4 | 내장 확인 |

## 확인 범위와 재검토 조건

- 외부 네트워크를 차단한 읽기 전용 컨테이너에서 두 이미지 ID를 위 보고서와 대조했다. DB는 pg_config, postgres와 pgbackrest의 ldd, dpkg-query를 사용했다. OpenBao는 실행 버전과 기존 Go 모듈 검사 결과를 대조했다.
- 두 DB 실행 파일에서 libsystemd 연결은 확인했지만 systemd-homed 실행 파일은 패키지 목록에서 찾지 못했다. libxml2.py, libxml2mod 공유 모듈, tpm2daemon, dpkg-source도 미발견이다. SQLite와 libacl은 설치돼 있으나 두 실행 파일의 ldd 결과에는 없었다. infocmp, mount, nsenter, Archive/Tar.pm은 설치돼 있다.
- 운영 전에는 승인 대상 이미지 ID, 공급자 판정, 운영 사용 경로, 재검사 결과 및 승인자를 기록한다. 이번 검토에서는 검사 제외 규칙, CI 임계값, 운영 구성, DB 스키마를 변경하지 않았다.
