# Plan 2: Consultations, Guest Flows, Private Files, Admin Ops, Publications/Cases & CMS Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Implement the complete commercial consultation lifecycle (member & guest OTP consultations, follow-ups, private S3+ClamAV attachments, self-service consent withdrawal & account edits), the role-separated MFA-protected Admin Console (`A01~A08`: assignment with revocation, draft/published answers, optimistic-locked status machine, outbox email worker, editorial public approval, anonymized case conversion, bilingual CMS), and interactive UIs for `/consultations/**`, `/guest/**`, `/me/**`, and `/admin/**`.

**Architecture:** Builds directly on Plan 1's 27-table PostgreSQL schema, Argon2id/AES-GCM/OTP/Session/CSRF/TOTP MFA core, and Full Docker Compose stack (`nginx`, `web`, `worker`, `db`, `mailpit`, `storage`/RustFS, `clamav`). Every domain mutation executes inside a single PostgreSQL transaction (consultation + initial message + consent + status history + `notification_outbox` + `audit_log`), enforces object-level authorization from server session context (never client-supplied IDs/roles), and isolates raw `consult_message` from all public APIs. Plan 3 will follow for final `ui-ux-pro-max` polish, scheduled guest 90-day purge & DB backup/restore rehearsal (`T08`, `TC15`), and full `T01~TC21` acceptance sign-off.

**Tech Stack:** Plan 1 stack (Next.js 16 App Router, TypeScript strict, Tailwind v4, PostgreSQL 16, Drizzle/`pg`, Zod, Nodemailer SMTP → Mailpit, `@aws-sdk/client-s3` → RustFS, ClamAV `clamd`, Vitest, Playwright).

