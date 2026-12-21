# OpenBao 2.7.4 소스 검토

2026-12-21 · 12월 18일 검사 이미지 기준 · 배포 보류

## go-jose

[검사 목록](../../output/security-v51/1218-current/bao/packages.csv)과 [go.mod](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/go.mod)에 v3.0.5(간접 의존성)와 v4.1.9가 함께 있다. [CVE-2026-116587 권고문](https://github.com/advisories/GHSA-mgcc-cww5-fp2q)은 RSA 키가 포함된 JWK 처리 중 CPU 과다 사용을 설명한다. v4.1.9는 수정 버전 4.1.6 이후이지만 v3.0.5는 영향 대상이며 권고문에 v3 수정판이 없다.

검사 결과만으로 Transit 구성에서 해당 코드가 호출되는지는 확정할 수 없다. 상위 제품의 v3 제거 또는 수정 근거를 확보한 뒤 후보 이미지의 모듈 목록과 취약점을 재검사하고 Transit 권한 분리와 복구 시험을 반복한다.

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

## 12월 21일 배포 후보 바이너리 대조

검사 이미지 `sha256:02d3c47ff969828f1e5731a54ccedfa1ee1156692a0b9204c251bee19f4ebe2d`에서 실행 없이 추출한 `/usr/bin/bao`의 SHA-256은 `5c89a3f9548bcde54f33f2c55b7eb378814d100c63a7ce8f332ba9330f9ec04a`이다. Go pclntab의 파일 경로 7,264개가 헤더 건수와 일치했다. 아래 26개 파일의 해시를 고정 커밋 ZIP과 다시 대조하고 빌드 경로 `/home/runner/work/openbao/openbao/` 뒤의 상대 경로를 비교했다.

9개 경로가 확인됐다. 특히 pq의 `quoteidentifier.go`는 허가문과 저작권 고지 반영을, Snowflake의 `client.go`는 원출처와 적용 조건을 우선 확인한다. 나머지 17개는 테스트 10개와 일반 파일 7개다. 경로 미검출만으로 빌드 제외를 확정할 수 없다. go-jose v3.0.5의 `jwk.go`도 확인했으나 실행 시 호출 여부는 미검증이다.

바이너리의 `github.com/yeqown/reedsolomon@v1.0.0/` 아래에 `binary/binary.go`, `galois_field.go`, `polynomial.go`, `reedsolomon.go`가 모두 기록돼 있다. [Go 패키지 정보](https://pkg.go.dev/github.com/yeqown/reedsolomon@v1.0.0)에서도 라이선스를 식별하지 못했다. 재배포 근거가 확보될 때까지 차단을 유지한다.

## 12월 21일 pq 및 Snowflake 고지 원문

아래 두 파일은 고정 커밋 ZIP에서 추출해 보관한 배포 고지 후보다. 12월 18일 고지 ZIP은 변경하지 않았다. 최종 배포 묶음에 두 원문을 포함하고 수신자가 볼 수 있는지 확인한다.

- [pq MIT 원문](notices/openbao-2.7.4/pq-MIT.txt)은 [quoteidentifier.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/database/helper/dbutil/quoteidentifier.go)의 첫 주석에서 주석 기호를 제거했다. parseurl.go의 첫 주석과도 일치한다. 파일이 지목한 출처는 [lib/pq v1.10.4](https://github.com/lib/pq/blob/v1.10.4/conn.go#L1640)다. [MIT 조건](https://opensource.org/license/mit)에 따라 사본이나 상당 부분을 제공할 때 저작권 및 허가 고지를 포함한다. 보관본에는 면책문도 포함했다.
- [Snowflake Apache 2.0 원문](notices/openbao-2.7.4/Snowflake-Apache-2.0.txt)은 [client.go](https://github.com/openbao/openbao/blob/d4c90227aed1b223f313500d5aaccef7c39fdc3f/sdk/helper/ocsp/client.go)의 마지막 블록 주석에서 추출했다. 부록에 Snowflake 저작권과 적용 문구가 있다. [Apache 2.0 제4조](https://www.apache.org/licenses/LICENSE-2.0#redistribution)에 따라 수신자에게 라이선스 사본을 제공하고 수정 파일에는 변경 사실을 명시한다. 파생물 소스를 배포하면 관련 저작권·특허·상표·귀속 고지를 유지한다. 원저작물에 NOTICE가 있다면 해당되는 귀속 고지도 읽을 수 있게 제공한다.

고정 커밋 ZIP에서 이름이 NOTICE로 시작하는 파일을 찾지 못했다. Snowflake 원본 배포물의 별도 NOTICE 유무와 변경 표시는 추가 확인한다. ocsp_test.go에는 같은 전문이 없어 client.go의 판정을 자동 적용하지 않는다. 위 표기 확인은 SPDX 식별자 집계와 별도다.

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
