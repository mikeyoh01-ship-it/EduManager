# EDU Operations Manager V3.1 — 개발 준비 패키지
본 저장소는 구현 전 설계 및 설정 템플릿이다. 실행 가능한 업무 앱은 아직 없다.

- [통합 개발 명세](docs/education_management_plan_v31.md)
- [직접 설치·운영](docs/deployment_native.md)
- [Docker 설치·배포·복구](docs/docker_deployment.md)
- [GitHub 버전 관리](docs/github_workflow.md)
- [사용자 매뉴얼](docs/user_manual.md)
- [초기 DB SQL](docs/db_schema_v30.sql), [엑셀 규격](docs/excel_schema.md)
- [AI 개발 지침](AGENTS.md), [변경 이력](CHANGELOG.md)

local-reference는 실제 업무 추출 데이터가 포함된 오프라인 UI 참조이며 Git 및 Docker 빌드 제외. ZIP 자체를 Git에 업로드하지 말 것. 실제 원본 엑셀, 지급자료, 개인정보, 인증정보를 저장소에 저장 금지. CI 및 릴리스 파일은 소스 구현 및 검증 완료 후 활성화한다.

# EduManager
