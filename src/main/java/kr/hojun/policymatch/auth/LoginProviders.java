package kr.hojun.policymatch.auth;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import kr.hojun.policymatch.alert.AlertSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 로그인 회사 목록. 키가 없는 회사는 버튼과 로그인 주소만 없고, 하나도 없으면 로그인 기능 전체가 꺼진다. 사이트는 그대로다.
 *
 * 한 회사의 설정이 잘못돼도 그 회사만 꺼진다. 조용히 꺼지지 않도록 앱이 뜰 때 기록하고 디스코드로 알린다.
 * LOGIN_OFF 에 적은 회사는 키가 있어도 버튼과 로그인 주소를 없앤다. 키는 남아 있으므로 그 회사로 가입한 회원이 탈퇴할 때 연결은 끊을 수 있다.
 *
 * 배경: docs/decisions.md D-085 · D-090
 */
@Component
public class LoginProviders {

    private static final Logger log = LoggerFactory.getLogger(LoginProviders.class);

    /** @param problem 설정 오류일 때 무엇이 잘못됐는지. 설정 이름만 있고 값은 없다 */
    public record Status(String id, String name, String state, String problem) {
    }

    private final List<LoginProvider> all;
    private final Set<String> off;
    private final AlertSender alert;

    public LoginProviders(List<LoginProvider> all, @Value("${login.off:}") String off, AlertSender alert) {
        this.all = List.copyOf(all);
        this.off = Arrays.stream(off.split(",")).map(s -> s.strip().toLowerCase()).filter(s -> !s.isEmpty()).collect(Collectors.toUnmodifiableSet());
        this.alert = alert;
    }

    public List<LoginProvider> enabled() {
        return all.stream().filter(p -> p.enabled() && !off.contains(p.id())).toList();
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

    /** 점검용. 키의 값은 들어 있지 않다. */
    public List<Status> statuses() {
        return all.stream().map(p -> {
            LoginSetup setup = p.setup();
            boolean hidden = setup.on() && off.contains(p.id());
            return new Status(p.id(), p.label(), (hidden ? LoginSetup.State.OFF : setup.state()).label,
                    hidden ? "키는 있고 LOGIN_OFF 로 껐습니다." : setup.problem());
        }).toList();
    }

    @EventListener(ApplicationReadyEvent.class)
    void report() {
        List<Status> now = statuses();
        log.info("로그인 — {}", now.stream().map(s -> s.name() + " " + s.state()).collect(Collectors.joining(" · ")));
        off.stream().filter(id -> find(id).isEmpty()).forEach(id -> log.warn("LOGIN_OFF 에 모르는 이름이 있습니다. 쓸 수 있는 이름: {}",
                all.stream().map(LoginProvider::id).collect(Collectors.joining(", "))));
        String wrong = now.stream().filter(s -> s.state().equals(LoginSetup.State.ERROR.label))
                .map(s -> s.name() + " — " + s.problem()).collect(Collectors.joining("\n"));
        if (!wrong.isEmpty()) {
            log.warn("로그인 설정 오류: {}", wrong.replace("\n", " / "));
            alert.send("[chajaga] 로그인 설정이 잘못돼 이 회사의 버튼을 숨겼습니다. 나머지는 그대로입니다.\n" + wrong);
        }
    }
}
