# Plan 1: Foundation, Full Docker Stack, Auth/MFA & Public Homepage Shell Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the runnable Full Docker Compose platform (`nginx`, Next.js `web`, `worker`, PostgreSQL 16, `mailpit`, `minio`, `clamav`) with all 27 PostgreSQL tables, idempotent seeds, verified Member/Admin MFA authentication, and the complete bilingual public homepage shell (`U01~U03`, `U05~U07`, `U09`) following `ui-ux-pro-max`.

**Architecture:** Single TypeScript Next.js App Router (`output: 'standalone'`) application backed by PostgreSQL 16 via Drizzle ORM and versioned raw SQL migrations (`drizzle/`). Domain logic, cryptography, session/CSRF/MFA, and external infrastructure adapters (SMTP, S3, ClamAV) live under `src/server/**` strictly separated from thin Route Handlers (`/api/v1/**`) and Server Component pages (`src/app/**`). Subsequent plans build on this foundation: Plan 2 covers Guest/Consultations/Files + Admin Operations + Public/Cases/CMS workflows (`Phase 3~5`); Plan 3 covers full Admin/MyPage UI polish, purge/backup jobs, and full `T01~T08` + `TC09~TC21` acceptance (`Phase 6~7`).

**Tech Stack:** Node.js 24 LTS, Next.js 16 (App Router, `proxy.ts`, `output: 'standalone'`), React 19, TypeScript (`strict: true`, `noUncheckedIndexedAccess: true`), Tailwind CSS v4 (`@theme`), Drizzle ORM + `pg`, Zod, `@node-rs/argon2`, `nodemailer`, `@aws-sdk/client-s3`, `otpauth`, Vitest, Playwright, Docker Compose (`nginx:1.27-alpine`, `postgres:16-alpine`, `axllent/mailpit`, `minio/minio`, `clamav/clamav-debian`).

