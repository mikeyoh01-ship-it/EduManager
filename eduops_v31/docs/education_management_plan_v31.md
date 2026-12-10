# 에듀인소프트 교육사업 통합관리 시스템 V3.1
**실제 개발용 통합 명세서 | 2026-12-07 | Docker 및 GitHub 배포·사용자 매뉴얼 추가 / 구현 전 검수용**

## 0. 적용 규칙과 산출물
본 문서는 V2.3 명세 및 HTML 화면을 직접 검토하여 최신 요구사항을 통합한 개발 기준이다. V2.3의 최신 규칙이 이전 버전과 충돌하는 경우 최신 규칙을 우선한다. 인프라는 사용자 확정안으로 고정한다. 별첨 `db_schema_v30.sql`은 초기 물리 모델 초안, `deployment_native.md`는 설치·배포·복구 가이드, `AGENTS.md`는 AI 코딩 작업 지침, `excel_schema.md` 및 `upload_samples.zip`은 기존 업로드 규격, `../local-reference/ui_reference_v23.html`은 UI 참조본이다. UI 참조본은 운영 프로그램이 아니며 모의 로그인·로컬 저장을 사용한다. 운영 서버에 배포하지 않는다. 실제 데이터 이관 및 운영 설치는 수행하지 않았다.

## 1. 목표 및 범위
사내 교육사업 ERP: 기관·과정·강사 마스터를 기반으로 교육 개설, 교재 주문/배송/반품, 강사료/실비 지급, 플랫폼 계약, 청구/입금, 업무 체크리스트, 증빙, 통계 및 직원 권한을 관리한다. LMS 자체 개발, 자격증 시행 일정 및 관련 알림/API/테이블, 자동 은행 이체, 외부 LMS/회계 API 연동, 수강생 단위 배송 명단 관리는 이번 범위에서 제외한다. 교육과정명의 자격증 명칭은 유지한다.

원본 이관 후보: 교육 173, 교재 101, 강사 38, 플랫폼 10, 지급 106 = 428행, 교육명 정확 일치 그룹의 표준 과정 후보 62개 별도. 원본은 교육 현황표 13시트 및 2026 강사료 ZIP 26개 XLSX. 수치는 이전 추출 기준으로 중복/누락 검증 전이다. 지급 후보 동계25/상반기9/하계59/하반기13; 세무 유형 3.3% 추정98/8.8% 추정1/사업자 검토7, 원본 O 22건은 이체 증빙 확인 전 완료 확정 금지. 산식 불일치 2건 및 원 미만 소수는 보류. 원본 연락처·주민번호·계좌·신분증은 UI 참조본에 이관하지 않는다.

## 2. 확정 기술 스택
| 계층 | 확정 제품 | 적용 기준 |
|---|---|---|
| OS | Rocky Linux 9.x | 최신 지원 마이너 및 보안 패치 |
| WEB | Apache HTTP Server 2.4 | TLS, 정적 SPA, /api 역방향 프록시 |
| Java/WAS | Eclipse Temurin 21 LTS, Spring Boot 4.x 내장 Tomcat 11 | 실행 JAR, 외부 WAS 미설치 |
| DB | PostgreSQL 17 | PGDG, 트랜잭션, 정밀 numeric |
| 데이터 접근 | MyBatis | Spring Boot 4 호환 starter 4 계열, XML mapper |
| UI | React + TypeScript, Ant Design + TanStack Table | Vite 빌드, 공통 그리드 |
| 인증/엑셀/차트 | Spring Security / Apache POI / Apache ECharts | 서버 세션, XLSX, 통계 |
| 키 관리 | OpenBao | Transit 및 파일 envelope encryption |
| 백업 | pgBackRest + restic | 독립 백업 저장소 |
| 관측 | Prometheus + Grafana OSS | Actuator/Micrometer, exporter, 경보 |
| 보안 | Let's Encrypt + Certbot, firewalld, SELinux, ClamAV, Fail2ban | TLS, 방화벽, 강제 접근제어, 악성파일, 공격 제한 |
| 운영 | Linux 직접 설치 + systemd 또는 Docker Engine + Compose v2 | 운영 1대 + 별도 백업 저장소 |

추가 기술 결정(제안): Maven Wrapper 3.9 계열, Node.js 24 LTS, npm lockfile, Flyway PostgreSQL 모듈(스키마 이력), JUnit/Mockito 및 Playwright. Spring Boot 4.0.10은 공식 Java 21/Tomcat 11 호환 확인 기준이며 실제 착수 시 지원 중인 4.x와 대응 MyBatis starter를 함께 고정한다. 4.0.x에는 starter 4.0.x를 우선 검증한다. 무조건 최신 버전 혼용 금지. SNAPSHOT/RC 금지. 빌드 결과의 SBOM, 라이선스, 취약점, 체크섬 및 버전 목록 기록. 무료 OSS 배포판만 사용하고 유료 기능 의존 금지. 서버·백업 장비 비용은 별도.

