# V51 운영 배포 승인 체크리스트

2026-12-28 · **운영 반영 보류** · 승인자 및 배포 일시 미정

## 12월 28일 GitHub CI의 이미지 차단 결과

[3831fdf 실행](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/52243294698)은 12개 작업 중 10개가 통과했다. [1e177db 실행](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/52244379647)의 이미지 검사 주석에서 아래 두 작업이 종료 코드 1로 차단된 원인을 확인했다.

| 검사 대상 | Critical 행 | High 행 | 고유 차단 공지 | 수정 버전 표시 행 |
|---|---:|---:|---:|---:|
| 논리 복귀용 Bookworm DB | 2 | 95 | 34 | 0/97 |
| OpenBao 2.7.4 | 0 | 1 | 1 (CVE-2026-116587) | 0/1 |

Bookworm은 아래 로컬 11개 후보 집계에서 제외한 복귀용 이미지다. 기본 DB 후보인 Noble의 결과와 구분한다. 검사기가 수정 버전을 표시하지 않은 항목은 상위 배포판·제품의 대응 확인이 필요하다. DB 복귀 대상 변경 전에는 해당 이미지에서 논리 복원과 복원 후 업무 검증을 다시 수행한다. 이번 확인에서 이미지 선택과 배포 승인 상태는 변경하지 않았다.

## 12월 28일 11개 로컬 후보의 우선 공지 대조

[후보별 이미지 ID와 검사 범위](../../output/security-v51/1228-comparison/candidate/comparison.json) · [서비스별 공지 변화](../../output/security-v51/1228-comparison/candidate/priority-changes.csv) · [12월 15일 기준 목록](../../output/security-v51/1215/candidate/priority.csv)

12월 15일 우선 공지 44개 중 42개는 대응하는 12월 28일 후보에서 검출되지 않았다. 웹과 DB의 배포판 등이 바뀌었으므로 기존 이미지의 패치 완료로 간주하지 않는다. OpenBao의 CVE-2026-116587과 Alertmanager의 CVE-2026-78661은 남았다. 12월 15일 미분류였던 CVE-2026-97044, 97048, 97049, 97050, 97053이 High로 분류돼 현재 우선 공지는 중복 제외 7개다.

Trivy 0.77.0과 12월 27일 19:05 UTC 갱신 DB를 사용했다. 11개 이미지의 패키지 3,466행에서 Critical 0행, High 135행, Medium 183행, Low 21행, 미분류 6행이 확인됐다. 같은 공지가 바이너리와 패키지에 따라 여러 행에 나타난다. 미분류 6행은 모두 GO-2026-5932로 판정이 남았다.

| 대상 | High 행 | 검토 사항 |
|---|---:|---|
| [Grafana](../../output/security-v51/1228-comparison/grafana/findings.csv) | 90 | Prometheus 전용 후보로 Tempo 제외. 번들 플러그인까지 갱신한 후보 필요 |
| [Alertmanager](../../output/security-v51/1228-comparison/monitor/findings.csv) | 14 | alertmanager와 amtool 모두 재검사 |
| Prometheus | 12 | prometheus와 promtool 모두 재검사 |
| node-exporter, postgres-exporter | 각 6 | 표준 라이브러리와 x/net 갱신 후보 확인 |
| [restic](../../output/security-v51/1228-comparison/restic/findings.csv) | 6 | 도구 갱신 후 기존 저장소 복원 시험 필요 |
| [OpenBao](../../output/security-v51/1228-bao/report/findings.csv) | 1 | go-jose v3 수정 버전 미표시 |
| 앱, Noble DB, [웹 및 ClamAV](../../output/security-v51/1228-comparison/os/summary.json) | 각 0 | OS 패키지만 검사. 웹 및 ClamAV의 Alpine 3.25 지원 종료 목록 경고 확인 필요 |

High 134행에 표시된 수정 버전은 내장 의존성 기준이다. 상위 제품에서 해당 버전을 포함한 이미지가 제공되는지 확인해야 한다. 운영 담당자와 재검사 일정은 미정이다. 이관 앱, 복구 DB, Tempo 포함 Grafana는 이번 조합에서 제외했다.

### Grafana 13.4.1 교체 시험 (기존 집계에 미반영)

[13.4.0](../../output/security-v51/1228-comparison/grafana/summary.json)과 [13.4.1](../../output/security-v51/1228-comparison/grafana1341/summary.json)을 같은 Trivy DB로 검사했다. 두 후보 모두 Tempo를 제외했고 Go 실행 파일 경로 15개가 일치했다. [새 후보의 검사 결과](../../output/security-v51/1228-comparison/grafana1341/findings.csv)는 Critical 0행, High 77행, Medium 38행이다. High가 90행에서 13행 줄었으나 번들 플러그인 13개에 기존 High 공지 5개가 남아 보안 검사 종료 코드는 1이다. 기존 11개 중 Grafana만 교체하면 High는 135→122행, 고유 ID는 7개로 동일하다.

[패키지 목록](../../output/security-v51/1228-comparison/grafana1341/packages.csv)에서 본체와 Elasticsearch 플러그인의 Go 표준 라이브러리는 1.27.5로 확인했다. 두 파일과 Azure Monitor 플러그인에서 x/net이 0.64.0 이상으로 변경됐다. 격리 시험망에서 Prometheus 지표 조회와 시험 웹훅 장애·복구 알림 3쌍을 확인했다. 운영 수신처와 Tempo 포함 구성은 시험하지 않았다. 기본 이미지와 배포 설정은 유지한다.

저장소 루트에서 시험 이미지를 다시 빌드하려면 다음 명령을 사용한다. Alpine 저장소 상태에 따라 패키지 버전이 바뀔 수 있으므로 재빌드 후 다시 검사한다.

```powershell
docker build --build-arg GRAFANA_BASE=grafana/grafana:13.4.1@sha256:5733544633c2af3000acf7cb689848aaa9a87f8562d15e3f27b3f0f1341263a7 -f eduops_v31/ops/docker/Dockerfile.grafana-review -t eduops-grafana:full-1341 eduops_v31/ops/docker
docker build --build-arg GRAFANA_IMAGE=eduops-grafana:full-1341 -f eduops_v31/ops/docker/Dockerfile.grafana-metrics-review -t eduops-grafana:metrics-1341 eduops_v31/ops/docker
```

### Grafana 13.4.1 Prometheus 전용 시험 (기존 집계에 미반영)

위 13.4.1 후보에서 번들 데이터 소스 13개를 추가로 제외하고 Prometheus와 Canvas를 유지했다. [시험 설정](../ops/docker/monitoring/datasource.yml)은 Prometheus만 사용한다. Loki, PostgreSQL 직접 조회 등 다른 데이터 소스가 필요한 환경에는 이 후보를 적용할 수 없다. 운영 대시보드의 의존성은 확인하지 않았다.

[동일 DB 검사](../../output/security-v51/1228-comparison/prom1341/summary.json)에서 패키지 650행, Critical 0행, High 6행, Medium 3행을 확인했다. [검출 9행](../../output/security-v51/1228-comparison/prom1341/findings.csv)은 모두 Prometheus 플러그인에 남아 보안 검사 종료 코드는 1이다. 기존 11개 후보 중 Grafana만 이 구성으로 바꾸면 High는 135→51행, 고유 ID는 7개로 동일하다.

13.4.1의 High 77→6행 감소분은 실행 환경에서 플러그인을 제외한 결과다. [대조 테스트](../ops/github/tests/test_v51_comparison.py)에서 제외한 경로 외의 패키지와 공지 행이 모두 일치했다. 하위 이미지 계층에 원본 파일이 남으므로 배포 파일에서 완전히 제거되거나 재배포 고지 의무가 해소된 것으로 판단하지 않는다.

격리 시험망에서 Grafana의 Prometheus 데이터 소스 상태, 앱·DB 지표 조회, 시험 웹훅 장애·복구 3쌍을 확인했다. 운영 수신처는 미검증이다. 위 빌드 후 로컬 시험 이미지를 만들고 다음과 같이 검증한다.

```powershell
docker build -f eduops_v31/ops/docker/Dockerfile.grafana-prometheus-review -t eduops-grafana:prometheus-1341 eduops_v31/ops/docker
./eduops_v31/ops/docker/verify-images.ps1 -Monitoring -AppImage eduops-backend:metrics-1228 -DbImage eduops-db-noble:review-1228 -WebImage eduops-web:candidate-619d2ed-busybox -ClamImage eduops-clamav:review-1223 -BaoImage 02d3c47ff969 -GrafanaImage eduops-grafana:prometheus-1341
```

#### Grafana 13.4.1 장애 전후 데이터 소스 쿼리

위 `-Monitoring` 명령으로 [모니터링 시험](../ops/docker/monitoring/check.ps1)을 실행했다. Grafana의 `/api/ds/query`로 시험 데이터 소스 `eduops-test`에 세 개의 PromQL 즉시 쿼리를 보냈다. 장애 주입 전과 시험용 웹훅에서 장애·복구 알림 3쌍을 확인한 후 각각 실행했다.

| 확인 대상 | 쿼리 | 장애 전 | 복구 후 |
|---|---|---:|---:|
| 앱 수집 상태 | `up{job="eduops"}` | 1 | 1 |
| PostgreSQL exporter 수집 상태 | `up{job="postgres"}` | 1 | 1 |
| exporter의 DB 연결 상태 | `pg_up{job="postgres"}` | 1 | 1 |

시험망은 작업별 수집 대상이 하나이므로 각 쿼리 ID에 결과 프레임 하나와 값 1인 숫자 표본 하나를 요구한다. 운영 대시보드의 렌더링과 실제 수신처는 검증하지 않았다.

#### Grafana 13.4.1 내보내기 통합 시험

위 Prometheus 전용 이미지를 준비한 뒤 저장소 루트에서 `python -B eduops_v31/ops/docker/monitoring/verify-grafana-exports.py`를 실행한다. [시험 스크립트](../ops/docker/monitoring/verify-grafana-exports.py)는 외부 네트워크와 포트 공개 없이 임시 컨테이너를 띄운다. [합성 알림](../ops/docker/monitoring/export-alert.yml)은 일시 중지 상태다. 내보낸 JSON은 임시 디렉터리에서만 사용한다.

Grafana API에서 데이터 소스 1개와 일시 중지된 알림 규칙 1개를 읽었다. 같은 규칙을 평면 배열과 그룹형 JSON으로 각각 내보내 규칙 UID, 일시 중지 상태, Prometheus 및 수식의 쿼리별 데이터 소스 참조가 일치하는지 확인했다. 클래식 대시보드 2개를 저장한 뒤 각각 다시 내보냈다.

두 형식에서 아래 세 경우의 종료 코드와 진단이 모두 일치했다. 알림 참조 오류는 정상 대시보드를 유지하고 임시 JSON 사본의 쿼리 `datasourceUid`만 바꿔 재현했다. 실제 쿼리 실행, 알림 발송과 운영 자료는 이번 시험 범위에서 제외했다.

| 입력 | 종료 코드 | 진단 대상 |
|---|---:|---|
| 정상 참조 | 0 | 없음 |
| 대시보드가 없는 데이터 소스를 참조 | 1 | `dashboard[0]` |
| 알림 규칙이 없는 데이터 소스를 참조 | 1 | `alert[0]` |

#### 운영 데이터 소스 의존성 확인

데이터 소스, 대시보드와 메타데이터, 알림 그룹과 규칙에 명시된 `orgId` 또는 `orgID`가 서로 다르면 같은 UID가 있어도 종료 코드 1로 검토를 요청한다. 조직 ID가 없는 자료의 소속은 내보낼 때 따로 확인한다. 명시한 조직 ID가 양의 정수가 아니거나 한 JSON 객체에 같은 키가 반복되면 종료 코드 2로 입력을 거부한다. 진단에는 조직 ID 값을 출력하지 않는다.

알림은 평면 규칙 배열과 `apiVersion: 1`인 JSON의 `groups[].rules[]` 구조를 지원한다. 그룹 형식에서 `alert[1]`은 모든 그룹을 파일 순서로 펼쳤을 때 두 번째 규칙이다. 한 파일에는 한 조직의 규칙만 포함한다. 쿼리 변수, 임시 필터 변수와 주석에서 데이터 소스가 생략된 경우 기본 연결을 수동으로 확인한다.

[Compose](../ops/docker/compose.yaml)는 Grafana 상태를 `grafdata` 볼륨에 보관한다. 저장소의 시험용 YAML만으로 운영 대시보드 사용 현황을 확인할 수 없다. 운영 볼륨과 실제 내보내기 자료는 이번 시험에서 조회하지 않았다.

조직별로 동일 시점에 내보낸 로컬 JSON을 [오프라인 검사 도구](../ops/docker/check-grafana-sources.py)에 전달한다. 자료는 저장소 밖에 보관한다. 데이터 소스는 `uid`, `name`, `type`을 가진 객체 배열, 알림은 각 규칙의 `data` 배열에 `datasourceUid`가 있는 규칙 배열을 사용한다. 알림이 없음을 확인한 경우만 빈 배열을 쓴다. 대시보드는 `panels`가 있는 클래식 모델 또는 이를 `dashboard`로 감싼 JSON 파일을 모두 나열한다.

```powershell
python -B eduops_v31/ops/docker/check-grafana-sources.py --sources D:/review/sources.json --alerts D:/review/alerts.json D:/review/app.json D:/review/db.json
```

종료 코드 1은 다른 데이터 소스, 미해결 변수, 외부 라이브러리 패널 등 수동 검토 항목을 뜻한다. 0부터 시작하는 번호로 입력 순서를 확인한다. 2는 입력 오류다. 0은 전달한 자료의 정적 검사에서 지적 사항이 없다는 의미다. 누락된 대시보드나 조직, 실행 중 결정되는 쿼리, 패널 플러그인 호환성은 별도로 확인한다. 운영 전환 전 복제 환경에서 대시보드와 알림을 실제로 실행해야 한다.

### 실행 파일별 갱신 검토

[구성 요소별 재검사 목록](../../output/security-v51/1228-comparison/candidate/component-review.csv)은 설치 버전, 공지와 수정 버전이 같은 실행 파일을 이미지별로 묶었다. 12월 28일 보관 결과를 집계했으며 아래 버전은 검사기가 제시한 값이다.

- Grafana 15개, Alertmanager와 Prometheus 각 2개, 두 exporter와 restic 각 1개로 총 22개 실행 파일에서 Go 표준 라이브러리 High 110행이 확인됐다. 현재 Go 1.27 계열에서는 1.27.5를 포함한 빌드를 확인한다.
- 같은 22개에서 `golang.org/x/net` High 24행이 확인됐다. CVE-2026-97044의 수정 버전은 0.64.0이다. Alertmanager의 두 실행 파일은 CVE-2026-78661도 해당하므로 0.62.0으로 갱신해도 첫 공지가 남는다.
- OpenBao의 `go-jose/v3` v3.0.5 High 1행에는 수정 버전이 제시되지 않았다. 상위 제품의 대응 확인이 필요하다. 별도로 `x/crypto` 미분류 6행은 High 합계에서 제외했다.

교체 후보를 검사할 때는 플러그인과 보조 도구까지 경로를 대조한다. 경로가 사라졌다면 기능 제거 또는 이동 여부를 확인한 뒤 해당 공지의 해소 여부를 판단한다.

### OS 업데이트 및 기능 시험

기존 검토용 Dockerfile로 Alpine 패키지를 갱신했다. 같은 DB로 검사한 갱신 전후 High는 Grafana 96→90행, restic 12→6행이다. Go 모듈 이름·버전·대상은 각각 1,877행과 89행이 일치했다. [기존 모니터링 이미지 검사](../../output/security-v51/1228-comparison/monitor/summary.json)에서 두 이미지는 갱신 전 비교용이며 최종 집계에는 갱신본만 반영했다.

