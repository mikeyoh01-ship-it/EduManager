# V3.0 개발 환경·설치·배포·운영 가이드
2026-12-07 | Rocky Linux 9 / 단일 운영 서버 + 분리 백업 | 실행 전 환경별 검토 필요

## 1. 준비 및 설치 순서
새 서버 기준 예시이며 기존 운영 서버에 그대로 실행 금지. 관리자/root와 서비스 계정 구분. `edu.example.com`, `<...>` 등은 실제 값으로 교체. 실제 DNS/IP/스토리지/비밀번호 미제공으로 자동 설치 스크립트는 작성하지 않음. 모든 설치 패키지는 승인 저장소 및 서명/체크섬 검증. CPU x86_64 가정, ARM은 해당 RPM 선택. 패키지 버전·repository·unit 이름은 설치 전에 확인. 초기 4~8코어/16GB/SSD500GB, 별도 백업 장치. 운영서버 1대는 HA 아님. 데이터/첨부/키 복구를 반드시 시험한다.

```bash
cat /etc/os-release; uname -m; lsblk; df -h; free -h
sudo dnf upgrade --refresh
sudo timedatectl set-timezone Asia/Seoul
sudo dnf install -y chrony firewalld httpd mod_ssl policycoreutils-python-utils dnf-plugins-core
sudo systemctl enable --now chronyd firewalld
sudo dnf config-manager --set-enabled crb
sudo dnf install -y epel-release
getenforce # Enforcing 유지
```
기존 SSH 접속이 끊기지 않도록 관리망 허용을 먼저 확인하고 방화벽 설정. 공개 포트는 80/443만, SSH는 관리 CIDR만 허용. `firewall-cmd --get-active-zones` 확인 후 해당 zone에서 SSH 정책 적용. 내부 8080/5432/8200/9090/3000/9100/9187/관리포트 외부 허용 금지. SELinux 비활성화 금지. 시스템 시간 동기화 및 디스크 암호화(특히 임시파일/swap) 구성. 운영 업데이트는 사전 테스트 및 재부팅 계획에 따라 적용.

## 2. Java 및 PostgreSQL
Adoptium 공식 RPM repo 등록 안내 https://adoptium.net/installation/linux 에 따라 Rocky/RHEL9용 repo 및 키를 검증 후 등록.
```bash
sudo dnf install -y temurin-21-jdk
java -version
readlink -f $(command -v java)
```
PostgreSQL 공식 PGDG repository RPM은 https://www.postgresql.org/download/linux/redhat/ 에서 OS9/아키텍처 선택 후 설치. 배포판 모듈과 혼용 금지.
```bash
sudo dnf -qy module disable postgresql
sudo dnf install -y postgresql17-server postgresql17-contrib postgresql17
# 신규 빈 데이터 디렉터리에서만 실행
sudo /usr/pgsql-17/bin/postgresql-17-setup initdb
sudo systemctl enable --now postgresql-17
sudo -u postgres psql -c 'SHOW data_directory;'
```
`postgresql.conf` 예시 (16GB 서버 공유 자원 고려, 실제 측정 후 조정):
```conf
listen_addresses = '127.0.0.1'
port = 5432
max_connections = 80
shared_buffers = '2GB'
effective_cache_size = '6GB'
work_mem = '8MB'
maintenance_work_mem = '256MB'
password_encryption = 'scram-sha-256'
timezone = 'UTC'
log_statement = 'none'
log_parameter_max_length = 0
log_parameter_max_length_on_error = 0
```
pg_hba.conf: 기존 postgres 로컬 peer 유지, 업무 DB·역할·127.0.0.1/32 한정 scram-sha-256. trust/0.0.0.0/0 금지. 우선순위 검토. 설정 변경 후 restart 또는 reload, 접속 시험. DB 역할 예시:
```sql
CREATE ROLE edu_owner NOLOGIN;
CREATE ROLE edu_migrate LOGIN NOINHERIT;
GRANT edu_owner TO edu_migrate;
CREATE ROLE edu_app LOGIN;
CREATE DATABASE eduops OWNER edu_owner;
REVOKE CONNECT ON DATABASE eduops FROM PUBLIC;
GRANT CONNECT ON DATABASE eduops TO edu_app, edu_migrate;
```
psql `\password edu_migrate` 및 `\password edu_app`으로 비밀을 안전하게 입력. 마이그레이션은 `SET ROLE edu_owner` 권한에서 실행, Flyway schema history와 baseline SQL의 schema 생성 충돌 방지(초기 migration이 edu schema를 생성하거나 Flyway가 먼저 생성하는 경우 `CREATE SCHEMA IF NOT EXISTS`로 정리). `edu_app`에는 edu 스키마 USAGE, 승인된 테이블/컬럼의 SELECT/INSERT/UPDATE 및 필요한 sequence 권한만 개별 부여. 금융 삭제/DDL/감사 변경 금지. 민감 테이블의 직접 읽기는 보안 모듈 전용 DB 역할/데이터소스로 분리 권장. PUBLIC schema CREATE 및 함수 권한 점검. 초기 SQL은 실행 전 staging에서 검증하고 역할별 grant migration 별도 작성. DB 내 테스트 비밀번호 삽입 금지.

