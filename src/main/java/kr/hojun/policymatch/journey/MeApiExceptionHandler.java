package kr.hojun.policymatch.journey;

import kr.hojun.policymatch.match.ApiErrorResponse;
import kr.hojun.policymatch.member.MeProfileController;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/** 여정 · 회원 조건 API 의 오류를 {status, error, message} 로 통일한다. 사람마다 다른 응답이라 no-store 를 붙인다. */
@RestControllerAdvice(assignableTypes = {MeJourneysController.class, MeProfileController.class})
public class MeApiExceptionHandler {

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiErrorResponse> handleStatus(ResponseStatusException e) {
        return body(e.getStatusCode(), e.getReason());
    }

    /** 본문이 없거나, 모르는 상태 · 이유 이름이거나, 숫자 자리에 글자가 있음 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadable(HttpMessageNotReadableException e) {
        return body(HttpStatus.BAD_REQUEST, "요청 형식이 올바르지 않습니다.");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return body(HttpStatus.BAD_REQUEST, "정책 번호는 숫자여야 합니다.");
    }

    private static ResponseEntity<ApiErrorResponse> body(HttpStatusCode code, String message) {
        HttpStatus status = HttpStatus.valueOf(code.value());
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new ApiErrorResponse(status.value(), status.getReasonPhrase(), message));
    }
}
