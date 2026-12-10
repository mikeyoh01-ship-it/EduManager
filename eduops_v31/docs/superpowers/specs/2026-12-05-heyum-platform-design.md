# 세무회계 혜윰 (HEYUM TAX & ACCOUNTING) 상용 플랫폼 설계서

- **작성일**: 2026-12-05
- **기준 문서**: `docs/request/HEYUM_DEVELOPMENT.md` (V3.4 / 설계서 v1.9), `docs/request/index.html`, `docs/request/tax-guides.json`, `docs/request/image-sources.json`
- **채택 방식**: C안 — Next.js (App Router, TypeScript) + Tailwind CSS v4 + PostgreSQL 16 + Full Docker Compose (웹서버·역프록시·DB·SMTP·S3·ClamAV 일괄 구성)
- **상태**: 승인 완료 (2026-12-05)

---

## 1. 목적 및 배경 (Intent & Why)

세무회계 혜윰의 단일 HTML 프로토타입(`V3.4`)은 화면 흐름·한영 전환·8개 세목·9개 서비스·8종 사례 SVG를 갖추고 있으나, 모든 인증과 상담 데이터가 브라우저 `localStorage`에 머물러 실제 운영이 불가능하다.

본 프로젝트는 `HEYUM_DEVELOPMENT.md`의 상용 운영 요구사항(회원/비회원 이메일 인증 상담, 담당 세무사 배정·답변·후속문의, 독립된 공개/사례 검수·승인, 한영 CMS, 역할 분리 관리자 콘솔, 보안·감사·백업)을 **Next.js 풀스택 단일 애플리케이션 + PostgreSQL**로 구축하고, **`ui-ux-pro-max` 디자인·접근성 규약**을 적용해 상용 품질의 웹 플랫폼을 완성하는 것이 목표다.

---

## 2. 목표 / 비목표 / 절대 금지 (Goals / Non-Goals / Anti-Goals)

### Goals (1차 출시 필수, P0)
- **사용자 화면 (`U01~U09`)**: 홈, 9개 세무 서비스(메가메뉴·상세·상담 CTA 자동 전달), 8개 세무정보 가이드(모션 카드·상세·체크리스트·FAQ·공식 링크), 온라인상담(공개 승인 목록·회원/비회원 신청·후속 문의·첨부), 8개 분야 상담사례(전용 SVG·한영 검색·상세·관련 상담 연결), 월별 세무일정, 사무소·전문가 소개, 마이페이지, 한영 전환.
- **인증·인가**: 회원(필수 6항목, Argon2id, 이메일 6자리 OTP, 비밀번호 재설정), 비회원(이메일 OTP 비밀 상담, 접수번호+이메일 재인증 단건 조회), 서버 세션 쿠키 + CSRF, 관리자 역할 분리 + TOTP MFA.
- **관리자 콘솔 (`A01~A08`)**: 대시보드, 상담 접수·배정·답변 초안/발행·추가자료 요청·종료, 공개 상담 별도 원고 검수·승인·철회, 상담사례 익명화 전환·게시·철회, 한영 콘텐츠 CMS, 세무일정·전문가 관리, 회원 관리, 알림 Outbox·이력, 감사로그.
- **검증**: `HEYUM_DEVELOPMENT.md`의 `T01~T08`, `TC09~TC21` 및 §24 보완 테스트 항목 전부 자동화 또는 재현 가능한 검증 통과.

### Non-Goals (명시적 제외 / 2차 이후)
- AI 세무사 (`index.html` 내 잔존 `chatPage`/`sendChat` 코드 이식 제외)
- 실제 세액 자동 계산 엔진 (준비자료 안내 + 상담 연결만 제공)
- 결제, 세무신고 대행 자동화, 홈택스 직접 API 연계
- P1 확장 기능: SMS/카카오 알림 채널 확장, 고객별 맞춤 일정 구독, 고급 통계 대시보드·CSV 내보내기

### Anti-Goals (기술적으로 동작해도 실패로 간주)
- 헤더·푸터·인증 화면에 브랜드 로고 이미지 또는 파비콘(`favicon.ico`, `<link rel="icon">`) 노출
- `localStorage`에 회원·상담·권한 상태 저장 또는 V3.4 가상 상담 데이터의 운영 DB 이관
- 미승인 공개 요청 글, 답변 초안, 상담 원문(`consult_message`), 내부 `consult_id`가 공개 API/HTML에 노출
- 타인 상담/첨부 열람(IDOR) 또는 배정 해제된 세무사의 잔존 열람 권한
- 좁은 화면에서 글로벌 헤더 줄바꿈 발생 또는 메가메뉴가 스크롤 컨테이너에 잘림

---

## 3. 제약사항 및 미확정 정책 처리

### 환경 제약
- 로컬 실행 환경: Windows, Node.js `v24.22.1`, Docker(PostgreSQL 16 구동), Git.
- Python 미설치 환경이므로 `ui-ux-pro-max` 규칙은 설치된 로컬 참조 데이터(`references/quick-reference.md`, `data/stacks/nextjs.csv`, `data/stacks/html-tailwind.csv`)를 기준으로 직접 적용.

### 미확정 운영 정책 (코드 하드코딩 금지, 설정/DB 분리)
| 항목 | 현재 초안/제안값 | 설계상 분리 방식 |
|---|---|---|
| 비회원 상담 보유기간 | 종료 후 90일 | `GUEST_RETENTION_DAYS` 환경변수 + `guest_contact.purge_at` + 파기 배치 스크립트 |
| 이용약관·개인정보 동의 문구 | 명세 §14~15 초안 | `policy_version` 테이블(`kind`, `locale`, `version`, `status`)로 버전 관리 |
| 세무 가이드·사례·전문가 정보 | `tax-guides.json` / V3.4 초안 | `content` + `content_revision` + `content_release` CMS 관리, 예시 배지 표시 |
| 이메일·파일 저장·악성코드 스캔 | Docker 풀 스택 연동 (Mailpit·MinIO·ClamAV) | 운영 표준 프로토콜(SMTP/S3/`clamd`) 어댑터 구현 — 운영 전환 시 환경변수만 교체 |
| Pexels 서비스 사진 | 개발 단계 `images.pexels.com` 임시 허용 | `next.config.ts` `remotePatterns` + CSP `img-src` 임시 허용, 상용 전 `public/images/` 자체 호스팅 전환 |