## 3. OpenBao
공식 설치 https://openbao.org/docs/install/ ; EPEL 또는 공식 서명 RPM. `dnf info openbao` 확인 후 설치, 패키지 service/config 위치 확인.
```bash
sudo dnf install -y openbao
systemctl cat openbao
```
예시 HCL(경로/서비스 계정/인증서 이름 확인 후 적용):
```hcl
ui = false
api_addr = "https://127.0.0.1:8200"
cluster_addr = "https://127.0.0.1:8201"
storage "raft" {
  path = "/var/lib/openbao/raft"
  node_id = "eduops-1"
}
listener "tcp" {
  address = "127.0.0.1:8200"
  tls_cert_file = "/etc/openbao/tls/server.crt"
  tls_key_file = "/etc/openbao/tls/server.key"
}
```
사내 CA로 발급한 IP SAN 127.0.0.1 인증서 또는 DNS SAN과 동일한 loopback 이름 사용. Java truststore에 해당 CA 신뢰. TLS 검증 우회 금지. raft 경로 0700 OpenBao 서비스 소유, TLS 키 읽기 제한, swap 암호화/프로세스 swap 제한. HCL 검증 후 `systemctl enable --now openbao`. 초기화는 보안 관리자가 한 번만 실시, 5개 share/3개 threshold 등 조직 정책 승인, 복구 share와 root 토큰은 분리 오프라인 보관. 명령 출력이 터미널 로그/작업 기록에 남지 않도록 통제.
```bash
export BAO_ADDR=https://127.0.0.1:8200
export BAO_CACERT=/path/to/internal-ca.crt
bao operator init -key-shares=5 -key-threshold=3
# 3명의 관리자가 각각 안전한 프롬프트로 share 입력
bao operator unseal
bao status
# 초기 관리자 인증은 보안 콘솔에서 진행
bao secrets enable transit
bao write -f transit/keys/payee-rrn type=aes256-gcm96
bao write -f transit/keys/payee-account type=aes256-gcm96
bao write -f transit/keys/payee-holder type=aes256-gcm96
bao write -f transit/keys/attachment-dek type=aes256-gcm96
bao auth enable approle
```
암호화 역할 정책 예시 `edu-encrypt.hcl`:
```hcl
path "transit/encrypt/payee-rrn" { capabilities = ["update"] }
path "transit/encrypt/payee-account" { capabilities = ["update"] }
path "transit/encrypt/payee-holder" { capabilities = ["update"] }
path "transit/encrypt/attachment-dek" { capabilities = ["update"] }
```
Create separate encrypt-only and decrypt-only policies and AppRoles. Grant only the matching `transit/encrypt/<key>` or `transit/decrypt/<key>` paths plus `auth/token/renew-self` (update). Keep token TTL at or below 24 hours; the service renews and re-authenticates using protected config-tree files. SecretID issuance/expiry and rotation must support application restart and re-login. The API uses the key names above for account and account-holder data; resident-ID support remains disabled pending lawful-basis approval.

### 교육 증빙 파일 (V47)

복호화 역할에는 `transit/decrypt/attachment-dek`의 update 권한을 추가한다. 앱 계정만 접근할 수 있는 `/var/lib/eduops/files/course-evidence`에 암호문이 저장된다. 파일 이름은 증빙 UUID이며 실제 파일명은 권한이 있는 사용자의 목록에 표시하기 위해 DB에 보존한다. 이 디렉터리를 Apache 정적 경로에 연결하지 않는다.

