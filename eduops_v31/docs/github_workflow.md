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
`ops/github/ci.yml.example`, `release.yml.example`은 비활성 템플릿이다. backend/frontend 구현, Maven wrapper, package-lock, typecheck/test:ci scripts, 테스트 DB 및 mock OpenBao를 준비한 뒤 `.github/workflows/ci.yml`, `release.yml`로 복사한다. CI에는 `contents: read`를 부여한다. 릴리스의 검증 작업은 `contents: read`와 `actions: read`를 사용하고, 발행 작업은 `contents: read`와 `packages: write`를 사용한다. 외부 Action은 검증한 full commit SHA로 고정하고 Dependabot/보안 패치 정책 설정. PostgreSQL17 migration 통합시험과 Playwright, SCA, secret scan, SBOM, 이미지 스캔을 실제 CI에 추가하여 통과하도록 한다. 제공 템플릿은 빌드 검사 중심이며 이 모든 테스트가 이미 구현된 것은 아니다. PR에서 운영 credential 사용 금지.

CI 템플릿은 PostgreSQL 17 테스트 서비스에서 DB 역할을 준비하고 Maven Wrapper 검증을 실행한다. Node 24에서 프런트엔드 의존성 설치, 타입 검사, 테스트, 빌드를 실행하고 기본 Compose 설정을 검사한다. 두 템플릿은 actionlint로 정적 검사했다. GitHub에서 활성화한 뒤 실제 runner에서도 확인한다.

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