---

## 4. 검토한 구축 방식 (Approaches & ADR-001)

| 방식 | 구성 | 장점 | 트레이드오프 |
|---|---|---|---|
| **A안** | Spring Boot 3(Java 21) + MyBatis + PostgreSQL + Thymeleaf SSR | 명세 §20 권장 스택 100% 일치, 단일 앱 | 관리자 콘솔·복합 폼 인터랙션 구현 시 JS 관리 비용 증가 |
| **B안** | Spring Boot 3 API + React(Vite) + Tailwind | 백엔드 명세 일치 + 프론트 UX 극대화 | 앱 2개 빌드·CORS·쿠키/CSRF·SEO 이중 관리 |
| **C안 (채택)** | **Next.js App Router(TS) + Tailwind CSS v4 + PostgreSQL(Docker)** | 단일 TS 코드베이스로 SSR SEO·API·인증·`ui-ux-pro-max` UI 생산성 최상 | 명세 권장 스택(Spring/MyBatis)과 다름 → ADR-001로 등가 매핑 문서화 |

**선택 근거 (사용자 확정 C안)**: Node 24 + Docker 환경에서 프론트엔드(`ui-ux-pro-max`)와 백엔드(API·DB·세션·보안)를 TypeScript 단일 프로젝트로 일관되게 구축·검증할 수 있음. 명세의 Spring Security/MyBatis/Flyway 책임은 각각 Next.js 서버 세션·RBAC/Zod/Drizzle SQL 마이그레이션으로 1:1 등가 구현한다.

---

## 5. 아키텍처 설계 (Next.js App Router + PostgreSQL)

### 5.1 Docker Compose 풀 스택 구성 (사용자 확정)

별도 운영 서버 없이 `docker compose up -d --build` 단일 명령으로 웹·역프록시·DB·메일·비공개 저장소·악성코드 스캔·알림 워커 전체를 기동하고 브라우저에서 즉시 검증한다.

| 서비스 | 이미지 / 빌드 | 역할 | 포트 (로컬 확인) |
|---|---|---|---|
| `nginx` | `nginx:1.27-alpine` | 역방향 프록시, 요청 크기 제한, 보안 헤더, HTTPS 전환 대비 | `80` (또는 `8080`) → `web:3000` |
| `web` | `Dockerfile` (Node 24 multi-stage, Next.js `standalone`) | Next.js App Router 웹/API 서버 | 내부 `3000` |
| `worker` | 동일 이미지 (`node dist/worker.js`) | `notification_outbox` 폴링 발송 + 비회원 만료 파기 스케줄 | 내부 전용 |
| `db` | `postgres:16-alpine` | PostgreSQL 16 (볼륨 영속화, healthcheck, 백업·복구 스크립트) | 내부 `5432` (로컬 개발 시 `127.0.0.1:5432`) |
| `mailpit` | `axllent/mailpit` | SMTP 수신 + 웹 인박스 UI (OTP·알림 메일 실시간 확인, 운영 시 외부 SMTP로 env 전환) | SMTP `1025`, UI `8025` |
| `minio` | `minio/minio` | S3 호환 비공개 첨부파일 저장소 (공개 정적 경로와 완전 분리, 운영 시 AWS S3/호환 스토리지로 env 전환) | API `9000`, 콘솔 `9001` |
| `clamav` | `clamav/clamav-debian` (또는 `clamav/clamav`) | `clamd` TCP 악성코드 실시간 스캔 (`T06` EICAR 검증) | 내부 `3310` |

### 5.2 디렉터리 구조