운영 전 합성 파일로 등록, 다운로드, ClamAV 중단 시 차단, 백업 복구 후 원본 해시 일치를 확인한다. DB, 파일, 키 버전을 함께 대조한다. `retention_until`이 지난 파일은 목록과 다운로드에서 제외된다. 신규 증빙의 보존기간 자동 지정과 영구 파기는 별도 정책이 필요하다.

## 4. 로컬 개발 및 빌드
Windows/WSL에서 IntelliJ Java21 SDK, Maven Runner JDK21, Node24 LTS, PostgreSQL17 개발 DB, 격리된 OpenBao dev 환경(가상자료만). Git checkout 후 backend 및 frontend 개별 실행. Spring Initializr에서 Java21/Maven/JAR, Spring Boot 지원 4.x 및 MyBatis 대응 버전 선택. Boot 4.0.x baseline은 Web MVC starter(`spring-boot-starter-webmvc`), security, validation, actuator, micrometer-registry-prometheus, JDBC driver, mybatis-spring-boot-starter 4.0.x, poi-ooxml, flyway-core 및 flyway-database-postgresql. Boot BOM 관리 버전은 중복 지정 금지. POI 및 MyBatis는 버전 명시. Maven wrapper 생성 및 커밋, Node/npm 버전 기록. `npm create vite@latest frontend -- --template react-ts`는 새 프로젝트 초기화 시에만; 생성 결과 버전 검토 및 lockfile 확정. `npm install antd @tanstack/react-table echarts dayjs` 후 lockfile 커밋.
```bash
cd backend
./mvnw -v
./mvnw clean verify
# 개발 profile만, 별도 비밀 설정
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
# 별도 터미널
cd frontend
npm ci
npm run dev
npm run build
```
Vite 설정 예시:
```ts
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
export default defineConfig({plugins:[react()],server:{host:'127.0.0.1',port:5173,proxy:{'/api':'http://127.0.0.1:8080'}}});
```
운영 `application-prod.yml` 예시(비밀값은 외부 설정):
```yaml
server:
  address: 127.0.0.1
  port: 8080
  forward-headers-strategy: native
  servlet:
    session:
      timeout: 15m
      cookie:
        secure: true
        http-only: true
        same-site: lax
spring:
  datasource:
    url: jdbc:postgresql://127.0.0.1:5432/eduops?currentSchema=edu
    username: edu_app
    hikari:
      maximum-pool-size: 12
      minimum-idle: 2
  flyway:
    enabled: false # 전용 migration 단계에서 실행
  servlet:
    multipart:
      max-file-size: 5MB
      max-request-size: 8MB
  jackson:
    time-zone: Asia/Seoul
mybatis:
  mapper-locations: classpath*:mapper/**/*.xml
  configuration:
    map-underscore-to-camel-case: true
management:
  server:
    address: 127.0.0.1
    port: 8081
  endpoints:
    web:
      exposure:
        include: health,prometheus
  endpoint:
    health:
      show-details: never
```
첨부파일이 5MB 초과가 필요한 경우 별도 endpoint 제한 및 전체 multipart 상한을 조정(엑셀 5MB 앱 검증 유지). CSRF·권한·쿠키·프록시 헤더 검증은 실제 Spring Security 설정에서 구현. 운영 Tomcat은 별도 설치하지 않는다. DB 마이그레이션은 배포 전 전용 계정으로 실행하고 이전 버전 호환 전략(확장→전환→축소) 적용.

