EduManager V51 실행 환경 고지 검토 자료  |  2026-12-16
배포 승인 대기. 애플리케이션 고지문은 별도 application-notices-v51.zip을 참조한다.
summary.json에서 후보 이미지 ID와 검사 기록 경로를 확인한다. 12월 15일과 16일 자료를 함께 사용했다.
inventory.csv의 한 행은 검사 대상별 패키지 한 건이다. licenses는 Trivy의 원래 표기를 유지했다.
copyright_file은 앱과 DB 이미지에서 같은 패키지 이름으로 확보한 문서만 연결한다.
app 및 db 폴더는 /usr/share 기준이다. common-licenses에서 공통 원문을 확인한다.
jre에는 이미지의 NOTICE와 legal 일반 파일 및 기존 바이너리 대조 기록이 있다. 중복 심볼릭 링크는 제외했다.
services에는 버전별 상위 프로젝트의 원문을 모았다. sources.json에 URL과 해시를 기록했다.
고지 자료 포함만으로 배포 가능 여부를 판정하지 않는다. OS·Go 모듈·번들 플러그인의 개별 조건과
수정 내역, 소스 제공 범위 및 실제 배포 구성을 별도로 검토한다. ClamAV 부속 원문은 소스 트리 기준이다.
