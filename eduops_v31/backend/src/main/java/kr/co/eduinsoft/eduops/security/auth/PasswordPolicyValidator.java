package kr.co.eduinsoft.eduops.security.auth;

import kr.co.eduinsoft.eduops.common.api.BusinessException;
import org.springframework.http.HttpStatus;

import java.util.Map;

public final class PasswordPolicyValidator {

    private PasswordPolicyValidator() {
    }

    public static void validate(String password, int minLength, String fieldName) {
        if (password == null || password.length() < minLength) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST,
                    "WEAK_PASSWORD",
                    "비밀번호는 최소 " + minLength + "자 이상이어야 합니다.",
                    Map.of(fieldName, "최소 " + minLength + "자 이상 입력해 주세요.")
            );
        }
        boolean hasLetter = password.chars().anyMatch(Character::isLetter);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        boolean hasSpecial = password.chars().anyMatch(ch -> !Character.isLetterOrDigit(ch) && !Character.isWhitespace(ch));
        int kinds = (hasLetter ? 1 : 0) + (hasDigit ? 1 : 0) + (hasSpecial ? 1 : 0);
        if (kinds < 3) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST,
                    "WEAK_PASSWORD",
                    "비밀번호는 영문, 숫자, 특수문자를 모두 포함해야 합니다.",
                    Map.of(fieldName, "영문, 숫자, 특수문자를 모두 포함해 주세요.")
            );
        }
    }
}