## 5. 디렉터리 및 systemd 배포
```bash
sudo useradd --system --home-dir /var/lib/eduops --shell /sbin/nologin eduops
sudo install -d -m 0755 /opt/eduops/releases /var/www/eduops/releases
sudo install -d -o eduops -g eduops -m 0700 /var/lib/eduops/files /var/lib/eduops/tmp
sudo install -d -o root -g eduops -m 0750 /etc/eduops
```
JAR/정적 dist는 root 또는 배포전용 계정만 쓰기. `/opt/eduops/current` 및 `/var/www/eduops/current`는 검증된 release 디렉터리 링크. `/etc/eduops/application-prod.yml` 및 credentials 권한 제한. 예시 `/etc/systemd/system/eduops.service`:
```ini
[Unit]
Description=Eduinsoft EDU Operations Manager
After=network-online.target postgresql-17.service openbao.service
Wants=network-online.target
Requires=postgresql-17.service
[Service]
Type=simple
User=eduops
Group=eduops
WorkingDirectory=/var/lib/eduops
Environment=SPRING_PROFILES_ACTIVE=prod
Environment=TZ=Asia/Seoul
Environment=SPRING_CONFIG_ADDITIONAL_LOCATION=file:/etc/eduops/
# spring configtree maps filenames to properties; actual secret paths provision separately
LoadCredential=spring.datasource.password:/etc/eduops/db-password
Environment=SPRING_CONFIG_IMPORT=optional:configtree:/run/credentials/eduops.service/
ExecStart=/usr/bin/java -Xms512m -Xmx2048m -jar /opt/eduops/current/app.jar
Restart=on-failure
RestartSec=5
TimeoutStopSec=45
UMask=0077
NoNewPrivileges=true
PrivateTmp=true
ProtectSystem=strict
ProtectHome=true
ReadWritePaths=/var/lib/eduops
[Install]
WantedBy=multi-user.target
```
OpenBao AppRole credential provisioning을 별도로 추가한 뒤 `systemctl daemon-reload; systemctl enable --now eduops`. OpenBao sealed 여부는 시작 전 점검, 민감 작업은 실패 폐쇄. health endpoint 확인 `curl -fsS http://127.0.0.1:8081/actuator/health`. `journalctl -u eduops -n 100`에서 민감 로그 없음을 점검. 실제 서비스 이름 및 java 경로 확인.

## 6. Apache 및 HTTPS
DNS가 서버로 연결되어야 한다. 외부 공개 DNS가 없거나 사내 전용이면 DNS-01을 사용하거나 조직 CA 정책 검토. 공개 서비스라도 가능하면 IP/접근망 제한. 예시 `/etc/httpd/conf.d/eduops.conf` (인증서 발급 후 HTTPS 적용):
```apache
<VirtualHost *:80>
 ServerName edu.example.com
 Redirect permanent / https://edu.example.com/
</VirtualHost>
<VirtualHost *:443>
 ServerName edu.example.com
 SSLEngine on
 SSLCertificateFile /etc/letsencrypt/live/edu.example.com/fullchain.pem
 SSLCertificateKeyFile /etc/letsencrypt/live/edu.example.com/privkey.pem
 DocumentRoot /var/www/eduops/current
 ProxyRequests Off
 ProxyPreserveHost On
 RequestHeader unset X-Forwarded-For
 RequestHeader unset X-Forwarded-Proto
 RequestHeader unset X-Forwarded-Host
 RequestHeader set X-Forwarded-Proto "https"
 ProxyPass /api/ http://127.0.0.1:8080/api/ connectiontimeout=5 timeout=60
 ProxyPassReverse /api/ http://127.0.0.1:8080/api/
 <Directory /var/www/eduops/current>
  Options -Indexes +FollowSymLinks
  AllowOverride None
  Require all granted
  FallbackResource /index.html
 </Directory>
 <LocationMatch "^/(actuator|internal)(/|$)">
  Require all denied
 </LocationMatch>
 Header always set X-Content-Type-Options "nosniff"
 Header always set Referrer-Policy "same-origin"
 # CSP는 React/AntD/ECharts 동작 검증 후 nonce/정책 적용; HSTS는 HTTPS 확인 후 활성화
 ErrorLog logs/eduops_error.log
 CustomLog logs/eduops_access.log combined
</VirtualHost>
```
API URI에는 개인정보를 넣지 않는다. 요청 body/헤더 로그 금지. `httpd -M`으로 proxy/proxy_http/headers/ssl 확인. SELinux 파일 context 설정:
```bash
sudo semanage fcontext -a -t httpd_sys_content_t '/var/www/eduops(/.*)?'
sudo restorecon -Rv /var/www/eduops
sudo setsebool -P httpd_can_network_connect on
sudo apachectl configtest
sudo systemctl enable --now httpd
```
httpd_can_network_connect는 광범위 허용이므로 방화벽/정책 검토 후 필요 최소 커스텀 SELinux 정책으로 강화 가능. 인증서 최초 발급은 HTTP vhost를 먼저 구성하고 실제 도메인 검증 후 진행. EPEL에서 `dnf info certbot python3-certbot-apache` 확인 후 설치. `sudo certbot --apache -d edu.example.com` 또는 DNS 플러그인 사용. 생성된 vhost 중복을 제거하고 최종 configtest/reload. `certbot renew --dry-run`, `systemctl list-timers`에서 갱신 타이머 확인. HSTS는 정상 TLS 확인 후. HTTP/HTTPS 허용은 실제 zone 지정 및 관리망 유지 후 `firewall-cmd --permanent --add-service=http` 및 https, reload. certbot DNS 인증정보 보호. 외부에서 포트 스캔 및 직접 API 인증 검사.

