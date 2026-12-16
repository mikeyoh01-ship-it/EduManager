# V51 DB 및 OpenBao 보안 영향 검토

2026-12-16 · **운영 전환 보류** · 검토 대상은 로컬 후보 2종이다.

[PostgreSQL 17.12 및 pgBackRest 2.60.1](../../output/security-v51/1216-local/db-trixie-ssl/summary.json)의 심각 1행과 높음 66행은 고유 공지 20개다. [OpenBao 2.7.3](../../output/security-v51/1216-local/bao/summary.json)의 높음 2행은 고유 공지 1개다. 21개 모두 미종결이다. 다른 이미지와 중간·낮음·미분류 항목은 이번 검토 범위 밖이다.

## 배포 판단

1. **DB의 XML 처리 경로를 먼저 검토한다.** [Debian](https://security-tracker.debian.org/tracker/CVE-2026-6653)은 설치된 libxml2 2.12.7+dfsg+really2.9.14-2.1+deb13u3을 영향 버전으로 분류한다. 배포판의 낮은 우선순위와 Trivy의 심각 판정을 함께 기록하고 기존 차단 기준을 유지한다. PostgreSQL은 XML 지원 빌드다. 두 실행 파일에서 libxml2 연결을 확인했다. 백엔드 매퍼·마이그레이션·Java 소스에서 XMLPARSE, XMLTABLE, XPath, XML 형변환 등 직접적인 SQL 사용은 찾지 못했다. [백업 설정 예시](../ops/docker/pgbackrest.conf.example)는 로컬 저장소를 쓴다. 실제 DB 함수·확장, 관리용 쿼리, 백업 저장소와 외부 입력 경로는 미확인이다. 수정 패키지 반영 후 이관, 정렬, 암호화 백업 및 시점 복구를 재시험한다.
2. **OpenBao의 내장 모듈 두 계열을 모두 확인한다.** [제작사 공지](https://github.com/go-jose/go-jose/security/advisories/GHSA-mgcc-cww5-fp2q)는 RSA 키가 포함된 JWK 처리 시 과도한 CPU 사용 가능성을 설명한다. [검사 결과](../../output/security-v51/1216-local/bao/findings.csv)의 v3.0.5와 v4.1.4가 모두 해당한다. v4는 4.1.6에서 수정됐고 v3 수정 버전은 공지에 없다. 조회한 [OpenBao 배포 버전](https://github.com/openbao/openbao/releases/tag/v2.7.3)은 현재 후보와 동일하다. [앱 클라이언트](../backend/src/main/java/kr/co/eduinsoft/eduops/common/integration/OpenBaoTransitClient.java)는 AppRole 로그인과 Transit 암복호화를 호출한다. [격리 시험](../ops/docker/verify-openbao.ps1)은 AES 키와 역할별 권한을 사용한다. 운영 JWT·OIDC 인증 방식, JWK 처리 플러그인 및 접근 권한은 설정 예시만으로 확인할 수 없다. 제품 공급자의 영향 판정 또는 두 모듈의 수정·제거 근거를 확보하고 역할 분리와 키 복구를 재시험한다.
3. **나머지 공지는 설치 상태와 사용 경로를 구분한다.** 도구나 모듈이 있는 경우 실제 운영 작업·유지보수 스크립트에서 사용되는지 확인한다. 파일이 보이지 않은 경우에도 운영 이미지, 추가 설치 파일, 마운트와 동적 로딩을 확인해야 한다. [Compose](../ops/docker/compose.yaml)에서 DB와 OpenBao는 내부 data 네트워크에 있고 호스트 포트를 게시하지 않는다. 실제 배포의 접근 범위는 미검증이다.

## 공지별 근거

[DB 공지 원본](../../output/security-v51/1216-local/db-trixie-ssl/findings.csv)을 [Bookworm](../../output/security-v51/1216-local/db/findings.csv)의 심각·높음 공지 ID와 비교했다. 추가 8개는 두 검사 결과의 차이다. 각 공지 링크는 해당 배포판 또는 제작사 판정이다. Debian 추적기에서 20개 모두 Trixie의 영향 항목으로 표시됐다.

| 공식 공지 | Trivy | 행 수 | Bookworm 대비 | 관련 구성 요소 | 로컬 확인 |
|---|---|---:|---|---|---|
| [CVE-2026-6653](https://security-tracker.debian.org/tracker/CVE-2026-6653) | 심각 | 1 | 공통 | libxml2 · XML 내부 선언 처리 | 연결 확인 |
| [CVE-2025-69720](https://security-tracker.debian.org/tracker/CVE-2025-69720) | 높음 | 4 | 공통 | ncurses · infocmp | 도구 설치 |
| [CVE-2026-119373](https://security-tracker.debian.org/tracker/CVE-2026-119373) | 높음 | 1 | 추가 | SQLite · FTS5 병합 | 연결 미확인 |
| [CVE-2026-119374](https://security-tracker.debian.org/tracker/CVE-2026-119374) | 높음 | 1 | 추가 | SQLite · FTS5 삭제 | 연결 미확인 |
| [CVE-2026-119379](https://security-tracker.debian.org/tracker/CVE-2026-119379) | 높음 | 1 | 추가 | SQLite · 세션 변경 집합 | 연결 미확인 |
| [CVE-2026-16742](https://security-tracker.debian.org/tracker/CVE-2026-16742) | 높음 | 4 | 공통 | systemd · systemd-homed | 대상 파일 미발견 |
| [CVE-2026-24882](https://security-tracker.debian.org/tracker/CVE-2026-24882) | 높음 | 7 | 추가 | GnuPG · tpm2daemon | 대상 파일 미발견 |
| [CVE-2026-54369](https://security-tracker.debian.org/tracker/CVE-2026-54369) | 높음 | 1 | 공통 | libacl · 경로 기반 ACL 처리 | 연결 미확인 |
| [CVE-2026-74860](https://security-tracker.debian.org/tracker/CVE-2026-74860) | 높음 | 1 | 공통 | libxml2 · Python 바인딩 | 대상 파일 미발견 |
| [CVE-2026-76642](https://security-tracker.debian.org/tracker/CVE-2026-76642) | 높음 | 9 | 추가 | util-linux · 마운트 후처리 | 도구 설치 |
| [CVE-2026-78408](https://security-tracker.debian.org/tracker/CVE-2026-78408) | 높음 | 9 | 추가 | util-linux · nsenter | 도구 설치 |
| [CVE-2026-78409](https://security-tracker.debian.org/tracker/CVE-2026-78409) | 높음 | 9 | 추가 | util-linux · 하위 디렉터리 마운트 | 도구 설치 |
| [CVE-2026-78410](https://security-tracker.debian.org/tracker/CVE-2026-78410) | 높음 | 9 | 추가 | util-linux · 제한된 바인드 마운트 | 도구 설치 |
| [CVE-2026-86138](https://security-tracker.debian.org/tracker/CVE-2026-86138) | 높음 | 1 | 공통 | libxml2 · 한정 이름 사전 | 연결 확인 |
| [CVE-2026-86140](https://security-tracker.debian.org/tracker/CVE-2026-86140) | 높음 | 1 | 공통 | libxml2 · 요소 유효성 검사 | 연결 확인 |
| [CVE-2026-86142](https://security-tracker.debian.org/tracker/CVE-2026-86142) | 높음 | 1 | 공통 | libxml2 · XPointer | 연결 확인 |
| [CVE-2026-86143](https://security-tracker.debian.org/tracker/CVE-2026-86143) | 높음 | 1 | 공통 | libxml2 · 출력 처리 | 연결 확인 |
| [CVE-2026-86144](https://security-tracker.debian.org/tracker/CVE-2026-86144) | 높음 | 1 | 공통 | libxml2 · XInclude | 연결 확인 |
| [CVE-2026-91094](https://security-tracker.debian.org/tracker/CVE-2026-91094) | 높음 | 1 | 공통 | dpkg · dpkg-source | 대상 파일 미발견 |
| [CVE-2026-9538](https://security-tracker.debian.org/tracker/CVE-2026-9538) | 높음 | 4 | 공통 | Perl · Archive::Tar | 모듈 설치 |
| [CVE-2026-116587](https://github.com/go-jose/go-jose/security/advisories/GHSA-mgcc-cww5-fp2q) | 높음 | 2 | 별도 | OpenBao · go-jose v3·v4 | 내장 확인 |

## 확인 범위와 재검토 조건

- 외부 네트워크를 차단한 읽기 전용 컨테이너에서 두 이미지 ID를 위 보고서와 대조했다. DB는 pg_config, postgres와 pgbackrest의 ldd, dpkg-query를 사용했다. OpenBao는 실행 버전과 기존 Go 모듈 검사 결과를 대조했다.
- 두 DB 실행 파일에서 libsystemd 연결은 확인했지만 systemd-homed 실행 파일은 패키지 목록에서 찾지 못했다. libxml2.py, libxml2mod 공유 모듈, tpm2daemon, dpkg-source도 미발견이다. SQLite와 libacl은 설치돼 있으나 두 실행 파일의 ldd 결과에는 없었다. infocmp, mount, nsenter, Archive/Tar.pm은 설치돼 있다.
- 운영 전에는 승인 대상 이미지 ID, 공급자 판정, 운영 사용 경로, 재검사 결과 및 승인자를 기록한다. 이번 검토에서는 검사 제외 규칙, CI 임계값, 운영 구성, DB 스키마를 변경하지 않았다.
