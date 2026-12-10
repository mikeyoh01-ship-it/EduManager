# 변경 이력
## 3.1.0 — 설계 개정 (2026-12-07)
- V3.0 직접 설치 방식 및 업무/DB/UI 요구사항 유지.
- Docker Compose 배포 설계, Dockerfile, 환경 설정 템플릿 추가.
- GitHub private 저장소, CI 및 이미지 발행 템플릿, 릴리스 절차 추가.
- 사용자 매뉴얼 초안 추가. 실제 앱 소스, 이미지 빌드, 운영 배포 미완료.

## 3.1.0 implementation progress (2026-12-07)
- Added instructor assignment management with versioned session links, idempotent creation, active-instructor-only fields, and cross-run schedule conflict checks (V9); compensation amounts remain untouched.
- Added scoped course session list/create/update/soft-delete APIs, Seoul-time schedule handling, overlap prevention under an advisory lock, audit events, and V8 session version metadata.
- Added scoped course-run listing, idempotent creation with latest-revision snapshots, versioned detail updates and declared status transitions; finance-column permission gating and initial current/next-year season setup are included in V7.
- Added course master APIs and management screen for paginated search, idempotent creation, immutable revisions, optimistic locking, alias maintenance, and deactivation; V6 adds creation idempotency and least-privilege grants.
- Added ClamAV INSTREAM scanning and OpenBao TLS/readiness indicators.
- Added OpenBao Transit payee account/holder encryption, immutable account revisions, role and explicit per-payee/action scope checks, grant management, reauthentication, purpose audit, no-store responses, and least-privilege V4/V5 migrations.
- Resident registration number and attachment-upload flows remain disabled/unimplemented pending legal basis and upload-module work. No production deployment performed.

## V3.1 작업 인계

### 구현 현황

- 교육 운영에서 회차와 강사 배정 삭제의 빈 성공 응답을 처리하도록 공통 API 클라이언트를 수정했다. 조회 권한으로 회차·강사 배정 화면을 열고 서울 시간으로 표시하는 별도 패치는 상위 작업 폴더의 `eduops-course-run.patch`에 있다. 화면 파일 쓰기 권한 제한으로 원본에 적용하지 못했다. 복사본에 적용해 TSX 컴파일을 확인했다.
- **V10 플랫폼 계약 조회** · 업무연도 및 기관·서비스명 검색, 기관 범위 적용, 재무 권한에 따른 매출·정산 상태 표시.
- **V11 교재 주문 조회** · 품목별 목록, 업무연도·실제 주문일 연도 필터, 기관·과정·도서·공급처 검색, 미연결 주문의 미분류 표시, 최근 출고일 표시.
- **V12 교재 주문 등록** · 기존 공급처와 도서 선택, 교육 연결 선택, 여러 품목의 트랜잭션 저장, 등록 요청 재시도 시 중복 방지.
- **V13 교재 주문 초안 수정** · 주문일·비고 수정, 초안 확정·취소, 주문 버전 비교를 통한 동시 수정 충돌 감지. 확정에는 주문일·공급처·품목이 필요하다.
- **V14 교재 출고** · 확정 주문의 복수 출고 등록 및 이력 조회, 한국시간 출고 일시·배송 방법·운송장 번호 기록, 수정 권한 및 기관 범위 적용. 저장 재시도 시 동일 등록 키를 사용한다.

- **V15 교재 반품** · 주문 품목별 반품 등록 및 주문별 이력 조회, 기관 범위와 재무 권한 적용, 등록 요청 재시도 중복 방지, 동시 등록 시 누적 수량 상한 검증. 등록 건은 확정 상태로 기록한다.

- **V16 순교재비 집계** · 검색 결과 전체에서 확정 품목 주문액과 확정 반품액·반품비를 집계하고 주문별 배송비를 한 번 반영한다. 도서명 검색 시 일치하는 품목만 품목 금액에 포함한다. 재무 조회 권한으로 합계를 제어하고 결제 배분은 비용 합계에서 제외한다. 반품 저장 직후 목록과 합계를 다시 조회한다.