격리된 내부망에서 갱신된 Grafana가 Prometheus의 앱·DB 지표를 조회했다. PostgreSQL exporter 중단, DB 접속 차단, 앱 일시 중단에 대해 시험용 웹훅이 장애·복구 알림 3쌍을 받았다. 운영 수신처는 미검증이다. 갱신된 restic은 원본 실행 파일 체크섬을 유지했고 합성 파일 2개를 임시 저장소에 백업한 뒤 전체 데이터 검사와 복원 후 해시 대조를 통과했다. 갱신본으로 운영 규모 통합 복구 시험은 수행하지 않았다.

### 12월 28일 갱신된 restic으로 통합 복구

격리된 Docker 환경에서 합성 데이터로 [복구 시험](../ops/docker/verify-recovery.ps1)을 실행했다. 시험 DB에 마이그레이션 53개를 적용하고 앱에서 첨부파일을 업로드했다. 원본 DB와 OpenBao 중지 후 restic 파일, pgBackRest DB, OpenBao 2.7.4 Raft 스냅샷을 복원하고 앱 다운로드를 확인했다. 이어 WAL 보관과 백업을 재개하고 DB만 다시 복원해 다운로드를 재검증했다. RecoveryLiveIT 업로드 1회와 다운로드 2회 모두 통과했다.

| 시험 | DB 복구 시점 경과 | 파일 복구 시점 경과 | 키 복구 시점 경과 | 중단부터 다운로드 검증까지 |
|---|---:|---:|---:|---:|
| 통합 복구 | 1.935초 | 10.949초 | 12.123초 | 94.895초 |
| DB 재복구 | 22.737초 | 130.568초 | 131.742초 | 62.317초 |
| 시험 목표 상한 | 15분 | 24시간 | 24시간 | 4시간 |

복구 시점 경과는 각 데이터의 캡처 시작부터 중단까지 측정한 상한이다. 두 번째 시험은 최초 파일과 키 백업을 재사용했다. 두 시험 모두 [목표](../ops/docker/recovery/measure-objectives.ps1)를 충족했다. 운영 데이터 규모와 실제 서비스 전환 시간은 검증하지 않았다.

저장소 루트에서 위 후보 이미지와 오프라인 Maven 캐시 `eduops-m2`가 있는 환경으로 재현한다.

```powershell
./eduops_v31/ops/docker/verify-recovery.ps1 -DbImage eduops-db-noble:review-1228 -BaoImage 02d3c47ff969 -ResticImage eduops-restic:review-1228
```

### 보안 집계 재현

저장소 루트에서 다음 명령으로 보관 보고서와 집계를 다시 대조한다. 종료 코드 0은 집계 재현 성공만 의미한다.

```sh
python -B eduops_v31/ops/docker/compare-v51-review.py
```

## 12월 28일 앱 고지와 패키징된 JAR 대조

저장소 루트에서 아래 명령으로 [앱 고지](../../output/security-v51/1228-metrics/application-notices.zip) 170개 구성요소와 [비교 기록](../../output/security-v51/1228-metrics/comparison.json)을 검사한다. 12월 24일 Maven 목록과 기존 고지 근거를 대조하고 ZIP 내부 파일 목록과 각 원문의 체크섬을 검증한다. 12월 15일 기준을 사용하는 기존 보관본 검증은 그대로 유지한다.

```sh
python -B eduops_v31/ops/review-v51-notices.py output/security-v51/1228-metrics --app-1228
```

실제 빌드 산출물까지 검사하려면 위 명령에 `--jar <app.jar 경로>`를 추가한다. 로컬 이미지 `sha256:f308254376be45b337201787d461de42ce8ea31a2933aee4f238d77e09a0e92e`에서 추출한 JAR이 통과했다. 이 검사는 앱 자료의 일치 여부만 확인한다. OS·서비스 고지, 소스 제공 의무와 배포 승인은 별도 검토 대상이다.

## 12월 28일 OpenBao 소스 및 고지 대조

[Git 이력 대조](../../output/security-v51/1228-bao/history.json)에서 114개 파일의 두 버전 원문을 확인했다. 우선 대상 5개의 변경 커밋은 6cb8b27과 529947a다. 두 커밋에는 Signed-off-by 문구가 있으나 Git 서명 헤더는 없었다. [경로 변경과 고지 검토 기록](openbao_review_v51.md)을 추가했으며 배포 승인 상태는 유지한다.

[파일별 검토 목록](../../output/security-v51/1228-bao/header-review.csv)에서 MPL 표기 미확인 114개 중 11개는 고지·저작권 자료, 2개는 생성 원본과 연결했다. 나머지 101개 중 바이너리 경로가 확인된 44개를 우선 검토한다. 이 중 5개는 2.7.3에서 2.7.4로 변경된 파일이다. 분류 결과는 배포 승인과 별개다.

[추가 고지 검토 ZIP](../../output/security-v51/1228-bao/attributions.zip)에 PostgreSQL SCRAM의 MIT 원문 등 8개 고지와 출처를 보관했다. 상위 모듈 및 내부 모듈 4개의 Go 파일 1,534개 중 MPL 표기가 확인되지 않은 114개를 목록화했다. 이 중 51개는 바이너리에 경로가 있어 우선 검토한다. 최종 배포 묶음에는 아직 반영하지 않았다.

[외부 모듈 ZIP 검사](../../output/security-v51/1228-bao/module-checks.json)에서 287개 소스 체크섬이 go.sum과 일치했다. 286개 모듈의 고지 파일 311개가 보관 자료와 일치했다. reedsolomon v1.0.0은 최상위 고지 파일이 없었다.

[OpenBao 2.7.4 검증](openbao_review_v51.md)에서 바이너리의 Go 항목 293개가 고지 목록과 일치했다. go-jose v3.0.5의 High 1건과 내부 모듈 4개 및 reedsolomon의 고지 검토가 남아 있어 배포 보류를 유지한다. [대조 결과](../../output/security-v51/1228-bao/source-review.json)에 보안 차단과 미승인 상태를 기록했다.

## 12월 28일 대체 복구 후보 검증

[Resolute 후보](bookworm_review_v51.md)는 OS 패키지 검사에서 Critical·High·미분류 각 0건, Medium 54건, Low 7건이었다. Noble과 V53 양방향 논리 복원 및 복원 후 권한·기관 목록 API 시험을 통과했다.

Resolute에서 생성한 자체 백업으로 [통합 복구 시험](../../output/security-v51/1228-resolute/recovery.json)을 수행했다. 중단부터 앱 첨부파일 다운로드 검증까지 최초 59.943초, 백업 재개 후 두 번째 DB 복구는 39.426초였다. 합성 데이터 기준이며, 운영 데이터 규모와 기존 Noble 물리 백업의 교차 복원은 검증하지 않았다.

대체 복구 후보로 Resolute를 권고한다. 운영 설정 변경과 복구 대상 선정은 보류했다. 기존 Bookworm 탐지와 OpenBao High 1건은 미해결이며 소스 제공 조건 검토도 남아 있다.

## 12월 28일 DB 재빌드와 복구 검증

[새 Noble 후보](../../output/security-v51/1228-db/noble-report/summary.json)는 Critical·High·미분류 각 0건, Medium 54건, Low 10건이다. 직전 결과와 비교해 수정 버전이 표시된 57행이 모두 해소됐다. [새 Bookworm 후보](../../output/security-v51/1228-db/bookworm-report/summary.json)는 Critical 2건, High 95건, 미분류 14건이 남아 있다. 두 후보 모두 pgBackRest 2.60.2로 변경돼 [OS·JRE 고지 ZIP](../../output/security-v51/1228-db/runtime/os-notices-v51.zip)을 갱신했다.

[V53 논리 복원](bookworm_review_v51.md)과 [격리된 통합 복구](../../output/security-v51/1228-db/recovery.json)가 통과했다. Noble DB, OpenBao 2.7.4, restic 0.20.0을 사용했다. 중단부터 앱의 첨부파일 다운로드 검증까지 최초 73.858초, 백업 재개 후 두 번째 DB 복구에서 49.580초가 걸렸다. 합성 데이터로 측정했으며 운영 복구 시간은 미검증이다. OpenBao와 Bookworm 보안 검토 및 배포 조건 검토가 남아 있다.

## 12월 28일 모니터링 설정 반영과 서비스 재검사

등록된 API 137개에서 중복을 제외한 경로는 113개였다. Spring Boot 기본 URI 태그 한도 100개를 초과해 서버 한도를 160개로 조정했다. 격리된 백엔드 테스트 70개가 모두 통과했고 같은 요청에서 태그 한도 경고가 재발하지 않았다. 운영 Prometheus 수집은 미검증이다.

최신 로컬 후보는 `eduops-backend:metrics-1228`이다. [JAR 비교](../../output/security-v51/1228-metrics/comparison.json) 결과 743개 항목에서 application.yml만 달라졌다. 내장 라이브러리 90개의 SHA-256이 12월 24일 목록과 일치했다. [앱 고지 ZIP](../../output/security-v51/1228-metrics/application-notices.zip)의 내부 목록을 검증하고 README의 JAR 해시 외 고지 내용이 기존과 동일함을 확인했다. 12월 15일 Maven 목록을 고정한 기존 검증기는 최신 목록을 거부했다. 최신 기준 승인과 소스 제공 조건 검토는 남아 있다.

[OS·JRE 고지 ZIP](../../output/security-v51/1228-metrics/runtime/os-notices-v51.zip)은 앱 140개, 기본 DB 140개, 복구 DB 152개 패키지를 포함한다. 12월 24일 이후 고지 원문 변경은 없다. [최종 후보 검사 자료 체크섬](../../output/security-v51/1228-metrics/SHA256SUMS)을 함께 보관한다.

| 검사 대상 | Critical | High | Medium | Low | 미분류 |
|---|---:|---:|---:|---:|---:|
| [앱 OS](../../output/security-v51/1228-metrics/report/summary.json) | 0 | 0 | 66 | 11 | 0 |
| [OpenBao OS와 Go 모듈](../../output/security-v51/1228-bao/report/findings.csv) | 0 | 1 | 2 | 0 | 0 |
| [기본 Noble DB OS](../../output/security-v51/1228-db/report/summary.json) | 0 | 0 | 111 | 10 | 0 |
| [복구 Bookworm DB OS](../../output/security-v51/1228-db/report/findings.csv) | 2 | 95 | 252 | 186 | 14 |

공지와 패키지 조합 기준이다. OpenBao Transit 테스트 3개는 통과했으나 go-jose/v3의 CVE-2026-116587로 보안 검증이 차단됐다. Trivy는 Alpine 3.25 지원 종료 목록 누락도 경고했다. Noble은 수정 버전이 표시된 Medium 57건이 있다. Bookworm의 Critical은 zlib1g(CVE-2023-45853)와 libxml2(CVE-2026-6653)다. 수정 후보와 복구 호환성 검증 전 운영 반영을 보류한다.

## 12월 28일 패치 이미지와 백엔드 검증

`eduops-backend:review-1228`을 로컬에서 빌드했다. Ubuntu 26.04 빌드에 libexpat1 최소 버전 검사를 추가하고 앱 패키지 CSV에 Ubuntu 릴리스 번호가 포함되도록 수정했다. 기존 검사 원본에서도 CSV를 다시 생성했다. [버전 비교](../../output/security-v51/1228-app/patched-report/versions.json)에서 140개 중 libexpat1만 2.7.4-1ubuntu0.5에서 2.7.4-1ubuntu0.6으로 변경됐다.

동일한 Trivy DB로 [다시 검사](../../output/security-v51/1228-app/patched-report/summary.json)한 결과 Critical·High 각 0건, Medium 66건, Low 11건이다. [공지와 패키지 조합](../../output/security-v51/1228-app/patched-report/findings.csv)에서 CVE-2026-154165 한 건이 사라졌다. 실행 UID·GID는 10001이며 Python 3, 이관 디렉터리, usermod가 없다. 앱 JAR SHA-256은 [12월 24일 기록](../../output/security-v51/1224-application/inputs.json)과 일치한다. 새 이미지 고지 자료 갱신과 소스 제공 조건 검토가 남았다.

격리한 PostgreSQL과 ClamAV로 백엔드 테스트 70개를 모두 통과했다. HTTP 요청 지표의 URI 태그 한도 경고가 발생해 일부 경로의 지표 누락 여부를 확인해야 한다. GitHub 검증 스크립트 테스트는 Windows에서 77개 통과, Linux 전용 1개 제외다.

별도 GridPerformanceIT는 힙 512 MiB, 20세션에서 통과했다. 목록 200회와 병렬 CSV 20회 모두 오류가 없었고 p95는 각각 1,334.00 ms와 546.03 ms였다. 단일 10,001행 CSV는 300,140바이트, 3,433.87 ms, 측정 힙 최대 83.48 MiB였다. 로컬 단일 실행 결과이며 운영 성능은 미검증이다.

## 12월 28일 기존 기본 앱 이미지 OS 재검사

Trivy DB 갱신 후 12월 24일과 동일한 `eduops-backend:review-1224`의 [OS 패키지 140개](../../output/security-v51/1228-app/report/packages.csv)를 검사했다. [검사 요약](../../output/security-v51/1228-app/report/summary.json) 기준 Critical·High 각 0건, Medium 67건, Low 11건이다. 건수는 공지와 패키지 조합으로 집계했다.

[상세 결과](../../output/security-v51/1228-app/report/findings.csv)에서 수정 버전이 표시된 항목은 libexpat1(CVE-2026-154165) 1건이며 위 패치 이미지에 반영했다. 이번 검사 범위에서 CVE-2026-150246은 검출되지 않았다. DB 이미지와 앱 라이브러리는 검사 범위에서 제외했다.

## 12월 24일 기본 앱 이미지 재빌드와 OS·JRE 고지 검증

로컬 수정본에서 `Dockerfile.backend`로 기본 앱 `eduops-backend:review-1224`를 빌드했다. 이미지 ID는 `sha256:5e3198dd4dae44e0e2b5dde4ca29c3dff0e777cc03665e2a28d7a7754781b44f`다. 컨테이너 실행 사용자는 `10001:10001`이며 이관 도구와 Python 3은 포함하지 않았다. 이미지 안의 `/app/app.jar` SHA-256이 12월 24일 검사 입력 및 애플리케이션 고지 ZIP의 기록과 일치했다.

[이미지별 목록](../../output/security-v51/1224-runtime/images.json)은 새 Ubuntu Resolute 앱 140개와 기존 Noble DB 140개, Bookworm 복귀 DB 152개 패키지를 포함한다. 기존 앱 후보 `candidate-619d2ed` 대비 glibc 계열 4개와 Kerberos 계열 4개의 버전이 변경됐다. [변경 내역](../../output/security-v51/1224-runtime/review.json)에서 패키지별 전후 버전을 확인할 수 있다.

JRE 바이너리 및 릴리스 파일 4개를 대조했다. [OS·JRE 고지 ZIP](../../output/security-v51/1224-runtime/os-notices-v51.zip)의 고지 원문과 JRE 출처 자료는 기존 후보와 동일했다. ZIP 내부 목록과 [외부 체크섬](../../output/security-v51/1224-runtime/SHA256SUMS) 3개를 확인했다. 새 이미지의 취약점 재검사와 소스 제공 조건 검토는 남아 있다. 이미지는 로컬에만 보관하며 운영 반영 보류를 유지한다.

## 12월 24일 기존 후보 OS·JRE 고지 재대조