```text
heyum/
├── AGENTS.md
├── Dockerfile                          # Node 24 multi-stage standalone 빌드
├── docker-compose.yml                  # nginx + web + worker + db + mailpit + minio + clamav
├── docker/
│   ├── nginx/default.conf              # 역방향 프록시 설정
│   └── scripts/                        # DB 백업·복구 리허설 스크립트(T08)
├── next.config.ts                      # output: 'standalone', CSP(개발 시 images.pexels.com 허용), images
├── drizzle.config.ts                   # SQL 마이그레이션 설정
├── drizzle/                            # 버전 관리된 SQL 마이그레이션 파일
├── docs/
│   ├── request/                        # 원본 보존 (수정 금지)
│   └── superpowers/specs/              # 설계서 및 ADR
├── public/
│   └── images/                         # 자체 호스팅 승인 이미지 (파비콘/로고 없음)
├── messages/
│   ├── ko.json                         # 한글 UI 사전
│   └── en.json                         # 영문 UI 사전
├── src/
│   ├── proxy.ts                        # 경량 보안 헤더·locale 쿠키·/admin 접근 가드
│   ├── app/
│   │   ├── layout.tsx                  # 루트 레이아웃(텍스트형 헤더/푸터, Skip-link, 파비콘 없음)
│   │   ├── globals.css                 # Tailwind v4 @theme 시맨틱 토큰
│   │   ├── (public)/
│   │   │   ├── page.tsx                # U01 홈
│   │   │   ├── services/page.tsx       # U02 세무 서비스 목록
│   │   │   ├── services/[code]/page.tsx# U02 세무 서비스 상세
│   │   │   ├── guides/page.tsx         # U03 세무정보 목록 (8개 모션 카드)
│   │   │   ├── guides/[code]/page.tsx  # U03 세무정보 상세
│   │   │   ├── consultations/page.tsx  # U04 공개 상담 목록
│   │   │   ├── consultations/[publicNo]/page.tsx # U04 공개 승인 상담 상세
│   │   │   ├── consultations/apply/page.tsx      # U04 상담 신청 (회원/선택 게이트)
│   │   │   ├── cases/page.tsx          # U05 상담사례 목록 (8개 분야)
│   │   │   ├── cases/[id]/page.tsx     # U05 상담사례 상세
│   │   │   ├── schedules/page.tsx      # U06 세무일정
│   │   │   ├── about/page.tsx          # U07 전문가·사무소 소개
│   │   │   └── policies/[kind]/page.tsx# U09 약관·개인정보 동의
│   │   ├── (auth)/
│   │   │   ├── login/page.tsx          # 로그인 + 이메일 OTP
│   │   │   ├── register/page.tsx       # 회원가입 (필수 6항목 + 동의 + OTP)
│   │   │   ├── password-reset/page.tsx # 비밀번호 재설정
│   │   │   ├── guest/apply/page.tsx    # 비회원 이메일 인증 + 비밀 상담 신청
│   │   │   └── guest/lookup/page.tsx   # 비회원 접수번호+이메일 OTP 조회
│   │   ├── me/
│   │   │   ├── page.tsx                # U08 마이페이지 (내 상담·상태·계정·탈퇴)
│   │   │   └── consultations/[id]/page.tsx # 본인 상담 상세·후속문의·첨부
│   │   ├── admin/
│   │   │   ├── layout.tsx              # 관리자 App Shell (고밀도, MFA 검증 필수)
│   │   │   ├── login/page.tsx          # 관리자 로그인 + TOTP MFA
│   │   │   ├── page.tsx                # A01 대시보드
│   │   │   ├── consultations/page.tsx  # A02 상담 업무 큐
│   │   │   ├── consultations/[id]/page.tsx # A02 배정·답변 초안/발행·자료요청·종료
│   │   │   ├── publications/page.tsx   # A03 공개 검수·승인·철회
│   │   │   ├── cases/page.tsx          # A04 상담사례 관리·전환·검수
│   │   │   ├── contents/page.tsx       # A05 CMS (서비스·가이드·FAQ·일정·소개)
│   │   │   ├── members/page.tsx        # A06 회원 관리
│   │   │   ├── notifications/page.tsx  # A07 알림 Outbox·이력·재시도
│   │   │   └── audit/page.tsx          # A08 시스템·권한·감사로그
│   │   └── api/v1/**                   # REST API Route Handlers
│   ├── server/
│   │   ├── config/env.ts               # Zod 기반 기동 시 환경변수 검증
│   │   ├── db/                         # pg Pool, Drizzle 스키마, 트랜잭션 헬퍼
│   │   ├── security/                   # Argon2id, AES-256-GCM, HMAC, 세션, CSRF, TOTP MFA, RateLimit
│   │   ├── auth/                       # 회원 가입/로그인/OTP/재설정/역할·객체 인가
│   │   ├── guest/                      # 비회원 OTP·단일 상담 세션 바인딩
│   │   ├── consultation/               # 상담·메시지·배정·상태 전이 머신·낙관적 잠금
│   │   ├── publication/                # 공개 검수 원고·승인·철회·캐시 무효화
│   │   ├── cases/                      # 8개 분야 사례·익명화 전환·승인·철회
│   │   ├── content/                    # CMS 버전·언어별 릴리스 포인터
│   │   ├── schedule/                   # 월별 세무일정
│   │   ├── file/                       # 파일 검사(확장자/MIME/매직바이트)·스캔·비공개 저장소
│   │   ├── notification/               # Outbox 등록·워커·MailProvider 어댑터
│   │   └── audit/                      # 감사로그 기록 (민감정보 자동 필터링)
│   ├── components/
│   │   ├── layout/                     # SingleRowHeader, MegaMenu, Footer, SkipLink
│   │   ├── svg/                        # 8종 세목 아이콘·모션 카드·8종 사례 일러스트
│   │   ├── forms/                      # FormField, ErrorSummary, PasswordInput, OtpInput
│   │   └── ui/                         # Button, Card, Badge, Table, Modal, EmptyState
│   └── i18n/                           # locale 해석, 번역 헬퍼, 안전한 내부 returnTo 검증
└── tests/
    ├── unit/                           # 비밀번호 정책, 상태 전이, 암호화, 검증기
    ├── integration/                    # DB 제약, IDOR, 동시성, 인증/OTP, 공개 격리
    └── e2e/                            # Playwright 한 줄 헤더, 한영 전환, 키보드, 전체 흐름
```

---

## 6. 데이터베이스 설계 (PostgreSQL 16)

`HEYUM_DEVELOPMENT.md` §06, §07, §13, §18의 논리 모델을 100% 반영한 물리 스키마. 모든 PK는 `BIGINT GENERATED BY DEFAULT AS IDENTITY`, 시각은 `TIMESTAMPTZ`, 공통 감사 컬럼(`created_at`, `updated_at`) 부여.

