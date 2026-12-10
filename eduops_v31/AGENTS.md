# EDU Operations Manager — AI 개발 지침
- 단일 기준: `docs/education_management_plan_v31.md`. UI 참조는 `local-reference/ui_reference_v23.html` (모의 데이터, 운영 배포 금지). `docs/db_schema_v30.sql`은 리뷰 후 migration으로 전환할 초안. `docs/deployment_native.md`는 설치 기준.
- 사용자 확정 스택 변경 금지: Rocky9, Apache2.4, PostgreSQL17, Temurin21, Spring Boot4 내장 Tomcat JAR, React/TS, MyBatis, AntD/TanStack, OpenBao, pgBackRest/restic, Prometheus/Grafana OSS, systemd 및 지정 보안 제품. 외부 유료 라이브러리 금지.
- 작업 전에 관련 모듈/mapper/API/테스트만 읽는다. 전체 HTML 데이터/원본 엑셀/ZIP을 불필요하게 컨텍스트에 넣지 않는다. 실제 개인정보 파일은 AI 입력/로그/테스트 fixture 금지.
- 변경 범위와 테스트 계획을 먼저 정의. 모듈별 작은 PR: 기반→마스터→교육→교재→플랫폼→지급→정산→암호화→엑셀→통계→배포. 기존 기능 제거/대규모 리팩터링 금지. 자격증 시행 일정은 제외된 기능이며 복원 금지.
- 공통 grid: 현재 한국 업무일 연도/분기, 20행, 사용자별 열/페이지, 전체 검색 결과 합계, 동일 열 header/body/footer 정렬, 밝은 웜톤/교차 행. UI 임의 변경 금지.
- 주민번호/계좌/예금주는 OpenBao 암호문만 저장. 권한 별도, 원문 로그/캐시 금지. 암호화 실패 시 실패 폐쇄. 비밀번호는 단방향 해시. 모든 서버 API 권한 검사. 업로드는 SUPER_ADMIN 전용, 6종, 오류 1건 전체 rollback.
- 금액 BigDecimal/numeric, 세무 정책 미확정 값은 추정 확정 금지. 계약/실지급/원천징수/VAT/교재비 중복 집계 금지. 지급 승인/정정 및 배분 동시성 테스트 필수. 원본 불일치 보존.
- DB 변경은 migration, FK/제약/인덱스/권한 검토. MyBatis 사용자 입력은 #{}, 정렬 허용목록. version optimistic lock, 중요 작업 멱등 및 트랜잭션. 기존 이력 불변.
- 완료 보고: 변경 파일, 테스트 실행 결과, 미검증 항목, migration/rollback 영향, 남은 결정 사항. 실행하지 않은 테스트 통과 주장 금지. 운영 서버에 임의 배포 금지.

- V3.1: 동일 소스를 native/JAR와 Docker Compose 양쪽에 배포 가능하게 유지. docs/docker_deployment.md 및 ops/docker 템플릿을 구현 후 검증. 컨테이너용 profile, 파일 기반 비밀, 내부 DNS, 별도 migration 명령, health/readiness, 백업 및 복구 필수. 실제 UI 참조본과 원본 데이터는 Git 제외. GitHub PR/CI/태그 규칙은 docs/github_workflow.md 참조.