로컬 `candidate-619d2ed` 검토 묶음에 기록된 이미지 ID 3개로 고지 자료를 다시 수집했다. 앱 140개, Noble DB 140개, Bookworm 복귀 DB 152개 패키지의 고지 자료와 JRE 파일, 내부 체크섬 목록이 [기존 OS·JRE ZIP](../../output/security-v51/1218-artifact-check/candidate-619d2ed/os-notices-v51.zip)과 일치했다. 이 대조에는 Git에서 제외된 로컬 ZIP과 이미지가 필요하다.

`review-v51-notices.py`는 검토된 Temurin의 법적 고지 34개와 `NOTICE`, `origin.json`까지 총 36개 파일의 경로와 SHA-256을 확인한다. 수정 전 통과하던 NOTICE 교체, 출처 자료 교체·누락, 미검토 파일 추가를 모두 거부했다. Windows 운영 도구 시험 76건과 Linux 운영 도구 시험 77건이 통과했다. Windows에서 제외된 Linux 전용 시험도 Linux 결과에 포함했다.

기존 앱 이미지의 `/app/app.jar` SHA-256은 `c8b2fe54e5141148dd6a0b8ea46f3d1d05447c5279bb15ca181a853d533e393c`로 아래 12월 24일 재빌드본과 다르다. 새 JAR을 포함한 최종 이미지의 OS·JRE 고지와 소스 제공 조건은 별도 확인 대상이다. 운영 반영 보류를 유지한다.

## 12월 24일 애플리케이션 고지 ZIP 재생성

재빌드한 JAR의 SHA-256이 [검사 입력 기록](../../output/security-v51/1224-application/inputs.json)과 일치했다. 이 JAR과 프런트엔드 잠금 파일에 맞춰 [고지 ZIP](../../output/security-v51/1224-application/application-notices.zip)을 두 번 생성해 바이트 단위로 일치함을 확인했다. 내부 체크섬 147개와 ZIP을 포함한 [외부 체크섬 6개](../../output/security-v51/1224-application/SHA256SUMS)를 검증했다.

12월 23일 ZIP과 비교해 파일 148개 중 144개가 동일했다. README의 JAR 해시, SBOM과 백엔드 고지 목록의 줄바꿈, 내부 체크섬 목록이 변경됐다. 고지 원문과 출처 자료는 동일했다. 이 ZIP은 애플리케이션 검토용이며 OS·JRE·서비스 고지와 최종 배포 승인은 별도 검토 대상이다.

## 12월 24일 애플리케이션 의존성 재검사

15시 40분(KST)에 [OSV](../../output/security-v51/1224-application/osv.json)로 Maven 90개를 조회했고 영향 항목은 0개였다. [npm audit](../../output/security-v51/1224-application/npm-audit.json)은 현재 잠금 파일 기준으로 개발 의존성을 포함한 275개에서 취약점 0건을 보고했다. 두 결과 모두 CI 검증기를 통과했다.

12월 23일 SBOM과 백엔드 고지 목록을 LF로 다시 저장하고 아래 재빌드 결과와 SHA-256이 일치함을 확인했다. 내장 고지가 없는 Maven 19개의 출처 기록도 일치했다. [검사 입력 기록](../../output/security-v51/1224-application/inputs.json)의 잠금 파일 해시는 Windows 작업본(CRLF) 기준이다. [체크섬](../../output/security-v51/1224-application/SHA256SUMS) 5개를 대조했다.

이 검사는 애플리케이션 의존성에 한정한다. Bookworm과 OpenBao 이미지의 차단 및 11-A 승인 보류를 유지한다.

## 12월 24일 CSV 변경 후 JAR 재현성과 의존성 자료 대조

로컬 수정본으로 동일한 Linux 컨테이너에서 Maven `-DskipTests clean package`를 두 번 실행했다. 두 번째 빌드는 오프라인으로 실행했다. 두 JAR은 바이트 단위로 일치했고 SHA-256은 `8dc67d2219b04e06acca083d5962b6159b1a6569aae9c5c4d6b09254fa1b71ee`였다. 임시 빌드 산출물은 배포하지 않았다.

내장 Tomcat 11.0.29 모듈 3개와 전체 의존성 170개의 라이선스 선언을 확인했다. Maven 90개 중 내장 고지 파일이 없는 항목은 기존과 같은 19개였다. [12월 23일 보관 자료](../../output/security-v51/1223-application/SHA256SUMS) 5개는 원본 체크섬과 일치했다. 기존 고지 ZIP은 내부 목록과 파일 147개의 해시를 확인했다.

새 SBOM과 백엔드 고지 목록은 기존 CRLF를 LF로 바꾸면 SHA-256이 일치했다. 기존 증빙은 그대로 보존했다. 이후 `review-dependencies.py`의 JSON 출력을 UTF-8과 LF로 통일하고, Windows에서 보관 데이터를 다시 직렬화해 Linux 결과와 대조했다. OSV와 npm audit은 새로 실행하지 않았다.

Windows 운영 도구 시험은 75건이 통과했고 Linux 전용 1건은 제외됐다. Linux에서는 76건 모두 통과했으며 이관 시험 31건과 패키징 재시도 시험도 통과했다.

## 12월 24일 교육현황 CSV 변경 후 백엔드 회귀 시험

CSV 조회 단위가 500행으로 바뀌어 기존 101행 시험은 두 번째 페이지를 읽지 않았다. `AuthAndRbacIntegrationTest`에서 합성 교육현황을 501행으로 늘려 내림차순 500번째와 501번째 행이 각각 `csv-002`와 `csv-001`인지 확인했다. 마지막 행의 매출은 빈칸으로 유지됐고, 전체 합계 50,000원과 미확인 1건, 감사 기록의 출력 건수 501건이 일치했다.

[백엔드 검증](../ops/docker/verify-backend.ps1)은 Ubuntu 26.04 복귀 후보와 12월 23일 ClamAV 후보를 사용했다. 권한·지급 승인·교재 결제 배분 동시성 등을 포함한 70건이 통과했다. 실패·오류·건너뜀은 모두 0건이었다. ClamAV는 합성 서명으로 연동을 확인했으며 운영 서명 최신성은 별도 확인 대상이다.

## 12월 24일 O05 교육현황 CSV 반복 비교

10,001행 출력 시간 중앙값은 100행 단위 9,515.46ms에서 500행 단위 1,999.34ms로 약 79.0% 줄었다. 500행 단위에서 가장 느린 출력도 100행 단위에서 가장 빠른 출력보다 빨랐다. JVM 힙 표본 최댓값은 각각 93.54 MiB와 93.14 MiB로 비슷했다. 앞선 단일 시험의 힙 감소 폭은 재현되지 않았다.

아래 격리 환경에서 임시 소스 사본의 `GridPerformanceIT`와 `GridCsvService`를 사용했다. 같은 JVM과 DB에서 동일 계정으로 전체 CSV를 순차 요청했다. 조회 단위만 100 → 500 → 500 → 100행 순서로 세 번 반복했다. 시간에는 HTTP 요청, 응답 읽기와 행 검증이 포함된다. 힙은 20ms 간격으로 측정한 JVM 전체 사용량이다.

| 순서 | 조회 단위(행) | 시간(ms) | 시작 힙(MiB) | 최대 힙(MiB) |
|---:|---:|---:|---:|---:|
| 1 | 100 | 13457.82 | 51.13 | 91.13 |
| 2 | 500 | 1969.45 | 72.03 | 91.03 |
| 3 | 500 | 2029.23 | 81.33 | 91.33 |
| 4 | 100 | 8575.16 | 89.20 | 93.43 |
| 5 | 100 | 9638.69 | 60.42 | 93.42 |
| 6 | 500 | 2553.47 | 76.14 | 93.14 |
| 7 | 500 | 1791.01 | 83.76 | 92.76 |
| 8 | 100 | 8916.41 | 90.73 | 93.54 |
| 9 | 100 | 10978.28 | 59.50 | 93.50 |
| 10 | 500 | 1798.39 | 74.53 | 91.53 |
| 11 | 500 | 2493.58 | 80.69 | 91.69 |
| 12 | 100 | 9392.23 | 86.38 | 92.38 |

전체 출력 12건 모두 300,140바이트였으며 행 순서와 합계 검사가 통과했다. 500행 단위로 복귀 후 동시 출력 20건도 오류 없이 완료했고 출력 감사 기록 32건을 확인했다. 목록 조회 200건의 오류는 0건, p95는 1,378.27ms, 최댓값은 4,640.82ms였다. 운영 환경에서의 인수 판정은 남아 있다.

## 12월 24일 O05 교육현황 CSV 조회 단위 변경 후 재측정

교육현황 CSV의 내부 조회 단위를 100행에서 500행으로 늘렸다. 10,001행 출력에 필요한 페이지 조회가 101회에서 21회로 줄었다. 일반 목록에서 500행을 요청해도 기존 기본값인 20행을 반환하는지 확인했다.

| 측정 항목 | 변경 전 | 변경 후 |
|---|---:|---:|
| 전체 CSV 출력 시간 | 11,137.31ms | 2,239.62ms |
| 출력 시작 시 JVM 힙 | 76.36 MiB | 78.51 MiB |
| 출력 중 JVM 힙 표본 최댓값 | 121.36 MiB | 90.73 MiB |
| 목록 200건 p95 | 1,615.00ms | 1,278.62ms |
| 동시 CSV 20건 p95 | 2,842.64ms | 614.57ms |

아래와 같은 격리 환경에서 변경 전후 각 1회 측정했다. 두 번 모두 전체 출력은 300,140바이트였고 행 순서와 합계, 출력 감사 기록 21건 검사가 통과했다. 재측정에서 목록과 동시 출력 오류는 0건이었다. 조회 단위가 달라지지 않은 일반 목록과 99행 출력도 측정값이 달라져 시간 차이 전체를 코드 변경 효과로 판단하기는 어렵다. O05 운영 환경 검증은 남아 있다.

## 12월 24일 O05 동시 조회와 CSV 출력 실측

[격리 성능 시험](../ops/docker/verify-performance.ps1)을 Ubuntu 26.04 복귀 후보(`sha256:f5f5c830878fcf37a24ccda006235e881df43f9a56feadc43802b73f195f208a`)와 Tomcat 11.0.29로 1회 실행했다. JVM이 인식한 프로세서는 8개, 최대 힙은 512 MiB였다. 가상 계정 20개와 합성 교육현황 10,001건을 사용했다.

| 측정 구간 | 요청 수 | 오류 | 중앙값(ms) | p95(ms) | 최댓값(ms) |
|---|---:|---:|---:|---:|---:|
| 목록 예열 | 20 | 0 | 3430.33 | 3805.64 | 3827.47 |
| 목록 본 측정 20명 × 10회 | 200 | 0 | 937.74 | 1615.00 | 3235.77 |
| 동시 CSV 출력(각 99행) | 20 | 0 | 2093.20 | 2842.64 | 2858.08 |

전체 CSV 1건(10,001행, 300,140바이트)은 11,137.31ms가 걸렸다. JVM 힙 사용량은 출력 시작 시 76.36 MiB, 표본 최댓값 121.36 MiB였다. CSV 행 순서와 합계, 출력 감사 기록 21건 검사가 통과했다.

예열 후 목록 p95는 2초 목표를 충족했다. 예열 p95와 본 측정 최댓값은 2초를 초과했다. 출력은 별도 판정 대상으로 두며, 운영과 동등한 환경에서 초기 응답과 출력 자원 사용량을 재확인할 때까지 O05 승인은 보류한다.

## 12월 24일 합성 데이터 복구 시간 실측