### 6.1 테이블 그룹 (총 27개)
1. **계정·인증·권한 (9)**
   - `member`: `member_id PK`, `email_norm`(탈퇴 시 NULL, 부분 유니크 인덱스 `WHERE status <> 'WITHDRAWN'`), `name`(탈퇴 시 가명화), `login_id`(소문자 정규화 부분 유니크 인덱스 `WHERE status <> 'WITHDRAWN'`), `birth_date DATE nullable`(탈퇴 시 NULL), `mobile_cipher TEXT nullable`(탈퇴 시 NULL), `password_hash TEXT NOT NULL`, `email_verified_at`, `status` (`ACTIVE`/`SUSPENDED`/`WITHDRAWN`), `locale` (`ko`/`en`), `withdrawn_at`
   - `staff`: `staff_id PK`, `member_id FK UQ`, `active`, `mfa_secret_cipher TEXT`, `mfa_enabled_at`
   - `staff_recovery_code`: `code_id PK`, `staff_id FK`, `code_hash UQ`, `used_at` (관리자 TOTP 1회용 복구 코드 8개)
   - `role`: `role_id PK`, `code UQ` (`INTAKE_MANAGER`, `TAX_ACCOUNTANT`, `REVIEWER`, `CONTENT_EDITOR`, `OPS_ADMIN`, `SYSTEM_ADMIN`)
   - `member_role`: `(member_id, role_id) PK/FK`
   - `guest_contact`: `guest_id PK`, `email_cipher TEXT nullable`(만료 파기 시 NULL), `email_lookup_hmac TEXT nullable`(만료 파기 시 NULL), `verified_at`, `purge_at`, `purged_at`
   - `auth_challenge`: `challenge_id PK`, `purpose` (`REGISTER`/`LOGIN`/`GUEST_APPLY`/`GUEST_LOOKUP`/`EMAIL_CHANGE`/`REAUTH`), `subject_ref`, `scope_consult_id FK nullable`, `code_hmac`, `expires_at`, `attempts`, `max_attempts`, `used_at`, `ip_hash`
   - `auth_token`: `token_id PK`, `member_id FK`, `token_hash UQ`, `purpose` (`PASSWORD_RESET`), `expires_at`, `used_at`
   - `user_session`: `session_id PK`, `token_hash UQ`, `subject_type` (`MEMBER`/`GUEST`), `member_id FK nullable`, `guest_id FK nullable`, `scope_consult_id FK nullable`, `auth_stage` (`ACTIVE`/`PENDING_MFA_SETUP`/`PENDING_MFA_VERIFY`), `mfa_verified_at`, `csrf_secret`, `expires_at`, `revoked_at`
2. **분류·상담·동의 (9)**
   - `tax_category`: `category_id PK`, `code UQ` (8개 세목 코드), `sort_order`
   - `service`: `service_id PK`, `code UQ` (9개 서비스 코드), `category_id FK`, `group_code` (`CORE`/`INDUSTRY`/`OTHER`), `sort_order`, `active`
   - `consultation`: `consult_id PK`, `public_no UQ` (추측 불가 랜덤 코드, 예: `HY-2026-XXXXXXXX`), `member_id FK nullable`, `guest_id FK nullable`, `category_id FK`, `service_id FK nullable`, `applicant_type` (`INDIVIDUAL`/`SOLE_PROPRIETOR`/`CORPORATION`/`OTHER`), `subject VARCHAR(120)`, `status` (`RECEIVED`/`ACCEPTED`/`IN_REVIEW`/`NEED_INFO`/`ANSWERED`/`CLOSED`/`CANCELLED`), `visibility_request` (`PRIVATE`/`PUBLIC`), `version INTEGER NOT NULL DEFAULT 1`, `idempotency_key UQ nullable`, `closed_at`
   - `consult_message`: `message_id PK`, `consult_id FK`, `author_id FK nullable`, `guest_id FK nullable`, `body TEXT`(최대 5000자), `type` (`QUESTION`/`FOLLOW_UP`/`ANSWER_DRAFT`/`ANSWER_PUBLISHED`/`INFO_REQUEST`/`SYSTEM`), `published_at`
   - `consult_assignment`: `assignment_id PK`, `consult_id FK`, `staff_id FK`, `assigned_by FK`, `assigned_at`, `ended_at`
   - `consult_status_history`: `history_id PK`, `consult_id FK`, `actor_id FK nullable`, `guest_id FK nullable`, `from_status`, `to_status`, `reason`, `created_at`
   - `consult_publication`: `pub_id PK`, `consult_id FK UQ`, `content_id FK UQ`, `status` (`PRIVATE`/`REQUESTED`/`REVIEWING`/`PUBLISHED`/`REJECTED`/`WITHDRAWN`), `approved_revision_id FK nullable`, `approved_by FK nullable`, `approved_at`, `version`
   - `policy_version`: `policy_id PK`, `kind` (`TERMS`/`MEMBER_PRIVACY`/`GUEST_PRIVACY`/`CASE_CONSENT`), `locale`, `version`, `body`, `effective_at`, `status` (`DRAFT`/`ACTIVE`/`RETIRED`), `UQ(kind, locale, version)`
   - `consent_record`: `consent_id PK`, `member_id FK nullable`, `guest_id FK nullable`, `consult_id FK nullable`, `policy_id FK`, `purpose`, `granted BOOLEAN`, `recorded_at` (이력 추가 전용, 수정 금지)