## 3. 아키텍처 및 운영 경계
```mermaid
flowchart TD
 U[직원 브라우저] -->|HTTPS 443| A[Apache 2.4]
 A --> F[React 정적 빌드]
 A -->|/api loopback 8080| B[Spring Boot JAR / Tomcat]
 B -->|MyBatis| P[(PostgreSQL 17)]
 B -->|TLS| K[OpenBao Transit]
 B --> S[비공개 암호화 증빙 저장소]
 B --> C[ClamAV 로컬 소켓]
 P --> R[pgBackRest 별도 백업]
 S --> T[restic 별도 백업]
 K --> T
 M[Prometheus] --> B
 M --> P
 M --> G[Grafana OSS]
```
모듈형 모놀리스 단일 트랜잭션 경계, 내부 모듈 서비스 호출, DB 직접 조회를 통한 타 모듈 변경 금지. 동일 origin으로 CORS 불필요. 80은 ACME/HTTPS 리다이렉트, 443 서비스, SSH 관리망만 허용. 8080/5432/8200/9090/3000/9100/9187/Actuator 관리 포트는 외부 비공개. 초기 사양 4~8 vCPU, 16GB RAM, SSD 500GB 가정. 실제 부하/파일 증가율 측정 후 조정. 단일 서버 장애 시 서비스 중단 발생, HA 아님. 백업은 물리적으로 분리된 장치에 저장.

## 4. 메뉴 및 역할
| 메뉴 | 핵심 기능 | 권한 |
|---|---|---|
| 대시보드 | 연도·분기 매출, 계약 강사료, 교재비용, 기간 비교, 지연 업무 | R 및 재무 권한 |
| 교육현황 | 개설·복제·일정·강사·교재·정산·증빙 | CRUD/DL |
| 교재현황 | 도서·공급처·주문·배송·반품·묶음 결제 | CRUD/DL |
| 강사현황 | 기본정보·전문분야·배정 일정·지급대상 연결 | CRUD/DL |
| 플랫폼 도입현황 | 상품·계약·갱신·청구·입금 | CRUD/DL |
| 강사료 지급현황 | 요청·검토·승인·이체 확인·차수·세금·정정 | 지급별 권한 |
| 업무 체크리스트 | 업무 기한·진행·지연·담당자 | R/U |
| 기관별 이력 | 기관 선택, 교육/교재/플랫폼/지급 탭 | 원본 메뉴 R/DL 상속 |
| 관리자 > 과정관리 | 표준 과정·버전·사용중지·별칭 | ADMIN/SUPER_ADMIN |
| 관리자 > 엑셀 업로드 | 6개 데이터셋 샘플·검증·등록·이력 | SUPER_ADMIN 전용 |
| 관리자 > 직원 및 권한 관리 | 직원·역할·메뉴 CRUDDL·계정 중지 | ADMIN/SUPER_ADMIN 제한 |
| 관리자 > 감사 이력 | 행위·시각·결과·대상 조회 | 감사 권한 |

기관·부서·담당자, 도서·공급처, 교육연도·분기, 공통코드 관리는 관련 관리 화면의 기준정보 탭으로 제공한다. 관리자만 수정하거나 별도 부여된 권한으로 제한. 역할: SUPER_ADMIN, ADMIN, STAFF, VIEWER, FINANCE, APPROVER, AUDITOR. 기본 거부; 메뉴 R/C/U/D/DL, 데이터 담당범위, 재무 조회, 개인정보 수정/복호화, 지급 검토/승인/이체 확인, 감사 조회를 분리. ADMIN/SUPER_ADMIN도 민감정보 자동 복호화 권한 없음. 일반 관리자에게 슈퍼관리자 생성/변경/비활성 권한 없음. 마지막 활성 슈퍼관리자 보호. 요청자와 승인자 분리. STAFF는 일반 업무 조회/등록/수정 및 활성 과정 선택, VIEWER는 허용 범위 조회만. 모든 API 및 집계/출력에 동일한 권한/객체 범위 적용.

## 5. 공통 화면 규격 (V2.3)
전체 배경 #FCFAF7, 사이드바 #F5F0E9, 활성 #E9DDCF, 버튼 #E8CBBB 및 진한 글자, 헤더 #F1E9DF, 홀수 #FFFFFF, 짝수 #FAF5EE, 합계 #F1E7DB, 본문 #50463E. 오류/정산 지연은 적색 및 텍스트 병행. Ant Design ConfigProvider 토큰과 공통 CSS로 적용; TanStack Table은 열 정의/상태/서버 페이징 담당, 실제 표는 단일 table/colgroup으로 헤더·본문·tfoot 동일 폭 사용(두 라이브러리의 테이블 기능 중복 구현 금지). 셀 padding 11px 14px, 수직 중앙. 명칭·설명 좌측, 정형 날짜/코드/상태 중앙, 금액/수량/시간 우측 및 tabular-nums. 헤더·본문·합계가 동일 정렬/여백. 기존 일괄 중앙 헤더 규칙은 폐기. 헤더·합계 고정, 가로 스크롤, 교차 행, hover/선택 강조, 키보드 포커스 및 대비 검증. 모든 목록/업로드 미리보기/감사/직원/인쇄 동일 적용. 로그인/팝업도 라이트 웜톤.

공통 그리드: 키워드, 연도/분기/상태/기관 등 해당 필터, 열 체크박스 및 선택 수, 전체/기본/정산 프리셋(해당 메뉴만), 20/30/50/100/전체, 정렬, 검색 결과 건수, 합계, 상세, 권한별 버튼. 첫 진입 20행, 사용자 변경값 DB에 저장(user/menu/tab). 날짜 조건은 로그인/메뉴 진입 시 한국 업무일 현재 연도 및 분기로 초기화; 이전 기간 수동 선택 가능. 기간 없는 강사/과정은 전체, 플랫폼은 현재 연도 전체. 현재 연도 데이터가 없어도 현재 연도 선택 유지. 전체 조회는 서버 상한(초기 1,000행) 초과 시 페이지/다운로드 안내로 브라우저 과부하 방지; 전체 출력은 서버 스트리밍. 합계는 페이지가 아닌 권한 및 필터 적용 전체 행; 미확인과 0 구별, 제외 건수 제공. CSV/인쇄 선택 열·순서·합계·필터 동일, DL 권한 및 감사, CSV 수식 삽입 방지. 인쇄 배경은 사용자 설정 영향. 사용자 설정에서 허용되지 않는 열 제거. UI 필드: 아래 메뉴 규격 및 엑셀 명세 참조.

