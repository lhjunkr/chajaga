package kr.hojun.policymatch.auth;

import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * 로그인 회사 목록. 키가 없는 회사는 버튼과 로그인 주소만 없고, 하나도 없으면 로그인 기능 전체가 꺼진다. 사이트는 그대로다.
 *
 * 배경: docs/decisions.md D-085
 */
@Component
public class LoginProviders {

    private final List<LoginProvider> all;

    public LoginProviders(List<LoginProvider> all) {
        this.all = List.copyOf(all);
    }

    public List<LoginProvider> enabled() {
        return all.stream().filter(LoginProvider::enabled).toList();
    }

    /** 화면에 버튼을 보일 회사. 보이는 순서대로. */
    public List<String> enabledIds() {
        return enabled().stream().map(LoginProvider::id).toList();
    }

    /** 키를 뺀 회사도 찾는다. 그 회사로 로그인해 둔 회원도 탈퇴할 수 있어야 한다. */
    public Optional<LoginProvider> find(String id) {
        return all.stream().filter(p -> p.id().equals(id)).findFirst();
    }

    LoginProvider require(String id) {
        return find(id).orElseThrow(() -> new IllegalStateException("모르는 로그인 회사: " + id));
    }
}