3. **콘텐츠·사례·일정·파일·운영 (9)**
   - `content`: `content_id PK`, `kind` (`GUIDE`/`SERVICE`/`CASE`/`FAQ`/`ABOUT`/`PUBLIC_CONSULT`), `code UQ`, `status` (`DRAFT`/`REVIEWING`/`PUBLISHED`/`WITHDRAWN`), `owner_id FK`, `version`
   - `content_revision`: `revision_id PK`, `content_id FK`, `locale`, `rev_no`, `title`, `body_json JSONB`, `source_url`, `effective_date`, `created_by FK`, `reviewed_by FK nullable`, `reviewed_at`
   - `content_release`: `(content_id, locale) PK`, `revision_id FK`, `published_by FK`, `published_at` (동일 `content_id`+`locale` 복합 FK 정합성 보장)
   - `case_study`: `case_id PK`, `consult_id FK nullable`, `content_id FK UQ`, `consent_id FK nullable`, `category_id FK`, `illustration_key VARCHAR(100)`, `image_file_id FK nullable`, `display_order INT DEFAULT 0`, `featured_yn BOOLEAN DEFAULT false`, `source_type` (`EXAMPLE`/`CONSULTATION`)
   - `tax_schedule`: `schedule_id PK`, `category_id FK`, `due_date DATE`, `start_date DATE nullable`, `content_id FK UQ`, `source_url`
   - `file_asset`: `file_id PK`, `visibility` (`PRIVATE`/`PUBLIC`), `object_key UQ`, `original_name`, `mime`, `bytes BIGINT`, `sha256 CHAR(64)`, `scan_status` (`PENDING`/`CLEAN`/`INFECTED`/`FAILED`), `uploaded_by_member_id FK nullable`, `uploaded_by_guest_id FK nullable`
   - `message_file`: `(message_id, file_id) PK/FK`
   - `notification_outbox`: `event_id PK`, `member_id FK nullable`, `guest_id FK nullable`, `event_type`, `payload_json JSONB`(민감 원문 미포함), `status` (`PENDING`/`SENT`/`FAILED`/`DEAD`), `attempts`, `next_retry_at`, `dedupe_key UQ`, `last_error`
   - `audit_log`: `audit_id PK`, `actor_type`, `actor_id`, `action`, `target_type`, `target_id`, `result` (`SUCCESS`/`DENY`/`ERROR`), `request_id`, `ip_hash`, `metadata_json JSONB`, `created_at`

### 6.2 핵심 DB 제약 및 인덱스
- `consultation`: `CHECK ((member_id IS NOT NULL) <> (guest_id IS NOT NULL))` (회원/비회원 XOR)
- `consent_record`: `CHECK ((member_id IS NOT NULL) <> (guest_id IS NOT NULL))`
- `consult_assignment`: `CREATE UNIQUE INDEX uq_active_assignment ON consult_assignment (consult_id) WHERE ended_at IS NULL`
- `content_revision`: `UNIQUE (content_id, locale, rev_no)` 및 `UNIQUE (revision_id, content_id, locale)` → `content_release`가 `(revision_id, content_id, locale)` 복합 FK 참조
- `case_study`: `CHECK (source_type = 'EXAMPLE' OR (consult_id IS NOT NULL AND consent_id IS NOT NULL))`
- 주요 인덱스: `consultation(member_id, created_at DESC)`, `consultation(guest_id, created_at DESC)`, `consultation(status, created_at DESC)`, `consultation(category_id, created_at DESC)`, `consult_message(consult_id, created_at ASC)`, `audit_log(created_at DESC)`.

---

## 7. API 및 보안 설계 (`/api/v1`)

### 7.1 공통 규약
- JSON 요청/응답, 날짜 ISO 8601(UTC), 페이징 상한(`size <= 50`).
- 표준 오류 형식: `{ "code": "VALIDATION_FAILED", "message": "...", "requestId": "uuid", "fieldErrors": [...] }`.
- 상태 변경 요청(`POST`/`PATCH`/`DELETE`): CSRF 토큰(`X-CSRF-Token` + 세션 `csrf_secret` 검증) + `Origin`/`Host` 검증.
- 상담 등록·메시지 등록: `Idempotency-Key` 헤더 기반 중복 방지.
- 상담 상태/공개/콘텐츠 수정: `version` 필드 기반 낙관적 잠금(불일치 시 `409 CONFLICT`).

### 7.2 주요 엔드포인트
- **인증 (명세 §11·§16 기준)**:
  - `POST /auth/challenge`, `/auth/verify`, `/auth/register`, `/auth/login` (**이메일 + 비밀번호 검증 → 매 로그인 이메일 6자리 OTP 확인 후 세션 발급**; `login_id`는 계정 식별자), `/auth/logout`
  - `POST /auth/password-reset/request`, `/auth/password-reset/confirm`
  - **관리자 인증 (`/api/v1/admin/auth/**`)**: `POST /admin/auth/login`(이메일+비밀번호 → `PENDING_MFA_SETUP` 또는 `PENDING_MFA_VERIFY` 세션), `POST /admin/auth/mfa/setup`(최초 TOTP 시크릿/QR·복구코드 8개 발급 및 1차 코드 검증), `POST /admin/auth/mfa/verify`(TOTP 또는 복구코드 검증 → `ACTIVE` + `mfa_verified_at`), `POST /admin/staff/[id]/mfa-reset`(`SYSTEM_ADMIN` 전용, 감사로그 필수)
