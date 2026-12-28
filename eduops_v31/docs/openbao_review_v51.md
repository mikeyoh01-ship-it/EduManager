# OpenBao 2.7.4 소스 검토

2026-12-28 · 소스·고지·바이너리 목록 대조 · 배포 보류

## 12월 28일 변경 파일의 Git 이력 대조

[파일별 Git 이력](../../output/security-v51/1228-bao/history.json)에 [2.7.3부터 2.7.4까지](https://github.com/openbao/openbao/compare/0439ef5812538733afb277b4445a54706edc1db7...d4c90227aed1b223f313500d5aaccef7c39fdc3f)의 첫 번째 부모 기준 커밋 19개를 대조했다. 114개 파일 모두 양쪽 소스 ZIP의 내용과 해당 버전 Git 파일 객체가 일치했다. 최상위 LICENSE의 객체 ID도 두 버전에서 동일했다.

| 변경 파일 | 2.7.4 변경 커밋 | internal 이전 경로의 추가 커밋 |
|---|---|---|
| SSH fields.go, path_config_issuers.go, path_issuers.go | [6cb8b27](https://github.com/openbao/openbao/commit/6cb8b272f32f85aa71b8af6e22aea5ffb5964c66) | [0df2956](https://github.com/openbao/openbao/commit/0df29560f291107f6274e32a3fa45b0956f3929c) |
| Transit path_certificates.go | [6cb8b27](https://github.com/openbao/openbao/commit/6cb8b272f32f85aa71b8af6e22aea5ffb5964c66) | [50f3a9a](https://github.com/openbao/openbao/commit/50f3a9ab89a85cab996fd02c59f9f68b38842129) |
| Vault workflow_store.go | [529947a](https://github.com/openbao/openbao/commit/529947acabaca4f1d77ded993886dd77b6e3afb8) | [b0430f5](https://github.com/openbao/openbao/commit/b0430f508f7058431225a75a013e295b97ef83ea) |
| 테스트 namespace_store_test.go | [582e1af](https://github.com/openbao/openbao/commit/582e1aff0b6f8d46416e56ad203d995d965709f4) | [4078e2c](https://github.com/openbao/openbao/commit/4078e2c169b3bd63eb65dbca3f19d48d9dafe1e5) |

세 커밋에 Signed-off-by 문구가 있다. Git 서명 헤더는 582e1af에서만 확인했고 서명 자체를 검증하지 않았다. 변경된 6개 파일은 두 버전 모두 SPDX, copyright, license/licence, permission is hereby, redistribution 검색에 일치하는 문구가 없었다. 이력과 문구 검색만으로 원저작자와 재배포 조건은 확정할 수 없다.

[경로 재편 커밋](https://github.com/openbao/openbao/commit/bdb251a5d97eb2efc227eda9bdfa4a79ff76ed87)에서 internal/ 접두어를 제외한 이전 경로가 같은 커밋에서 삭제된 사례는 83개였다. 61개는 내용이 일치했다. 변경된 22개는 지정한 고지 문구가 있는 줄이 전후 일치했다. 19개는 모듈 경로와 import 순서를 맞추면 일치했고, 테스트 1개는 상대 경로도 달랐다. 나머지 2개는 자동 생성된 .pb.go 파일이다. 경로 추가일은 해당 경로의 최근 추가 시점이며 최초 작성일을 의미하지 않는다.

### Git 이력 재검증

아래 114개 파일 분류 절차에서 사용한 두 소스 ZIP이 필요하다. 처음에는 저장소 루트의 PowerShell에서 검토용 Git 이력을 준비한다. 마지막 명령은 준비된 객체로 오프라인 실행할 수 있다.

```powershell
$repo = 'output/security-v51/1218-artifact-check/notice-inputs/openbao-history.git'
git clone --bare --filter=blob:none --single-branch --branch v2.7.4 --no-tags https://github.com/openbao/openbao.git $repo
$rows = (Get-Content -Raw output/security-v51/1228-bao/history.json | ConvertFrom-Json).paths | Where-Object priorBlobComparison -eq 'different'
git -C $repo diff-tree -r -M --no-commit-id --name-status bdb251a5d^ bdb251a5d -- $rows.priorPath $rows.path
python -B eduops_v31/ops/openbao-history.py
```

## 12월 28일 MPL 표기 미확인 파일 114개 분류

[파일별 검토 목록](../../output/security-v51/1228-bao/header-review.csv)은 바이너리 경로가 확인된 파일을 먼저 배치하고, 각 그룹에서 [직전 정식판 2.7.3](https://github.com/openbao/openbao/tree/0439ef5812538733afb277b4445a54706edc1db7)과 달라진 파일을 앞에 배치했다. 같은 상대 경로의 파일을 SHA-256과 원문으로 대조했다. 108개는 내용이 같았고 6개가 변경됐다. 이 비교로 라이선스 적용 여부나 실행 여부를 확정하지 않는다.

| 확인한 근거 | 전체 | 바이너리 경로 확인 |
|---|---:|---:|
| 파일 내 고지 원문 | 6 | 3 |
| 같은 디렉터리의 LICENSE | 4 | 2 |
| Snowflake 저작권 표기 | 1 | 0 |
| 자동 생성 파일과 원본 .proto 경로 및 해시 | 2 | 2 |
| 개별 근거 추가 검토 | 101 | 44 |

우선 검토할 5개는 SSH의 fields.go, path_config_issuers.go, path_issuers.go, Transit의 path_certificates.go, Vault의 workflow_store.go다. 나머지 변경 파일은 namespace_store_test.go다. 개별 근거 추가 검토 101개 중 바이너리 경로를 찾지 못한 57개는 테스트 파일 44개와 그 밖의 파일 13개다. 이 중 어느 항목도 자동으로 배포 검토에서 제외하지 않는다.

### 외부 고지 원문 대조

- [SCRAM 원문](https://github.com/supercaracal/scram-sha-256/blob/d3c05cd927770a11c6e12de3e3a99c3446a1f78d/LICENSE), [pq v1.10.4](https://github.com/lib/pq/blob/v1.10.4/LICENSE.md), [pq v1.10.6](https://github.com/lib/pq/blob/v1.10.6/LICENSE.md)은 공백을 정규화하면 보관본과 일치했다.
- [gopsutil 고지](https://github.com/shirou/gopsutil/blob/b49f37e9f30f49530cf2ad6038a4dac1b746c8f7/LICENSE)의 첫 번째 저작권 및 조건 부분만 hostutil과 공백 정규화 후 일치했다. 뒤의 Go Authors 고지는 별도 파일을 언급하므로 전체 문서 일치로 기록하지 않았다.
- Go 모듈 체크섬을 재검증한 뒤 GoGo protobuf v1.3.2의 io/io.go와 io/varint.go에서 첫 주석을 추출했다. 두 원문은 GoGo.txt와 바이트 단위로 일치했다. go-homedir v1.1.0 LICENSE도 homedir-MIT.txt와 일치했다. 이 대조만으로 OpenBao가 가져온 정확한 버전을 확정하지 않는다.

### 재검증

저장소 루트에서 아래 외부 모듈 검사로 고정 소스 ZIP과 모듈 캐시를 준비한다. 첫 명령은 누락된 비교 자료 5개를 지정 URL에서 받아 SHA-256을 확인한다. 이후에는 두 번째 명령으로 네트워크 없이 같은 CSV를 재생성해 보관본과 대조할 수 있다. 원본 압축 파일과 비교 자료는 Git에서 제외한다.

```sh
python -B eduops_v31/ops/review-openbao-headers.py --download
python -B eduops_v31/ops/review-openbao-headers.py
```

## 12월 28일 내부 소스의 추가 고지 대조

[추가 고지 검토 ZIP](../../output/security-v51/1228-bao/attributions.zip)에 고지 원문 8개와 출처를 담았다. 기존 고지 ZIP은 유지했다. 검토 자료의 `index.json`은 원문별 소스 경로와 SHA-256, 모듈별 Go 파일 수, MPL 표기가 확인되지 않은 파일과 바이너리 경로 검색 결과를 담고 있다.

| 범위 | Go 파일 | 패키지 선언 앞 MPL-2.0 표기 미확인 | 이 중 바이너리 경로 확인 |
|---|---:|---:|---:|
| 상위 모듈 | 1,218 | 88 | 42 |
| api | 58 | 3 | 1 |
| api/auth/kubernetes | 1 | 0 | 0 |
| internal/helper/stubbolt | 1 | 0 | 0 |
| sdk | 256 | 23 | 8 |

가장 가까운 go.mod를 기준으로 분류했다. 고정된 실행 파일에서 빌드 루트 아래의 전체 경로 문자열을 검색했다. 경로 존재만으로 해당 코드 실행을 판단할 수 없고, 경로 미검출이나 표기 누락만으로 라이선스 적용 범위를 결정할 수 없다.

- OpenBao 최상위 LICENSE와 PostgreSQL SCRAM 및 homedir의 개별 MIT 파일을 수집했다. SCRAM의 MIT 원문과 같은 해시는 12월 18일 OpenBao 고지 ZIP의 texts 목록에 없었다. scram.go와 homedir.go 경로가 바이너리에서 확인됐다.
- Raft의 io.go와 varint.go에서 동일한 GoGo 원문을 확인했다. varint.go 경로가 바이너리에 있었다. hostutil 및 CloudFlare 원문도 검토 대상으로 포함했다.
- pq와 Snowflake 원문을 소스에서 추출해 보관 해시와 대조했다. Snowflake 귀속 설명 초안과 reedsolomon 후속 커밋의 MIT 파일은 pending 폴더로 분리했다. [소유자의 답변](https://github.com/yeqown/reedsolomon/issues/2#issuecomment-4018829361)에는 v1.0.0 적용 범위가 명시되지 않았다.

저장소 루트에서 첫 명령으로 보관본의 내부 체크섬과 고정 목록을 확인한다. 두 번째 명령은 Git에서 제외된 기존 소스 ZIP과 실행 파일이 있을 때 원문 및 경로를 다시 대조한다. 실행 파일을 구동하지 않는다.

```sh
python -B eduops_v31/ops/openbao-attributions.py output/security-v51/1228-bao/attributions.zip
python -B eduops_v31/ops/openbao-attributions.py output/security-v51/1228-bao/attributions.zip --inputs output/security-v51/1218-artifact-check/openbao-source.zip output/security-v51/1218-artifact-check/bao
```

이 ZIP은 검토용이다. 내부 모듈별 적용 범위와 최종 배포 묶음에 포함할 고지는 미승인 상태다.

## 12월 28일 외부 모듈 ZIP 대조

공개 Go 프록시에서 외부 모듈 287개의 고정 버전 ZIP을 받았다. 압축을 디스크에 풀거나 모듈 코드를 실행하지 않았다. ZIP 내부 경로를 정렬하고 파일별 SHA-256과 경로로 Go 모듈 체크섬(`h1:`)을 계산했다. [검사 결과](../../output/security-v51/1228-bao/module-checks.json) 287개 모두 고정 커밋의 go.sum과 일치했다. 다운로드 후 네트워크 없이 다시 검사해 같은 결과를 확인했다.

286개 모듈의 최상위 고지 파일 311개는 보관 목록과 파일명 및 SHA-256이 일치했다. 나머지 `github.com/yeqown/reedsolomon v1.0.0`도 소스 체크섬은 일치했지만 최상위 고지 파일이 없었다. 하위 디렉터리의 별도 고지와 재배포 허가 범위는 이 검사로 판정할 수 없다.

저장소 루트에서 아래 명령을 실행한다. 입력은 아래에 명시한 고정 커밋 ZIP이다. 최초 실행에는 공개 Go 프록시 접근이 필요하다. 원본 모듈 ZIP은 Git에서 제외된 `1218-artifact-check/openbao-module-cache`에 저장한다.

```sh
python -B eduops_v31/ops/verify-openbao-modules.py output/security-v51/1218-artifact-check/openbao-source.zip --download
python -B eduops_v31/ops/verify-openbao-modules.py output/security-v51/1218-artifact-check/openbao-source.zip
```

종료 코드 0은 외부 모듈 무결성과 보관된 고지 목록의 일치만 의미한다. 배포 승인 여부는 아래 소스 검토와 보안 검사 결과를 함께 확인한다.

## 12월 28일 OpenBao 2.7.4 대조

[검사 이미지](../../output/security-v51/1228-bao/report/summary.json)의 Go 항목 293개가 [기존 고지 ZIP](../../output/security-v51/1218-notices/openbao-notices-v51.zip)의 모듈 이름과 버전에 모두 일치했다. [소스 대조 보고서](../../output/security-v51/1228-bao/source-review.json)에 이미지 ID와 입력 자료 해시를 기록했다.

- 외부 모듈 287개는 고정 커밋의 go.mod에 같은 버전이 선언돼 있고 go.sum에 해당 모듈 ZIP의 체크섬 항목이 있다. 실제 ZIP을 사용한 후속 검사 결과는 위에 기록했다.
- 내부 모듈 4개는 replace 경로와 각 하위 go.mod의 모듈 이름을 대조했다. 나머지 두 항목은 OpenBao v2.7.4와 Go 런타임 v1.27.5다.
- 내부 모듈 4개의 고지 범위와 reedsolomon v1.0.0의 재배포 근거 검토가 남았다. 소스 ZIP과 빌드 바이너리의 재현성은 미검증이다.

[최신 정식판](https://github.com/openbao/openbao/releases/latest)은 확인 당시 2.7.4다. [보안 권고문](https://github.com/advisories/GHSA-mgcc-cww5-fp2q)에 go-jose v3 수정 버전은 없다. [12월 28일 검사](../../output/security-v51/1228-bao/report/findings.csv)에서 v3.0.5의 High 1건과 Medium 2건이 유지됐다. 후속 정식판에서 v3 제거 또는 수정 근거를 확인한 뒤 바이너리를 다시 검사한다.

저장소 루트에서 [고정 커밋 ZIP](https://codeload.github.com/openbao/openbao/zip/d4c90227aed1b223f313500d5aaccef7c39fdc3f)을 지정한다. 소스 ZIP은 Git에 포함하지 않았다. 검증기는 보관 당시 ZIP의 SHA-256을 요구하므로 공급자가 ZIP을 다시 압축한 경우에도 자료가 달라진 것으로 처리한다.

```sh
python -B eduops_v31/ops/check-openbao-source.py output/security-v51/1218-artifact-check/openbao-source.zip
```

이 보관본의 예상 종료 코드는 1이다. 1은 대조 완료 후 보안 또는 고지 검토가 남은 경우이며 2는 자료 누락이나 불일치다. 출력 파일이 필요하면 `--output <경로>`를 추가한다.

## 12월 24일 OS 패키지 누락 검사

12월 22일 자료의 임시 사본에서 Alpine 28행을 제거하고 요약 건수를 맞추면 기존 검증기가 자료 누락을 감지하지 못했다. 수집 시 Trivy의 OS 패키지 분류와 OS 계열을 확인하고, 보고서 검증 시 해당 계열의 패키지 행이 없으면 자료 오류로 처리하도록 변경했다.

로컬 Trivy 원본의 SHA-256이 보관 요약과 일치했고 Alpine 28행과 Go 293행을 확인했다. 원본 CSV와 요약 대조 결과는 종료 코드 1(검토 필요)이었다. 신규 스캔은 수행하지 않았으며 go-jose 높음 1건은 여전히 배포 차단 사유다.

## 12월 22일 11-A 재검사

[Trivy 0.77.0 검사 요약](../../output/security-v51/1222-openbao/summary.json)의 취약점 DB 갱신 시점은 12월 21일 01:14 UTC다. 동일 이미지 ID에서 [패키지 321행](../../output/security-v51/1222-openbao/packages.csv)(Alpine 28행, bao 293행)과 [탐지 3행](../../output/security-v51/1222-openbao/findings.csv)을 확인했다. 이미지 참조명 열을 제외한 두 CSV의 행과 중복 횟수가 12월 18일 기록과 일치했다. go-jose v3.0.5에서 높음 1행과 중간 2행이 유지됐고 검사 결과에 수정 버전이 기재되지 않았다. Trivy는 Alpine 3.25가 지원 종료 목록에 없다고 경고했다. 지원 기간은 이 검사로 확인할 수 없다.

저장소 루트에서 아래 명령으로 보고서와 패키지 수를 대조한다. 이 보관본의 예상 종료 코드는 1(검토 필요)이다. 2는 자료 오류를 의미한다.

```sh
python3 -B eduops_v31/ops/github/check-security.py image output/security-v51/1222-openbao sha256:02d3c47ff969828f1e5731a54ccedfa1ee1156692a0b9204c251bee19f4ebe2d 1
```

## go-jose

[검사 목록](../../output/security-v51/1218-current/bao/packages.csv)과 [go.mod](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/go.mod)에 v3.0.5(간접 의존성)와 v4.1.9가 함께 있다. [CVE-2026-116587 권고문](https://github.com/advisories/GHSA-mgcc-cww5-fp2q)은 RSA 키가 포함된 JWK 처리 중 CPU 과다 사용을 설명한다. v4.1.9는 수정 버전 4.1.6 이후이지만 v3.0.5는 영향 대상이며 권고문에 v3 수정판이 없다.

검사 결과만으로 Transit 구성에서 해당 코드가 호출되는지는 확정할 수 없다. 상위 제품의 v3 제거 또는 수정 근거를 확보한 뒤 후보 이미지의 모듈 목록과 취약점을 재검사하고 Transit 권한 분리와 복구 시험을 반복한다.

[개발 브랜치의 고정 시점](https://github.com/openbao/openbao/blob/212185b8eeebb07d49c1b2876aa67606b9f56d3d/go.mod)에는 v3 선언이 없고 v4.1.9와 reedsolomon v1.0.0은 남아 있다. 12월 21일 기준 [최신 정식판 2.7.4](https://github.com/openbao/openbao/releases/tag/v2.7.4)에는 v3가 남아 있어 배포 버전을 유지한다. 후속 정식판의 실제 바이너리에서 v3 제거 여부를 확인한다.

## Go 모듈 5개

[고정 커밋 ZIP](https://codeload.github.com/openbao/openbao/zip/d4c90227aed1b223f313500d5aaccef7c39fdc3f)의 6개 기준 파일 해시가 [기존 증빙](../../output/security-v51/1218-notices/openbao-sources.json)과 일치했다. 각 Go 파일을 가장 가까운 상위 go.mod에 배정하고 테스트를 포함해 package 선언 전의 MPL-2.0 SPDX 표기를 집계했다.

| 모듈 | Go 파일 | 표기 확인 | 추가 검토 |
|---|---:|---:|---:|
| api | 58 | 55 | 3 |
| api/auth/kubernetes | 1 | 1 | 0 |
| internal/helper/stubbolt | 1 | 1 | 0 |
| sdk | 256 | 233 | 23 |
| 합계 | 316 | 290 | 26 |

SDK의 pq 유래 파일 2개에는 허가 문구가 있고 Snowflake 표기 파일 2개에는 저작권 문구가 있다. 아래 파일의 빌드 포함 여부와 적용 조건을 확인하고 비 Go 파일 및 모듈별 고지 범위도 검토한다. 표기 집계만으로 모듈의 수집 상태를 변경하지 않았다.

외부 모듈 [reedsolomon v1.0.0](https://github.com/yeqown/reedsolomon/tree/v1.0.0)은 go.mod의 간접 의존성이며 검사 목록에도 있다. 기존 Go 프록시 ZIP 10개 파일에서 사용 조건을 확인하지 못했다. 해당 버전에 대한 권리자 근거를 확보하거나 의존성을 제거한 후보를 재검증한다.

### 12월 21일 추가 고지 확인

[저장소 소유자의 답변](https://github.com/yeqown/reedsolomon/issues/2)과 [MIT 추가 커밋](https://github.com/yeqown/reedsolomon/commit/c5f4bc9af094852b52e593a5f964647c43028c51)을 확인했다. v1.0.0 커밋 `5441098c575e61f884a016a3398726d2295fa995`의 바로 다음 커밋이다. Go 프록시 ZIP과 후속 커밋 ZIP에서 최상위 폴더를 제외하고 상대 경로별로 비교했다. 기존 10개 파일은 바이트 단위로 일치하고 LICENSE만 추가됐다.

| 검토 자료 | SHA-256 |
|---|---|
| [v1.0.0 ZIP](https://proxy.golang.org/github.com/yeqown/reedsolomon/@v/v1.0.0.zip) | `a834afc29e46619d86583af9115a16bb16b6e4617211a2d02d01a5d39b5bb2f7` |
| [후속 커밋 MIT 원문](notices/openbao-2.7.4/reedsolomon-MIT.txt) | `58fb0c85bfc183bad46c47dd38ac17e3372d86c1fcb65bce880fa1d964424f69` |

v1.0.0에 대한 명시적 적용 범위는 미확인이다. 검토용 원문은 기존 고지 묶음에 추가하지 않았다. 적용 범위를 승인받은 후 최종 묶음의 원문과 해시를 확인한다.

내부 모듈도 같은 go.mod 기준으로 비 Go 파일 32개를 분류했다. api 12개 중 테스트 설정 HCL 1개와 sdk 17개 중 .proto 7개에 MPL-2.0 SPDX 표기가 있다. api/auth/kubernetes 2개와 internal/helper/stubbolt 1개는 모듈 메타데이터다. Go 파일 316개에서 `//go:embed` 지시문은 발견되지 않았다. 생성 코드와 별도 배포 파일의 포함 여부는 이 검사로 확정할 수 없다.

## 12월 21일 배포 후보 바이너리 대조

검사 이미지 `sha256:02d3c47ff969828f1e5731a54ccedfa1ee1156692a0b9204c251bee19f4ebe2d`에서 실행 없이 추출한 `/usr/bin/bao`의 SHA-256은 `5c89a3f9548bcde54f33f2c55b7eb378814d100c63a7ce8f332ba9330f9ec04a`이다. Go pclntab의 파일 경로 7,264개가 헤더 건수와 일치했다. 아래 26개 파일의 해시를 고정 커밋 ZIP과 다시 대조하고 빌드 경로 `/home/runner/work/openbao/openbao/` 뒤의 상대 경로를 비교했다.

9개 경로가 확인됐다. 특히 pq의 `quoteidentifier.go`는 허가문과 저작권 고지 반영을, Snowflake의 `client.go`는 원출처와 적용 조건을 우선 확인한다. 나머지 17개는 테스트 10개와 일반 파일 7개다. 경로 미검출만으로 빌드 제외를 확정할 수 없다. go-jose v3.0.5의 `jwk.go`도 확인했으나 실행 시 호출 여부는 미검증이다.

바이너리의 `github.com/yeqown/reedsolomon@v1.0.0/` 아래에 `binary/binary.go`, `galois_field.go`, `polynomial.go`, `reedsolomon.go`가 모두 기록돼 있다. [Go 패키지 정보](https://pkg.go.dev/github.com/yeqown/reedsolomon@v1.0.0)에서도 라이선스를 식별하지 못했다. 재배포 근거가 확보될 때까지 차단을 유지한다.

## 12월 21일 pq 및 Snowflake 고지 원문

아래 두 파일은 고정 커밋 ZIP에서 추출해 보관한 배포 고지 후보다. 12월 18일 고지 ZIP은 변경하지 않았다. 최종 배포 묶음에 두 원문을 포함하고 수신자가 볼 수 있는지 확인한다.

- [pq MIT 원문](notices/openbao-2.7.4/pq-MIT.txt)은 [quoteidentifier.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/database/helper/dbutil/quoteidentifier.go)의 첫 주석에서 주석 기호를 제거했다. parseurl.go의 첫 주석과도 일치한다. 파일이 지목한 출처는 [lib/pq v1.10.4](https://github.com/lib/pq/blob/v1.10.4/conn.go#L1640)다. [MIT 조건](https://opensource.org/license/mit)에 따라 사본이나 상당 부분을 제공할 때 저작권 및 허가 고지를 포함한다. 보관본에는 면책문도 포함했다.
- [Snowflake Apache 2.0 원문](notices/openbao-2.7.4/Snowflake-Apache-2.0.txt)은 [client.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/ocsp/client.go)의 마지막 블록 주석에서 추출했다. 부록에 Snowflake 저작권과 적용 문구가 있다. [Apache 2.0 제4조](https://www.apache.org/licenses/LICENSE-2.0#redistribution)에 따라 수신자에게 라이선스 사본을 제공하고 수정 파일에는 변경 사실을 명시한다. 파생물 소스를 배포하면 관련 저작권·특허·상표·귀속 고지를 유지한다. 원저작물에 NOTICE가 있다면 해당되는 귀속 고지도 읽을 수 있게 제공한다.

### Snowflake OCSP 변경 이력과 귀속 고지

[Vault 도입 PR과 검토 의견](https://github.com/hashicorp/vault/pull/17093)에서 Snowflake 재시도 클라이언트 교체와 사용자 지정 CA, OCSP 서버 재지정, 오류 처리 변경을 확인했다. [후속 수정](https://github.com/hashicorp/vault/commit/3adb416da1bdbd46a633c2aae25fc7cd44082724)에서도 재시도 로직이 바뀌었다. [도입 시점 go.mod](https://github.com/hashicorp/vault/blob/a61174815fa76c755838369fdcb39c7bfbc0fa09/go.mod)의 간접 의존성 v1.6.3은 복사한 소스 버전을 입증하지 않는다.

고정 OpenBao 소스 ZIP과 아래 Go 프록시 ZIP 전체에서 경로 구성 요소가 NOTICE로 시작하는 항목을 대소문자 구분 없이 검색했다. 일치 항목은 없었다. Snowflake의 ocsp.go와 ocsp_test.go 첫 줄을 각각 OpenBao의 client.go와 ocsp_test.go에 대조했다.

| gosnowflake | ZIP SHA-256 | 두 파일 저작권 표기 |
|---|---|---|
| [v1.6.3](https://proxy.golang.org/github.com/snowflakedb/gosnowflake/@v/v1.6.3.zip) | `b3d4102349bb29d277147db4ae4a60f78986f0b3f256c7744daa962f497bdad0` | 2017–2021, 불일치 |
| [v1.6.12](https://proxy.golang.org/github.com/snowflakedb/gosnowflake/@v/v1.6.12.zip) | `c6fded5a25bef8bd53355e1c4efa9dfdc03daa1ea22b620b777da313a4625c8d` | 2017–2022, 일치 |
| [v1.6.14](https://proxy.golang.org/github.com/snowflakedb/gosnowflake/@v/v1.6.14.zip) | `f54318389f5adcb1673ed7cfce3f34ce4f16add639871ad4c2497f568d629e40` | 2017–2022, 일치 |

두 OpenBao 파일 모두 저작권 다음에 package 선언이 나오며 헤더에 수정 사실이 없다. ocsp_test.go는 라이선스 전문도 없어 별도 검토한다. 원본 버전이 특정되지 않아 추가 NOTICE 의무는 미확정이다.

12월 21일 candidate-resolute.zip의 openbao-2.7.4/Snowflake-Apache-2.0.txt는 검토 원문과 바이트 단위로 일치한다(SHA-256 `3376624f734322a3be32be001dab57cdfe2e414cec7a3babbb64bd7854db5f95`). [귀속 및 변경 설명 초안](notices/openbao-2.7.4/Snowflake-OCSP-attribution.txt)은 기존 후보에 포함되지 않았다. 최종 배포 전 원본 범위와 추가 고지를 검토하고 승인된 설명을 동봉한다. 소스 배포 시 수정 파일 자체의 변경 표시를 별도 확인한다.

## MPL-2.0 SPDX 표기를 확인하지 못한 파일

| 파일 | 별도 저작권 표기 확인 대상 | SHA-256 | Go file table |
|---|---|---|---|
| [api/env.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/api/env.go) | - | 3fdc832d23abc9f40a9cad052bdcc40ccb3c45ea6c30422ad4cbd593d1cde267 | yes |
| [api/env_test.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/api/env_test.go) | - | e7d6fa80ce776de5cb6fd5baaac52456a4d2e4f058018add6a0c1ab8df083104 | no |
| [api/secret_test.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/api/secret_test.go) | - | 0702a88d37221832fbe2702cdbdf1e122f93de63978eba041ee8fb27f141335b | no |
| [sdk/database/helper/dbutil/parseurl.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/database/helper/dbutil/parseurl.go) | pq | 3e2329d25c518deb50c25e07633c3aa14a619a40a11992b7e85776359faed95a | no |
| [sdk/database/helper/dbutil/quoteidentifier.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/database/helper/dbutil/quoteidentifier.go) | pq | 40cf3ad02070ed0761ccd3e2b209fe15bee6b90c6c48c3ccbacbdfa589056b36 | yes |
| [sdk/framework/openapi.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/framework/openapi.go) | - | 0b1fa4a3e7c460548d361f7a6d56428b9c1e2e7fd4406d669bb9a173fb97ad1d | yes |
| [sdk/helper/cel/helpers.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/cel/helpers.go) | - | 0e873f22f4efe4c328c0f3d9244c5b18056f1ac55221cd1c30619cf01a8364f8 | yes |
| [sdk/helper/cel/helpers_test.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/cel/helpers_test.go) | - | d580b6a444fc6f4479b1945f132d36b11440bee754094c647fe5d04b9fe85c51 | no |
| [sdk/helper/certutil/helpers_test.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/certutil/helpers_test.go) | - | c9025add2d6e06e826edd3847a2f4ff47ee3cf64f53f8e82784ca943e0c2dfdf | no |
| [sdk/helper/consts/jwt.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/consts/jwt.go) | - | c9e3f6586a62b75f385ecad7c8829d95d2585b548d528ff596ef068f5eda1e0b | yes |
| [sdk/helper/ocsp/client.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/ocsp/client.go) | Snowflake | b4e6e1d15bc37c4a8dd6f625730711d79348b459ae698237fcc302b45e426c20 | yes |
| [sdk/helper/ocsp/ocsp_test.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/ocsp/ocsp_test.go) | Snowflake | 32c73100675b78ade80321ddd66a238005c217ae4c833f2a268ec9fd81c76ce5 | no |
| [sdk/helper/stepwise/environments/docker/environment.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/stepwise/environments/docker/environment.go) | - | 8721af713127186e7b9d3928f6a9d791c43886acdc34a20598ab2fabc6b8a8c5 | no |
| [sdk/helper/stepwise/environments/docker/runner.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/stepwise/environments/docker/runner.go) | - | 06a5536ba4cd7ef4b3c1b31d8155a4447d08301db79eb13486c688c50c8dd749 | no |
| [sdk/helper/stepwise/helpers.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/stepwise/helpers.go) | - | 4d2b0ef50179edbda44d3ddc64dc42b92091cac7427f8113dd3921f1f0c33567 | no |
| [sdk/helper/stepwise/stepwise.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/stepwise/stepwise.go) | - | d752f5d30c7c69043f94f6e7b8f8b3d993b476433772231433562bfe10a63b93 | no |
| [sdk/helper/stepwise/stepwise_test.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/stepwise/stepwise_test.go) | - | cc237f3c46c6d29555c857015ce3e962bc358d8990f19c280d9e1b49dba32d22 | no |
| [sdk/helper/structtomap/structtomap.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/structtomap/structtomap.go) | - | 638acc6c22a66a620d8985132cdd4e5e249fc2a5d3634c035bdd8f5104300faa | yes |
| [sdk/helper/structtomap/structtomap_test.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/structtomap/structtomap_test.go) | - | 934cb8d59db3575a1d1efe31c615fd47e62f1d4907f27f1c609a384c2656c117 | no |
| [sdk/helper/testcluster/consts.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/testcluster/consts.go) | - | 63845b7c6e6e308427e6da844865e96967474dc5d0fab72612ef955b2702407a | no |
| [sdk/helper/testhelpers/output.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/testhelpers/output.go) | - | c88cae2cb826c9c51ff999f68facec0e3be786790e0a7864d3fe4be26c8ce082 | no |
| [sdk/helper/testhelpers/output_test.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/testhelpers/output_test.go) | - | 8c08cb35048d8b02c812af1a2561094ffc99063610e8b4b3fbb9da3b0b0b1130 | no |
| [sdk/logical/logical_storage_test.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/logical/logical_storage_test.go) | - | 46b29de74de54f616a0d12a6148106392f48002231dc97a6e9384fc72b338427 | no |
| [sdk/logical/request_test.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/logical/request_test.go) | - | 956556532a0ffdc705bdbd2f37f5b25d767656af353b13271d9a3120ba47eff6 | no |
| [sdk/physical/listing.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/physical/listing.go) | - | c85d120eff8d57e6cb02adfbda47974f6f29571c1d2bd7357c80af057993a4eb | yes |
| [sdk/physical/write_notifier.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/physical/write_notifier.go) | - | c5e8eb972ef27fc151cae883865d59b4e1f1f7324e3a9f59f7186797e2a7d89b | yes |