## 6. 기간 및 교육 개설
교육연도/분기를 날짜와 독립 관리. 연도별 education_season 설정: 동계 1~2월, 상반기 3~5월, 하계 6~8월, 하반기 9~12월, 이관용 미분류. 2025년의 기존 분기 기준은 검토 후 별도 유지. 분기 중복/공백 검증, 기본 기간 자동 생성, 담당 지정 우선. 연도 변경·분기 이동 시 연결 비용도 동일 교육 ID 기준 이동. 교육 시작/종료는 DATE, 한국어 요일 자동 계산(yyyy.MM.dd(요일)), 종료>=시작, 동일일·연말·윤년 허용. 미정은 nullable 및 원문 보존; 실제 수업일은 회차별 관리. 신규 시작/종료 및 교재 주문일 오늘, 지급일은 공란. 상태 제안/협의→확정→준비→진행→종료/취소; 정산과 별도.

교육 목록 22개: 연도, 분기, 기관, 과정, 기간, 시간대, 강의시간, 인원, 강사, 방식, 매출액, 강사료, 교재, 교재비용, 계산서, 정산, 강사료 지급, 상태, 운영담당, 결과보고, 계약서, 실적증명. 상세 탭 기본/회차·강사/교재/체크리스트/증빙·정산/이력. 복수 강사 및 특강, 겹치는 회차 시간 경고 및 예외 사유 승인. 강사료 단위 시간/일/총액 분리; 미확정 단가 합산 금지. 교육기간과 수업시간/총시간 구분. 교육 마감은 운영·청구·입금·지급 확인 후 승인, 종료만으로 자동 마감 금지.

과정관리: 과정코드 자동 채번, 분류, 명칭, 기본시간/방식/교재, 목표, 커리큘럼, 검토/사용상태, 버전, 개설건수. course_master 1:N course_revision, 개설 시 버전 참조와 당시 정보 스냅샷 저장. 변경 시 새 개정, 과거 불변. 신규 개설 시 활성 과정 검색 및 기본정보 복사 후 기관/기간/인원/강사/매출 등 개별 입력. 이전 지급/정산 복제 금지. 사용중지 시 신규 선택 제외, 과거 유지. 임시 직접 입력은 매핑 검토 대상으로만 허용. 과정코드 유일; 유사명 자동 병합 금지.

## 7. 업무별 상세
**교재**: 도서·판본·ISBN·공급처, 분할 주문/추가 주문/배송·출고/반품/거래명세서, 주문품목 수량·할인단가·정가·합계, 결제 묶음과 배분. 목록 연도/기관/과정/도서/부수/단가/합계/주문일/공급처/출고/상태/비고. 교재비=확정 주문 수량×단가−확정 반품액+배송 및 반품비. 배분 결제는 비용과 별개이며 중복 합산 금지. 교육 연결 전 미분류 또는 주문일 기반 잠정 분류를 명시, 연결 후 교육분기 집계. 실제 주문일 기준 별도 조회.

**강사**: 주강의, 다수 보조 분야, 지역, 학력/학교, 연락처(권한), 상태, 비고. 개별 지급대상(개인/사업자/법인) 및 계좌 버전, 배정, 계약서, 지급이력. 동명이인 이름만으로 자동 연결 금지. 목록 등록건수 집계.

**플랫폼**: 서비스 상품, 기관/부서, 계약 시작·종료·이용범위·금액·상태·담당, 결과보고·계산서·정산, 갱신 60/30/7일 알림. 원본 공란 기간 추정 금지. 목록 연도/기관/서비스/기간/매출/상태/정산. 교육 매출과 별도.

**기관별 이력**: 기관 ID 기반 4개 탭(교육/교재/플랫폼/지급), 각 공통 목록, 신규 등록 버튼 없음, 해당 메뉴 권한과 합계 동일. 기관 별칭/부서/담당자 관리. 지급 탭 권한 없으면 숨김 및 API 거부.

**체크리스트**: 강사 계약 시작 14일 전, 발주 7일 전, LMS 개설·안내 3일 전, 종료 후 출결/수료/만족도/보고·계산서(기본 7일), 입금·지급·실적증명 계약기한, 플랫폼 갱신. 설정 가능. 미확인/예정/진행/완료/해당없음. 동일 업무 중복 생성 방지 고유키. O/X/공란 원문 보존; X 의미 확인. 스케줄러는 한국시간 일별 실행, 재실행 멱등.

**정산 지연**: 한국 업무일 >= 종료일.plusMonths(3), 정산 미완료, 취소/폐강 제외, 종료일 확정된 건만. 예 8/31→11/30. O/완료/정산완료/입금완료는 정규화 검토 후 완료. 공란은 미확인. 붉은 ✓ 정산 지연 표시, 전용 필터, 대시보드 클릭 시 동일 기간 목록 이동, 기관 이력·업무 목록·CSV/인쇄 동일. 완료 수정 즉시 해제. 이전 기간 지연은 전체 연도/분기 조회 가능. DB 조회 공통식 `(end_date + interval '3 months')::date <= :businessDate` 사용. 저장 플래그로 두지 않는다.