- **V17 교재 묶음 결제·배분** · 같은 기관의 확정 주문 여러 건에 결제액을 배분하고, 결제 잔액을 이후 추가 배분할 수 있다. 결제 원장과 주문별 배분을 분리하며, 주문과 결제의 두 잔액을 각각 잠금 아래 검증한다. 동일 결제에서 주문별 배분 행은 한 건이며, 추가 배분은 해당 결제에 아직 연결되지 않은 주문에 할 수 있다.

- **V18 교재 결제 취소·정정** · 원 결제와 배분 행은 보존하고 별도 취소 전표를 기록한다. 정정은 사유, 취소 전표, 같은 기관의 대체 결제를 하나의 트랜잭션에 저장한다. 결제 이력에서 원 결제의 상태와 사유를 표시하고 취소한 배분액은 주문의 미배분액으로 복원한다.

- **V19 기존 교재 결제 이관** · 승인된 DB 결제와 배분을 교재 결제 이력에 연결한다. 원본·매핑·원장 해시와 승인 출처를 기록하고 미리보기, 배치 검증, 동일 배치 재실행을 지원한다.

- **V20 플랫폼 계약 등록·수정** · 기관 범위를 적용한 등록·상세·수정, 상품·담당자 선택, 낙관적 버전 검사와 등록 재시도 중복 방지를 구현했다. 재무 권한으로 매출·정산·계산서 항목을 제어하고, 기존 계약의 기관과 원본 기간을 보존한다.

- **V21 플랫폼 계약 갱신 알림** · 한국시간 기준 종료 60·30·7일 전 업무를 생성한다. 계약·종료일·시점 기준으로 중복을 막고 이미 생성된 과거 기간 업무를 보존한다. 플랫폼 도입현황에서 현재 종료일의 최신 알림만 표시한다.

- **V22 플랫폼 상품 관리** · 상품 조회·등록·수정·비활성화와 재활성화를 추가했다. 관리자 권한을 계약 권한과 분리하고, 기존 계약의 상품명은 연결 시점 기준으로 보존한다. 비활성 상품은 새 계약 및 상품 변경 선택지에서 제외한다.

- **V23 플랫폼 청구·입금 연계** · 계약금액, 확정 청구액, 유효한 입금 배분액, 미수금을 각각 계산한다. 확정 청구 한 건에 여러 번 부분 입금할 수 있고, 입금과 배분을 함께 저장한다. 재무 조회·등록 권한과 기관 범위를 적용하고 청구 한도를 잠금 아래 검증한다.

- **V24 플랫폼 원장 취소·정정 및 복수 청구 배분** · 같은 계약의 여러 확정 청구에 입금을 전액 배분한다. 취소 이력과 대체 원장을 연결하며 정정은 한 트랜잭션으로 저장한다. 유효 입금이 남아 있는 청구에는 먼저 입금 취소를 요구한다.

- **V25 교재 주문 초안 품목 수정** · 초안에서 도서를 추가하고, 기존 품목의 부수·단가를 변경하거나 제거할 수 있다. 제거 이력은 보존하고 확정 요건과 집계에는 활성 품목만 반영한다. 수정 권한과 재무 조회 권한, 주문 버전을 함께 검사한다.

- **V26 강사료 지급현황·초안 등록** · 기관·연도·분기 범위의 지급현황과 재무 권한별 금액을 조회한다. 교육에 배정된 활성 지급대상만 초안을 등록할 수 있으며 금액 미입력은 미확인으로, 세무 구분은 검토 필요로 보존한다.

- **V27 강사료 지급 초안 수정 및 상태 전이** · 초안 수정, 요청자 제출, 재무 검토와 독립 승인 API 및 화면을 추가했다. 상태 전이 버전과 요청 키를 기록하며, 지급대상·계좌 버전·세무 규칙·확정 금액이 검증돼야 승인할 수 있다.

### 검증과 다음 작업