## 7. ClamAV / Fail2ban
EPEL의 패키지 제공 확인: `dnf search clamav`, `dnf search fail2ban`. 일반적으로 clamav/clamd/clamav-update 및 fail2ban/firewalld 연동 패키지 설치. `rpm -ql`과 `systemctl list-unit-files | grep -E 'clam|fresh|fail2ban'`으로 실제 서비스 확인. 최신 signature 업데이트, clamd 로컬 소켓만 노출, 전용 그룹·디렉터리 권한, 스캔 제한 및 timeout 설정. 앱 업로드 스캔 실패/미확인 시 저장 거부. EICAR 테스트 파일은 격리 개발환경에서 검증. Fail2ban은 SSH와 애플리케이션의 안전한 인증 실패 이벤트를 감시하도록 jail/filter 구성; 실제 로그 형식과 `fail2ban-regex` 검증 전 활성화 금지. 5회 실패 정책은 앱에서 별도 적용. 프록시 IP 신뢰 경계 검증; 관리망 allowlist, 오탐 및 차단 해제 절차. `fail2ban-client status`로 점검.

## 8. pgBackRest 및 restic
공식 RHEL 가이드 https://pgbackrest.org/user-guide-rhel.html. 운영·별도 백업 서버에서 동일 호환 pgBackRest 버전 설치, 전용 SSH 계정/키/host key 검증 또는 공식 TLS 원격 repo. 운영 계정의 백업 삭제권한 최소화 및 백업측 immutable/offline 복제. 예시 pgbackrest.conf(운영 서버):
```ini
[global]
repo1-host=backup.example.internal
repo1-host-user=pgbackrest
repo1-path=/srv/backup/pgbackrest
repo1-retention-full=5
repo1-retention-diff=14
repo1-cipher-type=aes-256-cbc
# repo1-cipher-pass는 보호된 설정으로 별도 공급
[eduops]
pg1-path=/var/lib/pgsql/17/data
```
실제 `SHOW data_directory` 값 사용. 백업측 repo 소유권/암호 설정/SSH 구성은 공식 remote repository guide 따라 설정(같은 cipher 설정 및 stanza). PostgreSQL conf:
```conf
archive_mode = on
archive_command = 'pgbackrest --stanza=eduops archive-push %p'
archive_timeout = '300s'
```
archive_mode 변경은 restart 필요. 설정 후 권한·원격 repo 검증:
```bash
sudo -u postgres pgbackrest --stanza=eduops stanza-create
sudo -u postgres pgbackrest --stanza=eduops check
sudo -u postgres pgbackrest --stanza=eduops --type=full backup
sudo -u postgres pgbackrest --stanza=eduops info
```
주간 full, 일간 diff 및 지속 WAL; systemd timer 사용, 실패 경보. WAL archive 실패/디스크 증가 감시. 보존 5 full 주기 및 14 diff는 초기 제안, 법적 파기 및 30일 목표와 조정. RPO 15분 목표는 WAL archive 지연 실측 후 확정. 복구 시 별도 격리 서버의 빈 PGDATA에 restore, production data 덮어쓰기 금지, PITR 목표 시각과 timeline 지정, 복구 검증 후 절체.

restic은 별도 백업 저장소의 SFTP 등으로 운영파일/설정/암호화 증빙/일관된 OpenBao raft snapshot 백업. `restic -r sftp:backupuser@backup.example.internal:/srv/backup/restic init`은 새 repo만. RESTIC_PASSWORD_FILE 권한 0600 및 독립 보관, SSH host key 확인. `bao operator raft snapshot save /protected/snapshot/eduops.snap`는 별도 운영 토큰/보호 경로 사용. 원본 raft 실행 디렉터리 복사만으로 복구하지 않는다.
```bash
restic -r "$RESTIC_REPOSITORY" backup /var/lib/eduops/files /protected/snapshot /etc/eduops /etc/httpd/conf.d
restic -r "$RESTIC_REPOSITORY" snapshots
restic -r "$RESTIC_REPOSITORY" check
```
설정과 비밀파일 백업의 접근 권한 분리; root/복구 키는 별도 오프라인 보관. 첨부는 불변 파일 ID 및 삭제 유예, DB 복구 시점과 파일 snapshot 일관성 검증. 백업 파일 암호화에도 개인정보 보존정책 적용. 보존/prune은 별도 백업 관리자 승인 후 실행. 일간 및 키 생성/회전 직후 snapshot, 월 1회 격리 복구 시험. OpenBao snapshot과 unseal 키를 먼저 확보/복원하고 DB PITR, 첨부 복원, 참조 일치 검사, 암호화/복호화 확인 후 서비스 공개. 파일/키 RPO 24h, RTO 4h는 실측 목표.

