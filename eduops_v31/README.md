# EDU Operations Manager V3.1

교육 운영, 교재 주문·결제, 플랫폼 계약·정산, 강사료 지급을 관리하는 업무 앱이다. Spring Boot 백엔드는 `backend/`, React 프런트엔드는 `frontend/`, Docker 배포 설정은 `ops/docker/`에 있다. 데이터베이스 변경은 백엔드의 Flyway 마이그레이션으로 적용한다.

## 개발 검증

프런트엔드는 `frontend/`에서 아래 명령을 실행한다. 화면 테스트에는 CI 템플릿과 동일한 실행 옵션을 사용한다.

```sh
npm ci
npm run typecheck
npm run test:ci -- --maxWorkers=2 --testTimeout=25000
npm run build
```

백엔드는 Java 21과 별도의 PostgreSQL 17 테스트 DB를 준비한 후 `backend/`에서 Maven Wrapper의 `verify`를 실행한다. 테스트 DB 준비와 환경 변수는 [CI 템플릿](ops/github/ci.yml.example)을 참고한다.

## 프로젝트 문서

- [통합 개발 명세](docs/education_management_plan_v31.md)
- [직접 설치·운영](docs/deployment_native.md)
- [Docker 설치·배포·복구](docs/docker_deployment.md)
- [GitHub 버전 관리](docs/github_workflow.md)
- [사용자 매뉴얼](docs/user_manual.md)
- [초기 DB SQL](docs/db_schema_v30.sql), [엑셀 규격](docs/excel_schema.md)
- [AI 개발 지침](AGENTS.md), [변경 이력](CHANGELOG.md)

local-reference는 실제 업무 추출 데이터가 포함된 오프라인 UI 참조이며 Git 및 Docker 빌드 제외. ZIP 자체를 Git에 업로드하지 말 것. 실제 원본 엑셀, 지급자료, 개인정보, 인증정보를 저장소에 저장 금지. CI 및 릴리스 파일은 소스 구현 및 검증 완료 후 활성화한다.