- **비회원**: `POST /guest/challenge`, `/guest/verify`, `/guest/consultations`, `GET /guest/consultations/[publicNo]`, `POST /guest/consultations/[publicNo]/messages`, `POST /guest/consultations/[publicNo]/cancel`, `POST /guest/consultations/[publicNo]/close`
- **회원·상담**: `GET /me`, `PATCH /me`(비밀번호 재인증 후 이름·생년월일·휴대전화 수정 및 변경 이력; 비밀번호 변경 시 타 세션 무효화), `POST /me/email-change/request`·`/confirm`(기존 비밀번호 재인증 + 새 이메일 OTP 검증), `POST /me/withdrawal`, `POST /consultations`, `GET /me/consultations`, `GET /me/consultations/[id]`, `POST /me/consultations/[id]/messages`, `POST /me/consultations/[id]/cancel`, `POST /me/consultations/[id]/close`, `POST /me/consultations/[id]/consents/withdraw`(본인 공개·사례 동의 즉시 철회 → 공개/사례 즉시 비공개 + 캐시 무효화)
- **파일**: `POST /files` (확장자·MIME·매직바이트·크기 검사 → 비공개 저장소 저장 → 스캔 실행), `GET /files/[id]` (소유자·활성 배정 세무사·허용 권한자 + `scan_status = 'CLEAN'` 검증 후 스트리밍, 감사로그 기록)
- **공개 조회**: `GET /services`, `/services/[code]`, `/guides`, `/guides/[code]`, `/cases`, `/cases/[id]`, `/schedules`, `/schedules/[id]`, `/public-consultations`, `/public-consultations/[publicNo]`, `/policies/[kind]` (승인된 `content_release`만 조회, 원문·내부 출처 ID 제외)
- **관리자 (`/api/v1/admin/**`, MFA+RBAC 필수)**:
  - `GET /admin/dashboard`, `GET /admin/consultations`, `GET /admin/consultations/[id]` (역할별 DTO 프로젝션 적용)
  - `POST /admin/consultations/[id]/assign`, `/status`, `/answers`(초안/발행), `/request-info`
  - `POST /admin/publications/[id]/draft`, `/review`, `/approve`, `/withdraw`
  - `POST /admin/cases`, `PATCH /admin/cases/[id]`, `POST /admin/cases/[id]/review`, `/publish`, `/withdraw`
  - `POST /admin/contents`, `PATCH /admin/contents/[id]`, `POST /admin/contents/[id]/publish`, `POST /admin/policies`(약관 버전 등록·활성화)
  - `GET /admin/members`, `PATCH /admin/members/[id]/status`, `GET /admin/notifications`, `POST /admin/notifications/[id]/retry`, `GET /admin/audit-logs`

### 7.3 상담 상태 전이·권한 및 파기 규칙
- **상태 전이 (서버 상태 머신)**:
  - `RECEIVED` → `ACCEPTED` | `CANCELLED` (본인 또는 접수/운영 관리자 취소 가능)
  - `ACCEPTED` → `IN_REVIEW` | `CANCELLED` (본인 또는 접수/운영 관리자 취소 가능)
  - `IN_REVIEW` → `NEED_INFO` | `ANSWERED` (배정 세무사)
  - `NEED_INFO` → `IN_REVIEW` (본인 자료/추가메시지 제출 시 자동 전이)
  - `ANSWERED` → `IN_REVIEW` (본인 후속 문의 시) | `CLOSED` (본인 또는 배정 세무사/운영 관리자)
  - `CLOSED` → 후속 문의 차단(운영 재개 정책 확정 전 전이 불가). 비회원 상담 `ANSWERED` 후 `GUEST_AUTO_CLOSE_DAYS`(기본 30일) 경과 시 자동 `CLOSED` → `guest_contact.purge_at = closed_at + GUEST_RETENTION_DAYS`(기본 90일) 설정.
  - 공개 상태(`PRIVATE/REQUESTED/REVIEWING/PUBLISHED/REJECTED/WITHDRAWN`)와 사례 상태(`DRAFT/REVIEWING/PUBLISHED/WITHDRAWN`)는 상담 진행 상태와 독립.
- **관리자 RBAC 매트릭스 (원문 격리 원칙)**:
  - `INTAKE_MANAGER`: 배정용 최소 메타데이터만 조회(세목·서비스·제목·신청자유형·상태). `consult_message.body` 및 비공개 첨부 열람 금지.
  - `TAX_ACCOUNTANT`: **활성 배정된 상담**의 원문·첨부 열람, 답변 초안/발행, 공개용/사례용 익명화 초안 작성. 배정 해제 시 즉시 권한 회수.
  - `REVIEWER`: 공개 검수(`A03`)·사례 승인(`A04`)·콘텐츠 승인(`A05`). 검수 대상 상담의 익명화 초안 및 대조 필요 범위만 열람(무관 상담 원문 접근 금지).
  - `CONTENT_EDITOR`: 서비스·가이드·일정·예시 사례(`EXAMPLE`) 편집만 가능. 상담 원문·첨부 접근 전면 금지.
  - `OPS_ADMIN`: 대시보드·회원 상태·알림 재시도·운영 현황 조회. 상담 원문·첨부 접근 금지.
  - `SYSTEM_ADMIN`: 계정·역할·MFA 초기화·감사로그·백업 현황 관리. 상담 원문·첨부 접근 금지.
  - **4-eyes(작성자·승인자 분리)**: 공개/사례/콘텐츠 승인 시 `approved_by !== created_by` 기본 강제(`403`, 소규모 사무소 테스트·운영용 `ALLOW_SELF_APPROVAL=false` 기본값 토글 + 감사로그 기록). 이해충돌 역할(`SYSTEM_ADMIN` + `TAX_ACCOUNTANT`) 동시 부여 서버 차단.
- **탈퇴·동의 철회·비회원 만료 파기 (`T04`, `TC13`, `TC15`)**:
  - `CASE_CONSENT`(선택): 상담 신청 시 선택 수집(미체크 시 서비스 차단 금지) + `/me`에서 사후 부여/철회 가능.
  - 본인 동의 철회 시 연결된 `consult_publication`·`case_study` 즉시 `WITHDRAWN` 전환 + 캐시 태그 무효화.
  - 회원 탈퇴(`POST /me/withdrawal`): 진행 중 상담(`RECEIVED`~`NEED_INFO`) 존재 시 탈퇴 전 취소/종료 안내 또는 명시적 확인 하에 자동 취소 후 탈퇴 처리. 탈퇴 시 세션 즉시 폐기, `member` 개인정보(`email_norm`, `login_id`, `birth_date`, `mobile_cipher`) NULL·이름 가명화(동일 이메일/아이디 재가입 허용), 비공개 `consult_message` 본문·첨부 파기, 연결된 `consult_publication` 즉시 `WITHDRAWN` 전환(이미 익명화 완료된 `case_study`는 별도 철회 요청 없으면 비식별 유지, `consult_id` 연결 해제).
  - 비회원 `purge_at` 도래 파기 배치: `guest_contact`의 `email_cipher`/`email_lookup_hmac` NULL + `purged_at` 기록, 관련 `consult_message.body` 및 비공개 `file_asset` 물리 삭제(비식별 통계/감사로그만 유지).