[복구 시험](../ops/docker/verify-recovery.ps1)을 [Ubuntu 26.04 후보와 OpenBao 검토 이미지](bookworm_review_v51.md#db키첨부파일-연계-복구), `eduops-restic:review-v51-1215`로 실행했다. Tomcat 11.0.29 의존성은 기존 Maven 캐시의 임시 복사본에 준비했다. 시험 컨테이너는 외부 네트워크와 분리했다.

| 측정 항목 | DB·키·파일 연계 복구 | 백업 재개 후 DB 재복구 | 목표 |
|---|---:|---:|---:|
| DB 복구 지점 경과 시간 | 0.907초 | 53.770초 | 15분 이내 |
| 파일 복구 지점 경과 시간 | 6.364초 | 188.625초 | 24시간 이내 |
| 키 복구 지점 경과 시간 | 6.999초 | 189.260초 | 24시간 이내 |
| 중단부터 첨부 다운로드 검증까지 | 127.385초 | 91.323초 | 4시간 이내 |

두 회차 모두 목표를 충족했다. 두 번째 회차는 첫 회차에 복원한 파일과 키를 재사용했다. 복구 지점 경과 시간은 각 백업 또는 복구 지점 기록 시작부터 중단까지의 상한이다. 운영 규모와 실제 백업 저장소에서의 복구 시간은 미검증으로 남겨 둔다. 두 회차 모두 `deploymentApproved=false`이며 11-A 승인 보류를 유지한다.

## 12월 24일 Linux 운영 도구 통합 검증

커밋 `ad8d7e0`의 Git 추적 파일에 12월 24일 수정본을 반영해 네트워크가 차단된 로컬 Linux 컨테이너에서 시험했다. Git에서 제외한 로컬 검사 원본은 사용하지 않았다.

- `ops/github/tests` 75건과 `ops/migration/tests` 31건이 모두 통과했다. Linux 전용 배포 시험도 포함했다.
- `ops/github/tests/test-package-backend.sh`의 9가지 시나리오가 통과했다. Maven 호출과 대기 시간을 모의 처리해 재시도 횟수와 종료 코드를 확인했다.
- Windows PowerShell에서 `ops/docker/recovery/test-objectives.ps1`로 복구 목표 경계값과 시각 순서 검사를 통과했다. 실제 복구 시간은 측정하지 않았다.

이번 검증은 로컬 시험이며 GitHub Actions 실행과 최종 이미지 재검사는 포함하지 않았다. Bookworm·OpenBao 차단과 11-A 승인 보류를 유지한다.

## 12월 24일 내장 Tomcat 모듈 중복 검사

`tomcat.version`을 지정한 경우 내장 Tomcat 모듈 전체에서 같은 이름이 두 번 나오면 검사를 중단하도록 변경했다. 수정 전에 같은 버전의 EL과 WebSocket 중복이 각각 검사를 통과하는 현상을 재현했고, 수정 후 두 사례 모두 차단됐다.

12월 23일 보관 SBOM의 Tomcat 11.0.29 모듈 3개는 검사를 통과했다. 새 JAR은 빌드하지 않았다. Windows 운영 도구 시험 71건 중 70건이 통과했고, 제외된 Linux 전용 1건은 격리된 Linux 컨테이너에서 배포 시험 7건에 포함해 통과했다.

## 12월 24일 마이그레이션 연계 시험

12월 23일 검증에서 빠진 Java·Python 연계 시험을 커밋 `ad8d7e0` 기준으로 보완했다. 합성 데이터로 실행한 38건이 모두 통과했다.

- Linux 컨테이너에서 `mvn -Dtest=MigrationBridgeIT test` 1건이 통과했다. 검토 결정 기록과 중복 요청 거부, 오프라인 내보내기 결과와의 일치를 확인했다.
- Windows에서 `python -B -m unittest discover -s ops/migration/tests` 31건과 `node --test ops/migration/tests/check-candidates.test.mjs` 6건이 통과했다.

운영 데이터 이관과 배포는 수행하지 않았다. Bookworm·OpenBao 차단과 11-A 승인 보류는 유지한다.

## 12월 23일 애플리케이션 의존성 및 회귀 시험

로컬 작업본으로 빌드한 JAR에서 Tomcat core·el·websocket 모두 11.0.29를 확인했다. 의존성 검사에 `pom.xml`의 Tomcat 지정 버전과 내장 모듈의 버전을 대조하고 core 누락·중복을 차단하는 검사를 추가했다.

- [SBOM](../../output/security-v51/1223-application/application.cdx.json)에 Maven 90개와 npm 런타임 80개를 기록했다. [OSV](../../output/security-v51/1223-application/osv.json)에서 Maven 영향 항목은 0개, [npm audit](../../output/security-v51/1223-application/npm-audit.json)에서 개발 의존성 포함 275개 중 보고된 취약점은 0건이었다.
- 앱 고지 ZIP의 파일 148개를 검증했다. 내장 고지가 없는 Maven 19개는 별도 출처 기록과 대조했다. [검사 자료 및 체크섬](../../output/security-v51/1223-application/SHA256SUMS)을 보관했다.
- Ubuntu DB와 12월 23일 ClamAV 후보로 백엔드 70건이 통과했다. 별도 폴더에 잠금 파일대로 설치한 jsdom 27.1.0 환경에서 프런트엔드 221건, 타입 검사, 빌드, 번들 크기 검사가 통과했다.
- 운영 도구 시험은 Windows에서 69건이 통과했다. Linux 전용 1건은 격리된 Linux 컨테이너에서 배포 전환 시험 7건에 포함해 통과했다.

이번 로컬 검증에는 마이그레이션 연계 시험(`MigrationBridgeIT`)과 운영 배포가 포함되지 않았다. Bookworm·OpenBao 차단과 11-A 승인 보류는 유지한다.

## 12월 22일 11-A 복귀 후보 OS 재검사

보관 이미지 `sha256:f5f5c830878fcf37a24ccda006235e881df43f9a56feadc43802b73f195f208a`를 Trivy 0.77.0으로 다시 검사했다. 갱신 요청 후 사용한 취약점 DB의 갱신 시각은 12월 21일 01:14 UTC였다. [로컬 검사 보고서](../../output/security-v51/1218-artifact-check/resolute-1222/report/summary.json)의 OS 패키지 130개가 기존 고지 목록과 일치했다. 심각·높음·미분류는 0행, 중간 86행, 낮음 7행이었다. 보고서와 CSV의 건수 대조도 통과했다.

CI의 `image-security`에 `db-resolute-review`를 추가했다. 새 빌드의 이미지 ID와 검사 결과를 별도로 확인해야 한다. 이 재검사로 Bookworm·OpenBao 차단이나 11-A 승인 상태를 변경하지 않았다.

## 12월 22일 복귀 후보 고지 재현 시험

Ubuntu 26.04 후보의 패키지 130개를 보관 검사 목록과 대조했다. 기본 묶음, OpenBao 추가 고지 묶음, 서비스 통합 묶음을 각각 임시 경로에 다시 생성해 세 ZIP 모두 12월 21일 보관본과 바이트 단위로 일치함을 확인했다. 전체 재현에는 Git에서 제외된 로컬 `1218-artifact-check` 자료가 필요하다.

저장소에 포함된 자료만으로는 아래 명령으로 서비스 원본 ZIP 2개와 Grafana 고지 사본 19개, Prometheus·restic 고지 사본 3개를 대조하고 OpenBao 검토 문서의 누락·변경 검사를 실행할 수 있다. Apache·Alpine ZIP은 별도 검증한다.

```sh
python3 -B -m unittest discover -s eduops_v31/ops/github/tests -p test_resolute_notices.py
```

### 12월 22일 추가 고지 원본 대조

로컬에 풀어 둔 파일 295개 중 267개가 검토 ZIP 세 개의 동일 경로 파일과 바이트 단위로 일치했다. ZIP에 없는 28개는 Alpine 버전·설치 DB와 Apache 배포본 정보 5개, Grafana 플러그인 관련 파일 23개다. 웹 41행과 OpenBao 28행의 APK 설치 기록을 ZIP의 패키지명, 버전, 아키텍처, 라이선스, 원본 패키지명, 빌드 커밋과 대조해 일치를 확인했다. 이 원본 대조에는 로컬 자료가 필요하다.

CI의 `SupplementalNoticesTest`는 저장소에 있는 자료로 OpenBao를 제외한 Go 실행 파일별 검토 목록 56행과 서비스 색인을 대조한다. Grafana 근거 파일 경로 및 Alpine 소스 39개의 SHA-512 기록과 APKBUILD 41개의 연결, 고지 파일 존재 여부와 검토 상태도 확인한다. 소스 압축본을 다시 내려받아 해시를 계산하는 단계는 포함하지 않는다.

## 12월 21일 미수집 고지 및 승인 차단 항목 통합 점검

12월 22일부터 `--check-blockers` 실행 시 Apache·Alpine, Grafana, Prometheus·restic ZIP 3개의 SHA-256과 내부 파일 목록 및 체크섬을 검사한다. 결과는 `checks.supplemental`에, 실패한 파일명과 사유는 `blockers`에 기록한다. 이전 보고서에는 이 항목이 없어 현재 CI 요약을 생성하려면 검사를 다시 실행해야 한다. 검토본의 무결성 확인으로 배포 조건 검토를 대체할 수 없다.

[12월 17일 실행 파일별 목록](../../output/security-v51/1217-notices/go-review.csv) 61행을 모듈 경로와 버전으로 묶어 [중복 제거 목록](../../output/security-v51/1218-artifact-check/resolute-1221/go-pending-crosscheck.csv) 60건을 만들었다. Prometheus 3.17.0은 bin/prometheus와 bin/promtool 두 경로를 한 행에 유지했다. CSV SHA-256은 `35c5ba55a38d72d67fd5544e57981e66c018b5a0b625cce3c38122b56ce15d47`이다.

| 대상 | 고유 항목 | 확인 범위와 다음 조치 |
|---|---:|---|
| OpenBao | 5 | 12월 21일 검토 ZIP 내부 openbao-notices-v51.zip의 index.json에서 293건 중 원문 없는 5건이 기존 목록과 일치했다. 내부 4개 적용 범위와 reedsolomon v1.0.0 적용 근거를 검토한다. |
| Grafana | 53 | [보관 이미지와 태그 대조](#grafana-53건-원문-추적) 완료. 최종 이미지 일치 여부와 모듈별 적용 범위를 확인한다. |
| Prometheus | 1 | [공식 배포본 대조](#prometheus와-restic-공식-배포본-대조)에서 두 실행 파일과 LICENSE·NOTICE 일치 확인 |
| restic | 1 | 검토 이미지와 공식 이미지의 실행 파일이 v0.20.0 릴리스와 일치한다. 태그의 LICENSE 확보 |

OpenBao 5건은 60건에 포함된다. 기존 CSV는 최초 대조 시점의 기록으로 유지한다. 60건 전체에 추가 검토 기록이 있으며 최종 이미지와 고지 묶음의 대조 및 승인은 남아 있다. Apache httpd·Alpine 고지와 지원 기간, ClamAV UnRAR, 복귀 DB 패키지 외부 파일, Snowflake 변경 표시는 Go 미수집 건수와 별도로 검토한다.

| [잔여 승인 12건](acceptance_v51.md#잔여-승인-12건) | 담당 및 해제 조건 |
|---|---|
| 11-A | 보안 담당이 위 고지 조건과 OpenBao 높음 1행, Bookworm 심각 2행·높음 84행을 판정한다. [Ubuntu 26.04 대안](../../output/security-v51/1218-artifact-check/resolute-1221/scan/summary.json)은 OS 검사에서 심각·높음 0행, 중간 86행, 낮음 7행이다. 복귀 대상 변경 승인 전까지 Bookworm 차단을 유지한다. |
| 01-A~01-C, 05-A, 06-A, 10-A~10-C | 이관·세무·보안 기준 승인 후 계약 수신, 세무 기대액 및 이관 행·금액 대조 증빙을 연결한다. |
| 12-A~12-B | 운영 담당이 실제 호스트의 접근·재부팅·경보와 DB·파일·키 복구 시점 및 서비스 재개 시간을 기록한다. |
| 12-C | 현업이 업무 19건과 기술 17건의 결과, 성능 및 매뉴얼 대조를 확인하고 서명한다. 미해결 항목이 있으면 운영 전환과 릴리스 태그 발행을 보류한다. |

### Apache HTTP Server와 Alpine 패키지 고지

12월 21일 [Apache·Alpine 검토 ZIP](../../output/security-v51/1221-alpine/apache-alpine-review.zip)의 SHA-256은 `b8d3cfa8558d8b103a46ef4dbb10fc359d4821c1c7ef70d518908c50b26cdbd8`이다. ZIP 154개 항목의 CRC와 입력 바이트를 대조했다. 기존 서비스 통합 ZIP과 별도 보관한다.

웹 후보 6dc36050edea의 Apache 2.4.72에 대해 [공식 소스 배포본](https://downloads.apache.org/httpd/httpd-2.4.72.tar.bz2)의 SHA-256을 공개 체크섬과 대조했다. LICENSE와 NOTICE가 [태그 커밋](https://github.com/apache/httpd/tree/bb4b9b7cce0e544989b97bb497025cfeecedd2a2)의 두 파일과 일치한다. 이미지의 /usr/local/apache2/ 바로 아래에서는 두 파일을 찾지 못했다. 실행 파일 해시는 보관했으며 재현 빌드는 미검증이다. [Apache 2.0 제4조](https://www.apache.org/licenses/LICENSE-2.0#redistribution)에 따라 최종 재배포 시 라이선스 사본과 해당 귀속 고지를 제공하고, 수정 파일 표시 및 소스 고지 보존을 확인한다. LICENSE에 포함된 제3자 조건도 별도 검토한다.

| 후보 | Alpine | 설치 행 | 소스 고지 연결 | 미확인 | 가상 |
|---|---|---:|---:|---:|---:|
| 웹 6dc36050edea | 3.25.0 | 41 | 34 | 6 | 1 |
| OpenBao 02d3c47ff969 | 3.25.1 | 28 | 22 | 6 | 0 |

두 이미지의 APK 설치 DB와 Trivy 목록에서 패키지명·버전·아키텍처가 모두 일치했다. index.json에는 APK의 원래 라이선스 식과 빌드 커밋을 기록했다. [Alpine aports](https://github.com/alpinelinux/aports)의 고정 APKBUILD 41개에서 참조한 [소스 압축본](https://distfiles.alpinelinux.org/distfiles/) 39개의 SHA-512를 대조하고 최상위 고지 파일을 추출했다. 56행은 소스 고지와 연결됐으며 개별 바이너리의 모든 조건 충족 여부는 미확인이다.

- 미확인 12행은 각 이미지의 alpine-baselayout, alpine-baselayout-data, alpine-keys, alpine-release, ca-certificates, ca-certificates-bundle이다. 배포판 자체 파일의 저작권과 인증서 묶음의 MPL-2.0 및 MIT 고지를 확인한다. 보조 소스 posixtz에도 최상위 고지가 없어 추가 확인한다.
- .httpd-so-deps는 설치 크기 0인 가상 패키지다. 공유 라이브러리 의존성 15개를 설치된 제공 패키지와 연결했다.
- [GPLv2 제3조](https://www.gnu.org/licenses/old-licenses/gpl-2.0.html#section3)에 따른 BusyBox 등의 바이너리 재배포 시 해당하는 소스 제공 방법을 확정한다. 검토 ZIP에는 완전한 대응 소스와 패치 전체가 들어 있지 않다.
- [Alpine 릴리스 정책](https://alpinelinux.org/releases/)상 3.25 main의 지원 종료 예정일은 2028년 11월 1일이다. community의 dumb-init은 다음 안정판 출시 시 지원 상태를 재확인한다. 다른 이미지의 Alpine 패키지는 이번 대조 범위 밖이다. 11-A 승인은 보류한다.

### Prometheus와 restic 공식 배포본 대조

12월 21일 [검토 ZIP](../../output/security-v51/1221-prom-restic/prom-restic-review.zip)의 SHA-256은 `720e7a5c908bc2cefde34c5a5f48a0c2e44cc1b9c030dc23c52095ae3b768294`다. 12월 15일 검사 이미지에서 실행 없이 추출했다. GitHub 릴리스 API의 SHA-256과 Linux amd64 압축 파일을 대조한 뒤 압축을 푼 실행 파일의 해시를 비교했다. index.json에는 기존 모듈 버전 열과 대조한 릴리스 버전을 따로 보관했다.

| 이미지 ID 앞 12자리 | 실행 경로 | 공식 배포본과 일치한 SHA-256 |
|---|---|---|
| a6f2ddb4d32d | bin/prometheus | `5c1b9190ffd8ef8f094d47237699886995c3783fd14db1bb93c3092394b998ca` |
| a6f2ddb4d32d | bin/promtool | `45a75c8a8e24b3eb2778110ab21ead3c896c6fa2a2b5cf7ebdfd7e695f0d13ed` |
| 84b8b99ac911, 93999df80d4a | usr/bin/restic | `c109579d3a1a4d26094bef5400ac5645fceb1043414c05f51b8fb48272001c72` |

[Prometheus v3.17.0](https://github.com/prometheus/prometheus/releases/tag/v3.17.0)의 두 바이너리에 +dirty 표기가 있다. 두 파일의 리비전은 [태그 커밋](https://github.com/prometheus/prometheus/tree/09044a3c117f4690a75518ae0ef591a9c7181939)과 일치한다. LICENSE와 NOTICE는 공식 압축본, 태그 커밋, 12월 15일 보관본에서 동일했다. 이미지의 /etc/prometheus/에서는 두 파일을 찾지 못했다.

restic의 모듈 버전은 (devel)이다. [v0.20.0](https://github.com/restic/restic/releases/tag/v0.20.0)의 압축 해제 결과와 두 이미지의 실행 파일을 대조했다. [태그의 LICENSE](https://github.com/restic/restic/blob/9c88ff768f10c192dc6a87619a65a16374080e33/LICENSE)는 기존 보관본과 동일했다.

검토 ZIP의 14개 항목을 입력 자료와 대조하고 CRC를 검사했다. 릴리스 서명과 소스 재현 빌드는 검증하지 않았다. 최종 배포 묶음의 고지 3개 및 실행 파일 해시를 확인한 뒤 11-A에서 판정한다.

### Grafana 53건 원문 추적

12월 21일 [검토 ZIP](../../output/security-v51/1221-grafana/grafana-review.zip)의 SHA-256은 `22ad288b85da8548b9aa6a57a0a024c0804faca15a851f0f6a557ee207a9909a`다. 12월 15일 검사 이미지 `sha256:96a2978b1cd39913eec63b4add7580b5a9e793c7ec4f45a58fb3bee0a3943453`를 실행하지 않고 플러그인 파일을 추출했다. index.json에 53개 모듈별 실행 경로와 근거 파일을 연결했다. ZIP 105개 항목의 CRC와 입력 바이트를 대조했다.

| 대상 | 건수 | 확인한 근거 |
|---|---:|---|
| 본체 및 내부 모듈 | 38 | [Grafana v13.4.0](https://github.com/grafana/grafana/tree/4382f47d9e675888cc1d547a3c6dd559b255a358)의 go.mod 38개 선언이 일치했다. LICENSE와 [LICENSING.md](https://github.com/grafana/grafana/blob/4382f47d9e675888cc1d547a3c6dd559b255a358/LICENSING.md)는 기존 보관본과 동일하다. 기본 AGPL-3.0-only 및 경로별 예외를 검토한다. |
| 데이터 소스 플러그인 | 14 | 각 plugin.json의 ID·버전과 MANIFEST.txt를 대조했다. 실행 파일 14개와 메타데이터 및 고지 16개의 해시가 일치했다. CloudWatch는 Apache 2.0, 나머지 13개는 GNU AGPL 전문이다. CloudWatch와 Prometheus의 추가 LICENSE.txt도 보관했다. |
| ./pkg/promlib | 1 | [Prometheus 플러그인 v13.3.2](https://github.com/grafana/grafana-prometheus-datasource/blob/6448787d9fd564f5b8c7b257185d68b5a16bb846/go.mod)의 replace 경로와 하위 모듈 선언을 확인했다. 저장소 루트 LICENSE가 플러그인 동봉본과 일치했다. |

플러그인 서명 검증, 태그와 실제 빌드 커밋의 동일성, 내부 모듈별 별도 고지 및 대응 소스 제공 범위는 미확인이다. 최종 이미지 재대조와 승인 전까지 11-A를 유지한다. 독립 Prometheus 3.17.0은 이 플러그인과 별개다.

## 12월 21일 신규 후보 이미지 재검사

[서비스 통합 검토 ZIP](../../output/security-v51/1218-artifact-check/resolute-1221/candidate-services-review.zip)의 SHA-256은 `5d739da7d07fda43618161d531ead28b0c580e95e24a3c2ddb2af2a22ac07e5b`다. OpenBao 검토 자료와 함께 Grafana·Prometheus·restic 검토 ZIP 2개 및 고지 사본 22개를 포함한다. 서비스별 고지는 `pending-review/` 아래에서 읽을 수 있다. 동일한 원문도 출처별로 보존했다.

저장소 루트에서 아래 명령으로 검증한다. 생성 시에는 `--verify-bundle` 대신 `--bundle`과 새 파일명을 사용한다. 두 옵션 `--openbao-review`와 `--service-reviews`를 모두 유지한다. 검증기는 서비스 원본 ZIP의 고정 해시와 내부 SHA256SUMS를 검사하고 통합본의 사본 및 ZIP을 원본과 대조한다. 원본 자료가 없거나 달라지면 검증이 실패한다. 이 검사는 최종 운영 이미지의 일치 여부나 재배포 승인을 판정하지 않는다.

```powershell
python -B eduops_v31/ops/resolute-notices.py output/security-v51/1218-artifact-check/resolute-1221/raw output/security-v51/1218-artifact-check/resolute-1221/resolute-notices.zip --base output/security-v51/1218-artifact-check/candidate-619d2ed/candidate-notices.zip --verify-bundle output/security-v51/1218-artifact-check/resolute-1221/candidate-services-review.zip --openbao-review --service-reviews output/security-v51
```

[추가 고지 검토용 ZIP](../../output/security-v51/1218-artifact-check/resolute-1221/candidate-openbao-review.zip)의 SHA-256은 `fdffe9f344f2642d0f1fa3dfcdf44fc538d12185aaa829b73436c0129e499f5d`이다. 기존 후보를 보존하고 `openbao-2.7.4/pending-review/`에 Snowflake 귀속 초안, reedsolomon 후속 MIT 원문과 검토 안내를 추가했다. 운영 배포 승인은 보류한다.

저장소 루트에서 다음 명령으로 재검증한다. 새로 생성할 때는 `--verify-bundle`을 `--bundle`로 바꾸고 새 파일명을 지정한다. 두 작업 모두 `--openbao-review`를 지정해야 추가 자료를 요구한다. 기존 후보는 이 옵션 없이 검증한다.

```powershell
python -B eduops_v31/ops/resolute-notices.py output/security-v51/1218-artifact-check/resolute-1221/raw output/security-v51/1218-artifact-check/resolute-1221/resolute-notices.zip --base output/security-v51/1218-artifact-check/candidate-619d2ed/candidate-notices.zip --verify-bundle output/security-v51/1218-artifact-check/resolute-1221/candidate-openbao-review.zip --openbao-review
```

OpenBao 2.7.4의 go-jose v3 취약점은 미해결이다. 후속 정식판에서 제거 여부를 재검사한다. [추가 고지 검토](openbao_review_v51.md#12월-21일-추가-고지-확인)에서 reedsolomon 후속 커밋의 MIT 원문과 기존 파일 10개의 일치를 확인했다. v1.0.0 적용 범위 승인 전까지 기존 원문 수집 집계와 배포 보류를 유지한다.

[Ubuntu 26.04 복귀 후보 통합 고지와 Compose 설정](bookworm_review_v51.md#복귀-후보-통합-고지와-compose-검증)을 별도로 검증했다. 기존 보관본과 Bookworm 차단 판정은 유지한다. 신규 ZIP은 운영 승인 전 검토용이다.

동일한 Ubuntu 26.04 후보에서 [설치 패키지 130개 고지 검증](bookworm_review_v51.md#ubuntu-2604-패키지-고지-검증)과 [백엔드 시험 65건](bookworm_review_v51.md#ubuntu-2604-백엔드-연동)을 통과했다. [합성 자료 복원 후 서비스 기동 및 권한 검사](bookworm_review_v51.md#12월-21일-복원-db-서비스-기동-및-권한-검증)와 별도의 DB·키·첨부파일 연계 복구 2회도 통과했다. 실제 운영 계정 및 복구 목표 검증, 패키지 외부 파일의 배포 조건 검토가 남아 있다.

[Ubuntu 26.04 복귀 후보](bookworm_review_v51.md#ubuntu-2604-복귀-후보-시험)는 OS 심각·높음 탐지 없이 V51·V53 합성 자료 왕복 복원과 후보 자체 시점 복구를 통과했다. 운영 구성과 기존 차단 판정은 유지한다.

[Bookworm 복귀 DB 후속 검토](bookworm_review_v51.md)에서 심각·높음 86행에 해당하는 패키지 23개의 상위 버전을 현재 APT 저장소에서 확인하지 못했다. 탐지 예외와 운영 승인은 적용하지 않았다.

[GitHub 실행 50749187932](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/50749187932)의 두 빌드와 로컬 백엔드 이미지에서 추출한 JAR의 SHA-256이 모두 아래 재현 빌드와 일치했다. 원격의 12월 18일 기준 대조는 기존 9건으로 차단됐다. 기준 해시는 변경하지 않았다.

커밋 `619d2ed`로 백엔드와 웹을 빌드하고 웹에만 Dockerfile의 BusyBox 갱신을 추가해 다시 빌드했다. Trivy 0.77.0, 취약점 DB 2026-12-21 01:14 UTC를 사용했다. DB와 OpenBao는 기존 이미지 ID를 유지했다. [로컬 후보 보고서](../../output/security-v51/1218-artifact-check/candidate-619d2ed/candidate-review.json)에 전체 이미지 ID와 검사 범위를 기록했다.

| 이미지 ID 앞 12자리 | 심각 | 높음 | 중간 | 낮음 | 미분류 |
|---|---:|---:|---:|---:|---:|
| 백엔드 d593b43c1eab | 0 | 0 | 96 | 11 | 0 |
| 웹 최초 1da582f7a409 | 0 | 3 | 6 | 3 | 0 |
| 웹 수정 6dc36050edea | 0 | 0 | 0 | 0 | 0 |
| Noble e562c56ed450 | 0 | 0 | 108 | 10 | 0 |
| Bookworm 복귀 0c21ed327b23 | 2 | 84 | 259 | 185 | 13 |
| OpenBao 02d3c47ff969 | 0 | 1 | 2 | 0 | 0 |

OpenBao는 OS와 Go 모듈을, 나머지는 OS 패키지를 검사했다. 웹의 CVE-2026-124747은 busybox·busybox-binsh·ssl_client에 각각 집계됐다. 1.38.0-r9에서 r13으로 갱신한 뒤 OS 패키지 41개에서 검출된 항목이 없었다. Apache 설정 검사와 웹 고지문 대조가 통과했다. Trivy가 Alpine 3.25 지원 종료 정보를 확인하지 못했으며 직접 설치된 Apache 자체의 취약점은 이 결과로 판정하지 않는다.

별도 OSV 조회에서 Maven 90개, npm audit에서 운영 의존성의 알려진 취약점이 검출되지 않았다. [후보 고지 ZIP](../../output/security-v51/1218-artifact-check/candidate-619d2ed/candidate-notices.zip)은 새 JAR로 재생성한 앱 고지 170개, OS·JRE 고지 및 기존 OpenBao 자료와 pq·Snowflake 고지문을 포함한다. OpenBao 패키지 목록은 보관본과 바이트 단위로 일치했다. ZIP SHA-256은 `3e5fc48d8bd3a1097e5e8ef29923f8152e4d7e34ceefbaf5f040c3fdbde7eb3a`이다.

복귀 DB와 OpenBao의 심각·높음 차단을 유지한다. OpenBao 미수집 모듈 5개, Apache·Alpine 고지 및 기존 배포 조건 검토도 남아 있다. 후보 이미지는 로컬에만 생성했다.

## 12월 21일 백엔드 JAR 재현성 검증

[원격 실행 50732488011](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/50732488011)은 웹·백엔드 빌드와 고지 ZIP 검증에 성공했다. 기존 차단 사유 8건에 JAR 불일치가 추가됐다. 원격에는 보고서만 보관돼 있어 아래 수치는 같은 커밋 `d73d96c`을 로컬에서 다시 빌드해 비교한 결과다.

Maven·Temurin 21 이미지 `sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320`에서 네트워크를 끄고 동일한 읽기 전용 의존성 캐시로 각 빌드를 새 컨테이너에서 실행했다. 백엔드 디렉터리에서 `mvn -o -B -ntp -DskipTests clean package`를 사용했다.

| 비교 | 결과 |
|---|---|
| 기존 설정, 동일 소스 2회 | 항목 743개 내용 동일. 534개 시각 차이로 전체 해시 불일치 |
| 12월 18일 보관본과 기존 설정의 LF 빌드 | 클래스 30개와 매퍼 XML 4개 변경. V52·V53 SQL 및 SettlementRequest 클래스 추가. 내장 라이브러리 90개 동일 |
| Windows 자동 변환과 LF 빌드 | 보관본 대비 줄바꿈만 다른 항목 75개가 LF 빌드에서 해소됨 |
| 시각 고정 후 LF 빌드 2회 | 바이트 일치. SHA-256 `c8b2fe54e5141148dd6a0b8ea46f3d1d05447c5279bb15ca181a853d533e393c` |

POM의 `project.build.outputTimestamp`는 ZIP 메타데이터용 기준값 `2000-01-01T00:00:00Z`로 설정했다. POM과 SQL·XML·YML 리소스는 Git에서 LF로 고정했다. 동일 LF 소스에서 설정 변경 전후 내용이 달라진 항목은 내장 POM과 정렬된 `BOOT-INF/classpath.idx`다. 의존성 목록은 동일하나 로딩 순서가 달라질 수 있어 아래 기동 및 통합 시험을 수행했다.

[재검사 보고서](../../output/security-v51/1218-artifact-check/repro-build.json)에서도 보관본과 다른 JAR을 차단했다. 기존 해시를 교체하지 않는다. 새 후보 이미지에서 JAR과 고지 자료를 함께 추출하고 해당 이미지의 검사 결과로 다시 검수한다.

### 12월 21일 재현 빌드 기동 및 백엔드 시험

외부 네트워크와 분리한 임시 컨테이너에서 PostgreSQL 17 Bookworm, Temurin 21.0.12.1, Maven 3.9.16, ClamAV 1.5.5를 사용했다. 기동용 DB와 통합 시험용 DB를 구분했다.

- 위 SHA-256의 JAR을 `test` 프로필로 직접 실행했다. 빈 기동용 DB에 Flyway 마이그레이션 53개를 적용해 V53에 도달했다. Spring Boot 기동 시간은 12.144초였고 `/actuator/health`와 `/actuator/health/readiness` 모두 `UP`을 반환했다.
- 현재 작업 트리의 백엔드에서 `mvn -o -B -ntp clean verify '-Dtest=*Test,MigrationBridgeIT'`를 실행했다. 인증·권한 통합 시험 45건, Python 이관 연동 1건, 나머지 시험 19건이 통과했다. 실패·오류·생략은 모두 0건이다. 합성 서명을 사용한 실제 ClamAV 검사와 작업 트리의 VAT 검증 사례도 포함했다.
- 시험 후 생성된 JAR의 SHA-256은 기동한 후보와 일치했다. 시험 컨테이너와 임시 DB는 정리했다. 운영 프로필, 운영 데이터 업그레이드 및 복귀는 이번 시험 범위에서 제외했다. 기존 고지 및 취약점 차단 판정은 유지한다.

## 12월 21일 보관 자료 교차 검증

[OpenBao 추가 검토](openbao_review_v51.md)에서 go-jose v3.0.5의 높은 심각도 항목과 내부 모듈 4개의 Go 파일 316개를 대조했다. 별도 검토 파일 26개와 외부 모듈 reedsolomon v1.0.0의 사용 조건 확인이 남아 있다. 11-A와 O07은 보류한다.

작업 브랜치 `0ba7118`에서 12월 18일 [고지 자료](../../output/security-v51/1218-notices/)의 해시와 구성 검사를 다시 실행했다. 로컬 빌드의 `frontend/dist/THIRD-PARTY-NOTICES.txt`와 앱 고지 ZIP의 `web/THIRD-PARTY-NOTICES.txt`는 바이트 단위로 일치했다. 최종 배포 이미지와의 대조는 남아 있다.

[검사 기록](../../output/security-v51/1218-current/)의 각 `summary.json`과 고지 자료의 `images.json`을 이미지 ID로 연결했다. 앱은 `app`, Noble은 `db-noble`, OpenBao는 `bao`, 복귀 DB는 `db-bookworm-xml`과 일치했다. `db-bookworm`은 심각도별 건수가 같아도 다른 이미지이므로 복귀용 고지의 근거에서 제외했다.

이번 검토는 보관된 결과의 일관성만 확인했다. 이후 소스 변경을 포함한 새 이미지 검사는 수행하지 않았다. OpenBao와 복귀 DB의 차단을 유지한다. 11-A와 O07 승인 전 최종 이미지별 검사 결과, 고지 자료, 미해결 모듈의 사용·배포 근거를 다시 대조한다.

12월 18일 bao 바이너리에서 [검토 대상 26개 중 9개와 reedsolomon 파일 4개의 경로](openbao_review_v51.md#12월-21일-배포-후보-바이너리-대조)를 확인했다. [pq 및 Snowflake 원문](openbao_review_v51.md#12월-21일-pq-및-snowflake-고지-원문)을 추출했다. 12월 21일 후보에서 Snowflake 라이선스 사본 일치를 확인했다. [Snowflake 변경 설명 초안과 원본 범위](openbao_review_v51.md#snowflake-ocsp-변경-이력과-귀속-고지), 수정 파일 표시 및 reedsolomon 배포 근거를 검토하고 최종 묶음을 재확인한다.

### 12월 21일 로컬 이미지 추출본 대조

12월 18일 이미지 두 개로 실행하지 않은 임시 컨테이너를 만들고 `docker cp`로 [검사 파일](../../output/security-v51/1218-artifact-check/)을 추출한 뒤 임시 컨테이너를 제거했다.

| 이미지 | 이미지 ID (SHA-256) | 추출 파일과 SHA-256 |
|---|---|---|
| `eduops-backend:security-1218` | `26114fdce22e8ec3d75180aadc2a28b5cd4c12afab7701ac78448b632aeb5e98` | `/app/app.jar` · `7a5d86ff343dbf73a847c95c87a32bdb2dc791c9a47befafb338a58294b08b6d` |
| `eduops-web:uat-1218` | `fc3db965b51f3c93238ac52c5f8fe60f1f83b5551bf1981c8324bf71a575d826` | `/usr/local/apache2/htdocs/THIRD-PARTY-NOTICES.txt` · `544b57d80e967bd2971b80044f9bb4d5b51911494dda8988ef48f1fa2ae237d7` |

JAR 해시는 보관된 `images.json`과 일치했다. UAT 웹 고지문은 앱 고지 ZIP의 웹 고지문과 바이트 단위로 일치했다. 두 추출본을 함께 검사한 결과 기존 차단 8건(심각도별 집계 3건과 미수집 모듈 5건)으로 종료 코드 3을 반환했다. UAT 웹 이미지와 최종 운영 이미지의 동일성은 확인하지 않았다.

### 배포 고지 ZIP 생성 및 검증

12월 21일 [검토용 ZIP](../../output/security-v51/1218-artifact-check/notices-v51.zip)을 생성했다. SHA-256은 `b113e569580b83a26a4d550b71fbb4e15c13988e4f98dc43b8ef0365e9d31cb4`이다. 앱·OS·OpenBao 보관 ZIP 3개와 `openbao-2.7.4/` 아래의 pq·Snowflake 원문 2개, 전체 파일의 `SHA256SUMS`를 포함한다.

`eduops_v31`에서 아래 명령을 실행한다. 생성 시 새 파일명을 사용한다. 기존 파일은 덮어쓰지 않는다. 이미 받은 ZIP은 두 번째 명령으로 검사한다.

```sh
python -B ops/refresh-v51-notices.py ../output/security-v51/1218-notices --bundle notices-v51.zip
python -B ops/refresh-v51-notices.py ../output/security-v51/1218-notices --verify-bundle notices-v51.zip
```

두 명령 모두 보관 자료를 먼저 검증한다. 두 원문은 고정 해시와 대조하고 ZIP 내부 해시 목록과 실제 파일을 검사한 뒤 기준 파일 5개와 바이트 단위로 비교한다. 누락·추가·중복·내용 변경 시 실패한다. 고지 ZIP 검증 성공은 배포 승인을 의미하지 않는다. 아래 차단 검사와 최종 배포물 동봉 확인을 별도로 진행한다.

### 배포 전 보관 자료 검사

고지 ZIP, 웹 고지문, 백엔드 JAR을 함께 검사하려면 `eduops_v31`에서 다음 명령을 실행한다. 예시는 12월 18일 이미지 추출본과 12월 21일 생성한 ZIP을 사용한다. 운영 후보 검수 시 세 경로를 해당 후보의 파일로 바꾼다.

```sh
python -B ops/refresh-v51-notices.py ../output/security-v51/1218-notices --verify-bundle ../output/security-v51/1218-artifact-check/notices-v51.zip --check-blockers ../output/security-v51/1218-artifact-check/THIRD-PARTY-NOTICES.txt --jar ../output/security-v51/1218-artifact-check/app.jar
```

기준 자료가 유효하면 통합 검사는 지정한 파일의 누락·불일치와 기존 차단 사유를 함께 표시한다. 12월 21일 대조에서는 세 파일이 일치했고 기존 차단 8건으로 종료 코드 3을 반환했다. ZIP 또는 JAR 옵션을 생략하면 해당 검사를 건너뛰었다고 표시한다. 기준 자료 오류로 검사가 중단되거나 일부 검사가 생략되면 전체 검증 완료로 처리하지 않는다.

위 명령 끝에 `--report review-v51.json`을 추가하면 [검사 보고서](../../output/security-v51/1218-artifact-check/review-v51.json)와 같은 형식으로 UTC 생성 시각, 검사 이미지 ID, 항목별 결과, 차단 사유와 건수를 저장한다. 기존 파일은 덮어쓰지 않으므로 실행마다 새 경로를 지정한다. `blockerCount`는 차단 사유의 수다. 예시의 8건은 심각도별 집계 3건과 모듈 5건이다.

전체 `status`는 기준 자료 검사 오류 시 `error`, 차단 사유가 있으면 `blocked`, 차단 없이 생략된 검사가 있으면 `incomplete`, 전 항목 통과 시 `passed`다. 기준 자료 오류 시 `error` 필드에 원인이 기록되고 `checks`는 비어 있다. 종료 코드 0이어도 `checks`에 `skipped`가 있는지 확인한다. 보고서는 운영 승인을 부여하지 않으며 `deploymentApproved`는 항상 false다.

`eduops_v31`에서 웹 빌드 후 실행한다. 최종 웹 이미지에서 꺼낸 고지문이 있으면 마지막 인수로 그 파일을 지정한다.

```sh
python -B ops/refresh-v51-notices.py ../output/security-v51/1218-notices --check-blockers frontend/dist/THIRD-PARTY-NOTICES.txt
```

최종 앱 이미지에서 추출한 JAR까지 대조하려면 위 명령 끝에 `--jar 경로/app.jar`를 추가한다. 보관된 SHA-256과 다르면 종료 코드 3을 반환한다. 옵션을 생략하면 JAR 대조를 건너뛰었다고 표시한다.

12월 18일 보관본 전용 검사다. 이미지별 CSV와 요약의 심각도별 건수를 대조한다. 심각·높음 항목, OpenBao 미수집 모듈, 웹 고지문 차이가 있으면 종료 코드 3을 반환한다. 자료 누락이나 검사 오류도 전환을 보류한다. 현재 보관본은 복귀 DB와 OpenBao의 검사 결과 및 모듈 5개로 차단된다. 종료 코드 0이어도 미분류 항목 검토, 최신 이미지 검사와 배포 승인은 별도로 진행한다.

## 12월 18일 로컬 재빌드 결과

Trivy 0.77.0과 12월 17일 19:10 UTC 취약점 DB로 검사했다. [검사 자료](../../output/security-v51/1218-current/)의 이미지 ID에만 적용한다. 앱과 DB는 OS 패키지, OpenBao는 OS와 Go 모듈을 검사했다. 아래 12월 17일 원격 CI 결과는 이력으로 유지한다.

| 이미지 | 심각 | 높음 | 미분류 | 로컬 판정 |
|---|---:|---:|---:|---|
| 앱 | 0 | 0 | 0 | 통과 |
| Noble DB | 0 | 0 | 0 | 통과 |
| OpenBao 2.7.4 | 0 | 1 | 0 | 차단 |
| Bookworm 복귀 DB | 2 | 84 | 49 | 차단 |

차단 예외는 적용하지 않았다. Bookworm 고지 자료에는 libxml2를 갱신 대상에 추가한 재빌드 후보를 사용했다.

### 12월 18일 OpenBao 버전 간 복구와 고지 자료

격리 환경에서 OpenBao 2.7.3으로 만든 Raft 스냅샷을 2.7.4에 복원하고 원래 시험 키로 봉인을 해제했다. 이전 버전에서 감싼 첨부파일 키로 복호화한 결과가 합성 원문 및 SHA-256과 일치했다. 최초 첨부 시험에서 원본 중지 요청부터 다운로드 검증까지 54.247초가 걸렸다. DB 재백업과 두 번째 복원 후에도 다운로드 검사가 통과했다.

추가 시험에서 2.7.3으로 합성 문자열을 주민번호·계좌번호·예금주 키로 각각 암호화해 임시 DB의 payee_secure에 저장했다. 2.7.4 복원 직후와 DB 재백업·재복원 후 모두 세 값과 첨부 원문이 일치했다. 계좌 암호문의 지급 대상자 ID, 이력 ID, 필드를 각각 바꾼 요청은 모두 거부됐다. Transit 클라이언트와 DB 복구를 검증했다. 개인정보 입력·재인증 화면, 운영 키, 역방향 버전 전환은 별도 검증 대상이다.

[이미지 ID와 JAR 해시](../../output/security-v51/1218-notices/images.json)를 [고지 자료 해시 목록](../../output/security-v51/1218-notices/SHA256SUMS)에 포함했다. 아래 결과는 원문 수집 및 무결성 확인 범위다. 11-A와 O07은 보류한다.

| 자료 | 확인 결과 | 남은 검토 |
|---|---|---|
| [앱](../../output/security-v51/1218-notices/application-notices-v51.zip) | 검사 이미지에서 추출한 JAR의 Maven 90개와 기존 목록 일치. 로컬 웹 의존성 80개 고지 재생성 | 내장 고지 없는 19개 원문 범위와 최종 웹 이미지 대조 |
| [OS·JRE](../../output/security-v51/1218-notices/os-notices-v51.zip) | 앱 140개, Noble 140개, Bookworm 152개 패키지별 copyright와 JRE 고지 확인 | 재배포 및 소스 제공 조건 |
| [OpenBao](../../output/security-v51/1218-notices/openbao-notices-v51.zip) | Go 293개 중 288개 원문 확보. 내부 경로 4개는 대표 파일 표기 확인. Alpine 28개는 패키지 목록 포함 | 내부 경로별 적용 범위, github.com/yeqown/reedsolomon v1.0.0, Alpine 원문. 다른 서비스의 미확인 항목은 별도 유지 |

[소스 대조 기록](../../output/security-v51/1218-notices/openbao-sources.json)에 [OpenBao 2.7.4의 go.mod](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/go.mod) 경로와 소스 해시를 기록했다. api, api/auth/kubernetes, internal/helper/stubbolt, sdk에서 각각 한 파일의 MPL-2.0 표기를 확인했다. [reedsolomon v1.0.0](https://github.com/yeqown/reedsolomon/tree/v1.0.0)은 Go 프록시 ZIP 10개 파일에서 라이선스 파일이나 copyright·license·SPDX 표기를 찾지 못했다. 해당 버전의 사용·배포 근거 확인 전까지 보류한다.

저장소 루트에서 재검증한다. 두 OpenBao 버전을 다르게 지정할 때만 `-RestoreBaoImage`가 필요하다.

```powershell
python -IB eduops_v31/ops/refresh-v51-notices.py output/security-v51/1218-notices
./eduops_v31/ops/docker/verify-recovery.ps1 -DbImage eduops-db-noble:security-1218 -BaoImage 87439dcbd251 -RestoreBaoImage eduops-services:security-1218 -ResticImage restic/restic:0.20.0
```

### 12월 18일 업무 API 및 왕복 이관

앱 `eduops-backend:security-1218`, OpenBao `eduops-services:security-1218`, 기본 DB `eduops-db-noble:security-1218`, 복귀 후보 `eduops-db-bookworm:xml-review-1218`를 사용했다. 로컬 격리 환경에서 합성 데이터로 실행했다.

| 범위 | 검증 결과 |
|---|---|
| 백엔드 | Noble DB와 ClamAV를 연결한 Maven 검증에서 63건 통과, 실패·오류·생략 0건 |
| Noble 지급 API | 요청·검토·승인, 5만 원 부분 이체와 6만 7천 원 잔액 이체, 두 이체 취소의 동시 요청·재전송·충돌 검사 통과. 원장, 상태 변경 이력과 감사 기록 일치 |
| 양쪽 DB의 갱신·세무 API | 갱신 업무 6건 중 2건 인계 후 기존 담당 4건, 새 담당 2건 및 감사 기록 확인. 지급 사례 9건, 신고·납부 동시 요청, 원장·감사 대조 통과 |
| Noble 교육·업무 API | 7개 역할의 교육·일정 변경, CSV와 엑셀 양식 접근, 추가 권한을 받은 일반 사용자의 양식 6종 차단 확인. 교재·강사·플랫폼·지급 초안 변경 25건과 감사 기록 일치 |
| Bookworm → Noble → 새 Bookworm | 각 단계에서 67개 테이블의 행 수·내용 해시, 금액 집계 11개, 시퀀스 3개, 권한 검사 1,476건, 한글 검색과 혼합 정렬 결과 일치. Noble에서 기관과 1원 지급을 추가하고 시퀀스를 진행한 뒤 변경 후 기준으로 역이관 확인 |

[API 전용 검사](docker_deployment.md#일반-배포-이미지의-업무-api-회귀-검사)는 브라우저 검수를 포함하지 않는다. 왕복 이관은 `verify-alpine-import.ps1 -RoundTrip`으로 실행했다. 실제 원본 금액 대조, 세무 기준 승인, 현업 수신 확인은 별도다.

### 12월 18일 격리 복구 재시험

위 Noble DB와 OpenBao 2.7.4 로컬 이미지, restic 0.20.0, 합성 자료를 사용했다. 앱 검증은 현재 백엔드 소스를 Maven에서 실행했다. 운영 호스트와 배포용 앱 JAR은 시험 범위에서 제외했다.

| 시험 | 결과 |
|---|---|
| verify-db-restart.ps1 | Peer·SCRAM 인증과 잘못된 접속 거부를 확인했다. 즉시 종료 요청부터 재시작 후 쓰기 검증까지 3.743초가 걸렸다. |
| verify-noble-compose.py | 네트워크 격리, 인증 및 컨테이너 재생성 후 데이터 보존을 확인했다. |
| verify-openbao.ps1 | OpenBaoLiveIT 3건이 통과했다. 첨부 키 동시 처리, 역할 분리와 필드 연결, Transit 암복호화를 확인했다. |
| verify-recovery.ps1 | pgBackRest 전체 백업 35.005초, Raft 스냅샷 0.502초, restic 백업·검사 6.356초가 걸렸다. 원본 중지 요청부터 복원한 키로 첨부 다운로드 검증까지 109.825초가 걸렸다. |
| 재백업과 두 번째 복원 | WAL 재개·재백업 20.546초, 두 번째 DB 복원·검증 20.440초, 첨부 다운로드 시험 25.276초가 걸렸다. 두 복원 시점 모두 이후 지급 건이 제외됐고 복원 후 쓰기가 가능했다. |

동시에 다른 로컬 빌드·검사를 수행했다. 운영 RPO/RTO 판정과 12-B 승인은 보류한다.

## 12월 18일 V51 고지 자료 무결성 재검증

12월 17일 앱 ZIP의 Maven 90개 목록을 `output/security-v51/1215` 보관본과 대조했다. 내장 고지 137개의 SHA-256과 출처 기록·원문 6개가 모두 일치했다. 누락·변조 시 거부하는 검사를 포함해 `test_v51_notices.py` 7건이 통과했다. 런타임 파일 394개와 Go 모듈·버전 1,097쌍의 기존 자료도 오프라인 검증을 통과했다.

검증기는 V51 보관본과 다른 Maven 목록을 거부한다. 의존성이 변경되면 새 목록과 고지 원문을 별도로 검토해야 한다. Go 미확인 60쌍, 재배포 조건 및 이미지 4개의 보안 판정은 계속 보류한다.

## 12월 17일 배포 고지문 대조

[검증 자료와 SHA-256 목록](../../output/security-v51/1217-notices/SHA256SUMS)을 추가했다. 11-A와 O07은 계속 보류한다.

| 대상 | 확인 결과 | 남은 검토 |
| --- | --- | --- |
| [앱 고지 ZIP](../../output/security-v51/1217-notices/application-notices-v51.zip) | 로컬 작업본을 테스트 생략으로 재빌드했다. Maven 90개와 npm 80개 모두 라이선스 선언이 있다. Maven 71개는 내장 고지, 19개는 기존 출처 기록과 대조했다. | 19개 원문 제공 범위, 프런트엔드 대체 고지와 재배포 조건 확인 |
| [Ubuntu 고지 ZIP](../../output/security-v51/1217-notices/ubuntu-notices-v51.zip) | 기존 shadow-check-1217 앱과 Noble DB 이미지에서 각각 설치 패키지 140개를 copyright 파일에 연결했다. JRE 고지 파일도 기존 해시와 대조했다. | JRE 소스 제공 조건과 최종 배포 이미지 확인 |
| [Go 미확인 목록](../../output/security-v51/1217-notices/go-review.csv) | 12월 16일 자료의 미확인 모듈·버전 60쌍을 실행 파일별로 연결했다. Grafana 53행, OpenBao 5행, Prometheus 2행, restic 1행이다. | Grafana 플러그인과 각 모듈의 원문, Alpine 원문 및 ClamAV UnRAR 검토 |

앱 ZIP의 기준 JAR SHA-256은 `8ee6c7065a87788926fc8331dafd972544f7d2a96964477a3e07f07ae73697dd`이다. Ubuntu 증거를 수집한 앱 이미지에는 이전 JAR이 들어 있다. 최종 이미지 확정 시 포함 JAR과 고지 자료를 다시 대조해야 한다.

저장소 루트에서 다음 명령으로 저장된 자료를 오프라인 검증한다.

```powershell
python -IB eduops_v31/ops/package-runtime-notices.py --verify
python -IB eduops_v31/ops/go-notices.py --verify
python -IB eduops_v31/ops/review-v51-notices.py output/security-v51/1217-notices
```

## 12월 17일 운영 전환 판단

검토 커밋 [a04a995](https://github.com/mikeyoh01-ship-it/EduManager/commit/a04a995) · [CI 49986164934](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49986164934) · 7/11개 통과 · 로컬 HEAD에 릴리스 태그 없음

프론트엔드, 백엔드, 의존성, 배포 설정, 업무 API, 웹·ClamAV 이미지가 통과했다. 업무 API 작업에서 Noble 왕복 이관과 지급·세금·원장 대조를 확인했다. Noble 이미지 보안 검사 이후의 인증·장애 복구 및 독립 Compose 검사는 이번 원격 실행에서 건너뛰었다. 이전 로컬 결과는 별도 근거로만 사용한다.

### 우선 처리할 차단 항목

[보안 검토 기록](security_impact_v51.md)과 함께 확인한다. 직전 실행과 이번 실행의 보고서 8개에서 ZIP 해시와 대상 커밋을 확인했다. 아래 네 이미지의 심각·높음 탐지 목록은 패키지 및 버전별로 직전과 동일하다. 고유 공지 수는 이미지별 집계이며 이미지 간 중복이 있다.

| 용도 | CI 검사 | 심각 | 높음 | 고유 공지 | 다음 판정 조건 |
|---|---|---:|---:|---:|---|
| 기본 앱 | [app](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49986164934/job/154078642247) | 0 | 2 | 1 | Ubuntu shadow 수정 여부 확인 후 재빌드·업무 API 재시험 |
| 기본 DB | [db-noble](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49986164934/job/154078642342) | 0 | 2 | 1 | 같은 공지의 Noble 판정 확인 후 재빌드·인증·복구·Compose 재시험 |
| 키 관리 | [bao](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49986164934/job/154078642253) | 0 | 10 | 7 | 내장 Go·x/net·go-jose를 모두 재검사하고 역할 분리·기존 암호문·Raft 복구 확인 |
| 복귀용 DB | [db-bookworm](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49986164934/job/154078642294) | 2 | 82 | 30 | 심각 2행부터 판정하고 승인 가능한 복귀 이미지로 최신 자료의 역이관 검증 |

1. **보안·개발** — 기본 구성과 복귀용 이미지 모두 차단 상태다. 최종 이미지별 다이제스트에 수정 근거 또는 승인된 예외와 만료일을 연결한다. 실행 파일 제거와 네트워크 분리만으로 통과 처리하지 않는다.
2. **업무·운영** — [잔여 승인 12건](acceptance_v51.md#잔여-승인-12건)에 담당자와 내부 증빙을 지정한다. 원본 기준 확정, 실제 담당자 수신, 세무 예시 검수, [이관 배치 대조](migration_review.md#내부-검수용-배치-기록)와 호스트·복구 실측을 진행한다. 원본 사본은 Git에 넣지 않는다.
3. **배포 승인자** — 아래 승인 전 확인 항목과 재시험 결과를 검토한다. 배포 및 복귀 대상, 작업 시간, 중단 조건, 결정권자를 기록한 뒤 승인한다. 미해결 상태에서는 운영 전환과 릴리스 태그 발행을 보류한다.

| 최종 후보 커밋·태그 | CI·이미지 다이제스트 목록 | UAT 회차·승인 번호 | 작업 시간(KST) | 복귀 대상·결정권자 | 승인자·승인일 | 결정 |
|---|---|---|---|---|---|---|
| 미확정 | 미확정 | 미승인 | 미정 | 미확정 | 미정 | 보류 |

## 12월 17일 이전 실행 및 로컬 검토

커밋 `fc7d2c6`의 [CI 실행 49979137538](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49979137538)은 7/11개 작업이 통과했다. 심각·높음 탐지 행은 앱 2개, Noble 2개, Bookworm 84개, OpenBao 10개다. 이후 [앱·Noble 보완 조치](security_impact_v51.md)로 재빌드한 로컬 이미지에서 Noble 인증·데이터 보존·장애 복구와 지급·세금 API, 원장·감사 대조가 통과했다. 두 이미지 모두 높음 2행이 남아 배포를 보류한다.

로컬 [Noble 앱 연동 및 시점 복구](docker_deployment.md#noble-앱-연동과-시점-복구-검증)에서 `c118f6e`의 백엔드 JAR을 기존 V51 런타임 이미지에 넣어 지급·세금 API와 원장·감사 대조를 통과했다. 별도 합성 복구 시험에서 원본 중지부터 첫 복호화 다운로드 확인까지 51.826초, WAL 보관 재개와 재백업 17.021초, 두 번째 DB 복원 20.935초, 두 번째 앱 다운로드 검사 22.073초가 걸렸다. 첫 지점에는 900원, 두 번째 지점에는 900원과 125원만 남았다. 두 번째 검사에서는 첫 복원본의 파일과 OpenBao를 유지했다. 해당 로컬 시험 이후의 원격 판정은 상단에서 확인한다.

Noble 후보 `eduops-db:noble-review-1216`으로 [격리 HTTP 성능 검사](docker_deployment.md#격리-http-성능-검사)를 실행했다. 20명 동시 조회 200건에서 p95 218 ms, 오류 0건이었다. 같은 이미지로 `./ops/docker/verify-backend.ps1 -DbImage eduops-db:noble-review-1216`을 실행해 지급 승인·이체 정정·취소·교재 결제 배분 경합을 포함한 백엔드 테스트 60개가 모두 통과했다. 로컬 합성 자료로 검증했으며 운영과 같은 환경에서의 인수 시험은 남아 있다.

커밋 `8adb3f2`의 [CI 실행 49939654940](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49939654940)에서 11개 작업 중 9개가 통과했다. [Bookworm → Noble → 새 Bookworm 왕복 이관](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49939654940/job/153924060110)과 [Noble 인증·장애 복구](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49939654940/job/153924060161)는 통과했다. 기존 DB와 OpenBao 이미지 검사 실패로 운영 반영을 보류한다.

로컬 [Noble 왕복 이관](docker_deployment.md#postgresql-17-bookworm과-noble-간-전환-리허설)에서 합성 테이블 67개, 시퀀스 3개 및 권한 비교 1,476건이 양방향으로 일치했다. [CI와 로컬 검사](security_impact_v51.md)에서 각각 기존 DB 84행과 OpenBao 9행이 차단됐다. Noble 심각·높음 0건을 확인했다. 실제 원본 대조와 현업 승인 전에는 운영 이미지 및 데이터 볼륨을 유지한다.

## 12월 16일 후보 확인

`12e5ebe`의 최초 실행은 8/11개 통과했다. Maven 3.9.9 다운로드 실패 후 [업무 API 작업 재실행](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49760217964/job/153381064953)이 성공해 최종 9/11개 통과했다.

커밋 `12e5ebe`의 [CI 실행 49760217964](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49760217964)에서 신규 DB 인증 및 Noble 재시작 시험은 통과했다. [보안 증빙](security_impact_v51.md)에서 Bookworm 심각 2행·높음 78행, OpenBao 높음 9행을 확인했다. Noble은 심각·높음 0행이다. 기존 이미지 보안 차단과 운영 전환 보류를 유지한다.

이후 로컬 [복구 훈련](../ops/docker/recovery/db.sh)에서 신뢰 기반 접속을 제거하고 임시 암호를 사용했다. Noble DB 초기화 직후와 두 차례 복원 직후에 소켓 peer, TCP SCRAM, 정상 인증 및 잘못된 암호 거부를 확인했다. 격리된 저장소에 임시 암호를 별도로 유지했으므로 운영 비밀 자체의 분실 복구는 검증 범위에 포함되지 않는다. 원본 중지부터 Raft 키와 첨부 복원 및 다운로드 확인까지 49.037초, WAL 재개·재백업 19.182초, 두 번째 시점 복원 22.108초였다.

커밋 `618d2ee`의 [CI 실행 49758550137](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49758550137)에서 11개 중 9개가 통과했다. Noble 재시작 검사를 포함한다. 기존 DB와 OpenBao 이미지 보안 검사 실패로 배포를 보류한다.

이후 로컬에서 [신규 DB 인증 설정](docker_deployment.md#postgresql-17-초기-인증과-기존-볼륨-점검)을 변경했다. 아래 초기 시험에서 허용됐던 루프백 오인증은 새 볼륨을 사용한 재시험에서 거부됐다. Noble과 Bookworm에서 재시작 전후 별도 컨테이너와 루프백의 잘못된 암호, 소켓의 계정 불일치를 모두 거부했다. 정상 접속과 거래 검증에 통과했고 재시작 측정값은 각각 2.026초와 3.011초였다. 운영 볼륨의 규칙은 확인하지 않았다.

### Noble 전환 승인 검토 · 보류

로컬 이미지 `eduops-db:noble-review-1216`에서 다음 시험을 수행했다. 운영 데이터와 실제 인증 정보는 사용하지 않았다.

| 검증 | 결과 | 승인 전 확인 |
|---|---|---|
| [DB 재시작](../ops/docker/verify-db-restart.ps1) | Compose 예시의 DB명·서울 시간대·비밀번호 파일 경로로 실행했다. 별도 컨테이너의 정상 인증과 잘못된 암호 거절을 중단 전후 확인했다. 확정 900 유지, 미확정 77 제외, 재기동 후 125 추가까지 2.146초와 4.855초였다. | 컨테이너 내부 루프백은 잘못된 암호도 허용했다. 운영 접근 규칙과 로컬 접속 권한을 확인한다. 새 CI 단계는 로컬 검증만 완료했다. |
| [통합 복구](../ops/docker/verify-recovery.ps1) | OpenBao `check-ab508d6` 및 restic `review-v51-1215`와 격리 실행했다. 원본 중지 요청부터 복원한 키로 첨부 다운로드 검증까지 65.257초였다. WAL 재개·재백업 16.445초, 두 번째 DB 복원 19.274초였다. 첫 시점 900, 두 번째 900·125가 남았고 시점 이후 거래는 제외됐다. | 운영 규모 및 장애 시나리오별 RPO/RTO를 별도 측정한다. |
| [원본 이관과 인수](migration_review.md) | 참조본 428건과 과정 후보 62건 재대조 | 승인된 원본·증빙으로 차이를 해소하고 현업 인수 결과를 기록한다. |

기본 이미지 교체와 운영 승인은 별개다. 실제 후보 이미지 식별자와 패키지 검토, OpenBao 보안 차단 해소, 운영 검수 및 복귀 승인 기록을 확인한 뒤 전환 여부를 결정한다.

### 원격 CI 이력

커밋 `4909526`의 [CI 실행 49754411823](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49754411823)은 최초 8/11개 통과했다. Maven Central의 상위 POM 요청이 HTTP 429로 실패한 뒤 [의존성 작업 재실행](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49754411823/job/153279751125)이 성공해 최종 9/11개 통과했다. 기존 DB와 OpenBao 이미지 검사는 계속 실패했다. Noble 검사는 통과했으나 운영 전환은 승인하지 않았다. [왕복 이관 시험](docker_deployment.md#postgresql-17-bookworm과-noble-간-전환-리허설)은 이 커밋 이후 로컬에서 별도로 수행했다.

커밋 `6e3f83a`의 [GitHub Actions 실행 49750311272](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49750311272)은 11개 중 7개가 통과했다. 추가한 Noble DB 검사는 통과했으며 기존 DB와 OpenBao는 보안 검사에서 차단됐다. 업무 API는 Maven 배포 파일 다운로드, 의존성 검사는 Spring Boot 상위 POM 조회에서 실패해 이후 검증을 완료하지 못했다. 로컬 재시도 시험 8건은 통과했다. 변경 후 원격 재검증이 필요하다.

Noble DB 로컬 장애 시험에서 재시작까지 1.827초가 걸렸다. ClamAV 연동 백엔드 회귀는 생략 없이 통과했고 이관 도구의 합성 시험 34건도 통과했다. 운영 복구 시간과 실제 이관 금액은 별도 검수 대상이다. 운영 DB 기본 이미지와 기존 볼륨은 변경하지 않았다.

커밋 `ab508d6`의 [GitHub Actions 실행 49695813498](https://github.com/mikeyoh01-ship-it/EduManager/actions/runs/49695813498)에서 10개 작업 중 8개가 성공했다. DB 이미지에서 심각 2건·높음 78건, OpenBao 이미지에서 높음 2건이 보고돼 두 검사가 실패했다. 이 수치는 해당 실행의 탐지 건수다. 아래 이전 조합의 공지 수와 합산하지 않는다.

[같은 커밋의 로컬 재검사](security_impact_v51.md)에서도 두 이미지의 차단 건수가 동일했다. 보안 조치 후 배포 후보 커밋의 CI 성공 기록과 [인수 시험 및 잔여 승인 근거](acceptance_v51.md)를 함께 검토한다. 후보가 바뀌면 변경 영향과 재시험 범위를 기록한다.

[Trixie DB와 OpenBao 영향 검토](security_impact_v51.md)에서 우선 공지 21개를 대조했다. 두 후보 모두 차단 상태다. 아래 11개 조합은 12월 15일 검토 기록이며 Trixie 전환은 승인되지 않았다.

### 대체 DB 전환 검토

[Noble 후보 검증](security_impact_v51.md#ubuntu-2404-기반-postgresql-17)에서 OS 검사 심각·높음은 모두 0건이며, 합성 자료의 논리 이관과 정렬 대조에 통과했다. 통합 복구는 첫 실행의 암호화 오류 후 단독 재시험에서 두 시점 모두 통과했다. 우선 검토 후보로 기록한다. 기본 Bookworm과 원격 CI는 변경하지 않았다. 전환 전 동시 부하 재검증, 최종 패키지 및 고지 검토, 실제 이관과 복귀 훈련 및 별도 승인이 필요하다. OpenBao는 정식 이미지의 차단 항목이 남아 있다.

12월 16일 격리 시험에서 Bookworm과 Alpine의 PostgreSQL 17에 [혼합 기관명 표본 7개](../ops/docker/check-alpine-import.sh)를 적용했다. Bookworm 기본 정렬의 첫 항목은 가온교육, Alpine 기본 정렬은 B교육이었다. 두 환경 모두 한국어 ICU, 영어 ICU에서 한글 우선 정렬, 여기에 구두점 가중치 조정을 추가한 설정에서 가온-교육이 먼저 나왔다. 세 경우 모두 기존 순서와 달라 기본 이미지를 유지한다. 정렬 정책을 확정한 뒤 복원 데이터로 목록 페이지 경계와 검색·출력을 재검증한다.

## 장애 및 복구 알림 검증

[관리자 알림 구성](docker_deployment.md#관리자-장애-및-복구-알림)을 외부 통신이 차단된 임시 환경에서 시험했다. Grafana에서 앱 및 PostgreSQL 수집 상태와 pg_up을 확인했다. PostgreSQL 수집기 중지, 모니터링 계정 연결 차단, 앱 일시 정지에 대해 내부 웹훅이 critical 장애 3건과 복구 3건을 수신했다. 각 쌍의 식별자와 시작 시각이 일치했다.

저장소 루트에서 실행한 시험 명령은 다음과 같다.

```powershell
& ./eduops_v31/ops/docker/verify-images.ps1 -Monitoring -AppImage eduops-app:runtime-qa-v51 -WebImage eduops-web:curl-check-1216 -DbImage eduops-db:check-ab508d6 -BaoImage eduops-bao:check-ab508d6 -GrafanaImage eduops-grafana:metrics-v51
```

실제 수신 주소는 등록하지 않았다. 운영 HTTPS 전송, 방화벽, 수신자 확인과 운영 임계시간 검수가 남아 있어 잔여승인 12-A는 보류한다.

## 12월 16일 앱·웹 교체 및 복귀 시험

[격리 복귀 시험](docker_deployment.md#격리-복귀-시험)에서 V51 임시 DB를 유지한 채 qa-v51에서 review-v51-1214로 교체했다. 다음 교체에서 qa-v51 웹 기동을 의도적으로 실패시켰다. 직전 앱·웹 이미지 ID로 돌아온 후 준비 상태, Apache 설정, 첫 화면, CSRF 프록시 및 합성 결제 2건 합계 1,025를 확인했다. Linux 모의 시험에서 교체 실패 시 .env 원본 유지와 성공 시 태그 갱신·권한 보존을 확인했다.

이 시험은 로컬 검수 태그 두 쌍을 사용했다. 최종 승인 이미지와 운영 호스트의 복귀 시험, 외부 HTTPS 및 실제 업무 점검은 남아 있다. 보안 검사 실패에 따른 배포 보류를 유지한다.

## 12월 16일 자동 재시작 및 연속 복구 시험

격리된 로컬 컨테이너에서 합성 자료로 각각 한 번 실행했다. 아래 명령은 저장소 루트 기준이다.

```powershell
& ./eduops_v31/ops/docker/verify-db-restart.ps1 -DbImage eduops-db:check-ab508d6
& ./eduops_v31/ops/docker/verify-recovery.ps1 -DbImage eduops-db:check-ab508d6 -BaoImage eduops-bao:check-ab508d6 -ResticImage eduops-restic:review-v51-1215
```

| 측정 범위 | 소요 시간 | 결과 |
|---|---:|---|
| DB 즉시 종료 요청부터 자동 재시작 및 새 쓰기 확인까지 | 2.996초 | 확정 900 유지, 미확정 77 제외, 신규 125 저장 |
| 원본 중지 요청부터 앱의 첨부 다운로드 확인까지 | 68.857초 | restic 무결성 검사, DB 지정 시점 복원, OpenBao Raft 복원 및 봉인 해제, 복호화한 파일 대조 통과 |
| 복원된 DB의 WAL 보관 재개와 재백업 및 다음 복구 지점 확인 | 23.207초 | 새 전체 백업과 추가 결제 기록 후 pgBackRest 검사 통과 |
| 첫 복원 DB 중지부터 새 DB의 두 번째 복원 확인까지 | 36.048초 | 900과 125만 유지, 이후 33 제외, 첨부 메타데이터 1건 |

자동 재시작과 백업 복원은 별도 시험이다. 운영 서버 재부팅, 실제 자료 규모, 장애 감지와 승인 대기, 운영 키 관리자의 봉인 해제 시간은 측정하지 않았다. [복구 훈련 절차](docker_deployment.md#격리-복구-훈련)를 참고해 운영 환경의 데이터 손실 구간과 복구 시간을 따로 측정한다. 잔여승인 12-B는 보류한다.

## 12월 16일 실행 환경 고지 검토

[실행 환경 고지 ZIP](../../output/security-v51/1216-notices/runtime-notices-v51.zip)과 [앱 고지 ZIP](../../output/security-v51/1216-local/application-notices-v51.zip)을 함께 검토한다. [이미지별 집계](../../output/security-v51/1216-notices/summary.json)는 16일 앱·웹·DB·OpenBao·ClamAV와 15일 부속 서비스 6개를 합친 검토 자료다. 아래 15일 조합의 통계와 구분한다. 최종 배포 이미지가 확정되면 ID와 원문을 다시 대조한다.

| 범위 | 확보한 자료 | 남은 확인 |
|---|---|---|
| OS | 전체 3,477행 중 Go 이외 457행. 앱 140행과 DB 152행은 각각 이미지의 저작권 파일에 연결했다. | 라이선스 공란 15행 중 앱·DB 14행은 연결된 원문을 검토한다. 웹의 .httpd-so-deps는 의존 패키지 구성을 확인한다. Alpine 패키지별 원문 수집은 남아 있다. |
| Temurin 21.0.13.1 | 실행 파일 등 4개 해시와 legal 원문 34개를 기존 기록과 대조하고 NOTICE를 포함했다. | 배포 방식별 원문과 소스 제공 범위를 확인한다. |
| 서비스 | [출처와 해시](../../output/security-v51/1216-notices/sources.json) 27건. Apache 2.4.72, OpenBao 2.7.3, ClamAV 1.5.5와 부속 서비스 고지 자료를 포함한다. | ClamAV의 UnRAR 등 부속 코드 포함 여부, Grafana 수정 내역과 번들 플러그인별 조건을 확인한다. |
| Go 모듈 | 원본 검사 3,020행의 라이선스 열이 비어 있어 별도 수집했다. 이름·버전 1,097개 조합 중 1,037개에서 고지 파일을 확보했다. | 미확인 60개 조합의 출처와 원문을 검토하고 확보한 자료는 배포 바이너리와 대조한다. |

### Go 모듈 고지 자료

[원문 ZIP](../../output/security-v51/1216-notices/go-notices.zip) · [버전별 출처와 해시](../../output/security-v51/1216-notices/go-notices.json) · [미확인 목록](../../output/security-v51/1216-notices/go-pending.csv)

검사 대상별 2,959행을 중복 제거한 원문 422개에 연결했다. ZIP의 index.json에서 각 파일의 해시를 찾아 texts 폴더의 같은 이름 파일을 열 수 있다. 공개 Go 프록시의 버전별 모듈 루트에서 파일을 가져왔고 Go 표준 라이브러리 두 버전과 RoaringBitmap은 버전 태그의 LICENSE를 사용했다. 수집 상태는 라이선스 적합성이나 하위 폴더 고지의 완전성을 보증하지 않는다.

직접 대조할 59개 조합은 버전 공란, 로컬 경로 또는 표준 모듈 버전과 다른 서비스 표기다. 빌드 기록과 플러그인별 소스 버전을 확인한다. 별도로 yeqown/reedsolomon v1.0.0은 루트에서 고지 원문을 찾지 못했다. 다른 버전의 조건을 대신 적용하지 않는다.

저장소 루트에서 `python -B eduops_v31/ops/go-notices.py --verify`로 오프라인 검증한다. 옵션 없이 실행하면 수집 대기 및 재시도 대상만 조회한다.

저장소 루트에서 `python -B eduops_v31/ops/package-runtime-notices.py --verify`로 ZIP과 내부 파일, 원문, 패키지 수 및 JRE 해시를 확인한다. 옵션을 빼면 기록된 앱·DB 이미지가 있는 로컬 Docker에서 다시 생성한다. 검증 성공은 고지 자료의 무결성을 의미한다. 11주차 승인은 보류한다.

## 12월 15일 조합의 우선 검토 항목

가장 먼저 DB의 심각 공지 2개를 검토한다. 두 패키지는 PostgreSQL 17과 pgBackRest 모두에 필요하며 검증 당시 설치 가능한 상위 버전이 없었다. 운영 영향 판정과 잔여 위험을 수락한 기록이 없다. 격리 기능 시험 통과만으로 이 항목을 닫지 않는다.

## 검토한 조합

기존 11개 중 일반 앱, 강화 웹, Tempo 제외 Grafana를 선택했다. 11개 모두 로컬 이미지 ID를 검사 기록과 대조했다. 개별 시험 결과를 합산했으며 11개 전체를 운영 호스트에서 함께 기동한 이력은 없다. 최종 배포 태그와 레지스트리 다이제스트는 미확정이다.

| 항목 | 기존 검토 조합 | 현재 후보 조합 |
|---|---:|---:|
| 패키지 행 | 3,634 | 3,547 |
| 전체 공지 행 | 1,155 | 1,100 |
| 심각 행 / 고유 공지 | 3 / 2 | 2 / 2 |
| 높음 행 / 고유 공지 | 142 / 44 | 134 / 42 |

[이미지별 검사 범위 및 ID](../../output/security-v51/1215/candidate/summary.json) · [고유 공지 44개](../../output/security-v51/1215/candidate/priority.csv) · [설치 버전과 대상별 상세 결과](../../output/security-v51/1215/candidate/findings.csv)

| 대상 | 심각 행 | 높음 행 | 판단과 다음 조치 |
|---|---:|---:|---|
| DB | 2 | 77 | libxml2의 CVE-2026-6653과 zlib1g의 CVE-2023-45853을 각각 검토한다. 배포판 판정, 설치 파일 및 사용 경로를 근거로 영향 여부를 기록한다. 후보 변경 시 DB 기동과 시점 복구를 재검증한다. |
| 웹 | 0 | 53 | libxml2 제거로 웹의 심각 항목은 사라졌다. 운영 Apache가 제거한 모듈을 쓰는지 확인하고 남은 높음 공지 18개를 검토한다. |
| OpenBao | 0 | 2 | CVE-2026-116587이 go-jose v3·v4에 걸친다. 검사 도구는 v4만 4.1.6을 표시했다. 두 모듈 모두 상위 제품 반영 여부와 Transit 역할 분리 시험 결과를 확인한다. |
| Alertmanager | 0 | 2 | CVE-2026-78661이 alertmanager와 amtool에 반복된다. x/net 0.62.0 반영 여부를 확인하고 장애·복구 알림을 재시험한다. |
| 나머지 7개 | 0 | 0 | 일반 앱은 Python 이관 기능을 제외했다. Grafana는 Tempo 미사용 조건이다. ClamAV의 Alpine 검사 경고와 최신 서명 상태는 별도 확인한다. |

웹과 DB가 공유하는 높음 공지 4개는 고유 집계에서 한 번씩 세었다. 수정 버전이 표시된 우선 검토 3행은 OpenBao 1행과 Alertmanager 2행이다. 표시된 버전은 내장 라이브러리 기준이다. 나머지 133행도 수정 버전 칸이 비어 있다는 이유로 종결하지 않는다. 중간 414행, 낮음 323행, 등급 미정 227행은 별도 분류하며 미정 항목의 운영 노출 여부를 먼저 확인한다.

## 승인 전 확인

[격리 복구 실측](release_review_v51.md#12월-15일-db-자동-재시작-및-통합-복구-실측)에서 DB 자동 재시작 후 조회까지 22.095초, 별도 백업 복구 훈련에서 중지부터 앱 다운로드 검증까지 247.447초를 기록했다. 운영 복구 목표 판정은 실제 규모의 백업과 복구 지연 측정 후 진행한다.

[운영 호스트 사전점검](docker_deployment.md#운영-호스트-사전점검)은 합성 자료로 정상·오류 판정을 검증했다. 실제 Compose 예시 파일을 해석했을 때 일반 실행과 DB 변경은 통과하고 이관 검토 구성을 일반 실행으로 검사하면 차단됐다. 운영 호스트 실행 결과와 승인 기록은 아직 없다.

아래 담당은 역할별 제안이다. 담당자가 증빙 위치와 확인일을 남긴 뒤 표시한다. 실제 계정 정보, 비밀값, 원본 업무 자료는 이 문서에 첨부하지 않는다.

- [ ] **개발·배포** — 검토한 커밋, CI 결과, 릴리스 태그, 최종 이미지별 다이제스트를 연결한다. 기본 앱과 이관 앱을 분리하고 운영에서 Tempo가 필요한지 확인한다. 구성이 달라지면 해당 후보의 검사를 갱신한다.
- [ ] **보안·운영** — 최종 이미지로 최신 검사 DB를 사용해 재검사한다. 12월 15일 조합의 우선 공지 44개와 최종 검사 목록을 대조하고 신규·잔존 공지의 대상별 처리 내역, 등급 미정 항목의 판정, 나머지 항목의 담당자와 재검사 일정을 남긴다. 이관 전용 이미지 사용 시 Python 공지 6개도 검토한다.
- [ ] **개발·라이선스 검토** — 최종 구성의 실행 의존성 목록과 배포 고지 원문을 대조한다. Go 모듈의 라이선스 누락, Grafana 및 번들 플러그인, JRE 고지 의무 검토 결과를 기록한다.
- [ ] **운영** — 실제 호스트의 DNS·TLS 갱신, SELinux, 비밀 파일 권한, 재기동 후 OpenBao 봉인 해제, ClamAV 서명과 실제 경보 수신·복구를 확인한다.
- [ ] **운영·DB** — 복구 실측 기록으로 DB 복구 지점 15분, 파일·키 24시간, 복구 시간 4시간 목표를 확인한다. 직전 호환 이미지, 백업 위치, 복귀 결정자와 절차를 기록한다.
- [ ] **업무·회계** — 권한표·세무·보존 정책, 이관 원본 매핑, 지급 검토 12건과 증빙 확인 22건의 중복 및 처리 결과, 이관 전후 금액 대조를 승인한다.
- [ ] **현업·품질** — 운영과 같은 환경에서 20명 동시 목록 조회 p95 2초 목표, 대량 출력 자원 사용량과 업무 인수 시험 결과를 확인한다.
- [ ] **배포 승인자** — 미해결 항목과 유효한 예외를 확인하고 배포 대상, 승인자, 승인일, 작업 시간 및 중단 조건을 기록한다.

## 판정과 예외 기록

공지 하나가 여러 이미지나 실행 파일에 걸치면 대상별 근거를 구분한다. 자동 생성 CSV와 별개로 승인 기록을 관리한다.

| 공지 ID 및 대상 다이제스트 | 영향 판정·근거 링크 | 조치·보완책 | 담당자·재검사일 | 예외 승인자·만료일 | 상태 |
|---|---|---|---|---|---|
| CVE-2026-97050 · OpenBao 2.7.3 | [Go 1.27.4 내장 확인](security_impact_v51.md) | 앱 전용망 적용, 수정 이미지에서 Go 1.27.5 이상과 기존 공지 재검사 | 미지정 | 미승인 | 보류 |
| CVE-2026-150246 · 앱 및 Noble | [로컬 이미지별 검사](security_impact_v51.md) | usermod 제거, 추가 권한 획득 제한, Ubuntu 판정 갱신 후 재검사 | 미지정 | 미승인 | 보류 |
| CVE-2026-6653 · DB 후보 | 운영 확인 대기 | 수정 후보와 복구 호환성 검토 | 미지정 | 미승인 | 보류 |
| CVE-2023-45853 · DB 후보 | 배포판 판정과 설치 범위 대조 필요 | 대상 파일 포함 여부 확인 | 미지정 | 미승인 | 보류 |

배포 시 기동, 권한 분리, 암복호화 또는 금액 대조가 실패하면 전환을 중단한다. 스키마 호환성을 확인한 뒤 직전 이미지로 복귀한다. 데이터 복구가 필요하면 DB·키·첨부파일의 복구 시점과 손실 범위를 확인하고 승인된 복구 절차를 따른다.

## 집계 재현

`eduops_v31`에서 `python ops/docker/summarize-v51-review.py ../output/security-v51/1215`를 실행한다. 이 명령은 저장된 검사 결과만 다시 집계한다. 새로운 이미지 검사나 운영 승인 절차는 별도로 진행한다.

[기능 검증 및 공정률](release_review_v51.md) · [Docker 배포·복구 절차](docker_deployment.md) · [이관 검토 절차](migration_review.md)