## 9. 모니터링
Prometheus/Node Exporter/Postgres Exporter 공식 릴리스 검증 후 전용 계정으로 설치, 바이너리 root 소유, config/data 별도. Grafana OSS 공식 RPM repo 및 서명 확인 후 설치(`grafana` OSS 패키지), 기본 비밀번호 변경/공개 가입 차단, `http_addr=127.0.0.1`. Prometheus UI/Exporter/Actuator 모두 loopback. 관리자는 SSH tunnel 또는 별도 인증된 관리 vhost를 통해서만 접근. Postgres exporter는 최소 모니터링 권한(예: pg_monitor 별도 계정), 민감 테이블 읽기 권한 금지. 예시 prometheus.yml:
```yaml
global:
  scrape_interval: 30s
scrape_configs:
  - job_name: eduops
    metrics_path: /actuator/prometheus
    static_configs: [{targets: ['127.0.0.1:8081']}]
  - job_name: node
    static_configs: [{targets: ['127.0.0.1:9100']}]
  - job_name: postgres
    static_configs: [{targets: ['127.0.0.1:9187']}]
```
Actuator 접근은 loopback 관리 포트와 전용 인증 정책에 한정. systemd service는 각 패키지 제공 unit 또는 별도 User/Group, ExecStart, Restart=on-failure, read-only 설정 및 data 경로만 write 허용. Prometheus 실행 옵션 `--web.listen-address=127.0.0.1:9090 --config.file=/etc/prometheus/prometheus.yml --storage.tsdb.path=/var/lib/prometheus --storage.tsdb.retention.time=30d`. Node exporter `--web.listen-address=127.0.0.1:9100`. Grafana Alerting 또는 Alertmanager를 이용해 down, HTTP 5xx, latency, 디스크 80/90%, JVM/DB pool, WAL 지연, 백업 실패, OpenBao sealed, 인증서 만료, ClamAV signature 노후 경보. 임계값은 초기 제안이며 민감 값 metric label 금지. 자체 서버 down 탐지는 별도 백업 서버/관리망 외부 체크 필요.

## 10. 배포 및 롤백
1. staging에서 CI 빌드/DB migration/권한/회귀/취약점/복구 시험. release ID·JAR·dist·SQL·SBOM·SHA256 확정.
2. 운영 백업 및 복구점 확인, 사용자 공지/쓰기 중지. Flyway 전용 계정으로 migration 실행(기존 스키마와 신규 install 구분). 비가역 변경 사전 승인.
3. `/opt/eduops/releases/<release>/app.jar`, `/var/www/eduops/releases/<release>/`에 파일 배치 및 SELinux context 검증. 원자적 심볼릭 링크 교체(`ln -s ... current.new` 후 `mv -Tf current.new current`, 같은 filesystem), 백엔드 restart. 프론트/백엔드 버전 호환 확인.
4. health, HTTPS, 로그인, 목록, 정산 지연, 권한, Excel sample, 암호화 테스트용 가상 데이터 확인. 외부 공개 전 초기 관리자 변경, 모의 계정 미존재 확인. 서비스 공개 후 모니터링.
5. 실패 시 이전 release 링크 복원 및 restart. DB 변경이 이전 버전 비호환이면 단순 JAR rollback 금지; 사전 확정한 migration 복구/PITR 절차 및 배포 이후 데이터 보존 방안 적용. 사고 기록 및 재검증.

운영 체크: 일간 서비스/백업/WAL/용량/키상태; 주간 오류/보안패치/인증실패; 월간 격리 복구, 계정·권한 및 감사 검토; 분기별 의존성 및 라이선스/SBOM, 세무정책 및 보존 정책 점검. 모든 명령은 가이드 예시이며 실제 Rocky 서버에서 실행 검증하지 않았다. 도메인/인증서/백업 호스트/키 복구 담당자가 미확정이다.