**Spec:** [docs/superpowers/specs/2026-12-05-heyum-platform-design.md](file:///D:/huyum/docs/superpowers/specs/2026-12-05-heyum-platform-design.md) (and [AGENTS.md](file:///D:/huyum/AGENTS.md), [docs/request/HEYUM_DEVELOPMENT.md](file:///D:/huyum/docs/request/HEYUM_DEVELOPMENT.md))

---

## Global Constraints

- `docs/request/**` 원본 파일 절대 수정·삭제 금지.
- 브랜드 텍스트 고정: `세무회계 혜윰` / `HEYUM TAX & ACCOUNTING` (일반 문장 `Heyum`, 패키지·식별자 `heyum`).
- 로고 이미지 및 파비콘 전면 미사용: `favicon.ico`, `app/icon.*`, `<link rel="icon">`, 헤더·푸터·인증 화면 브랜드 `<img>` 금지.
- 글로벌 헤더 8개 메뉴 순서 고정(`홈 → 세무 서비스 → 세무정보 → 온라인상담 → 상담사례 → 세무일정 → 전문가 소개 → 마이페이지`), 최대 폭 `1680px`, 한 줄 배치(줄바꿈 금지, 좁은 화면 가로 스크롤 + 메가메뉴 클리핑 방지).
- 제외 기능 구현 금지: AI 세무사(`chatPage`), 자동 세액 계산기(안내+CTA만), 결제, 신고 대행 자동화, 홈택스 직접 연계.
- 프로토타입 `localStorage` 인증·상담·관리자 로직 및 가상 상담 게시글(`sample` 3건)·데모 회원 이관 금지.
- 비밀번호 정책: 12~128자, 영문 대문자(`A-Z`)·소문자(`a-z`)·숫자(`0-9`)·ASCII 특수문자 각 1개 이상(공백만으로 충족 불가), 확인값 미저장, Argon2id(메모리 ≥19 MiB, 반복 ≥2, 병렬도 ≥1, 무작위 salt).
- 이메일 OTP: 6자리 CSPRNG, 5분 만료, 5회 실패 폐기, 60초 재발송 제한, 목적·대상 바인딩, HMAC-SHA256 저장, 계정 존재 여부 미노출.
- 개인정보·비밀 보호: `mobile_cipher`·`email_cipher` AES-256-GCM 암호화, 로그·Git·오류 응답·테스트 픽스처에 평문 비밀번호·OTP·세무 원문·개인정보·비밀키 금지.
- UI/UX (`ui-ux-pro-max`): `@theme` 시맨틱 토큰(Raw Hex 금지, WCAG AA ≥4.5:1), `focus-visible` 링 2~4px, 모바일 터치 타깃 ≥44px(`min-h-11`), `prefers-reduced-motion` 존중, 비밀번호/OTP 붙여넣기 허용(`allow-paste`), 개발 단계 `images.pexels.com` 임시 허용(`next.config.ts` + CSP).

## Review Focus

1. **이메일·아이디 정규화 및 탈퇴 후 재가입**: 공백/대소문자 혼합(`" User@Example.com "`, `"Admin_01"`) 중복 차단, `WITHDRAWN` 회원의 동일 이메일/`login_id` 재가입 허용 → Task 2, Task 5 테스트에 고정.
2. **OTP 목적/대상 교차 재사용 및 5회 실패 폐기**: `LOGIN` OTP를 `REGISTER`나 타인 이메일에 제출하거나 5회 실패 후 정답 코드 재입력 시 즉시 거부 → Task 4 테스트에 고정.
3. **오픈 리다이렉트 차단 및 CTA 컨텍스트 보존**: `returnTo=//evil.com`·`https://evil.com` 차단, `/consultations/apply?category=VAT&service=ecommerce` 로그인·언어 전환 후 쿼리 유지 → Task 6, Task 7 테스트에 고정.
4. **375px 한 줄 헤더·메가메뉴 비클리핑·로고/파비콘 0건**: 좁은 화면에서 헤더 줄바꿈 없음, 메가메뉴 정상 노출·`Escape` 닫기, 렌더링 HTML 내 파비콘/브랜드 `<img>` 0건 → Task 7 Playwright 테스트에 고정.
5. **환경변수 fail-fast 및 시드 멱등성**: `APP_ENC_KEY`/`APP_HMAC_SECRET` 누락·규격 미달 시 기동 즉시 예외 발생, `seed.ts` 2회 연속 실행 시 중복 오류 없이 동일 상태 유지 → Task 2, Task 3 테스트에 고정.

---

## File Structure (Plan 1)

| Path | Responsibility |
|---|---|
| `package.json`, `tsconfig.json`, `next.config.ts`, `postcss.config.mjs`, `vitest.config.ts`, `playwright.config.ts` | Next.js 16 + TS strict + Tailwind v4 + Vitest/Playwright 설정 (`output: 'standalone'`, CSP, `images.pexels.com` dev allowlist) |
| `Dockerfile`, `docker-compose.yml`, `docker/nginx/default.conf`, `.env.example`, `.gitignore` | Full Docker 7서비스(`nginx`, `web`, `worker`, `db`, `mailpit`, `minio`, `clamav`) 및 환경변수 템플릿 |
| `drizzle.config.ts`, `drizzle/0000_init.sql`, `src/server/db/schema.ts`, `src/server/db/client.ts`, `src/server/db/seed.ts` | 27개 테이블 Drizzle 스키마 + PostgreSQL 제약(`CHECK`/부분 유니크/복합 FK) SQL 마이그레이션 + 멱등 시드 |
| `src/server/config/env.ts`, `src/server/http/response.ts`, `src/server/audit/audit-service.ts` | Zod 기동 환경검증, 표준 JSON 오류 응답(`requestId`), 민감필드 자동 마스킹 감사로그 |
| `src/server/security/{password,crypto,otp,session,csrf,totp,rate-limit}.ts` | Argon2id, AES-256-GCM, HMAC-SHA256 OTP, DB 세션 쿠키, CSRF, TOTP MFA + 복구코드, 슬라이딩 윈도우 속도제한 |
| `src/server/adapters/{mail,storage,scanner}.ts`, `src/worker/index.ts` | Nodemailer SMTP(`mailpit`), AWS S3 SDK(`minio`), `clamd` TCP(`clamav`) 어댑터 및 워커 엔트리 |
| `src/server/auth/{schemas,member-auth-service,admin-auth-service,guards}.ts`, `src/app/api/v1/auth/**`, `src/app/api/v1/admin/auth/**`, `src/app/api/v1/health/route.ts` | 회원가입·로그인·OTP·비밀번호 재설정·로그아웃·관리자 로그인/TOTP 설정·검증·RBAC 가드 API |
| `src/server/content/public-read-service.ts`, `src/app/api/v1/{services,guides,cases,schedules,policies}/**` | 승인된 `content_release`·`case_study`·`tax_schedule`·`policy_version` 공개 조회 서비스·API (한영 폴백 배너 포함) |
| `messages/{ko,en}.json`, `src/i18n/{locale,dictionary,safe-redirect}.ts`, `src/proxy.ts` | 한영 사전, 쿠키/회원 locale 해석, 안전한 `returnTo` 검증, `proxy.ts` 보안/가드 |
| `src/app/globals.css`, `src/app/layout.tsx`, `src/components/layout/**`, `src/components/svg/**`, `src/components/ui/**`, `src/components/forms/**` | Tailwind v4 `@theme` 토큰, 텍스트형 한 줄 헤더·메가메뉴·푸터, V3.4 8종 아이콘·모션 카드·8종 사례 SVG, 접근성 폼 컴포넌트 |
| `src/app/(public)/**`, `src/app/(auth)/{login,register,password-reset}/page.tsx`, `src/app/admin/login/page.tsx` | 공개 페이지(`U01~U03`, `U05~U07`, `U09`) + 회원/관리자 인증 UI |

---

### Task 1: Project Scaffolding, Tailwind v4 Tokens & Full Docker Compose Stack

**Files:**
- Create: `package.json`, `tsconfig.json`, `next.config.ts`, `postcss.config.mjs`, `vitest.config.ts`, `playwright.config.ts`, `.gitignore`, `.env.example`
- Create: `Dockerfile`, `docker-compose.yml`, `docker/nginx/default.conf`
- Create: `src/app/globals.css`, `src/app/api/v1/health/route.ts`, `src/worker/index.ts`
- Test: `tests/unit/config-health.test.ts`

**Interfaces:**
- Consumes: none (root foundation)
- Produces:
  - `GET /api/v1/health` → `200 { status: "ok", timestamp: string, checks: { db: "ok" | "skipped" } }`
  - `docker-compose.yml` services: `nginx` (`:8080`), `web` (`:3000`), `worker`, `db` (`postgres:16-alpine`), `mailpit` (`:1025`, `:8025`), `minio` (`:9000`, `:9001`), `clamav` (`:3310`)
  - Tailwind v4 `@theme` semantic tokens in `src/app/globals.css`

- [ ] **Step 1: Initialize Git repository (if absent) and create baseline configs**
  Run `git init` in `D:\huyum` (if `.git` missing) and create `.gitignore` (ignoring `node_modules`, `.next`, `.env`, `.env.local`, `.storage`, `playwright-report`, `test-results`). Create `package.json` (`"name": "heyum"`, `"private": true`, Node `>=24`, scripts: `dev`, `build`, `start`, `lint`, `typecheck`, `test`, `test:e2e`, `db:migrate`, `db:seed`, `worker:start`), `tsconfig.json` (`strict: true`, `noUncheckedIndexedAccess: true`, `@/*` → `./src/*`), `postcss.config.mjs`, `vitest.config.ts`, `playwright.config.ts`, `.env.example`.

- [ ] **Step 2: Write `next.config.ts`, `src/app/globals.css`, `Dockerfile`, `docker-compose.yml`, `docker/nginx/default.conf`**
  - `next.config.ts`: `output: 'standalone'`, `reactStrictMode: true`, `images.remotePatterns` allowing `https://images.pexels.com/**` when `ALLOW_PEXELS_IMAGES !== 'false'`, CSP/security headers (`X-Content-Type-Options`, `X-Frame-Options: DENY`, `Referrer-Policy`, `Permissions-Policy`, CSP allowing `'self'` and dev Pexels `img-src`).
  - `src/app/globals.css`: Tailwind v4 `@import "tailwindcss";` + `@theme` declaring `--color-brand-navy: #18354a`, `--color-brand-teal: #23677c`, `--color-brand-teal-hover: #1b5263`, `--color-brand-mint: #dcece7`, `--color-surface-soft: #eaf2ef`, `--color-surface-page: #ffffff`, `--color-surface-subtle: #f6f8f8`, `--color-border-subtle: #dce5e8`, `--color-border-strong: #b9ccd1`, `--color-text-muted: #52636d`, `--color-focus-ring: #c88d2c`, `--color-status-pending-bg: #f5eee1`, `--color-status-pending-text: #7a5218`, `--color-status-danger: #a12828`, `--color-status-success: #1f6b52`.
  - `docker-compose.yml`: 7 services (`nginx`, `web`, `worker`, `db`, `mailpit`, `minio`, `clamav`) with healthchecks, internal network, named volumes for `db`/`minio`/`clamav`, `minio-init` one-shot bucket creation (`heyum-private` private ACL).
  - `src/worker/index.ts`: minimal graceful shutdown loop ready for Task 3/Plan 2 outbox/purge jobs.

- [ ] **Step 3: Write failing unit test for health route and no-favicon/no-logo config**
  Create `tests/unit/config-health.test.ts`:
  ```ts
  describe('foundation config and health', () => {
    it('GET /api/v1/health returns 200 ok JSON without exposing secrets', async () => { ... });
    it('next.config.ts enables standalone output and reactStrictMode', async () => { ... });
    it('no favicon.ico or app/icon.* exists in project', () => { ... });
  });
  ```

- [ ] **Step 4: Install dependencies and verify test fails before implementing health route**
  Run: `npm install` (with `BypassSandbox: true` if network blocked) then `npx vitest run tests/unit/config-health.test.ts`
  Expected: FAIL (`GET` handler missing in `src/app/api/v1/health/route.ts`).

- [ ] **Step 5: Implement `GET` in `src/app/api/v1/health/route.ts` and verify pass**
  Implement `export async function GET(): Promise<NextResponse>` returning `{ status: 'ok', timestamp, checks }`.
  Run: `npx vitest run tests/unit/config-health.test.ts && npm run typecheck`
  Expected: PASS, 0 TS errors.

- [ ] **Step 6: Verify `docker compose config` syntax and commit**
  Run: `docker compose config --quiet`
  Expected: Exit 0.
  Commit: `chore: scaffold heyum nextjs app, tailwind v4 tokens, and full docker compose stack`

---

### Task 2: PostgreSQL 16 Full 27-Table Schema, SQL Migrations & Idempotent Seed

**Files:**
- Create: `drizzle.config.ts`, `drizzle/0000_init.sql`
- Create: `src/server/db/client.ts`, `src/server/db/schema.ts`, `src/server/db/migrate.ts`, `src/server/db/seed.ts`
- Test: `tests/integration/db-schema-and-seed.test.ts`

**Interfaces:**
- Consumes: `DATABASE_URL` from `src/server/config/env.ts` (or `process.env.DATABASE_URL` with explicit guard)
- Produces:
  - `getDb(): DrizzlePgDatabase` & `getPool(): Pool` & `withTransaction<T>(fn: (tx) => Promise<T>): Promise<T>` in `src/server/db/client.ts`
  - All 27 Drizzle table definitions exported from `src/server/db/schema.ts`
  - `runMigrations(): Promise<void>` in `src/server/db/migrate.ts`
  - `runSeed(options?: { bootstrapAdminEmail?: string; bootstrapAdminPassword?: string }): Promise<SeedSummary>` in `src/server/db/seed.ts`

- [ ] **Step 1: Write failing integration test for DB constraints & seed idempotency**
  Create `tests/integration/db-schema-and-seed.test.ts`:
  - Asserts all 27 tables exist after `runMigrations()`.
  - **Review Focus #1 (Withdrawal & Case-insensitive uniqueness)**: Inserting duplicate lowercase `email_norm` or `login_id` fails for `ACTIVE` members, while inserting a new `ACTIVE` member with same `email_norm`/`login_id` after prior row becomes `status = 'WITHDRAWN'` (and nullable PII cleared) succeeds.
  - Asserts `ck_consult_owner` rejects both `member_id` & `guest_id` NULL and both NOT NULL.
  - Asserts `uq_active_assignment` allows only 1 row with `ended_at IS NULL` per `consult_id`, and allows reassigning after setting `ended_at`.
  - Asserts `content_release` composite FK rejects pointing to a `revision_id` with mismatched `content_id` or `locale`.
  - Asserts `case_study` CHECK rejects `source_type = 'CONSULTATION'` without both `consult_id` and `consent_id`.
  - **Review Focus #5 (Seed idempotency)**: Running `runSeed()` twice in a row succeeds without error and produces exact counts: 8 `tax_category`, 9 `service`, 6 `role`, 8 `EXAMPLE` `case_study`, 8 `GUIDE` contents, 9 `SERVICE` contents, 4 `policy_version` pairs (`ko`/`en`), and **0** `consultation` rows (V3.4 `sample` consultations never migrated).

- [ ] **Step 2: Run integration test against Docker PostgreSQL to verify it fails**
  Start `docker compose up -d db` and run `npx vitest run tests/integration/db-schema-and-seed.test.ts`.
  Expected: FAIL (missing `migrate.ts` / `seed.ts` / schema).

- [ ] **Step 3: Implement `drizzle/0000_init.sql`, `src/server/db/schema.ts`, `client.ts`, `migrate.ts`, `seed.ts`**
  - Define exact 27 tables and all CHECK/partial-unique/composite-FK/index rules from spec §6.1–6.2 in `drizzle/0000_init.sql` and mirror types in `src/server/db/schema.ts`.
  - `seed.ts` reads `docs/request/tax-guides.json` (read-only) and embeds the 9 services + 8 V3.4 example cases (`ko`/`en`, `source_type = 'EXAMPLE'`) + §14–15 draft policies (`ko`/`en`) + 6 roles (`INTAKE_MANAGER`, `TAX_ACCOUNTANT`, `REVIEWER`, `CONTENT_EDITOR`, `OPS_ADMIN`, `SYSTEM_ADMIN`), using `ON CONFLICT DO NOTHING` / upsert by natural code for full idempotency. Never imports V3.4 `sample` consultations.

- [ ] **Step 4: Run integration test and verify pass**
  Run: `npx vitest run tests/integration/db-schema-and-seed.test.ts`
  Expected: PASS (all constraints + double-seed idempotency verified).

- [ ] **Step 5: Commit**
  Commit: `feat(db): add 27-table postgresql schema, migrations, constraints, and idempotent seed`

---

### Task 3: Environment Validation, Core Security Primitives, Audit Logger & Docker Adapters

**Files:**
- Create: `src/server/config/env.ts`, `src/server/http/response.ts`, `src/server/audit/audit-service.ts`
- Create: `src/server/security/password.ts`, `src/server/security/crypto.ts`, `src/server/security/rate-limit.ts`
- Create: `src/server/adapters/mail.ts`, `src/server/adapters/storage.ts`, `src/server/adapters/scanner.ts`
- Test: `tests/unit/security-and-env.test.ts`, `tests/integration/docker-adapters.test.ts`

**Interfaces:**
- Consumes: `src/server/db/client.ts`, `src/server/db/schema.ts`
- Produces:
  - `getEnv(): AppEnv` (throws `EnvValidationError` on missing/weak `APP_ENC_KEY` [32-byte hex], `APP_HMAC_SECRET` [≥32 chars], `DATABASE_URL`)
  - `validatePasswordPolicy(pw: string): ValidationResult`, `hashPassword(pw: string): Promise<string>` (Argon2id ≥19 MiB, t≥2, p≥1), `verifyPassword(hash: string, pw: string): Promise<boolean>`
  - `encryptField(plain: string): string`, `decryptField(cipher: string): string` (AES-256-GCM), `hmacSha256(purpose: string, value: string): string`, `timingSafeEqualHex(a: string, b: string): boolean`
  - `createRateLimiter()` → `checkAndConsume(key: string, limit: number, windowMs: number): { allowed: boolean; retryAfterSec: number }`
  - `writeAuditLog(input: AuditInput): Promise<void>` (auto-strips keys matching `password|otp|code|secret|body|mobile|email|token`)
  - `jsonOk(data, status?)`, `jsonError(code, message, status, fieldErrors?)` (always includes `requestId`)
  - `getMailProvider(): MailProvider`, `getFileStorage(): FileStorage`, `getMalwareScanner(): MalwareScanner`

- [ ] **Step 1: Write failing unit tests for env fail-fast, password policy, Argon2id, AES-256-GCM, audit redaction**
  Create `tests/unit/security-and-env.test.ts`:
  - **Review Focus #5 (Env fail-fast)**: `parseEnv({})` or short `APP_ENC_KEY` throws immediately.
  - Password policy rejects `<12` chars, `>128` chars, missing uppercase/lowercase/digit/ASCII special, spaces-only special; accepts valid 12+ char passwords.
  - `hashPassword('ValidPass123!')` called twice yields distinct Argon2id encoded hashes starting with `$argon2id$` and both verify `true`, wrong password returns `false`.
  - `encryptField` produces unique IV per call and round-trips via `decryptField`; tampered ciphertext throws.
  - `sanitizeAuditMetadata({ password: 'x', otp: '123456', body: 'secret', consultNo: 'HY-1' })` strips sensitive keys and keeps `consultNo`.

- [ ] **Step 2: Write failing integration test for Mailpit SMTP, MinIO private S3, and ClamAV EICAR scan**
  Create `tests/integration/docker-adapters.test.ts`:
  - Sends test email via `SmtpMailProvider` to `mailpit:1025` and verifies receipt via Mailpit HTTP API (`:8025/api/v1/messages`).
  - Uploads private buffer to `MinioFileStorage`, verifies `getObject` round-trip and `deleteObject`.
  - Scans clean buffer (`CLEAN`) and standard EICAR test string (`INFECTED`) via `ClamAvScanner` (if `clamav` container running; explicit assert on `INFECTED` status).

- [ ] **Step 3: Run tests to verify failure**
  Run: `npx vitest run tests/unit/security-and-env.test.ts`
  Expected: FAIL (modules missing).

- [ ] **Step 4: Implement env, security primitives, audit logger, response helper, and adapters**
  - Use `@node-rs/argon2` (`Algorithm.Argon2id`, `memoryCost: 19456`, `timeCost: 2`, `parallelism: 1`).
  - Use Node `node:crypto` (`randomBytes`, `createCipheriv('aes-256-gcm')`, `createHmac('sha256')`, `timingSafeEqual`).
  - Implement `SmtpMailProvider` (`nodemailer`), `S3FileStorage` (`@aws-sdk/client-s3`), `ClamAvScanner` (`node:net` INSTREAM protocol to `CLAMAV_HOST:3310`).

- [ ] **Step 5: Run unit & Docker adapter tests and verify pass**
  Run: `npx vitest run tests/unit/security-and-env.test.ts` and (with `docker compose up -d db mailpit minio clamav`) `npx vitest run tests/integration/docker-adapters.test.ts`
  Expected: PASS.

- [ ] **Step 6: Commit**
  Commit: `feat(security): add env validation, argon2id, aes-gcm, audit redaction, and smtp/s3/clamav adapters`

---

### Task 4: Email OTP Challenge Engine, Server Sessions, CSRF & Admin TOTP MFA

**Files:**
- Create: `src/server/security/otp.ts`, `src/server/security/session.ts`, `src/server/security/csrf.ts`, `src/server/security/totp.ts`
- Test: `tests/integration/otp-session-mfa.test.ts`

**Interfaces:**
- Consumes: `src/server/db/*`, `src/server/security/{crypto,rate-limit}.ts`, `src/server/adapters/mail.ts`
- Produces:
  - `issueOtpChallenge(params: { purpose, subjectRef, scopeConsultId?, ipHash }): Promise<{ challengeId: bigint; expiresAt: Date; rawCodeForMail: string }>` (60s resend cooldown, 5m TTL, 6-digit CSPRNG, HMAC stored)
  - `verifyOtpChallenge(params: { purpose, subjectRef, scopeConsultId?, code }): Promise<{ ok: true; challengeId: bigint } | { ok: false; reason: 'INVALID' | 'EXPIRED' | 'EXHAUSTED' }>`
  - `createSession(params: { subjectType, memberId?, guestId?, scopeConsultId?, authStage }): Promise<{ rawToken: string; csrfToken: string; sessionId: bigint }>`
  - `getSessionFromCookie(cookieStore): Promise<ActiveSession | null>`, `revokeSession(sessionId: bigint): Promise<void>`, `revokeAllMemberSessions(memberId: bigint, exceptSessionId?: bigint): Promise<void>`
  - `assertCsrfValid(request: Request, session: ActiveSession): void`
  - `generateTotpSetup(email: string): { secret: string; otpauthUrl: string; recoveryCodes: string[] }`, `verifyTotpCode(secret: string, code: string): boolean`

- [ ] **Step 1: Write failing integration tests covering OTP security, session lifecycle, CSRF & TOTP**
  Create `tests/integration/otp-session-mfa.test.ts`:
  - **Review Focus #2**: Issuing OTP enforces 60s resend cooldown; verifying wrong code increments `attempts`; after 5 wrong attempts even the correct code fails (`EXHAUSTED`); valid `LOGIN` OTP fails when verified with `purpose: 'REGISTER'` or different `subjectRef` or mismatched `scopeConsultId`; valid OTP succeeds once and fails on replay (`TC10`).
  - Session creation stores only `token_hash`, resolves via `getSessionFromCookie`, and fails immediately after `revokeSession` or `revokeAllMemberSessions`.
  - `assertCsrfValid` rejects missing/wrong `X-CSRF-Token` or cross-origin `Origin` header.
  - `verifyTotpCode` accepts current valid 6-digit TOTP and rejects invalid/expired code; recovery code works once and marks `used_at`.

- [ ] **Step 2: Run test to verify failure**
  Run: `npx vitest run tests/integration/otp-session-mfa.test.ts`
  Expected: FAIL.

- [ ] **Step 3: Implement `otp.ts`, `session.ts`, `csrf.ts`, `totp.ts`**
  - Use `crypto.randomInt(0, 1_000_000).toString().padStart(6, '0')` for CSPRNG OTP.
  - Session cookie name: `heyum_session`, `HttpOnly: true`, `SameSite: 'lax'`, `Secure: env.COOKIE_SECURE`, `Path: '/'`.
  - TOTP via `otpauth` (SHA1, 6 digits, 30s period, ±1 window); recovery codes 10-char CSPRNG stored as HMAC-SHA256 in `staff_recovery_code`.

- [ ] **Step 4: Run test to verify pass**
  Run: `npx vitest run tests/integration/otp-session-mfa.test.ts`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit: `feat(auth): implement otp challenge, db-backed sessions, csrf, and admin totp mfa`

---

### Task 5: Member Auth, Password Reset, Admin Auth/MFA & RBAC Guards (`/api/v1/auth/**`, `/api/v1/admin/auth/**`)

**Files:**
- Create: `src/server/auth/schemas.ts`, `src/server/auth/member-auth-service.ts`, `src/server/auth/admin-auth-service.ts`, `src/server/auth/guards.ts`
- Create: `src/app/api/v1/auth/challenge/route.ts`, `src/app/api/v1/auth/register/route.ts`, `src/app/api/v1/auth/login/route.ts`, `src/app/api/v1/auth/verify/route.ts`, `src/app/api/v1/auth/logout/route.ts`, `src/app/api/v1/me/route.ts`
- Create: `src/app/api/v1/auth/password-reset/request/route.ts`, `src/app/api/v1/auth/password-reset/confirm/route.ts`
- Create: `src/app/api/v1/admin/auth/login/route.ts`, `src/app/api/v1/admin/auth/mfa/setup/route.ts`, `src/app/api/v1/admin/auth/mfa/verify/route.ts`
- Test: `tests/integration/auth-api.test.ts`

**Interfaces:**
- Consumes: Task 2 (`db`), Task 3 (`password`, `crypto`, `audit`, `mail`), Task 4 (`otp`, `session`, `csrf`, `totp`)
- Produces:
  - `requireMemberSession(req): Promise<MemberContext>`
  - `requireAdminSession(req, allowedRoles: RoleCode[]): Promise<AdminContext>` (enforces `authStage === 'ACTIVE'`, `mfaVerifiedAt != null`, `staff.active === true`, role intersection)
  - `assertNoRoleConflict(roles: RoleCode[]): void` (blocks `SYSTEM_ADMIN` + `TAX_ACCOUNTANT`)
  - Auth REST endpoints matching spec §7.2

- [ ] **Step 1: Write failing integration tests covering `TC09`, `TC10`, password reset, and Admin MFA/RBAC**
  Create `tests/integration/auth-api.test.ts`:
  - **TC09 & Review Focus #1**: Rejects missing required consent (`TERMS` or `MEMBER_PRIVACY`), duplicate email/`login_id` (case-insensitive), missing/under-14 `birthDate`, invalid mobile format, weak password, mismatched `passwordConfirm`. Confirms `passwordConfirm` is not stored, `mobile_cipher` is encrypted, `consent_record` rows created with active `policy_id`.
  - **Login + OTP**: Valid email+password triggers `LOGIN` OTP; invalid email and wrong password return identical generic error (no account enumeration); verifying OTP sets `HttpOnly` session cookie and `GET /api/v1/me` returns member DTO without exposing `password_hash` or `mobile_cipher`.
  - **Password Reset**: `POST /api/v1/auth/password-reset/request` always returns generic `200` regardless of email existence; `confirm` enforces password policy and revokes all existing sessions.
  - **Admin MFA & RBAC**: Unverified MFA session (`PENDING_MFA_SETUP` / `PENDING_MFA_VERIFY`) gets `403` on protected admin routes; completing `/admin/auth/mfa/setup` or `/verify` grants access only to matching `RoleCode`; `assertNoRoleConflict(['SYSTEM_ADMIN', 'TAX_ACCOUNTANT'])` throws.

- [ ] **Step 2: Run test to verify failure**
  Run: `npx vitest run tests/integration/auth-api.test.ts`
  Expected: FAIL.

- [ ] **Step 3: Implement auth schemas, services, guards, and Route Handlers**
  - Member registration: validate 6 required fields + age ≥14 + 2 required consents + verify `REGISTER` OTP → insert `member` + `consent_record` + `audit_log` in single transaction.
  - Member login: rate-limited email+password verify → issue `LOGIN` OTP (sent via `MailProvider` to Mailpit in Docker, never returned in response body!) → `POST /api/v1/auth/verify` completes OTP and sets session cookie.
  - Admin login: email+password verify + `staff.active` check → issue `PENDING_MFA_SETUP` (if `mfa_enabled_at IS NULL`) or `PENDING_MFA_VERIFY` session → setup/verify TOTP upgrades session to `ACTIVE` + `mfa_verified_at`.

- [ ] **Step 4: Run test to verify pass**
  Run: `npx vitest run tests/integration/auth-api.test.ts`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit: `feat(auth): implement member signup/login/otp/reset and admin totp mfa rbac apis`

---

### Task 6: Public Content Read Service, Bilingual i18n, Safe Redirect & Public APIs

**Files:**
- Create: `messages/ko.json`, `messages/en.json`
- Create: `src/i18n/locale.ts`, `src/i18n/dictionary.ts`, `src/i18n/safe-redirect.ts`, `src/proxy.ts`
- Create: `src/server/content/public-read-service.ts`
- Create: `src/app/api/v1/services/route.ts`, `src/app/api/v1/services/[code]/route.ts`, `src/app/api/v1/guides/route.ts`, `src/app/api/v1/guides/[code]/route.ts`, `src/app/api/v1/cases/route.ts`, `src/app/api/v1/cases/[id]/route.ts`, `src/app/api/v1/public-consultations/route.ts`, `src/app/api/v1/schedules/route.ts`, `src/app/api/v1/policies/[kind]/route.ts`, `src/app/api/v1/locale/route.ts`
- Test: `tests/integration/public-content-api.test.ts`

**Interfaces:**
- Consumes: Task 2 (`db`, seeded `content`/`content_revision`/`content_release`/`case_study`/`tax_schedule`/`policy_version`)
- Produces:
  - `sanitizeReturnTo(input: string | null | undefined, fallback?: string): string` (only allows relative `/` paths, blocks `//`, `http:`, `javascript:`)
  - `getServerLocale(): Promise<'ko' | 'en'>`, `getMessages(locale: 'ko' | 'en'): Messages`
  - `listPublicServices(locale)`, `getPublicService(code, locale)`, `listPublicGuides(locale)`, `getPublicGuide(code, locale)`, `listPublicCases({ locale, category, q, page, size })`, `getPublicCase(id, locale)`, `listPublicSchedules(locale)`, `getActivePolicy(kind, locale)` — every DTO includes `isFallbackLocale: boolean` and excludes raw `consult_id` / `consult_message`

- [ ] **Step 1: Write failing integration tests for public content isolation, fallback locale, search & safe redirect**
  Create `tests/integration/public-content-api.test.ts`:
  - Returns 9 seeded services and 8 seeded guides in both `ko` and `en`.
  - Returns 8 seeded `EXAMPLE` cases with category filter, bilingual keyword search `q`, and `404` on unknown ID (`TC18`).
  - Excludes any `DRAFT`/`REVIEWING`/`WITHDRAWN` case or content from list & detail (`TC19`), and never includes `consult_id` in case DTO.
  - When `en` release is absent for a published `ko` content item, returns `ko` release with `isFallbackLocale: true` (never unapproved `en` draft).
  - **Review Focus #3**: `sanitizeReturnTo('//evil.com')`, `sanitizeReturnTo('https://evil.com')`, `sanitizeReturnTo('javascript:alert(1)')` all return `'/'`; `sanitizeReturnTo('/consultations/apply?category=VAT&service=ecommerce')` preserves full query string.

- [ ] **Step 2: Run test to verify failure**
  Run: `npx vitest run tests/integration/public-content-api.test.ts`
  Expected: FAIL.

- [ ] **Step 3: Implement i18n dictionary, `safe-redirect.ts`, `proxy.ts`, `public-read-service.ts`, and public Route Handlers**
  - Populate `messages/ko.json` and `messages/en.json` with all UI strings aligned with V3.4 `index.html` (excluding AI Tax Assistant).
  - `proxy.ts` sets default `heyum_locale` cookie if missing and redirects unauthenticated `/admin/**` (except `/admin/login`) to `/admin/login`.
  - All list endpoints cap `size <= 50`.

- [ ] **Step 4: Run test to verify pass**
  Run: `npx vitest run tests/integration/public-content-api.test.ts`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit: `feat(content): add bilingual i18n, safe redirect, proxy guard, and public read apis`

---

### Task 7: `ui-ux-pro-max` Public Homepage Shell, V3.4 SVG Assets, Public Pages (`U01~U03`, `U05~U07`, `U09`) & Auth UI

**Files:**
- Create: `src/components/svg/TaxIcons.tsx`, `src/components/svg/TaxMotionCard.tsx`, `src/components/svg/CaseIllustration.tsx`
- Create: `src/components/layout/SingleRowHeader.tsx`, `src/components/layout/MegaMenu.tsx`, `src/components/layout/Footer.tsx`, `src/components/layout/SkipLink.tsx`, `src/components/layout/LocaleToggle.tsx`
- Create: `src/components/ui/Button.tsx`, `src/components/ui/Badge.tsx`, `src/components/ui/EmptyState.tsx`, `src/components/forms/FormField.tsx`, `src/components/forms/ErrorSummary.tsx`, `src/components/forms/PasswordInput.tsx`
- Create: `src/app/layout.tsx`, `src/app/(public)/page.tsx`, `src/app/(public)/services/page.tsx`, `src/app/(public)/services/[code]/page.tsx`, `src/app/(public)/guides/page.tsx`, `src/app/(public)/guides/[code]/page.tsx`, `src/app/(public)/consultations/page.tsx`, `src/app/(public)/consultations/apply/page.tsx`, `src/app/(public)/cases/page.tsx`, `src/app/(public)/cases/[id]/page.tsx`, `src/app/(public)/schedules/page.tsx`, `src/app/(public)/about/page.tsx`, `src/app/(public)/policies/[kind]/page.tsx`, `src/app/me/page.tsx`
- Create: `src/app/(auth)/login/page.tsx`, `src/app/(auth)/register/page.tsx`, `src/app/(auth)/password-reset/page.tsx`, `src/app/admin/login/page.tsx`
- Test: `tests/e2e/public-shell-and-auth.spec.ts`

**Interfaces:**
- Consumes: Task 5 (`/api/v1/auth/**`, `/api/v1/admin/auth/**`), Task 6 (`public-read-service`, `messages`, `locale`, `safe-redirect`)
- Produces:
  - Reusable `ui-ux-pro-max` accessible layout/form/SVG components used by Plan 2 & Plan 3
  - Live browsable public website + auth screens served via `nginx` (`http://localhost:8080`) in Full Docker Compose

- [ ] **Step 1: Implement reusable V3.4 SVG components, `ui-ux-pro-max` UI/form primitives & Global Layout**
  - Port 8 tax icons, pointer-responsive 3D motion cards (`motion-reduce:transform-none`), and 8 case editorial SVGs from `docs/request/index.html` into typed React components with explicit `width`/`height` and `aria-hidden="true"`.
  - `SingleRowHeader.tsx`: `max-w-[1680px]`, `flex-nowrap`, text-only 2-line brand (`세무회계 혜윰` / `HEYUM TAX & ACCOUNTING`), 8 nav items in exact spec order, horizontal scroll on narrow screens, `MegaMenu.tsx` rendered outside scroll container so never clipped, keyboard `Escape` + outside click + `aria-expanded`, `LocaleToggle`, account links, consultation CTA. **Zero logo images, zero favicon links.**
  - `FormField`, `PasswordInput` (show/hide toggle, `allow-paste`), `ErrorSummary` (focusable top summary linked to fields, inline blur validation, keep values on error, submit never pre-disabled — only `disabled` + `aria-busy` in flight).

- [ ] **Step 2: Implement public pages (`U01~U03`, `U05~U07`, `U09`) and auth pages (`/login`, `/register`, `/password-reset`, `/admin/login`)**
  - Server Components by default; `'use client'` only on interactive leaf nodes (`MegaMenu`, `LocaleToggle`, `TaxMotionCard`, `DocumentChecklist`, auth forms).
  - Service/guide/case CTAs link to `/consultations/apply?category=<code>&service=<code>` (with safe `returnTo` preservation through login).
  - Calculator service page (`tax-calculator`) renders preparation guidance + consultation CTA only (no automated calculator).
  - About page (`U07`) displays verified office address (`서울특별시 강남구 테헤란로77길 11-15, 5층 511호(삼성동)`).
  - Register & login pages include text-only `.auth-brand` (no logo), policy accordion (`GET /api/v1/policies/*`), 6 required fields, OTP verification step.

- [ ] **Step 3: Write Playwright E2E test (`tests/e2e/public-shell-and-auth.spec.ts`)**
  - **Review Focus #4 (`TC16`, `TC17`, `T07`)**:
    - At `1440x900` and `375x812`: header stays single-row (all nav links have equal `y` coordinate), megamenu opens without clipping and closes on `Escape`.
    - Across `/`, `/services`, `/guides`, `/cases`, `/login`, `/register`: `0` `<link rel="icon">`, `0` `/favicon.ico` tags, `0` brand `<img>` in header/footer/auth.
    - All 8 case categories render cards + SVG + detail + consultation CTA carrying `category` query.
    - All 9 services render + detail + consultation CTA carrying `service` query.
    - Language toggle switches `ko` ↔ `en` cleanly across nav, home, services, guides, cases.
  - **End-to-end Member Signup + Mailpit OTP + Login**: Register a fictional test member via `/register`, fetch the 6-digit OTP from Mailpit HTTP API, complete verification, log out, log back in with password + Mailpit OTP, confirm authenticated header state.

- [ ] **Step 4: Build & start Full Docker Compose stack and run full verification**
  Run:
  - `npm run typecheck`
  - `npm run lint`
  - `npx vitest run`
  - `docker compose up -d --build`
  - `docker compose exec web node dist/migrate.js && docker compose exec web node dist/seed.js` (or `npm run db:migrate && npm run db:seed`)
  - `npx playwright test tests/e2e/public-shell-and-auth.spec.ts` (against `http://localhost:8080`)
  Expected: All unit, integration, Docker health, and Playwright E2E checks PASS.

- [ ] **Step 5: Commit**
  Commit: `feat(ui): implement ui-ux-pro-max public pages, v3.4 svgs, auth ui, and verify full docker stack`

---

## Plan 1 Self-Review Notes
- Spec coverage: Covers Phase 1 (Foundation + Full Docker 7-service stack + 27-table DB + Seed), Phase 2 (Member/Admin Auth + OTP + TOTP MFA + RBAC), and Public Shell (`U01~U03`, `U05~U07`, `U09`) so `http://localhost:8080` is live and verifiable immediately. Phase 3~5 (Consultations, Guest, Files, Admin Ops, CMS/Publications/Cases workflows) → Plan 2; Phase 6~7 (Remaining UI, Purge/Backup, Full Acceptance `T01~TC21`) → Plan 3.
- Review Focus: All 5 high-risk failure modes pinned to concrete unit/integration/E2E tests in Tasks 2, 3, 4, 5, 6, 7.
- Consistency: Exact function signatures and table/role/endpoint names match `docs/superpowers/specs/2026-12-05-heyum-platform-design.md` and `AGENTS.md`.
