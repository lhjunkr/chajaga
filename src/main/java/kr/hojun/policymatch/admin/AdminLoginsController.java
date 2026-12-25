package kr.hojun.policymatch.admin;

import java.util.List;
import kr.hojun.policymatch.auth.LoginProviders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 로그인 회사별 설정 점검 API(GET /api/v1/admin/logins): 켜짐 · 꺼짐 · 설정 오류. 키의 값은 주지 않는다.
 * 서버의 .env 를 고친 뒤 scripts/login-check.sh 로 부른다.
 *
 * 배경: docs/decisions.md D-090
 */
@RestController
public class AdminLoginsController {

    private final LoginProviders providers;

    public AdminLoginsController(LoginProviders providers) {
        this.providers = providers;
    }

    @GetMapping("/api/v1/admin/logins")
    public List<LoginProviders.Status> logins() {
        return providers.statuses();
    }
}