### Native production configuration for sensitive account operations
For the Spring `prod` profile, OpenBao is enabled and the CA defaults to `/etc/eduops/secrets/bao-ca.crt`; set `EDUOPS_SECRETS_DIR` to the protected systemd credential directory when using `LoadCredential`. Supply config-tree files named `eduops.bao.encryption-role-id`, `eduops.bao.encryption-secret-id`, `eduops.bao.decryption-role-id`, and `eduops.bao.decryption-secret-id`. Transit key names are configured as `payee-rrn`, `payee-account`, and `payee-holder`; create only the account/holder keys for the currently implemented payee API. Use separate short-lived renewable encrypt/decrypt AppRoles and allow only the corresponding Transit paths plus token self-renewal. Access requires explicit role permission and per-user/per-payee/action scope; grant management uses PAYEE_SECURE_SCOPE:MANAGE and starts unassigned. `EDUOPS_PAYEE_SECURE_ENABLED` defaults to false; enable only after assigning required permissions and scopes explicitly.

The account API appends account-number and holder ciphertext revisions; it does not accept resident registration numbers. Reveal requires current-password reauthentication and a purpose code, is audited, and returns no-store. V4 grants selected secure-table columns; V5 adds the empty deny-by-default per-user scope table. V6 adds course create idempotency and scoped course master/revision grants. Before rollback, disable affected routes; retain audit, course, and revision records. Dropping V6 removes course retry-key state and revokes its runtime grants; handle V5 and V4 rollback separately. Payee revision data is retained.

## 기존 교재 결제 연결 이관 (V19)

이미 DB에 저장된 `payment`, `payable`, `payment_allocation`을 교재현황 결제 이력에 연결한다. 실제 입금·이체 증빙을 대조한 기존 확정 결제만 배치에 넣는다. 외부 엑셀에서 새 결제나 배분을 생성하는 도구와 별개이며, 교재 외 배분이 섞인 결제, 취소·정정된 결제, 맵핑 미확정 행은 별도 검토한다.

1. 보호된 운영 경로에서 읽기 전용 원본의 SHA-256을 계산한다. 한 원본과 한 승인 범위마다 배치 UUID를 부여하고, 확인한 결제 건수와 총 결제액을 원 단위 정수로 기록한다. 결제액은 미배분액을 포함한 원 결제 금액이다.
2. 헤더를 `payment_id,organization_id,source_locator,source_amount`로 한 UTF-8 및 LF 파일을 작성한다. 첫 두 값은 기존 DB의 결제 및 기관 UUID다. 세 번째 값은 원본의 숫자 시트 순번과 행 번호를 `1:2`처럼 기록한다. 네 번째 값은 해당 원본에서 확인한 미배분액 포함 결제액이다. 1~18자리 양의 정수로 입력하며 쉼표·선행 0·소수는 허용하지 않는다. 원본에 소수가 있으면 원문을 보존하고 검토를 보류한다. 한 결제당 대표 원본 위치 한 행을 사용한다. 같은 결제의 다른 증빙 위치와 미매칭 행은 보호된 원본 대조표에서 관리한다. 파일에 고객명, 계좌, 이체 참조번호, 자유 텍스트를 넣지 않는다. 이미 적용된 3열 배치는 재실행 시 원래 파일과 승인 해시를 유지한다. 미적용 3열 파일은 원본 금액을 추가하고 미리보기와 승인을 다시 진행한다.
3. 현재 DB에 V19를 적용한 후, 승인된 마이그레이션 연결에서 아래 명령을 미리보기 모드로 실행한다. 접속 설정은 조직의 승인된 libpq 서비스와 보호된 인증 파일을 사용한다. 기존 설치의 `edu_migrate` 연결은 서비스의 libpq `options=-c role=edu_owner` 설정으로 소유자 역할을 사용한다. Native 환경은 PostgreSQL 클라이언트가 설치된 운영 도구 호스트에서 실행한다. 컨테이너 환경에서도 Docker 내부 테스트와 동일하게 PostgreSQL 클라이언트가 있는 운영 도구 환경에서 실행할 수 있다.

```bash
bash ops/migration/book-payments.sh preview "$mapping" "$batch_id" "$source_sha256" "$approver_id" "$count" "$total_won"
```