---

## 8. UI/UX 디자인 시스템 (`ui-ux-pro-max` + V3.4 정체성)

### 8.1 시맨틱 디자인 토큰 (Tailwind v4 `@theme`)
- **브랜드 팔레트 유지 + 명암비 보정**:
  - `--color-brand-navy: #18354a` (주 텍스트/헤딩, 흰 배경 대비 ~12.4:1)
  - `--color-brand-teal: #23677c` (주 CTA/링크/활성 표시, 흰 배경 대비 ~6.3:1)
  - `--color-brand-teal-hover: #1b5263`
  - `--color-brand-mint: #dcece7` / `--color-surface-soft: #eaf2ef` (히어로·강조 배경)
  - `--color-surface-page: #ffffff` / `--color-surface-subtle: #f6f8f8`
  - `--color-border-subtle: #dce5e8` / `--color-border-strong: #b9ccd1`
  - `--color-text-muted: #52636d` (기존 `#61717b` 대비 명암비 ≥ 6.0:1로 WCAG AA 강화)
  - `--color-focus-ring: #c88d2c` (키보드 포커스 링 3px, 높은 시인성)
  - `--color-status-pending-bg: #f5eee1` / `--color-status-pending-text: #7a5218`
  - `--color-status-danger: #a12828` / `--color-status-success: #1f6b52`
- **타이포그래피**: `Pretendard` (로컬 폰트 또는 `next/font/local` + 시스템 폴백), 본문 `16px`(`1rem`), `leading-relaxed`(1.65), `text-balance` 헤딩, `tabular-nums` 통계/날짜/번호.

### 8.2 화면별 핵심 UX 패턴
1. **공통 헤더 (`U01`)**: 최대 폭 `1680px`, `flex-nowrap`, 좌측 텍스트형 2줄 상호명(`세무회계 혜윰` / `HEYUM TAX & ACCOUNTING`), 중앙 8개 메뉴(좁은 화면 가로 스크롤), 우측 계정·한영 전환·상담 신청 버튼. 메가메뉴는 헤더 하단 전체 폭 오버레이로 렌더링해 스크롤 컨테이너 클리핑 원천 방지, `aria-expanded`·`Escape`·외부 클릭 닫기 지원.
2. **홈·서비스·세무정보·상담사례 (`U01~U03`, `U05`)**:
   - V3.4의 8종 세목 아이콘, 포인터 반응형 3D 틸트 모션 카드(`prefers-reduced-motion` 시 정적 폴백), 8종 상담사례 일러스트 SVG를 React SVG 컴포넌트로 정제 이식(명시적 `width`/`height`, `aria-hidden="true"`).
   - 서비스/세목/사례 상세의 CTA 클릭 시 `?category=<code>&service=<code>` 쿼리를 인증 전후까지 안전하게 보존(`returnTo` 내부 경로 화이트리스트 검증).
3. **인증·상담 신청 폼 (`U04`, `U09`)**:
   - 모든 입력 visible `<label>`, 최소 높이 `44px`, 비밀번호 보기 토글 + 붙여넣기/비밀번호 관리자 허용, `blur` 시 인라인 검증 + 실패 시 상단 포커스 에러 요약 + 입력값 보존.
   - 제출 시 `Idempotency-Key` 생성 + 버튼 `disabled`/`aria-busy` 처리(사전 비활성화 금지).
   - 비회원 신청 화면은 공개 설정·사례 동의 옵션을 숨기고 서버에서도 강제 `PRIVATE` 검증.
4. **관리자 콘솔 (`/admin/**`, `A01~A08`)**:
   - 공개 사이트와 분리된 고밀도 App Shell(좌측 고정 사이드바 + 상단 역할/MFA 상태 바 + 작업 큐 테이블).
   - 작성자·승인자 분리 표시(공개 승인·사례 게시 시 자기 작성 원고 경고/정책 제한).

### 8.3 한영 전환 (`ko`/`en`) 및 미번역 정책
- 쿠키(`heyum_locale`) + 로그인 회원의 `member.locale` 동기화.
- UI 라벨은 `messages/ko.json`·`messages/en.json`에서 로드.
- CMS 콘텐츠(`service`, `guide`, `case`, `schedule`, `public_consultation`)는 요청 `locale`의 `content_release` 조회. **영문 승인본이 아직 없는 항목은 자동 기계번역하지 않고, "영문 검수 준비 중 — 한국어 원문 표시" 안내 배너와 함께 한국어 승인본 폴백**(공개 검수 정책 충족).
- 상담 원문·답변은 작성 언어 원문 유지.

---

## 9. 단계별 구축 로드맵 (명세 §23 기준 7단계)

