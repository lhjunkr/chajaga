package kr.hojun.policymatch.auth;

import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 로그인 회사 하나의 설정 상태. 키가 모두 있으면 켜짐, 모두 비어 있으면 꺼짐, 그 밖에는 설정 오류다.
 *
 * 설정 오류인 회사만 꺼지고 사이트와 다른 회사의 로그인은 그대로 동작한다. 대신 조용히 꺼지지 않게 기록과 알림으로 알린다(LoginProviders).
 * problem 에는 설정의 이름만 적는다. 값은 일부라도 적지 않는다.
 *
 * '켜짐'은 값이 모두 있고 모양이 맞다는 뜻이다. 그 회사가 받아 주는 값인지는 로그인해 봐야 안다.
 *
 * 배경: docs/decisions.md D-090
 */
record LoginSetup(State state, String problem) {

    enum State {
        ON("켜짐"), OFF("꺼짐"), ERROR("설정 오류");

        final String label;

        State(String label) {
            this.label = label;
        }
    }

    boolean on() {
        return state == State.ON;
    }

    /** @param keys 설정 이름 → 값 */
    static LoginSetup of(Map<String, String> keys) {
        String missing = keys.entrySet().stream().filter(e -> e.getValue().isEmpty()).map(Map.Entry::getKey).sorted().collect(Collectors.joining(", "));
        if (missing.isEmpty()) {
            return new LoginSetup(State.ON, null);
        }
        return keys.values().stream().allMatch(String::isEmpty) ? new LoginSetup(State.OFF, null) : error("비어 있는 설정: " + missing);
    }

    /** 지금까지 켜짐이면 한 가지를 더 확인한다. 문제가 없으면 null 을 준다. */
    LoginSetup and(Supplier<String> check) {
        String found = on() ? check.get() : null;
        return found == null ? this : error(found);
    }

    private static LoginSetup error(String problem) {
        return new LoginSetup(State.ERROR, problem);
    }
}