## 8. 지급 및 회계 규칙
강사료 지급현황 목록: 연도, 분기, 지급구분, 기관, 지급사유, 지급대상, 강의기간, 세무구분, 기본금액, 교안비, 실비, 과세대상, VAT, 원천징수액, 실지급예정, 원본실지급액, 상태, 지급일, 비고. 추가 상세: 기타비용, 교통/숙박별 증빙, 소득세/지방소득세, 실제 이체액/참조번호, 차수/승인자. 지급요청→검토→승인→이체확인→완료→세금 신고/납부. 승인 이후 금액/계좌 변경 금지, 취소/정정 거래. 부분 지급 및 복수 지급 배분, 이체증빙 확인. 승인자와 요청자 분리, 승인 후 변경 시 재승인. 이체 자동 실행 제외.

| 유형 | 계산 규칙(세무 승인 전 예시) |
|---|---|
| 개인 사업소득 3.3% | 원천징수 기준액×3.3%, 지급총액−세금 |
| 개인 기타소득 8.8% | 적용 요건 확인 후 기준액×8.8%, 지급총액−세금 |
| VAT 별도 | 공급가+VAT+별도 실비−해당 원천징수 |
| VAT 포함 | 계약총액에서 공급가/VAT 분리, VAT 다시 가산 금지 |
| 면세 | VAT 0, 해당 원천징수 검토 |

기본+교안비+기타+실비 및 실비별 과세 여부를 명시. 소득세/지방소득세 별도, 적용 세율·필요경비·과세최저한·원 단위 절사 규칙 버전 저장. 단순 8.8% 일괄 적용 금지. 개인사업자라는 이유만으로 원천징수 제외 금지. 100만원, 실비 없음, 요건 충족 가정: 967,000 / 912,000 / 1,100,000 / 1,000,000 / 1,000,000원. 실제 절사/세무 정책은 회계 담당 승인 전 지급 불가. BigDecimal 및 numeric, float/double 금지. 실제 이체액과 예정액 차이는 보류/정정. 원본 세액·실지급액 및 소수는 보존, 승인 금액은 원 단위. 세전 강사료는 비용, 원천징수는 별도 예수금이지 추가 비용이 아님. VAT 공제 가능 여부에 따라 회계 비용 확정.

매출 계약/청구/실제 입금 별도, 미수금=확정 청구−입금 배분(환불·취소 포함). 부분 입금 및 지급, 배분 합계 상한은 트랜잭션에서 원장 잠금 후 검증. 예상/확정 손익 구분. 미입력 비용은 0 확정 금지. 교육 매출/세전 계약 강사료는 교육연도·분기 기준, 실제 입금/지급은 회계일 별도. 대시보드 교재비는 주문원장만 집계, 교육 계획비 중복 금지; 강사 지급원장과 계약료 중복 금지. 기간별 KPI, 연도별 비교, 선택 연도 분기별 비교 및 연합계, 미분류 및 미확인 건수. 목록 합계와 동일한 SQL 공통 뷰/쿼리, 1:N join fanout 방지(선집계 후 조인).

## 9. DB 물리 모델 및 규칙
별첨 SQL은 PostgreSQL 17 기준 초기 스키마 초안이다. ID UUID, business_year smallint, date, timestamptz(UTC 저장/Asia Seoul 표시), numeric(18,2) 원본 및 numeric(18,0) 확정액, 강의시간 numeric(8,2). 모든 마스터/업무 데이터 변경 actor/시간/version, 금융 데이터 삭제 금지. FK RESTRICT 기본, 유일키/인덱스/체크 제약, 변경 전후 안전한 감사 정보. 부서/담당자·기관 별칭, 과정/버전, 강사/분야, 교육/회차/배정, 교재/공급처/주문/품목/배송/반품/결제·배분, 플랫폼, 지급대상/암호화 계좌버전, 지급/실비/차수/세금, 청구/입금/배분, 업무/증빙/감사/업로드/사용자 설정. 교육과 지급/교재/기관의 실제 연결은 ID로만, 미매칭은 이관 대기. 과정 버전과 과정 ID 일치 복합 FK. 기존 과정 스냅샷 보존. 동시 수정 version 확인, 업데이트 0행이면 409. 지급·배분·엑셀 commit은 잠금+멱등키+트랜잭션. 운영 계정 DDL 금지, 마이그레이션 전용 계정 분리. 원장 합산 상한/상태전이는 서비스 및 DB 제약 추가 검증. SQL은 실제 서버 적용·실행 검증 전 리뷰 필요.