| 단계 | 핵심 구현 내용 | 종료 검증 기준 |
|---|---|---|
| **1. 기반** | Next.js + TS + Tailwind v4 + Docker PostgreSQL + Drizzle 전체 26테이블 SQL 마이그레이션 + 시드(8세목·9서비스·약관초안·기본역할·초기 가이드/사례 초안) + 공통 오류/로깅/환경검증 + Vitest/Playwright 설정 | 로컬 앱·DB 기동, 마이그레이션 신규/재실행, 헬스체크·기본 테스트 통과 |
| **2. 인증·보안** | 회원가입(6항목·만14세·비밀번호 정책·Argon2id)·이메일 OTP·로그인·비밀번호 재설정·서버 세션·CSRF·속도제한·관리자 TOTP MFA·RBAC | `TC09`, `TC10`, 평문 미저장, 계정 존재 미노출, MFA 차단 테스트 통과 |
| **3. 비회원·상담·파일** | 비회원 OTP 신청/단건조회, 회원 상담 신청/목록/상세/후속문의, 비공개 파일 업로드(확장자/MIME/매직바이트/스캔)·인가 다운로드 | `T01`, `T05`, `T06`, `TC11`, `TC12`, `TC13` 통합 테스트 통과 |
| **4. 관리자 업무** | 대시보드, 업무 큐, 담당 배정(이전 담당자 권한 회수), 답변 초안/발행 분리, 추가자료 요청, 상태 전이 머신, Outbox 알림 워커, 감사로그 | `T03`, 동시 수정 `409`, 답변 초안 비노출, 담당 변경 권한 회수 테스트 통과 |
| **5. 공개·사례·CMS** | 공개 상담 별도 원고 검수/승인/철회, 8개 분야 사례 익명화 전환/게시/철회, 한영 CMS 릴리스, 월별 세무일정, 전문가 소개 | `T02`, `T04`, `TC14`, `TC18`, `TC19`, `TC20` 테스트 통과 |
| **6. UI/UX 완성** | `ui-ux-pro-max` 전 화면(U01~U09, A01~A08) 완성, V3.4 SVG·모션·한 줄 헤더·메가메뉴·마이페이지·반응형·키보드 접근성 | `T07`, `TC16`, `TC17`, `TC21`, 로고/파비콘 0건 검증(Playwright) |
| **7. 하드닝·인수** | 보안 헤더/CSP, 백업·복구 스크립트 리허설, 회원 탈퇴·비회원 만료 파기 잡, 전체 인수 테스트(`T01~T08`, `TC09~TC21`) 최종 보고 | `T08`, `TC15`, 전체 테스트 스위트 100% 통과 |

---

## 10. 에이전트 제안 결정사항 vs 구현자(Builder) 재량

### 에이전트가 제안·설정한 항목 (승인 시 확정)
1. **ORM/마이그레이션 도구**: Drizzle ORM + SQL 마이그레이션 (`drizzle-kit`) — PostgreSQL 고유 제약(`CHECK`, 부분 유니크 인덱스, 복합 FK)을 순수 SQL로 투명하게 제어 가능.
2. **세션 방식**: JWT 대신 **PostgreSQL `user_session` 서버 저장 세션 + 불투명 쿠키** — 탈퇴·비밀번호 재설정·담당 변경·로그아웃 시 즉시 무효화 가능.
3. **관리자 MFA 수단 및 부트스트랩**: 표준 **TOTP(RFC 6238)** + 1회용 복구 코드 8개(해시 저장). `/admin/login`은 이메일+비밀번호+TOTP 2FA로 운영, 최초 `SYSTEM_ADMIN`은 시드 CLI로 생성 후 첫 로그인 시 `/admin/mfa/setup` 강제.
4. **탈퇴·파기·4-eyes 기본 정책**: 탈퇴 시 PII 즉시 가명화(부분 유니크 인덱스로 재가입 허용)·비공개 원문/첨부 파기·공개 상담 즉시 철회. 비회원 `ANSWERED` 30일 무응답 시 자동 종료 후 90일 뒤 PII/본문/첨부 파기(비식별 통계/감사로그만 유지). 4-eyes(`approved_by !== created_by`) 기본 강제(`ALLOW_SELF_APPROVAL=false`).
5. **약관(`policy_version`) P0 범위**: 마이그레이션/시드 + 관리자 버전 등록/활성화 API만 P0 포함(신규 가입·상담 시 최신 `ACTIVE` 버전 검증, 기존 세션 강제 재동의 게이트는 P1).
6. **첨부파일 기본 한도(운영 변경 가능)**: PDF/JPG/PNG/XLSX/DOCX/HWPX 허용, 파일당 10MB, 메시지당 최대 5개, 상담당 최대 50MB.
7. **영문 미게시 콘텐츠 폴백**: 미검수 번역 자동 노출 금지 → 한국어 승인본 + "영문 검수 준비 중" 안내 배너.
8. **시드 데이터 정책**: `tax_category`(8종), `service`(9종), `role`(6종), `policy_version`(초안), `tax-guides.json`(초안), V3.4 예시 사례 8건(`source_type='EXAMPLE'`)은 개발 시드 스크립트로 분리. V3.4 가상 상담 게시글(`sample` 3건)과 데모 회원은 **이관하지 않음**.
9. **Docker 풀 스택 및 이미지 정책 (사용자 확정)**:
   - `docker-compose.yml`에 `nginx`(역프록시) + `web`(Next.js standalone) + `worker`(Outbox/파기) + `db`(PostgreSQL 16) + `mailpit`(SMTP) + `minio`(S3 비공개 버킷) + `clamav`(`clamd` 스캔) 전체 구성. 모든 외부 의존은 표준 프로토콜(Nodemailer SMTP, AWS S3 SDK, `clamd` TCP)로 구현해 운영 환경에서는 환경변수만 교체.
   - `images.pexels.com`은 개발 단계에서 `next.config.ts` `remotePatterns` 및 CSP `img-src`에 임시 허용하여 V3.4 서비스·히어로 사진을 그대로 표시하고, 상용 배포 전 `public/images/` 자체 호스팅으로 전환(단위/통합 테스트용 fallback 지원).

### 구현자(Builder) 재량으로 남긴 항목
- UI 세부 컴포넌트 분할 및 Tailwind 유틸리티 구성(단 `AGENTS.md` §6 토큰·접근성 규약 준수).
- Rate-limit 저장소 구현(초기 단일 인스턴스 인메모리/DB 슬라이딩 윈도우 → 다중 인스턴스 시 Redis 어댑터 교체 가능 인터페이스).
- Outbox 워커 트리거 방식(개발 시 API/수동 트리거 + 경량 폴링 스크립트, 운영 시 별도 워커 프로세스/cron).