- 프런트엔드 타입 검사와 전체 테스트 14개 통과. 반품 등록 재시도, 원 단위 금액 정밀도, 재무 정보 표시 권한을 검증했다.
- 임시 PostgreSQL 17에서 Flyway V1~V16 및 백엔드 테스트 13개 통과. 순교재비의 전체 검색 범위, 주문별 배송비, 확정 반품, 기관·재무 권한을 검증했다. 동시 반품 수량 상한, 기관 범위, 재무 응답 제어와 동일 요청 재시도를 검증했다. Java 21 컴파일을 막던 ClamAV·OpenBao 상태 점검의 Spring Boot 4 import를 수정했다.
- 임시 PostgreSQL 17에서 Flyway V1~V17 및 백엔드 테스트 14개 통과. 결제·주문별 한도 동시성, 중복 요청, 실패 롤백과 순교재비 불변을 검증했다.
- V17 프런트엔드 타입 검사 통과. 전체 실행에서는 기존 기관 관리 테스트 2개가 시간 초과했으며, 같은 파일의 테스트 3개는 별도 실행에서 모두 통과했다. 나머지 12개 테스트는 전체 실행에서 통과했다.
- V18은 임시 PostgreSQL 17에서 Flyway V1~V18 적용과 백엔드 테스트 14개를 확인했다. 프런트엔드 타입 검사와 교재 모듈 테스트 8개도 통과했다.
- V19는 임시 PostgreSQL 17에서 Flyway V1~V19와 백엔드 테스트 14개를 통과했다. 합성 원장으로 미리보기, 기관 불일치 배치 롤백, 승인 후 원장 변경 거부, 적용 및 재실행을 검증했다.
- 실제 원장 이관은 원본 대조와 운영 승인 후 수행한다. V17 적용 전에 기존 주문별 미지급금 행이 중복되는지 확인한다.
- V20은 임시 PostgreSQL 17에서 Flyway V1~V20과 백엔드 테스트 15개를 통과했다. 프런트엔드 타입 검사와 플랫폼·교재 테스트 9개도 통과했다.
- V21은 임시 PostgreSQL 17에서 Flyway V1~V21과 백엔드 테스트 16개를 통과했다. 프런트엔드 타입 검사, 플랫폼 테스트 3개, Docker Compose 설정 검증도 통과했다.
- V22는 임시 PostgreSQL 17에서 Flyway V1~V22와 백엔드 테스트 17개를 통과했다. 프런트엔드 타입 검사와 플랫폼 테스트 4개도 통과했다.
- V23은 임시 PostgreSQL 17에서 Flyway V1~V23과 백엔드 테스트 18개를 통과했다. 프런트엔드 타입 검사와 플랫폼 테스트 5개도 통과했다.
- V24는 임시 PostgreSQL 17에서 Flyway V1~V24와 백엔드 테스트 18개를 통과했다. 프런트엔드 타입 검사와 플랫폼 테스트 6개도 통과했다.
- V25는 임시 PostgreSQL 17에서 Flyway V1~V25와 백엔드 테스트 19개를 통과했다. 프런트엔드 타입 검사, 교재 테스트 9개, 기존 결제 이관 도구의 합성 원장 테스트도 통과했다.
- V26은 임시 PostgreSQL 17에서 Flyway V1~V26 적용과 백엔드 회귀 19개를 확인했다. 기존 0원과 신규 미입력을 구분하도록 기대값을 수정한 지급 통합 테스트는 별도 실행에서 통과했다. 프런트엔드 타입 검사와 지급 화면 테스트 2개도 통과했다.
- V27은 임시 PostgreSQL 17에서 Flyway V1~V27과 백엔드 테스트 21개, Docker Compose 설정 검증을 통과했다. 프런트엔드 타입 검사와 지급 화면 테스트 3개도 통과했다.
- 다음 지급 작업은 승인된 세무 계산과 계좌 버전 연결이다. 운영 승인 규칙 목록은 기본 비어 있다.
- V24의 복수 청구 배분은 한 계약 안에서 지원한다. V25 이후 앱을 롤백할 때는 품목 제거 기록을 보존해야 하며, V24의 조회 로직은 제거 기록을 적용하지 않는다. 구현 범위와 인수 기준은 [V3.1 개발 명세](docs/education_management_plan_v31.md)를 따른다.