## 10. API 규격
same-origin `/api`, JSON UTF-8, 날짜 ISO, 금액은 소수 정밀도 보호를 위해 문자열 또는 정수 문자열(프론트 표시 시 임의 float 변환 금지). 목록 `?year=2026&season=SUMMER&page=1&size=20&keyword=&sort=...` 반환 `{rows,totalCount,totals,missingCounts,page,size,asOf}`. sort/fields 허용목록, MyBatis `#{}` 바인딩, `${}` 사용자 입력 금지. 오류 `{code,message,fieldErrors,requestId}` 400/401/403/404/409/413/422/429/503. 개인정보 원문 금지. 권한 거부는 조회·집계·출력 모두 동일. PATCH에 version, 중요 POST에 Idempotency-Key. 삭제는 논리삭제 또는 상태 전이.
| API | 용도 |
|---|---|
| GET /api/auth/csrf; POST /api/auth/login, /logout; GET /api/auth/me | 세션/CSRF |
| GET/POST /api/course-runs; GET/PATCH /api/course-runs/{id} | 교육 목록/등록/상세 |
| POST /api/course-runs/{id}/assignments; GET /api/calendar | 배정/일정 |
| GET /api/courses; GET/POST /api/admin/courses; PATCH /api/admin/courses/{id}; POST .../deactivate | 과정 선택/개정/중지 |
| GET/POST /api/book-orders; PATCH /api/book-orders/{id}; POST .../shipments, .../returns | 교재 |
| GET/POST /api/instructors; GET/POST /api/organizations | 마스터 |
| GET/POST /api/platform-contracts; PATCH /api/platform-contracts/{id} | 플랫폼 |
| GET/POST /api/instructor-payments; PATCH /api/instructor-payments/{id}; POST .../calculate, .../submit, .../approve, .../confirm-transfer, .../reverse | 지급 |
| GET /api/admin/courses | COURSE_MASTER:READ; course master with latest immutable revision |
| POST /api/admin/courses | COURSE_MASTER:CREATE; Idempotency-Key; new course and initial revision |
| PUT /api/admin/courses/{id}/revision | COURSE_MASTER:UPDATE; append immutable revision with optimistic lock |
| POST /api/admin/courses/{id}/deactivate | COURSE_MASTER:DEACTIVATE; hide from new selections while preserving history |
| GET/PUT /api/admin/courses/{id}/aliases | COURSE_MASTER:READ/UPDATE; unique alias maintenance with optimistic version |
| GET /api/course-runs | COURSE_RUN:READ; organization-scoped list, financial columns require COURSE_RUN:READ_FINANCE |
| GET /api/course-runs/options | COURSE_RUN:READ; scoped organizations, active courses and configured seasons |
| POST /api/course-runs | COURSE_RUN:CREATE; Idempotency-Key; snapshots the selected latest course revision |
| PUT /api/course-runs/{id} | COURSE_RUN:UPDATE; scoped field update with optimistic version; financial values excluded |
| PATCH /api/course-runs/{id}/status | COURSE_RUN:UPDATE; proposed → negotiating → confirmed → preparing → running → ended → closed; cancellation follows the declared lifecycle |
| GET/POST/PUT/DELETE /api/course-runs/{id}/sessions[/{sessionId}] | COURSE_RUN:READ/UPDATE; Seoul schedule instants, versioned changes, soft deletion, overlapping times rejected |
| GET /api/course-runs/{id}/assignments and GET /api/course-runs/{id}/assignments/options | COURSE_RUN:READ plus INSTRUCTOR:READ; instructor identity and linked sessions only |
| POST /api/course-runs/{id}/assignments | COURSE_RUN:UPDATE plus INSTRUCTOR:READ; Idempotency-Key; initial fee unit UNKNOWN |
| PUT /api/course-runs/{id}/assignments/{assignmentId}/sessions and DELETE /api/course-runs/{id}/assignments/{assignmentId} | COURSE_RUN:UPDATE plus INSTRUCTOR:READ; optimistic version and soft deletion |
| PUT /api/payees/{payeeId}/secure-info/{secureRecordId} | PAYEE_SECURE:WRITE; immutable account/holder ciphertext revision; client UUID makes retries idempotent; no RRN |
| POST /api/payees/{payeeId}/secure-info/{secureRecordId}/reveal | PAYEE_SECURE:REVEAL, current-password reauthentication, approved reason code, audit, Cache-Control: no-store |
| GET /api/admin/payees/{payeeId}/secure-access | PAYEE_SECURE_SCOPE:MANAGE; per-user/action access scope |
| PUT /api/admin/payees/{payeeId}/secure-access/{userId} | PAYEE_SECURE_SCOPE:MANAGE; replace WRITE/REVEAL grants; empty list revokes |
| POST /api/payments/{id}/allocations; POST /api/receipts/{id}/allocations | 배분 |
| GET /api/dashboard; GET /api/organizations/{id}/history | 집계/이력 |
| GET/PATCH /api/tasks/{id}; GET /api/tasks | 업무 |
| GET/PUT /api/preferences/{menu}; GET /api/{dataset}/export | 설정/CSV (DL) |
| POST /api/attachments; GET /api/attachments/{id}/download | 증빙 |
| GET/POST /api/admin/users, /api/admin/roles; GET /api/admin/audit | 관리자 |
| GET /api/admin/imports/templates/{dataset}; POST /api/admin/imports/validate; POST /api/admin/imports/{jobId}/commit; GET /api/admin/imports; GET .../{jobId}/errors | 슈퍼관리자 XLSX |

## 11. 보안 및 OpenBao
Spring Security 서버 세션; Secure HttpOnly SameSite=Lax, CSRF 토큰 발급/전송 및 로그인 후 갱신, 로그인 ID 회전, 유휴 15분, 5회 실패 시 일시 제한(계정/IP, 설정 가능), 로그아웃/계정 중지/권한 변경 시 모든 세션 무효화. 비밀번호 Argon2id 또는 BCrypt, 초기 비밀번호 강제 변경, 최소 12자 권장, 관리자 MFA 권장. 최초 슈퍼관리자는 배포 시 일회성 관리 명령으로 생성, 테스트 계정 금지. 모든 관리자/재무/민감 작업 서버 권한 검증. XSS/CSP, SQL 주입, CSV 수식, CSRF, IDOR, 업로드 공격 방어. 감사 actor/target/action/result/requestId/time, 비밀번호·원문·토큰 제외, 별도 쓰기/조회 권한. 관리자 자체 감사 삭제 금지; 외부 백업에 주기적 기록 보존.

