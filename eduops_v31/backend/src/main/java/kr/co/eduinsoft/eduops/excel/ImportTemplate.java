package kr.co.eduinsoft.eduops.excel;

import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;

import java.util.List;
import java.util.Set;

enum ImportTemplate {
    EDUCATION("교육현황", "연도,과정명,기관,시간,인원,강사,방식,매출액,강사료,운영담당,상태,결과보고,계산서,정산,강사료 지급,계약서,실적증명,교육분기,강의시간,교재,교재비용,과정코드,교육시작일,교육종료일",
            "연도,교육분기,기관,과정코드,교육시작일,교육종료일"),
    BOOKS("교재현황", "연도,과정명,기관,도서명,부수,주문일,공급처,단가,상태,출고,비고",
            "연도,기관,도서명,부수,단가,주문일"),
    INSTRUCTORS("강사현황", "강사명,주강의,보조분야,지역,학력,상태", "강사명,주강의"),
    PLATFORM("플랫폼 도입현황", "연도,기관,서비스,계약기간,매출액,상태,정산", "연도,기관,서비스,계약기간,매출액"),
    PAYMENTS("강사료 지급현황", "연도,교육분기,지급구분,기관,지급사유,지급대상,강의기간,세무구분,기본금액,교안제작비,실비,과세대상금액,부가세,원천징수액,실지급액,상태,지급일,비고,교육 개설 ID,지급대상 ID",
            "교육 개설 ID,지급대상 ID,지급사유,기본금액"),
    COURSES("과정관리", "과정명,분류,기본 강의시간,기본 방식,기본 교재,교육목표,커리큘럼,상태,검토상태",
            "과정명,기본 강의시간,기본 방식");

    final String label;
    final List<String> headers;
    final Set<String> required;

    ImportTemplate(String label, String headers, String required) {
        this.label = label;
        this.headers = List.of(headers.split(","));
        this.required = Set.of(required.split(","));
    }

    String registrationResource() {
        return switch (this) {
            case COURSES -> "COURSE_MASTER";
            case INSTRUCTORS -> "INSTRUCTOR";
            case PLATFORM -> "PLATFORM_CONTRACT";
            case EDUCATION -> "COURSE_RUN";
            case BOOKS -> "BOOK_ORDER";
            case PAYMENTS -> "INSTRUCTOR_PAYMENT";
        };
    }

    boolean canRegister(EduUserPrincipal actor) {
        String resource = registrationResource();
        return resource != null && actor.hasPermission(resource, "CREATE")
                && ((this != PLATFORM && this != PAYMENTS) || actor.hasPermission(resource, "READ_FINANCE"));
    }
}
