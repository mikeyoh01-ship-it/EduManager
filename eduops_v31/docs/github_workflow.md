# GitHub 버전 관리 및 릴리스 가이드 V3.1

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
| `deployment-checks` | Python·Node 이관 도구, V48~V51 업그레이드, 교재 결제 이관, 기본·백업·DB 변경·이관 검토 Compose 설정, 임시 파일 기반 사전점검 회귀 시험 |

GitHub Actions에서 대상 커밋과 세 작업의 결론을 함께 확인한다. 실패 시 해당 로그로 원인을 수정하고 변경 커밋에서 다시 검증한다. 로컬 검사는 `actionlint .github/workflows/ci.yml`로 저장소 루트에서 시작한다. Linux에서는 `eduops_v31`에서 `bash ops/github/verify-compose.sh`를 실행할 수 있다. 백엔드 스크립트는 임시 서비스 역할과 테스트 DB 주소를 준비한 CI 전용이다. 운영 비밀정보는 입력하지 않는다.

브라우저 실연동, 의존성·비밀정보·이미지 검사, SBOM 확정, 복구 실측 및 승인 기록은 [운영 승인 체크리스트](release_approval_v51.md)에서 별도 관리한다. CI는 이미지 발행과 배포를 실행하지 않는다. `ops/github/release.yml.example`은 비활성 상태다. 발행 승인 전에는 이 예시의 작업 경로를 현재 저장소 구조에 맞추고 검증 작업의 `actions: read`와 발행 작업의 `packages: write`를 분리해 검토한다.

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