주민등록번호는 법령상 처리 근거가 확인된 세무 업무에만 수집. 동의만으로 허용하지 않는다. 주민번호·계좌·예금주(민감 지급 정보)는 OpenBao Transit AES-256-GCM으로 서버에서 암호화 후 `vault:vN:...` 형태 암호문 저장. Transit이 nonce/tag 및 키 버전 처리; 애플리케이션이 별도 nonce를 재사용하지 않는다. 레코드/필드 식별자를 지원되는 associated_data 옵션으로 바인딩하고 해당 버전에서 검증, 필요 시 암호화 payload 내부에 식별자 포함 후 복호화 시 대조. 주민번호/계좌 키 분리. TLS, AppRole 단기 토큰/갱신, 최소 정책, root 토큰 사용 금지. 암호화/복호화 서비스 역할 분리 권장, 복호화는 권한+재인증+사유+단건+감사, 목록/API/CSV에 암호문도 반환 금지. 기본 마스킹(주민번호 전체, 계좌 마지막 4자리만 정책 승인 시). 민감정보는 브라우저 저장/로그/캐시 금지, Cache-Control:no-store. 키 순환 후 rewrap 및 이전 백업 복구 가능성 검증. OpenBao 장애 시 평문 저장 fallback 금지, 민감 작업 503. 키와 DB 백업 분리, unseal 자료/복구 키 오프라인 분산 보관.

증빙 파일: 허용 확장자/MIME/크기/실제 구조 검사, ClamAV 검사 완료 전 격리, 암호화 파일 저장(랜덤 파일별 DEK AES-256-GCM, Transit으로 DEK 래핑, 파일 UUID AAD), 비공개 경로, 권한 있는 다운로드, 로그/보존 만료/파기. 직접 URL 또는 Apache static 노출 금지. 스캔 실패 시 저장/다운로드 거부. 임시 파일은 전용 제한 디렉터리/암호화 볼륨 사용, 종료 후 삭제. 민감정보 조회/다운로드 로그 및 보유기간 법적 검토. 관리자 감사도 원문 제외.

## 12. 엑셀 업로드 및 이관
SUPER_ADMIN 전용 6종: 교육/교재/강사/플랫폼/강사료/과정. 각 목록 샘플 XLSX 버튼 및 통합 업로드, 작성안내. 상세 헤더와 필수는 별첨 excel_schema.md, 샘플 원본 제공. 업로드 시트 1행 고정 헤더, 2행부터 값, 작성안내 무시. 5MB/1000행, XLSX만, 수식·매크로·외부 링크·병합·추가열 금지. Apache POI ZipSecureFile 압축 제한, 확장자/구조 검사, ClamAV, 수식 평가 금지. 금액/일자/필수/분기/과정코드/중복/연계 검증. 원본 파일 해시/스키마 버전/검증 작업 만료, 미리보기 오류 행·필드·안전한 메시지, commit 전 재검증 및 권한 재검증. 오류 1건이면 전체 실패, 신규 등록 전용, 덮어쓰기 금지. 동일 파일/멱등키 중복 방지, 실제 업무 ID 중복 후보 검토. 지급완료 상태 업로드 금지; 실제 증빙 승인 후 전환. 주민번호/계좌/예금주/비밀번호/신분증 등 일반 XLSX 금지. 오류 파일도 민감 원문 제외. 대시보드/기관이력/업무/감사/직원은 직접 업로드 금지. 샘플의 가상 행은 운영 업로드 전 삭제/교체. 과정 먼저, 교육은 활성 과정코드 참조. 원본 이관은 일반 업로드와 분리된 승인 배치(기존 지급완료 후보 등 예외 검증 필요).

이관 순서: 원본 읽기전용 해시 → 헤더/행 분류(합계/특강/메모/병합) → 기관·강사·과정·도서 매핑 검토 → 과정 버전 → 교육 → 주문/플랫폼/지급 → 배분 및 정산 → 건수/금액 대조 → 승인. 원본 O/X/공란, 기간·세액·금액·시트/행 보존. 2024 강사료 단가 확인 전 계약 합계 제외. 분기 명시행>시트 구역>날짜 추정(검토), ZIP 차수 중복 제거/누락 확인, 원본 지급 106건 확정 금지. 미매칭 레코드는 검토 큐에서 승인. 원본 민감정보 이관은 별도 통제 하에 서버에서 암호화하여 저장, 원문 임시 파일 삭제. 원본 대조표 및 배치 단위 rollback 계획.