**Spec:** [docs/superpowers/specs/2026-12-05-heyum-platform-design.md](file:///D:/huyum/docs/superpowers/specs/2026-12-05-heyum-platform-design.md) (and [AGENTS.md](file:///D:/huyum/AGENTS.md), [docs/request/HEYUM_DEVELOPMENT.md](file:///D:/huyum/docs/request/HEYUM_DEVELOPMENT.md))

---

## Global Constraints

- `docs/request/**` 원본 파일 절대 수정·삭제 금지.
- 브랜드 텍스트 고정(`세무회계 혜윰` / `HEYUM TAX & ACCOUNTING`), 로고·파비콘 전면 미사용, AI 세무사·자동 계산기·결제·홈택스 연계 구현 금지.
- 객체 수준 인가(IDOR 차단): 매 요청마다 서버 세션으로 소유자·활성 배정·역할 검증. 요청 본문의 `memberId`/`authorId`/`role` 신뢰 금지.
- 비회원 상담: 이메일 OTP 인증 후 비밀 상담만 허용(`visibility_request = 'PRIVATE'`, 사례 동의 강제 거부), 동일 이메일이라도 회원 자동 귀속 금지, 세션은 인증된 **단일 `consult_id`**로 엄격 제한.
- 원문 격리: `INTAKE_MANAGER`, `CONTENT_EDITOR`, `OPS_ADMIN`, `SYSTEM_ADMIN` 및 공개 API는 `consult_message.body`와 비공개 `file_asset` 접근 전면 차단. 담당 변경 시 이전 담당 세무사 권한 즉시 회수.
- 답변 초안(`ANSWER_DRAFT`)은 회원·비회원에게 절대 노출 금지; 발행(`ANSWER_PUBLISHED`) 후에만 노출.
- 4-eyes 분리: 공개 승인·사례 게시·CMS 게시 시 `approved_by !== created_by` 기본 강제(`403`, `ALLOW_SELF_APPROVAL=true` 시에만 예외 허용 + 감사로그 기록).
- 동시성·중복 방지: 상담/메시지 등록 `Idempotency-Key`, 상태·공개·콘텐츠 수정 `version` 낙관적 잠금(`409 CONFLICT`), 상담·메시지·상태이력·Outbox 단일 트랜잭션.
- 첨부파일: 허용 확장자(PDF/JPG/PNG/XLSX/DOCX/HWPX)·MIME·매직바이트(시그니처)·크기(파일당 10MB, 메시지당 5개, 상담당 50MB) 검사 + ClamAV `CLEAN` 통과 전 다운로드 금지 + 비공개 S3 버킷 저장.
- 알림 메일(`notification_outbox`): 상담 원문·답변 본문·주민번호·계좌번호 포함 금지(접수번호·상태·조회 안내 링크만 발송).
- UI/UX (`ui-ux-pro-max`): 공개 화면 low/mid 밀도 vs 관리자 콘솔(`/admin/**`) 고밀도 App Shell(블러 배제), WCAG AA ≥4.5:1, `focus-visible` 링, 모바일 ≥44px 터치 타깃, 폼 인라인 검증 + 실패 시 에러 요약 + 입력값 보존 + 제출 중 `disabled`/`aria-busy`.

## Review Focus

1. **비회원 세션 교차 상담 접근 및 공개/사례 우회 시도 (`TC12`, `TC13`)**: 비회원 A가 발급받은 세션 쿠키로 다른 접수번호(`publicNo`) 조회·메시지 작성·첨부 다운로드를 시도하거나, `POST /api/v1/guest/consultations` 본문에 `visibilityRequest: "PUBLIC"` / `caseConsent: true`를 주입하는 경우 → Task 2, Task 3 테스트에 고정.
2. **담당자 재배정 직후 이전 세무사의 상담·첨부 접근 및 답변 초안 누설 (`T01`, `T03`)**: 세무사 A → 세무사 B 재배정 후 세무사 A가 기존 `consult_id`·`file_id` 조회/답변 시도 시 즉시 `403`, 그리고 `ANSWER_DRAFT`가 회원 `GET /api/v1/me/consultations/[id]` 응답에 절대 포함되지 않음 → Task 3, Task 4 테스트에 고정.
3. **확장자 위장·악성 파일(EICAR)·스캔 미완료 파일 다운로드 차단 (`T06`)**: `.pdf` 확장자에 PNG/EXE 매직바이트를 넣거나 EICAR 테스트 문자열을 업로드한 경우 업로드/스캔에서 차단·격리되고, `scan_status !== 'CLEAN'` 파일의 `GET /api/v1/files/[id]`는 소유자라도 `403`/`409` 거부 → Task 3 테스트에 고정.
4. **동시 상태 수정(`version` 충돌 `409`) 및 `Idempotency-Key` 중복 제출 방지 (`T05`)**: 같은 `Idempotency-Key`로 상담 등록 2회 요청 시 동일 상담 1건만 반환, 오래된 `version`으로 상태/공개 수정 시 `409 CONFLICT` 반환 → Task 1, Task 4 테스트에 고정.
5. **동의 철회·공개 철회 즉시 차단 및 4-eyes 자기 승인 차단 (`T02`, `T04`)**: 회원이 `/me`에서 동의 철회 시 연결된 `consult_publication`과 `case_study`가 즉시 `WITHDRAWN` 전환되어 공개 API에서 `404` 반환, 작성자가 본인 검수본을 승인 시도 시 `403` 차단 → Task 1, Task 5, Task 6 테스트에 고정.

---

## File Structure (Plan 2)

| Path | Responsibility |
|---|---|
| `drizzle/0001_message_idempotency_key.sql`, `src/server/http/domain-error.ts`, `src/server/consultation/{state-machine,consultation-service,member-profile-service}.ts` | 메시지 멱등성 마이그레이션, 공통 도메인 오류, 상담 상태 전이 검증, 회원 상담 CRUD/후속문의/취소/종료/동의철회, 회원정보 수정·이메일변경·탈퇴 |
| `src/app/api/v1/consultations/route.ts`, `src/app/api/v1/me/{route.ts,email-change/**,withdrawal/route.ts,consultations/**}` | 회원 상담·계정·탈퇴·동의철회 Route Handlers |
| `src/server/guest/guest-service.ts`, `src/app/api/v1/guest/{challenge,verify,consultations}/**` | 비회원 OTP(`GUEST_APPLY`/`GUEST_LOOKUP`), 단건 범위 세션 바인딩, 비회원 비밀 상담 접수·조회·추가문의·취소·종료 |
| `src/server/file/{magic-bytes,file-service}.ts`, `src/app/api/v1/files/{route.ts,[id]/route.ts}` | 확장자·MIME·매직바이트·한도 검사, RustFS S3 비공개 업로드, ClamAV 스캔, 객체 인가 스트리밍 다운로드 + 감사로그 |
| `src/server/consultation/admin-consultation-service.ts`, `src/server/notification/outbox-worker.ts`, `src/worker/index.ts` | 관리자 대시보드, 역할별 DTO 프로젝션, 배정/권한회수, 담당자 목록·MFA 초기화, 답변 초안/발행, 자료요청, 낙관적 잠금 상태전이, Outbox 워커 |
| `src/app/api/v1/admin/{dashboard,staff/**,consultations/**,notifications/**,audit-logs}/route.ts` | 관리자 업무 큐·배정·담당자/MFA초기화·답변·상태·알림·감사로그 API |
| `src/server/publication/publication-service.ts`, `src/server/cases/admin-case-service.ts`, `src/server/content/admin-cms-service.ts` | 공개 상담 별도 원고 검수·승인·철회(4-eyes), 사례 익명화 전환·게시·철회, 한영 CMS/약관/회원 관리 |
| `src/app/api/v1/public-consultations/[publicNo]/route.ts`, `src/app/api/v1/admin/{publications/**,cases/**,contents/**,policies/route.ts,members/**}` | 공개 상담 상세 + 관리자 검수/사례/CMS/회원 API |
| `src/app/(public)/consultations/{apply/page.tsx,[publicNo]/page.tsx}`, `src/app/(auth)/guest/{apply,lookup}/page.tsx`, `src/app/me/{page.tsx,consultations/[id]/page.tsx}` | 회원·비회원 상담 신청/조회/상세/첨부/후속문의/동의철회/계정관리 UI |
| `src/app/admin/{layout.tsx,page.tsx,consultations/**,publications/page.tsx,cases/page.tsx,contents/page.tsx,members/page.tsx,notifications/page.tsx,audit/page.tsx}` | 관리자 고밀도 App Shell UI (`A01~A08`) |

---

### Task 1: Consultation State Machine, Member Consultation Lifecycle & Member Profile/Withdrawal APIs

**Files:**
- Create: `drizzle/0001_message_idempotency_key.sql` (`ALTER TABLE consult_message ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(128) UNIQUE;`), `src/server/http/domain-error.ts`
- Modify: `src/server/db/schema.ts`, `src/server/http/error-handler.ts` (handle `DomainError`)
- Create: `src/server/consultation/state-machine.ts`, `src/server/consultation/consultation-service.ts`, `src/server/consultation/member-profile-service.ts`
- Create: `src/app/api/v1/consultations/route.ts`, `src/app/api/v1/me/consultations/route.ts`, `src/app/api/v1/me/consultations/[id]/route.ts`, `src/app/api/v1/me/consultations/[id]/messages/route.ts`, `src/app/api/v1/me/consultations/[id]/cancel/route.ts`, `src/app/api/v1/me/consultations/[id]/close/route.ts`, `src/app/api/v1/me/consultations/[id]/consents/withdraw/route.ts`
- Modify: `src/app/api/v1/me/route.ts` (add `PATCH`)
- Create: `src/app/api/v1/me/email-change/request/route.ts`, `src/app/api/v1/me/email-change/confirm/route.ts`, `src/app/api/v1/me/withdrawal/route.ts`
- Test: `tests/unit/state-machine.test.ts`, `tests/integration/member-consultations.test.ts`

**Interfaces:**
- Consumes: Plan 1 `db`, `guards` (`requireMemberSession`), `password`, `crypto`, `otp`, `session`, `audit`, `error-handler`
- Produces:
  - `DomainError(status, code, message, fieldErrors?)`
  - `assertStatusTransition(from: ConsultStatus, to: ConsultStatus, actor: 'MEMBER' | 'GUEST' | 'STAFF'): void`
  - `createMemberConsultation(input): Promise<{ consultId: string; publicNo: string; status: ConsultStatus; idempotentReplay: boolean }>`
  - `listMemberConsultations(memberId, params)`, `getMemberConsultationDetail(memberId, consultId)` (strictly filters `type <> 'ANSWER_DRAFT'`)
  - `addMemberFollowUp(memberId, consultId, body, fileIds?, idempotencyKey?)` (blocks `CLOSED`/`CANCELLED`, transitions `NEED_INFO`/`ANSWERED` → `IN_REVIEW`, deduplicates by `consult_message.idempotency_key`)
  - `withdrawMemberConsultationConsent(memberId, consultId, purpose)` (appends `granted=false` to `consent_record`, immediately sets `consult_publication`/`case_study` → `WITHDRAWN` + calls `revalidateTag`)
  - `withdrawMemberAccount(memberId, password, confirmCancelActive)` (anonymizes `member` PII to `NULL`/`탈퇴회원`, purges private `consult_message.body` & `file_asset`, withdraws `consult_publication`, revokes all sessions; keeps already-anonymized `case_study.consult_id` internal audit link to preserve `ck_case_source` since `member` PII is already wiped and `consult_id` is never exposed publicly)

- [ ] **Step 1: Write failing unit test (`tests/unit/state-machine.test.ts`) and integration test (`tests/integration/member-consultations.test.ts`)**
  - Unit: verifies exact allowed/forbidden transitions for `RECEIVED`, `ACCEPTED`, `IN_REVIEW`, `NEED_INFO`, `ANSWERED`, `CLOSED`, `CANCELLED` across `MEMBER`/`GUEST`/`STAFF`.
  - Integration:
    - **T05 (`Idempotency-Key`)**: Posting `POST /api/v1/consultations` twice with same `Idempotency-Key` creates only 1 DB row and returns same `publicNo`.
    - **T01 (IDOR)**: Member B requesting Member A's `GET /api/v1/me/consultations/[id]`, `POST .../messages`, `POST .../cancel` gets `403`/`404`.
    - **TC13**: Member submitting without optional `CASE_CONSENT` succeeds (`201`).
    - **Closed follow-up block**: `POST .../messages` on `CLOSED` consultation returns `409`.
    - **Draft isolation**: `ANSWER_DRAFT` message never returned in `GET /api/v1/me/consultations/[id]`.
    - **Member profile `PATCH /me` + `POST /me/withdrawal`**: Re-auth required for profile edit; withdrawal cancels active consultations (when confirmed), blanks `email_norm`/`login_id`/`birth_date`/`mobile_cipher`, redacts private message bodies, and revokes session (`TC15`).

- [ ] **Step 2: Run tests to verify failure**
  Run: `npx.cmd vitest run tests/unit/state-machine.test.ts tests/integration/member-consultations.test.ts`
  Expected: FAIL.

- [ ] **Step 3: Implement state machine, member consultation & profile/withdrawal services and Route Handlers**
  - Enforce `subject` ≤120 chars, `body` ≤5000 chars, single-transaction insert of `consultation` + `consult_message` (`QUESTION`) + `consult_status_history` + `consent_record` + `notification_outbox` (`CONSULTATION_RECEIVED`, dedupe key `consult-received:${publicNo}`).
  - Generate `public_no` using CSPRNG (`HY-YYYY-XXXXXXXX`, uppercase base32/hex, non-sequential).
  - Never expose internal `consult_id` in public DTOs; use `memberId` strictly from `requireMemberSession`.

- [ ] **Step 4: Run tests & typecheck to verify pass**
  Run: `npx.cmd vitest run tests/unit/state-machine.test.ts tests/integration/member-consultations.test.ts && npm.cmd run typecheck`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit: `feat(consultation): implement state machine, member consultations, consent withdrawal, and account management`

---

### Task 2: Guest OTP Consultation Intake & Single-Consultation Lookup (`TC11`, `TC12`, `TC13`)

**Files:**
- Modify: `src/server/security/session.ts` (add `bindGuestSessionConsultation(sessionId, consultId)`)
- Create: `src/server/guest/guest-service.ts`
- Create: `src/app/api/v1/guest/challenge/route.ts`, `src/app/api/v1/guest/verify/route.ts`, `src/app/api/v1/guest/consultations/route.ts`, `src/app/api/v1/guest/consultations/[publicNo]/route.ts`, `src/app/api/v1/guest/consultations/[publicNo]/messages/route.ts`, `src/app/api/v1/guest/consultations/[publicNo]/cancel/route.ts`, `src/app/api/v1/guest/consultations/[publicNo]/close/route.ts`
- Test: `tests/integration/guest-consultations.test.ts`

**Interfaces:**
- Consumes: Task 1 (`state-machine`, `DomainError`), Plan 1 (`otp`, `session`, `csrf`, `crypto`, `@/server/adapters/mail`, `audit`)
- Produces:
  - `requireGuestSession(request, expectedPublicNo?): Promise<GuestContext>` (enforces `subjectType === 'GUEST'` and `scopeConsultId` match for lookup/follow-up)
  - Guest API endpoints matching Spec §7.2

- [ ] **Step 1: Write failing integration tests covering `TC11`, `TC12`, and Review Focus #1**
  - **TC11**: Guest requests `GUEST_APPLY` OTP → verifies → submits private consultation → receives `publicNo` → requests `GUEST_LOOKUP` OTP with `(publicNo, email)` → verifies → reads own consultation & posts follow-up.
  - **TC12 & Review Focus #1**:
    - Lookup with wrong email + valid `publicNo` fails with generic error (never reveals whether `publicNo` exists).
    - Guest A's `GUEST_LOOKUP` session bound to `publicNo_A` attempting `GET` or `POST /messages` on `publicNo_B` returns `403`.
    - Submitting `visibilityRequest: 'PUBLIC'` or `caseConsent: true` on `POST /api/v1/guest/consultations` is rejected (`400`) or forced `PRIVATE` with zero `CASE_CONSENT` row.
    - Guest email matching an existing member email NEVER links `member_id` (`member_id IS NULL`, `guest_id IS NOT NULL`).

- [ ] **Step 2: Run test to verify failure**
  Run: `npx.cmd vitest run tests/integration/guest-consultations.test.ts`
  Expected: FAIL.

- [ ] **Step 3: Implement `guest-service.ts` and all `/api/v1/guest/**` Route Handlers**
  - `GUEST_APPLY`: stores `guest_contact` (`email_cipher` AES-256-GCM + `email_lookup_hmac`) on verification, issues guest session (`scope_consult_id = NULL` until consultation created, then updates `scope_consult_id = consult_id` immediately upon creation).
  - `GUEST_LOOKUP`: looks up consultation by `public_no` + `guest_contact.email_lookup_hmac`, binds `auth_challenge.scope_consult_id = consult_id`, and on verify issues session strictly scoped to `scope_consult_id = consult_id`.
  - On guest `CLOSE`, sets `guest_contact.purge_at = closed_at + GUEST_RETENTION_DAYS`.

- [ ] **Step 4: Run test & typecheck to verify pass**
  Run: `npx.cmd vitest run tests/integration/guest-consultations.test.ts && npm.cmd run typecheck`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit: `feat(guest): implement guest OTP intake, single-consultation scoped session, and lookup apis`

---

### Task 3: Private File Upload, Magic-Byte Validation, ClamAV Scan & Authorized Download (`T01`, `T06`)

**Files:**
- Create: `src/server/file/magic-bytes.ts`, `src/server/file/file-service.ts`
- Create: `src/app/api/v1/files/route.ts`, `src/app/api/v1/files/[id]/route.ts`
- Test: `tests/unit/magic-bytes.test.ts`, `tests/integration/files-security.test.ts`

**Interfaces:**
- Consumes: Plan 1 (`@/server/adapters/storage` `getFileStorage`, `@/server/adapters/scanner` `getMalwareScanner`, `guards`, `audit`), Task 1 (`consultation`, `DomainError`), Task 2 (`requireGuestSession`)
- Produces:
  - `detectAndValidateFileSignature(params: { filename, declaredMime, buffer }): { ok: true; canonicalMime: string; ext: string } | { ok: false; code: string; message: string }`
  - `uploadPrivateConsultationFile(params): Promise<FileAssetDto>` (enforces 10MB/file, 5/msg, 50MB/consult, stores in RustFS private bucket, runs ClamAV `scanBuffer`, marks `CLEAN`/`INFECTED`/`FAILED`, deletes infected object or quarantines)
  - `downloadAuthorizedFile(request, fileId): Promise<{ buffer: Buffer; mime: string; filename: string }>` (checks `scan_status === 'CLEAN'` + object-level ownership / active staff assignment + writes `FILE_DOWNLOADED` audit log)

- [ ] **Step 1: Write failing unit & integration tests (`T01`, `T06`, Review Focus #3)**
  - Unit: accepts valid PDF (`%PDF-`), PNG (`89 50 4E 47`), JPEG (`FF D8 FF`), ZIP-based DOCX/XLSX/HWPX (`50 4B 03 04`); rejects `.exe`/`.html`/`.svg`, rejects `.pdf` with PNG magic bytes, rejects `>10MB`.
  - Integration (against live RustFS + ClamAV container):
    - Uploads clean PDF, verifies `scan_status === 'CLEAN'`, owner downloads bytes with `Content-Disposition: attachment` and `X-Content-Type-Options: nosniff`, audit log row recorded.
    - **T06**: Uploads EICAR test buffer disguised as `.pdf` (`%PDF-1.4\n` + EICAR) → scanner marks `INFECTED`, upload rejected/quarantined, `GET /api/v1/files/[id]` returns `403` even for owner.
    - **T01**: Member B or Guest with different `scope_consult_id` requesting `GET /api/v1/files/[id]` returns `403` with `DENY` audit log.

- [ ] **Step 2: Run tests to verify failure**
  Run: `npx.cmd vitest run tests/unit/magic-bytes.test.ts tests/integration/files-security.test.ts`
  Expected: FAIL.

- [ ] **Step 3: Implement `magic-bytes.ts`, `file-service.ts`, and `/api/v1/files/**` Route Handlers**
  - Enforce CSRF + auth (`MEMBER` / `GUEST` / assigned `TAX_ACCOUNTANT`).
  - Generate opaque S3 `object_key = private/${year}/${month}/${uuid}` (never use user filename in S3 key).
  - Always stream downloads through server API with `Cache-Control: private, no-store` and sanitized `Content-Disposition: attachment`.

- [ ] **Step 4: Run tests & typecheck to verify pass**
  Run: `npx.cmd vitest run tests/unit/magic-bytes.test.ts tests/integration/files-security.test.ts && npm.cmd run typecheck`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit: `feat(files): implement magic-byte check, clamav scanning, private s3 storage, and authorized download`

---

### Task 4: Admin Consultation Operations, RBAC Projections, Assignment Revocation & Outbox Worker (`T03`, `T05`)

**Files:**
- Create: `src/server/consultation/admin-consultation-service.ts`, `src/server/notification/outbox-worker.ts`
- Modify: `src/worker/index.ts` (wire outbox polling loop)
- Create: `src/app/api/v1/admin/dashboard/route.ts`, `src/app/api/v1/admin/staff/route.ts`, `src/app/api/v1/admin/staff/[id]/mfa-reset/route.ts`, `src/app/api/v1/admin/consultations/route.ts`, `src/app/api/v1/admin/consultations/[id]/route.ts`, `src/app/api/v1/admin/consultations/[id]/assign/route.ts`, `src/app/api/v1/admin/consultations/[id]/answers/route.ts`, `src/app/api/v1/admin/consultations/[id]/request-info/route.ts`, `src/app/api/v1/admin/consultations/[id]/status/route.ts`, `src/app/api/v1/admin/notifications/route.ts`, `src/app/api/v1/admin/notifications/[id]/retry/route.ts`, `src/app/api/v1/admin/audit-logs/route.ts`
- Test: `tests/integration/admin-operations.test.ts`

**Interfaces:**
- Consumes: Plan 1 (`guards`, `@/server/adapters/mail` `getMailProvider`, `audit`, `session`), Task 1 (`state-machine`, `DomainError`), Task 3 (`file-service`)
- Produces:
  - Role-projected admin consultation list/detail DTOs (`INTAKE_MANAGER` metadata only, `TAX_ACCOUNTANT` active-assigned only, zero body for `OPS_ADMIN`/`SYSTEM_ADMIN`/`CONTENT_EDITOR`)
  - `listAssignableStaff()` & `resetStaffMfa(adminCtx, targetStaffId)` (`SYSTEM_ADMIN` only: clears `mfa_secret_cipher`/`mfa_enabled_at`, deletes recovery codes, revokes target sessions, writes audit log)
  - `assignConsultation(adminCtx, consultId, targetStaffId, expectedVersion)` (ends prior active assignment `ended_at = NOW()`, inserts new active assignment, bumps `version`)
  - `saveOrPublishAnswer(adminCtx, consultId, { mode: 'DRAFT' | 'PUBLISH', body, expectedVersion })`
  - `processPendingNotifications(limit?: number): Promise<{ sent: number; failed: number }>` (delivers via Mailpit/SMTP without raw consultation body, exponential backoff retry, `DEAD` after 5 attempts)

- [ ] **Step 1: Write failing integration tests (`T03`, `T05`, Review Focus #2, #4)**
  - **RBAC projection**: `INTAKE_MANAGER` gets metadata only (`messages` omitted); `OPS_ADMIN`/`SYSTEM_ADMIN`/`CONTENT_EDITOR` blocked (`403`) from reading raw `consult_message.body`.
  - **Assignment & Revocation (Review Focus #2)**: `INTAKE_MANAGER` assigns consultation to Accountant A → Accountant A reads raw body & private file (`200`) → Reassigned to Accountant B → Accountant A immediately gets `403` on consultation detail, answer save, and private file download!
  - **Draft vs Publish & Notification (`T03`)**: Accountant B saves `DRAFT` → member still sees 0 answers → Accountant B publishes (`PUBLISH`) → status transitions to `ANSWERED`, member sees published answer, `notification_outbox` row created in same TX, `processPendingNotifications()` sends email to Mailpit containing `publicNo` + lookup notice and **ZERO** raw consultation/answer body.
  - **Optimistic locking (`T05`, Review Focus #4)**: Concurrent status/assignment update with stale `version` returns `409 CONFLICT`.

- [ ] **Step 2: Run test to verify failure**
  Run: `npx.cmd vitest run tests/integration/admin-operations.test.ts`
  Expected: FAIL.

- [ ] **Step 3: Implement `admin-consultation-service.ts`, `outbox-worker.ts`, `src/worker/index.ts` loop, and Route Handlers**
  - Enforce `requireAdminSession` with exact allowed `RoleCode[]` per endpoint.
  - All state/assignment/answer mutations check `WHERE consult_id = $1 AND version = $2` and increment `version = version + 1` inside `withTransaction`.
  - `processPendingNotifications` claims rows with `FOR UPDATE SKIP LOCKED` and never puts raw message text into emails.

- [ ] **Step 4: Run test & typecheck to verify pass**
  Run: `npx.cmd vitest run tests/integration/admin-operations.test.ts && npm.cmd run typecheck`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit: `feat(admin): implement consultation queue, assignment revocation, draft/publish answers, and outbox worker`

---

### Task 5: Editorial Public Consultation Approval & Public Detail API (`T02`, 4-Eyes)

**Files:**
- Create: `src/server/publication/publication-service.ts`
- Create: `src/app/api/v1/public-consultations/[publicNo]/route.ts`, `src/app/api/v1/admin/publications/route.ts`, `src/app/api/v1/admin/publications/[id]/draft/route.ts`, `src/app/api/v1/admin/publications/[id]/review/route.ts`, `src/app/api/v1/admin/publications/[id]/approve/route.ts`, `src/app/api/v1/admin/publications/[id]/withdraw/route.ts`
- Test: `tests/integration/publications-workflow.test.ts`

**Interfaces:**
- Consumes: Plan 1 (`guards`, `audit`, `public-read-service`), Task 1 (`consultation`), Task 4 (`admin-consultation-service`)
- Produces:
  - `getPublicConsultationByNo(publicNo, locale)` (returns ONLY approved `content_release` editorial Q&A, never `consult_message` or attachments or internal `consult_id`)
  - `draftPublicationEditorial`, `submitPublicationForReview`, `approvePublication` (enforces 4-eyes `approved_by !== created_by` unless `ALLOW_SELF_APPROVAL=true`), `withdrawPublication` (immediate `WITHDRAWN` + `revalidateTag`)

- [ ] **Step 1: Write failing integration tests (`T02`, Review Focus #5)**
  - Member requests `visibilityRequest: 'PUBLIC'` → BEFORE approval, `GET /api/v1/public-consultations` and `GET /api/v1/public-consultations/[publicNo]` return empty / `404` (`T02`).
  - Accountant creates separate editorial draft (`consult_publication` + `content_revision`) → same Accountant attempting `approve` gets `403` (4-eyes enforced, Review Focus #5).
  - Separate `REVIEWER` approves → `GET /api/v1/public-consultations/[publicNo]` returns editorial title/summary/answer and does NOT contain unique secret phrase from raw `consult_message.body` nor `consult_id`.
  - Admin `withdraw` OR member self-withdraw (`POST /api/v1/me/consultations/[id]/consents/withdraw`) immediately makes `GET /api/v1/public-consultations/[publicNo]` return `404`.

- [ ] **Step 2: Run test to verify failure**
  Run: `npx.cmd vitest run tests/integration/publications-workflow.test.ts`
  Expected: FAIL.

- [ ] **Step 3: Implement `publication-service.ts` and Route Handlers**
  - Reject publication draft creation for any guest consultation (`guest_id IS NOT NULL`) or `visibility_request !== 'PUBLIC'`.
  - Store separate editorial text (`summary`, `questionSummary`, `answerSummary`) in `content_revision.body_json` (matching Plan 1's `listPublicConsultations` `body_json.summary` field); publish pointer to `content_release` atomically on approval.

- [ ] **Step 4: Run test & typecheck to verify pass**
  Run: `npx.cmd vitest run tests/integration/publications-workflow.test.ts && npm.cmd run typecheck`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit: `feat(publication): implement 4-eyes editorial publication approval, withdrawal, and public detail api`

---

### Task 6: Anonymized Case Study Conversion, Bilingual CMS, Policy Versioning & Admin Member Management (`T04`, `TC14`, `TC20`)

**Files:**
- Create: `src/server/cases/admin-case-service.ts`, `src/server/content/admin-cms-service.ts`, `src/server/member/admin-member-service.ts`
- Create: `src/app/api/v1/admin/cases/route.ts`, `src/app/api/v1/admin/cases/[id]/route.ts`, `src/app/api/v1/admin/cases/[id]/review/route.ts`, `src/app/api/v1/admin/cases/[id]/publish/route.ts`, `src/app/api/v1/admin/cases/[id]/withdraw/route.ts`
- Create: `src/app/api/v1/admin/contents/route.ts`, `src/app/api/v1/admin/contents/[id]/route.ts`, `src/app/api/v1/admin/contents/[id]/publish/route.ts`, `src/app/api/v1/admin/policies/route.ts`, `src/app/api/v1/admin/members/route.ts`, `src/app/api/v1/admin/members/[id]/status/route.ts`
- Test: `tests/integration/cases-cms-admin.test.ts`

**Interfaces:**
- Consumes: Plan 1 (`guards`, `audit`, `public-read-service`), Task 1 (`consent_record`)
- Produces:
  - Case study admin CRUD + `CONSULTATION` conversion (verifies active `CASE_CONSENT` granted + consultation answered + 4-eyes publish + withdraw)
  - Bilingual CMS revision creation + per-locale `content_release` publish (4-eyes) + `policy_version` activation + admin member status control (`ACTIVE`/`SUSPENDED`, revokes sessions on suspend)

- [ ] **Step 1: Write failing integration tests (`T04`, `TC14`, `TC20`, Review Focus #5)**
  - **T04 & TC20**: Converting a consultation WITHOUT `CASE_CONSENT` fails (`400`/`403`); converting a consultation WITH `CASE_CONSENT` creates `DRAFT` case → separate `REVIEWER` publishes → visible in `GET /api/v1/cases` without `consult_id` or raw body → member withdraws consent in `/me` → case immediately becomes `WITHDRAWN` and returns `404` on `GET /api/v1/cases/[id]`.
  - **Bilingual CMS**: `CONTENT_EDITOR` creates rev 2 of a guide in `en` → not visible publicly until `REVIEWER` publishes rev 2 to `content_release` → immediately visible in `GET /api/v1/guides/[code]?locale=en`.
  - **Admin Member Suspend**: `OPS_ADMIN` suspends member → member's active sessions immediately revoked and `GET /api/v1/me` returns `401`.

- [ ] **Step 2: Run test to verify failure**
  Run: `npx.cmd vitest run tests/integration/cases-cms-admin.test.ts`
  Expected: FAIL.

- [ ] **Step 3: Implement `admin-case-service.ts`, `admin-cms-service.ts`, `admin-member-service.ts` and Route Handlers**
  - Strictly enforce `CONTENT_EDITOR` cannot access consultation raw text; `TAX_ACCOUNTANT` drafts consultation-derived anonymized case; `REVIEWER` publishes with 4-eyes check.
  - Validate `illustration_key` against the 8 allowed tax category keys.

- [ ] **Step 4: Run test & typecheck to verify pass**
  Run: `npx.cmd vitest run tests/integration/cases-cms-admin.test.ts && npm.cmd run typecheck`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit: `feat(cms): implement anonymized case conversion, bilingual cms releases, policy activation, and member admin`

---

### Task 7: Interactive Consultation/Guest/MyPage UIs, High-Density Admin Console App Shell & Live Docker E2E

**Files:**
- Modify: `src/app/(public)/consultations/apply/page.tsx`, `src/app/(public)/consultations/page.tsx`, `src/app/(auth)/guest/lookup/page.tsx`, `src/app/me/page.tsx`
- Create: `src/app/(public)/consultations/[publicNo]/page.tsx`, `src/app/(public)/consultations/apply/MemberApplyFormClient.tsx`, `src/app/(auth)/guest/apply/page.tsx`, `src/app/(auth)/guest/apply/GuestApplyClient.tsx`, `src/app/(auth)/guest/lookup/GuestLookupClient.tsx`, `src/app/me/consultations/[id]/page.tsx`, `src/app/me/consultations/[id]/MemberConsultDetailClient.tsx`, `src/app/me/AccountSettingsClient.tsx`
- Create: `src/app/admin/layout.tsx`, `src/app/admin/consultations/page.tsx`, `src/app/admin/consultations/[id]/page.tsx`, `src/app/admin/consultations/[id]/AdminConsultWorkspaceClient.tsx`, `src/app/admin/publications/page.tsx`, `src/app/admin/cases/page.tsx`, `src/app/admin/contents/page.tsx`, `src/app/admin/members/page.tsx`, `src/app/admin/notifications/page.tsx`, `src/app/admin/audit/page.tsx`
- Modify: `src/app/admin/page.tsx`
- Test: `tests/e2e/consultations-and-admin.spec.ts`

**Interfaces:**
- Consumes: All Task 1~6 APIs
- Produces: Complete end-to-end usable member consultation, guest consultation, MyPage, and high-density Admin Console App Shell running live at `http://localhost:8080`.

- [ ] **Step 1: Implement Member & Guest Consultation UIs + MyPage Consultation Detail & Account Settings**
  - `MemberApplyFormClient`: category/service pre-populated from query, applicant type, subject (120 char counter), body (5000 char counter), private default + optional public request, optional `CASE_CONSENT`, private file upload (`POST /api/v1/files`), `Idempotency-Key` on submit, `ErrorSummary`, `min-h-11`, never pre-disable submit.
  - `GuestApplyClient` & `GuestLookupClient`: text-only `AuthBrandHeader`, email OTP step, forced private notice (no public/case options), consultation number display & single-consultation lookup/follow-up.
  - `MemberConsultDetailClient` & `AccountSettingsClient`: view published answers (never drafts), post follow-up + attachments, download clean attachments, cancel/close, self-withdraw public/case consent, profile update + account withdrawal flow.

- [ ] **Step 2: Implement High-Density Admin Console App Shell (`/admin/layout.tsx`, `A01~A08`)**
  - Left fixed sidebar (`A01 대시보드`, `A02 상담 관리`, `A03 공개 검수`, `A04 상담사례`, `A05 콘텐츠 CMS`, `A06 회원 관리`, `A07 알림 관리`, `A08 감사로그`), role-aware menu visibility (backed by server RBAC), dense tables, no blur effects, clean status badges (icon + label, WCAG AA ≥4.5:1).
  - `AdminConsultWorkspaceClient`: assign accountant, save draft answer vs publish answer, request info, transition status with `version`, draft editorial publication / anonymized case.

- [ ] **Step 3: Write Playwright E2E test (`tests/e2e/consultations-and-admin.spec.ts`)**
  - End-to-end Guest flow: `/guest/apply` → Mailpit OTP → submit private consultation → copy `publicNo` → `/guest/lookup` → Mailpit OTP → view consultation & post follow-up.
  - End-to-end Member + Admin flow: Member registers & submits consultation with PDF attachment → Admin logs in (`/admin/login` + TOTP MFA) → assigns accountant → saves draft (verify hidden on `/me`) → publishes answer (verify visible on `/me` & Mailpit notification contains no raw body).

- [ ] **Step 4: Run full verification gates (`lint`, `typecheck`, `vitest`, Docker rebuild, Playwright E2E)**
  Run:
  - `npm.cmd run lint`
  - `npm.cmd run typecheck`
  - `npx.cmd vitest run`
  - `docker compose up -d --build web worker` + `docker compose restart nginx`
  - `npx.cmd playwright test` (both Plan 1 + Plan 2 E2E specs against `http://localhost:8080`)
  Expected: 0 lint errors, 0 TS errors, all Vitest + Playwright tests PASS.

- [ ] **Step 5: Commit**
  Commit: `feat(ui): implement consultation, guest, mypage, and high-density admin console uis`
