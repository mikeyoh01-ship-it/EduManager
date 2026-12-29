# GitHub 버전 관리 및 릴리스 가이드 V3.1

### V51 보관 자료 대조 보고서

[V51 archived release review](../../.github/workflows/v51-review.yml)는 검증 전용 브랜치 `review/v51`에 푸시하면 실행된다. 검토할 커밋을 확인한 뒤 `git push origin HEAD:refs/heads/review/v51`로 실행한다. 기존 원격 이력과 갈라진 경우 강제 푸시하지 않고 차이를 확인한다. 기본 브랜치에 반영된 뒤에는 GitHub Actions의 Run workflow에서도 검토할 브랜치를 지정할 수 있다. 일반 PR·push CI와 분리되어 있으며 배포나 이미지 게시를 수행하지 않는다.

선택한 커밋의 웹 고지문과 Maven JAR을 새로 빌드하고 12월 18일 보관 자료로 고지 ZIP을 재구성한다. [통합 검사](release_approval_v51.md#배포-전-보관-자료-검사)에서 차단 사유가 있으면 작업이 실패한다. 빌드 실패 시에도 취소되지 않은 실행은 검사를 시도한다. JAR이 정확히 한 개가 아니면 로그에 건수를 남기고 JAR 검사를 차단한다.

첫 백엔드 빌드가 성공하면 같은 러너에서 Maven 오프라인 모드로 다시 clean package를 실행한다. 두 JAR의 SHA-256이 다르면 재현성 검사가 실패한다. 동일 커밋의 두 빌드가 일치하더라도 12월 18일 보관 JAR과의 대조는 별도로 수행한다.

실행 화면의 Artifacts에서 `v51-review-<실행 ID>-<시도 번호>`를 내려받는다. 통합 보고서 `review-v51.json`과 빌드 커밋 및 두 해시를 기록한 `jar-builds.md`를 14일간 보관한다. 실패 시에도 생성된 파일을 업로드하며 둘 다 없으면 업로드 단계가 실패한다. 실행 화면의 커밋 SHA와 보고서의 보관 이미지 ID를 구분한다. 최신 이미지 취약점 검사와 최종 배포 이미지 대조는 별도로 진행한다.

실행 화면의 Summary에서 취약점, OpenBao 모듈, 고지 ZIP, 12월 21일 추가 고지 ZIP, JAR, 웹 고지문의 결과와 차단 사유 건수를 확인한다. 파일 경로와 오류 원문은 요약에 표시하지 않는다. 여섯 항목이 모두 통과해야 요약 단계가 성공한다. 검사 생략, 기준 자료 오류, 보고서 누락 또는 판정 불일치가 있으면 실패하고 취소되지 않은 실행에서는 보고서 업로드를 계속 시도한다.

추가 고지 검사(`checks.supplemental`)는 저장소의 `output/security-v51/1221-*` 아래 Apache·Alpine, Grafana, Prometheus·restic 검토 ZIP 세 개를 사용한다. 차단 시 `review-v51.json`의 `blockers`에서 파일명과 사유를 확인한다. 로컬에서는 저장소 루트에서 다음 명령으로 해당 검사와 누락·변조 테스트를 실행한다.

```sh
python3 -B -m unittest discover -s eduops_v31/ops/github/tests -p test_v51_notices.py -k SupplementalNoticesTest
```

#### 2026-12-21 로컬 Linux 사전 검증

`0ba7118`의 Git 보관본에서 워크플로, 운영 스크립트, 보안 검수 자료를 꺼내고 V51 보고서 관련 작업 파일과 고지 원문 2개를 반영했다. 검수 사본을 읽기 전용으로 연결하고 컨테이너 네트워크를 끈 상태에서 아래 검사를 통과했다.

| 검사 | 실행 위치 | 결과 |
|---|---|---|
| `actionlint .github/workflows/v51-review.yml` | 저장소 루트, actionlint 1.7.12 | 종료 코드 0 |
| `python -B -m unittest discover -s ops/github/tests` | eduops_v31, Python 3.12 Bookworm | Linux 전용 배포 환경 파일 테스트 포함 47건 통과 |

GitHub 호스팅 러너의 Maven·웹 빌드, 실행 화면 요약 표시 및 아티팩트 업로드는 원격 실행 후 확인한다.

### V51 앱 고지문 검토 자료

GitHub Actions의 `backend`와 `dependency-security`는 `actions/setup-java`에서 `eduops_v31/backend/pom.xml`을 기준으로 Maven 캐시를 공유한다. 새 POM의 첫 실행에서도 캐시를 쓸 수 있도록 백엔드 작업이 끝난 뒤 의존성 검사를 시작한다. 백엔드가 실패해도 실행이 취소되지 않았다면 의존성 검사를 진행한다. 캐시가 없으면 Maven이 필요한 파일을 내려받는다. JAR은 각 작업에서 다시 빌드하며 OSV·라이선스·고지문 검사는 매번 수행한다. 별도 Docker 빌드는 이 캐시를 사용하지 않는다.

[백엔드 Docker 빌드](../ops/docker/Dockerfile.backend)는 다이제스트로 고정한 Maven 공식 이미지에서 Maven 3.9.16을 가져와 Java 21 빌드 단계에서만 사용한다. 빌드 중 Wrapper 배포 파일을 내려받지 않는다. 로컬 개발용 Wrapper는 3.9.9를 유지한다. 새 빌드 환경은 이미지 레지스트리와 Maven 의존성 저장소에 접근할 수 있어야 한다.

Maven Central의 HTTP 429 또는 Spring Boot 상위 POM을 Central에서 찾지 못한 오류에는 30초와 90초를 기다려 최대 두 번 더 시도한다. 백엔드 통합 시험에서는 상위 POM 해석 단계에만 재시도를 허용한다. DB를 사용하는 시험이 시작된 뒤의 실패는 다시 실행하지 않는다.

다른 빌드 실패나 보안 검사 판정에는 재시도를 적용하지 않는다. Maven 검사가 통과하면 잠금 파일로 웹 의존성을 설치하고 [고지문 생성기](../ops/package-notices.py)로 검토용 ZIP을 만든다. 결과는 dependency-review 아티팩트에 포함된다.

로컬에서는 eduops_v31에서 backend/target에 JAR 한 개와 같은 빌드의 application.cdx.json, backend-notices.json을 준비하고 frontend에 npm ci를 실행한 다음 아래 명령을 사용한다. 출력 파일은 새 경로여야 한다.

```bash
python3 -B ops/package-notices.py backend/target/*.jar backend/target/application-notices.zip
```

ZIP에는 앱의 Maven 내장 원문, 별도 검토 자료, 웹 고지문과 체크섬이 들어간다. OS, JRE, OpenBao 등 별도 서비스 고지문은 포함하지 않는다. 배포 전 검토자는 최종 이미지와 고지문을 대조하고 별도 구성 요소의 배포 조건을 확인한다.

## 1. 저장소 개설
GitHub 조직 또는 회사 계정에 `edu-operations`라는 Private repository를 생성한다. 실제 조직명은 회사가 정한다. 저장소 공개 금지. 회사 계정 MFA, 최소 권한 및 퇴사자 접근 회수. 무료 요금제의 private branch protection/ruleset 지원 및 Actions/Packages 사용량 제한은 계정에서 확인하고 미지원 시 maintainer 승인 절차를 문서화한다. 유료 플랜을 자동 가입하지 않는다.

## 2. 첫 업로드
압축 해제한 프로젝트 루트에서 `.gitignore` 확인. `local-reference/`는 원본 업무 추출 데이터를 가진 HTML이므로 Git에 포함하지 않는다. 실제 엑셀, 지급자료, 계정/토큰, DB dump, 키, 증빙, 원본 ZIP 및 운영 로그 업로드 금지. 샘플 ZIP은 합성 데이터만 확인 후 허용. 처음 commit 전에 `git status --short --ignored`, `git diff --cached` 및 secret scan으로 점검한다. ZIP 전체를 저장소에 올리지 않는다.
```bash
git init -b main
git add README.md AGENTS.md CHANGELOG.md .gitignore .dockerignore docs ops
git status --short
git diff --cached --stat
# staged diff와 샘플 파일 검토 후
git commit -m "docs: initialize EDU Operations v3.1 specification"
git remote add origin git@github.com:YOUR_ORG/edu-operations.git
git push -u origin main
```
SSH 키 또는 GitHub CLI 인증을 사용한다. PAT를 remote URL이나 소스에 기록하지 않는다. GitHub 연결 전 위 명령의 YOUR_ORG를 수정한다. 실제 업로드는 회사 계정과 저장소 주소가 정해진 후 진행한다.

## 3. 브랜치/PR/태그
- main: 승인된 안정 버전, 직접 push 제한(가능한 설정에서).
- develop: 통합 개발(소규모 팀이면 main + feature PR로 단순화 가능).
- feature/education-grid, fix/payment-rounding 등 기능별 작업.
- hotfix: 운영 장애 수정, main과 develop 양쪽 반영.
- PR 본문: 변경 기능, 영향 DB migration, 권한/개인정보, 테스트 증거, rollback, 화면 캡처(가상 데이터).
- SemVer: v3.1.0 설계 개정; 실제 앱 첫 운영 릴리스는 검증 후 별도 태그로 승인. 기능 추가 minor, 오류 수정 patch, 비호환 major. CHANGELOG 갱신. 이미 배포한 태그 재사용 금지.
```bash
git switch -c feature/course-master
# 소스 구현 후
git add backend frontend
git commit -m "feat: add reusable course master"
git push -u origin feature/course-master
# GitHub에서 PR 생성 및 승인 후 merge
```
## 4. CI/CD 및 GHCR
저장소 루트의 [CI 워크플로](../../.github/workflows/ci.yml)는 `eduops_v31/`에서 명령을 실행한다. 워크플로를 포함하는 커밋이 GitHub에 올라가면 PR과 `main`, `develop`, `feature/**`, `fix/**`, `hotfix/**` 브랜치 푸시를 검사한다. 기본 브랜치에 등록한 뒤 수동 실행도 가능하다. 이전 단일 프로젝트 예시 `ops/github/ci.yml.example`을 덮어쓰지 않는다. 외부 액션은 커밋 SHA로 고정하고 인증 정보 저장을 끈다. 저장소 권한은 `contents: read`로 제한한다.

| 작업 | 검증 범위 |
|---|---|
| `frontend` | Node 24에서 `npm ci` 후 `npm run verify`로 타입, 전체 테스트, 배포 빌드, 번들 및 고지문 확인 |
| `backend` | PostgreSQL 17 임시 서비스에서 역할 준비, Temurin 21과 러너에 설치된 Maven으로 기본 테스트 및 MigrationBridgeIT 실행. Maven 버전을 로그에 기록한다. 합성 서명 전용 ClamAV는 루프백의 임시 포트로 연결. 필수 연동 결과 누락 또는 건너뛴 시험이 있으면 실패 |
| `deployment-checks` | Python·Node 이관 도구, V48~V51 업그레이드, 교재 결제 이관, 갱신 알림 배정 대조, 지급 자료 추출·불일치 검출·실패 후 재시도, 기본·백업·DB 변경·이관 검토 Compose 설정, DB 3종별 실행·이관·알림 설정과 웹훅 중복 마운트 거부, 임시 파일 기반 사전점검 회귀 시험 |
| `business-api` | 임시 서비스에서 계약 갱신 인계, 강사 지급 검토·신고·납부, Bookworm과 Noble 간 왕복 이관, Noble 복원 후 V53 권한과 기관 조회 API를 검증한다. Noble에서 Resolute로 기존 업무 이력을 복원하고, 별도 시험에서 [Resolute에서 처리한 업무를 새 Noble로 복원](bookworm_review_v51.md#noble에서-resolute로-복원한-후-업무-api-검증)해 이력과 권한을 대조한다. 두 시험 모두 복원 대상에 앱을 다시 연결하고 실행 계정 세션과 준비 상태, Apache 경유 CSRF 응답을 확인한다. 재로그인 후 갱신 인계와 지급 세무 검토·신고·납부 상태를 업무 API로 검증한다. 복원 후 신규 지급 초안의 중복 등록 방지, 동시 수정 충돌, 제출·검토·승인 권한과 중복 승인 방지, 상태 전환 및 감사 기록도 확인한다. 신규 지급의 이체 완료 후 신고·납부를 기록하고, 부분·전액 취소 시 재검토 상태와 기존 납부 이력 보존을 확인한다. 논리 재복원과 pgBackRest 시점 복구 후 각각 원장·감사 기록과 업무 API 응답을 대조한다. 두 복구 방식에서 기존 요청 6건을 재전송해 중복 처리와 키 충돌을 검사한다. 승격 후 새 저장소에 백업하고 신규 지급을 제출한 뒤 두 번째 시점 복구와 제출 재시도까지 확인한다. 두 복구 지점 모두 이후 변경을 제외해야 한다. |
| `dependency-security` | 배포 JAR의 Maven 라이브러리와 npm 잠금 파일을 검사하고 실행 의존성 CycloneDX 명세와 내장 고지문 해시 목록 생성 |
| `image-security` | 앱·웹·Bookworm DB·Noble DB·Ubuntu 26.04 복귀 후보 DB·OpenBao·ClamAV를 각각 검사한다. 복귀 후보의 OS 패키지 결과는 `image-review-db-resolute-review`에서 확인한다. 운영 DB 선택은 변경하지 않는다. 차단 시 오류 주석에 Critical·High 행 수, 중복을 뺀 공지 수, 수정 버전이 명시된 행 수를 표시한다. CVE·GO·GHSA 형식의 공지 번호를 최대 10개까지 표시하며 나머지는 해당 이미지 보고서의 `findings.csv`에서 확인한다. |

GitHub Actions에서 대상 커밋과 여섯 종류의 작업 결과를 함께 확인한다. 실패 시 해당 로그로 원인을 수정하고 변경 커밋에서 다시 검증한다. 로컬 검사는 `actionlint .github/workflows/ci.yml`로 저장소 루트에서 시작한다. Linux에서는 `eduops_v31`에서 `bash ops/github/verify-compose.sh`를 실행할 수 있다. 백엔드 스크립트는 임시 서비스 역할과 테스트 DB 주소를 준비한 CI 전용이다. 운영 비밀정보는 입력하지 않는다.

업무 API 검증은 한 번 빌드한 이미지로 두 개의 독립된 임시 DB를 순차 실행한다. 이미지 준비가 성공하면 갱신 검증에서 실패하더라도 지급 검증을 실행한다. 두 단계는 각각의 실패를 유지한다. 호스트 포트는 게시하지 않는다. Python 시험 클라이언트와 합성 자료는 앱 컨테이너에 넣지 않는다. 실제 담당자 수신과 확정 세무 정책 대조는 [현업 검수표](acceptance_v51.md)에 별도로 기록한다.

### 보안 검사 판정과 증빙

- Maven은 일반 앱 빌드와 별도로 패키징한 JAR의 공개 라이브러리 좌표와 버전을 OSV에 조회한다. 기존 도구와 동일하게 공지가 하나라도 있으면 실패한다. 실행 의존성의 라이선스 선언이 누락되거나 고지문 목록과 JAR 해시가 일치하지 않아도 실패한다. 내장 고지문이 없는 패키지는 별도 출처 확인이 필요하다.
- 내장 고지문이 없는 Maven 라이브러리는 [소스 검토 기록](../../output/security-v51/1215/source-review.json)과 패키지 좌표, 버전, 바이너리 해시, 라이선스 선언 및 Maven Central 소스 경로를 대조한다. 소스 해시 형식과 별도 고지 원문 5개의 해시도 확인한다. 누락·불일치는 종료 코드 2로 차단한다. 의존성 변경 시 동일 버전의 소스와 고지 원문을 다시 검토하고 대조표를 갱신한다. 이 검사에서는 소스 JAR을 다시 내려받지 않는다.
- npm은 개발 의존성을 포함한 잠금 파일을 `npm audit`로 검사한다. 높음·심각 등급은 실패 처리한다. 두 조회는 각각 OSV와 npm 레지스트리로 패키지 정보를 전송한다. 비공개 의존성을 추가하기 전에는 전송 범위를 검토한다.
- 이미지 검사는 기본 Dockerfile로 일반 앱, 웹, DB를 빌드한다. OpenBao는 `Dockerfile.services`의 검토용 후보를 사용한다. ClamAV는 백엔드·업무 API·이미지 검사 작업에서 각각 `Dockerfile.clamav`로 빌드한다. 기반 이미지의 다이제스트는 고정하고 BusyBox 계열과 libcurl에 최소 버전을 지정하므로 저장소 갱신 시 빌드별 설치 버전이 달라질 수 있다. 매번 별도 캐시에 고정 Trivy 버전의 검사 DB를 갱신한 뒤 네트워크를 차단하고 OS 패키지를 검사한다. OpenBao는 내장 Go 모듈도 포함한다. 높음·심각 등급은 수정 버전 유무와 관계없이 실패한다. 기존 잔여 공지도 자동 제외하지 않는다.
- 판정 도구 `ops/github/check-security.py`의 종료 코드 0은 기준 통과, 1은 차단 대상 발견, 2는 결과 누락·오류·불일치다. 빌드나 다운로드 자체가 실패한 경우에는 해당 단계의 로그를 확인한다. 검사기 회귀 시험은 `python3 -B -m unittest discover -s ops/github/tests`로 실행한다.
- Actions 실행 요약에서 집계 결과를 확인한다. 생성된 `dependency-review`와 `image-review-서비스명` 자료는 7일 보관한다. 이미지 보고서는 검증된 요약과 패키지·공지 CSV만 올린다. 원본 Docker 이미지, 레이어, Trivy 원본 JSON은 업로드 대상에서 제외한다.

브라우저 실연동, 비밀정보 검사, JRE 및 모니터링·백업 도구, 실제 배포 다이제스트 재검사, SBOM 확정, 복구 실측 및 승인 기록은 [운영 승인 체크리스트](release_approval_v51.md)에서 별도 관리한다. CI는 이미지 발행과 배포를 실행하지 않는다. `ops/github/release.yml.example`은 비활성 상태다. 발행 승인 전에는 이 예시의 작업 경로를 현재 저장소 구조에 맞추고 검증 작업의 `actions: read`와 발행 작업의 `packages: write`를 분리해 검토한다.

릴리스는 승인된 `main` 커밋에 태그 생성 → CI 성공 확인 → 수동 릴리스 워크플로 실행 → GHCR 비공개 이미지 발행 → 다이제스트 기록 → 운영 담당자 수동 배포 순서로 진행한다. 릴리스 워크플로는 `v메이저.마이너.패치` 형식의 태그가 `main` 이력에 포함된 커밋을 가리키는지 검사한다. 해당 커밋의 가장 최근 `main` push CI 실행이 성공으로 완료됐을 때만 검증된 SHA에서 이미지를 빌드하고 발행한다. 발행 승인 절차는 저장소 관리자와 확정한다. 이미지와 소스 태그를 일치시키고 운영 배포에는 승인된 버전을 지정한다. GHCR 다운로드는 최소 `read:packages` 권한과 `docker login --password-stdin`을 사용한다. 초기에는 GHCR 없이 태그 소스를 직접 빌드할 수 있다.

```mermaid
flowchart LR
 A[개발 브랜치] --> B[PR / CI]
 B --> C[리뷰 및 main 병합]
 C --> D[승인 태그]
 D --> E[이미지 빌드 / 스캔]
 E --> F[Private GHCR]
 F --> G[수동 승인 배포]
 G --> H[운영 검증 / 롤백]
```

## 5. 보안 및 복구
GitHub에 업무 DB 백업을 보관하지 않는다. 비밀 노출 시 즉시 폐기/회전, 접근 감사, 필요 시 히스토리 정리(삭제 커밋만으로 제거되지 않음). 소스는 private 저장소와 별도 암호화 백업. GitHub 장애 시 승인 tag의 로컬 복제본 및 이미지 digest로 복구. 원본 UI 참조는 권한 있는 개발자에게 별도 전달. 무료 플랜 지원 범위는 공식 설정 확인.

공식 참고: https://docs.github.com/en/repositories ; https://docs.github.com/en/actions ; https://docs.github.com/en/packages ; https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/enabling-features-for-your-repository/managing-github-actions-settings-for-a-repository .
