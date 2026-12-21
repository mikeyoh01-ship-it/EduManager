"""Render the V51 report using only known labels and numeric counts."""
import json
import os
from pathlib import Path
import sys


CHECKS = {
    "scan": "보관 이미지 취약점",
    "modules": "OpenBao 모듈 고지",
    "bundle": "고지 ZIP",
    "supplemental": "12월 21일 추가 고지 ZIP",
    "jar": "백엔드 JAR",
    "web": "웹 고지문",
}
LABELS = {"passed": "통과", "blocked": "차단", "skipped": "생략",
          "incomplete": "미완료", "error": "검사 오류"}


def render(report):
    checks = report["checks"]
    issues = report["blockers"]
    if (not isinstance(issues, list) or type(report["blockerCount"]) is not int
            or report["blockerCount"] != len(issues) or report["deploymentApproved"] is not False):
        raise ValueError("Invalid report counts or approval")
    if report["error"]:
        if checks or issues:
            raise ValueError("Unexpected results after evidence error")
        status = "error"
    else:
        if (not isinstance(checks, dict) or checks.keys() != CHECKS.keys()
                or not set(checks.values()) <= {"passed", "blocked", "skipped"}
                or bool(issues) != ("blocked" in checks.values())):
            raise ValueError("Invalid checks")
        status = "blocked" if issues else "incomplete" if "skipped" in checks.values() else "passed"
    if report["status"] != status:
        raise ValueError("Inconsistent report status")
    lines = [f"### V51 보관 자료 검증 · {LABELS[status]}", ""]
    if checks:
        lines += [f"차단 사유 {len(issues)}건", "", "| 검사 | 결과 |", "|---|---|"]
        lines += [f"| {label} | {LABELS[checks[key]]} |" for key, label in CHECKS.items()]
    lines += ["", "세부 결과는 `review-v51.json`에서 확인하세요. 운영 승인은 별도입니다."]
    return "\n".join(lines), status == "passed"


if __name__ == "__main__":
    try:
        summary, passed = render(json.loads(Path(sys.argv[1]).read_bytes()))
    except (OSError, KeyError, ValueError, TypeError):
        summary = "### V51 검증 실패\n\n보고서가 없거나 유효하지 않습니다. 검사 단계 로그를 확인하세요."
        passed = False
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as output:
        print(summary, file=output)
    sys.exit(0 if passed else 1)