4. 결과의 결제 건수, 원본 합계 `source_total`, 결제·배분 금액, `mapping_sha256`, `ledger_sha256`, 오류 코드를 대조표와 비교한다. 미리보기는 오류가 있어도 정상 종료할 수 있으므로 `issue_count`가 0인지 확인한다. 오류를 해결한 뒤 미리보기를 다시 실행한다. 활성 SUPER_ADMIN 승인자의 ID와 승인된 두 해시를 기록한다. 운영 적용 전 복구점을 확인하고 배분·반품 등 원장 쓰기를 중지한다. 적용 명령은 쓰기 잠금을 즉시 얻을 수 없으면 종료한다.

```bash
bash ops/migration/book-payments.sh apply "$mapping" "$batch_id" "$source_sha256" "$approver_id" "$count" "$total_won" "$mapping_sha256" "$ledger_sha256"
```

적용은 승인된 매핑 파일과 현재 결제·배분 스냅샷의 해시를 대조하고 기관, 상태, 결제·주문 한도를 재검증한다. 실패 시 배치 전체의 신규 연결이 롤백된다. 같은 배치와 승인 값으로 재실행하면 기존 적용으로 반환된다. 성공 후 교재현황에서 처리 건수를 대조하고, 운영 중 적용이 잘못된 경우 원 결제와 배분 행을 삭제하지 않고 승인된 복구점 또는 별도 원장 정정 절차를 검토한다. V19 테이블은 출처와 승인 이력을 보관하며 애플리케이션 실행 계정에 접근 권한을 추가하지 않는다.

## 플랫폼 계약 갱신 알림 (V21)

앱은 매일 오전 8시(한국시간)에 종료 예정 플랫폼 계약을 확인하고, 종료 60·30·7일 전 업무를 생성한다. 플랫폼 계약 조회 권한과 업무 조회 권한이 있는 사용자는 플랫폼 도입현황에서 현재 계약 기간의 최신 알림을 볼 수 있다. 종료일이 없거나 종료일이 지난 계약, 취소·해지·종료 상태 계약은 알림 생성 대상에서 제외한다.

같은 계약과 종료일의 같은 알림은 여러 앱 인스턴스에서 실행해도 한 건만 저장된다. 앱 중단으로 일일 실행을 놓친 경우 다음 실행에서 종료일이 지나지 않은 계약의 누락 알림을 생성한다. 종료일이 바뀌면 이전 날짜의 업무는 보존되며, 현재 종료일의 알림만 목록에 표시된다.

Native/JAR와 Docker Compose 모두 기본 스케줄을 사용한다. 실행 시각은 Spring의 `EDUOPS_PLATFORM_RENEWAL_CRON`으로 설정하고, 일일 작업을 끄려면 `EDUOPS_PLATFORM_RENEWAL_ENABLED=false`를 설정한다. 끈 동안에는 이미 생성된 알림을 계속 조회할 수 있다. V21은 업무에 계약 종료일과 알림 시점을 저장한다. 앱을 이전 버전으로 되돌릴 때 생성된 업무와 이관 기록을 보존한다.

## 강사료 지급 승인 정책 설정 (V27)

지급 초안의 제출과 검토를 마친 뒤, 승인 단계에서는 요청자와 승인자의 계정이 달라야 한다. 승인에는 활성 지급대상, 해당 대상의 암호화된 계좌 버전, 승인된 세무 규칙 버전과 검증된 금액이 필요하다. 승인 서비스는 계좌 버전의 연결 여부와 암호문 유무만 확인한다.

회계 담당자가 사용을 승인한 세무 규칙 버전의 식별자만 앱 환경 변수 `EDUOPS_PAYMENT_TAX_APPROVED_VERSIONS`에 쉼표로 구분해 설정한다. Native와 Docker Compose 모두 같은 변수를 사용한다. 기본값은 비어 있으므로 지급 승인 단계가 차단된다. 테스트의 가상 규칙 버전은 테스트 프로필에서만 사용한다. 승인된 계산 결과 및 계좌 버전을 지급 건에 연결하는 입력 흐름은 후속 지급 작업에서 다룬다.

앱 롤백 시 지급 건의 버전과 상태, 요청·검토·승인 처리 이력을 보존한다. 이 단계에서는 실제 이체 확인과 세무 신고를 진행하지 않는다.