## 13. 개발 환경 및 프로젝트 구조
Windows/WSL Ubuntu + IntelliJ, Java 21 Project SDK/Maven Runner, Node 24 LTS, Git, PostgreSQL 17 개발 인스턴스, OpenBao 개발용 별도 인스턴스(가상 데이터만). 운영 비밀/실데이터 사용 금지. Maven wrapper 및 npm ci로 재현. Flyway migration은 전용 DB 사용자로 실행하고 runtime에서 DDL 금지. profile local/test/prod 분리. dev server Vite proxy /api → localhost:8080. 배포는 정적 dist + JAR.
```
edu-operations/
  AGENTS.md
  docs/ (본 명세, API, 이관, 운영)
  backend/ pom.xml mvnw .mvn/
    src/main/java/kr/co/eduinsoft/eduops/
      common/ security/ organization/ course/ education/ book/
      instructor/ payment/ platform/ settlement/ task/ dashboard/
      importdata/ attachment/ audit/ preference/
    src/main/resources/mapper/<module>/*.xml
    src/main/resources/db/migration/V1__baseline.sql
    src/test/
  frontend/ package.json package-lock.json vite.config.ts
    src/app/ src/components/CommonDataGrid/ src/features/<module>/
    src/api/ src/theme/ src/types/ src/routes/
  ops/ apache/ systemd/ openbao/ backup/ monitoring/
```
각 모듈 controller→application service→mapper/repository. DTO와 DB 모델 분리, @Transactional 서비스, 서버 권한 interceptor/method security. 공통 코드/기간/금액/정렬/감사 유틸 단일화. Spring Boot 4 Jakarta namespace 사용, javax.servlet 레거시 혼용 금지. 의존성 Spring Web MVC, Security, Validation, Actuator, Micrometer Prometheus, PostgreSQL JDBC, MyBatis starter 4 호환, POI ooxml, Flyway core + postgresql, 테스트. Jackson/Servlet/Tomcat 버전 Boot BOM 관리. frontend react/react-dom/typescript/vite/antd/@tanstack/react-table/echarts, API fetch 또는 Axios, 날짜 Day.js. React/AntD 호환 peer dependency 확인, lockfile 커밋. 개발·설치 명령 별첨. CI: mvnw verify, npm ci/typecheck/test/build, SQL migration 테스트(Postgres17 실환경), SCA/SBOM, 비밀 탐지 및 권한 테스트.

## 14. 개발 순서 및 완료 기준
2인 개발 + 현업 검수 가정, 초기 12주 내외 추정(기존 8주보다 지급·암호화·이관·운영 인수 범위 확대). 일정은 팀 역량과 데이터 정제 후 확정.
| 단계 | 주차 | 완료 기준 |
|---|---|---|
| 요구/데이터 | 1 | 원본 매핑/세무/권한 승인, 스키마 리뷰 |
| 기반 | 2 | 환경, migration, 로그인·권한·감사, 공통 UI |
| 마스터/교육 | 3~4 | 기관/과정/강사, 개설/버전/일정/업무 |
| 교재/플랫폼 | 5 | 분할 주문/반품/계약/갱신 |
| 지급/정산 | 6~7 | 세무 계산, 차수, 승인/배분, 정산 지연 |
| 보안/파일 | 8 | OpenBao, ClamAV, 권한·암호화·키 회전 |
| 통계/업로드 | 9 | 대시보드, 6개 샘플/검증/commit |
| 이관/QA | 10~11 | 대조표, 회귀/동시성/보안/성능 |
| 운영 인수 | 12 | 배포·복구·UAT 승인 |

## 15. 인수 테스트 (필수)
- 날짜: 한국 자정, 분기 경계, 20+1 페이지, 현재 연도 데이터 없음, 기간 미정, 2027-01-04 월~01-08 금, 윤년/말일. 지연 8/31→11/30 전날/당일, 완료/취소/공란/미정, 필터/출력 일치.
- 재사용: 62개 후보 매핑, 마스터 변경 후 과거 보존, 비활성 신규 제한, 복제 시 재무/정산 미복사, 동일 교육 여러 강사/주문.
- 목록: 전 메뉴 20행/열 선택/프리셋/설정 저장, 헤더·셀·합계 같은 기준선, 라이트 웜톤, 가로 스크롤, 인쇄/CSV, 권한 적용 전체 합계, 0과 null, 연간/분기 대조, 단가 제외.
- 회계: 5가지 지급 예시 및 실비/절사/세무 예외, 승인 분리, 지급 불일치 차단, 동시 배분 상한, 부분 입금/반품, 원본 불일치 보존, 매출·비용 중복 방지.
- 보안: 모든 직접 API 401/403, IDOR, CSRF, 세션 만료/계정 정지, 슈퍼관리자 상승 차단, 재인증/사유, 암호문 변조 실패, 키 순환/복구, OpenBao 중단 시 실패 폐쇄, DB/로그/백업 평문 점검, 악성 파일 및 압축 폭탄, CSV injection.
- 이관: 6개 샘플 헤더·필수·중복·수식·코드·오류 1건 전체 rollback, 동시 commit, 만료/권한 변경/파일 변경 재검증, 민감 열 거부, 원본 428행 및 과정 후보 대조.
- 운영: HTTPS 갱신, 외부 포트 차단, SELinux enforcing, 서비스 재시작/호스트 재부팅 후 OpenBao unseal, pgBackRest PITR 및 restic/OpenBao 복구, 경보 발송, UAT. 동시 사용자 20명 가정에서 일반 목록 p95 2초 이내 목표(실측 후 조정), 대량 출력 별도 시간/메모리 검증. RPO DB 15분, 파일/키 24시간, RTO 4시간 초기 목표(실제 복구 시험으로 확정). 운영 전 취약점 및 라이선스 검토.

## 16. 확인이 필요한 정책
세무 적용/절사/VAT 공제, 법적 주민번호 수집 근거 및 보존기간, 승인권자/금액 권한, 기관/강사 매핑 및 2024 단가, 원본 지급 실제 증빙, 분기 기간 설정, 도메인·IP·백업 서버 및 용량, 인증서 발급 방식, 관리자 MFA, 보안 패치 일정. 실제 운영 전 담당자 승인. V3.1은 구현 명세이며 실제 시스템/운영 인프라 완성 또는 보안 검증을 의미하지 않는다.

