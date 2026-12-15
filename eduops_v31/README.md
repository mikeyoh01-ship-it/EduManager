# EDU Operations Manager V3.1

교육 운영, 교재 주문·결제, 플랫폼 계약·정산, 강사료 지급을 관리하는 업무 앱이다. Spring Boot 백엔드는 `backend/`, React 프런트엔드는 `frontend/`, Docker 배포 설정은 `ops/docker/`에 있다. 데이터베이스 변경은 백엔드의 Flyway 마이그레이션으로 적용한다.

## 개발 검증

프런트엔드는 `frontend/`에서 아래 명령을 실행한다. `npm run verify`는 타입 검사, 전체 테스트, 배포 빌드, 번들 검사를 차례로 실행하며 실패한 단계에서 중단한다.

```sh
npm ci
npm run verify
```

테스트만 실행하려면 `npm run test:ci`를 사용한다. 로컬과 CI 모두 일반 파일은 최대 2개씩 병렬 실행한다. 렌더링 작업이 많은 `CourseRunPage.test.tsx`와 `InstructorPaymentPage.test.tsx`는 일반 파일이 끝난 뒤 각각 별도 순서로 실행한다. 테스트별 기본 제한 시간은 25초다. `npx vitest list --filesOnly`로 그룹별 파일 목록을 확인할 수 있다.

`npm run check:bundles`는 디스크에 결과를 쓰지 않고 배포용 번들을 분석한다. 세션 확인, 로그인, 인증 후 공통 화면에 필요한 자바스크립트의 누적 크기와 gzip 크기를 바이트 단위로 출력한다. 로그인과 인증 후 공통 화면의 수치는 각각 세션 확인 코드를 포함하므로 서로 더하지 않는다. 개별 업무 화면은 별도로 로드한다.

이 명령은 세션 확인 단계에서 로그인·업무 화면과 차트 라이브러리를 불러오지 않는지 검사한다. 로그인 단계에서는 업무용 라우터와 날짜 라이브러리도 로딩 대상에서 제외한다. 비밀번호 변경 창을 미리 불러오거나 개별 자바스크립트 파일이 500KB를 넘으면 검사에 실패한다.

백엔드는 Java 21과 별도의 PostgreSQL 17 테스트 DB를 준비한 후 `backend/`에서 Maven Wrapper의 `verify`를 실행한다. 테스트 DB 준비와 환경 변수는 [CI 템플릿](ops/github/ci.yml.example)을 참고한다.

### ClamAV를 포함한 백엔드 전체 검증

PowerShell에서 이 README가 있는 디렉터리를 열고 실행한다.

```powershell
./ops/docker/verify-backend.ps1
./ops/docker/verify-upgrade.ps1
```

`verify-upgrade.ps1`은 임시 PostgreSQL에서 V48 가상 데이터를 V51로 이관해 주문·부서·업로드 이력을 검사한다. [업그레이드 검사 범위](docs/docker_deployment.md#배포-전-회귀-검사)를 참고한다.

Docker의 로컬 이미지 `postgres:17-bookworm`, `maven:3.9-eclipse-temurin-21`, `clamav/clamav-debian:latest`와 Maven 의존성이 채워진 Docker 볼륨 `eduops-m2`가 필요하다. 다른 로컬 ClamAV 이미지나 캐시 볼륨을 사용하려면 `-ClamImage`, `-MavenCache`로 지정한다. 캐시 볼륨의 루트에는 `repository` 디렉터리가 있어야 한다.

스크립트는 소스와 캐시를 읽기 전용으로 연결하고 외부 네트워크 없이 임시 PostgreSQL과 ClamAV에서 Maven `verify`를 실행한다. ClamAV에는 테스트용 합성 서명만 넣는다. 이 검증은 엑셀 업로드 차단과 장애 복구 동작을 확인하며 운영 서명의 최신 여부는 별도로 점검한다. 실연동 테스트가 보고서에 없거나 건너뛴 테스트가 있으면 실패로 처리한다. 종료 시 임시 컨테이너를 정리하며 빌드 결과는 보관하지 않는다.

### OpenBao 실연동 검사

PowerShell에서 `./ops/docker/verify-openbao.ps1`을 실행한다. 백엔드 검사용 PostgreSQL 17, Maven 이미지와 캐시, 로컬 `quay.io/openbao/openbao:2.5.0` 이미지가 필요하다. 이미지 변경 시 `-BaoImage`를 지정한다. [격리 환경과 검사 범위](docs/docker_deployment.md#openbao-실연동-검사)를 참고한다.

### 백업과 복구 시점 대조

프로젝트 루트에서 PowerShell로 `./ops/docker/verify-recovery.ps1`을 실행한다. 검증용 이미지 준비 방법과 복구 성공 조건은 [격리 복구 훈련](docs/docker_deployment.md#격리-복구-훈련)에 있다. DB·OpenBao·증빙 파일을 함께 복원해 앱에서 내려받은 파일을 원본과 비교한다.

## 프로젝트 문서

- [V51 배포 전 점검과 공정률 산정표](docs/release_review_v51.md)

- [이관 후보 대조표 및 검사 명령](docs/migration_review.md)

- [통합 개발 명세](docs/education_management_plan_v31.md)
- [직접 설치·운영](docs/deployment_native.md)
- [Docker 설치·배포·복구](docs/docker_deployment.md)
- [GitHub 버전 관리](docs/github_workflow.md)
- [사용자 매뉴얼](docs/user_manual.md)
- [초기 DB SQL](docs/db_schema_v30.sql), [엑셀 규격](docs/excel_schema.md)
- [AI 개발 지침](AGENTS.md), [변경 이력](CHANGELOG.md)

local-reference는 실제 업무 추출 데이터가 포함된 오프라인 UI 참조이며 Git 및 Docker 빌드 제외. ZIP 자체를 Git에 업로드하지 말 것. 실제 원본 엑셀, 지급자료, 개인정보, 인증정보를 저장소에 저장 금지. CI 및 릴리스 파일은 소스 구현 및 검증 완료 후 활성화한다.