## 17. 기술 참고 문서 (2026-12-07 확인 기준)
- Spring Boot 4.0 시스템 요구사항 https://docs.spring.io/spring-boot/4.0/system-requirements.html
- MyBatis Spring Boot starter 호환표 https://mybatis.org/spring-boot-starter/mybatis-spring-boot-autoconfigure/ 및 https://github.com/mybatis/spring-boot-starter
- PostgreSQL RHEL 설치 https://www.postgresql.org/download/linux/redhat/
- Adoptium RPM https://adoptium.net/installation/linux
- OpenBao 설치/설정 https://openbao.org/docs/install/ 및 https://openbao.org/docs/configuration/
- pgBackRest RHEL https://pgbackrest.org/user-guide-rhel.html
- Ant Design https://ant.design/docs/react/getting-started/
- Prometheus Node Exporter https://prometheus.io/docs/guides/node-exporter/
- 나머지 설정은 별첨 배포 가이드 및 각 제품 공식 문서에서 실제 선정 릴리스에 맞게 검증한다.


## 18. V3.1 추가 확정사항 — Docker 배포와 GitHub
기존 V3.0 업무/DB/보안/디자인 요구사항과 직접 설치 가이드를 유지한다. Docker 방식은 추가 선택지이며 동일한 소스, Flyway migration, API 및 프론트 빌드 결과를 사용한다. 운영 환경에서 두 방식을 동시에 동일 DB에 연결하지 않는다. Docker 관련 우선 규칙은 `docker_deployment.md`, GitHub는 `github_workflow.md`, 업무 절차는 `user_manual.md`를 따른다. 기존 직접 설치 시 loopback 설정은 컨테이너 환경에서 서비스 DNS 및 내부 네트워크로 대체한다. 호스트 Apache가 공개 TLS를 담당하며 컨테이너 Apache는 SPA/프록시를 담당한다. DB, OpenBao, ClamAV 및 모니터링은 내부망만 사용한다. 백업은 독립 저장소로 수행한다. Docker Engine과 Compose는 Linux에서 운영하고 Docker Desktop은 필수 아님. 이미지 태그/다이제스트 확정, 비밀 파일, 마이그레이션 전용 계정, OpenBao 초기화/unseal, 백업 복구 검증을 배포 게이트로 한다.

GitHub private 저장소를 사용한다. 실제 업무 데이터가 포함된 UI 참조본은 local-reference에만 보관하며 Git에 올리지 않는다. 소스/문서/합성 샘플/마이그레이션/설정 템플릿만 버전 관리한다. PR 검토, 테스트, SemVer 태그와 GHCR 선택적 이미지 배포를 적용한다. 운영 자동 배포는 기본 비활성, 승인된 태그만 수동 적용. GitHub Free 사용 시 private 저장소의 보호 규칙 및 Actions/Packages 할당량은 계정 정책에 따라 확인한다.

인수 게이트 추가: 동일 소스 native/container 회귀, compose config 및 이미지 빌드, 포트 노출 검사, 재기동 후 데이터 영속성, OpenBao seal/unseal/키 복구, pgBackRest PITR/restic 복원, CI 실제 통과, 태그 롤백, Git 비밀/개인정보 점검. 사용자 매뉴얼은 구현 전 절차서이며 실제 화면 검수 후 개정한다. 현재 패키지는 개발 준비 자료이며 앱 소스가 없어 Docker 실행 및 CI 통과를 보장하지 않는다.

### Sensitive payee account API (V3.1 implementation slice)
When `EDUOPS_PAYEE_SECURE_ENABLED=true`, secure read/write endpoints require both their role permission (`PAYEE_SECURE:WRITE` or `PAYEE_SECURE:REVEAL`) and an explicit per-user, per-payee, per-action grant. `PAYEE_SECURE_SCOPE:MANAGE` controls the admin scope endpoints; no role receives it by default. Scope grants are deny-by-default, audited, and can be revoked by replacing actions with an empty list. Scope rows are locked during write/reveal so revocation waits for an in-flight operation. Reveal requires the current password and one allowlisted purpose code; it emits a safe audit event before returning plaintext. `/api/payees/**` responses receive no-store headers. Writes append immutable revisions under a per-payee transaction lock. The client-generated secureRecordId is the immutable revision ID; replay returns the original revision and callers must use a new UUID for new data. Only account number and account holder are supported. RRN remains unavailable until the lawful basis is approved. The feature switch defaults off; operators must explicitly assign both role permissions and per-payee grants before enabling it.

The Flyway migration `V4__payee_secure_access.sql` grants the runtime role only the payee ID/status read, selected encrypted revision columns, revision INSERT, and audit INSERT required for this slice. `V5__payee_secure_scope.sql` adds an empty deny-by-default access table; rollback requires disabling the feature, retaining the audit trail, and dropping this table only after confirming no grants need retention. V4 rollback requires revoking its column/table grants; revision data is retained. `V6__course_creation_idempotency.sql` adds a nullable idempotency key and scoped runtime grants for course master/revision queries, creates and deactivates. Rolling it back removes the key and the retry guarantee for existing course creates; course rows and revisions must be retained. `V7__course_run_creation.sql` adds creation idempotency, the initial current/next-year season rows using the documented calendar, and scoped runtime grants. `V8__course_session_management.sql` adds optimistic version/audit columns and soft-delete support; retain these columns on application rollback because dropping them would expose deleted sessions and remove change metadata. Overlapping sessions are currently rejected; the policy's exception-reason approval path remains to be implemented. `V9__instructor_assignment_management.sql` adds idempotent assignment creation, uniqueness per active run/instructor, audited soft-delete metadata, and least-privilege grants that exclude contact fields and compensation amounts. Retain these columns/indexes on application rollback to preserve idempotency and audit history. These migrations depend on the `edu_app` role existing before Flyway runs.
