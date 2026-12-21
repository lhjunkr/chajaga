package kr.hojun.policymatch.recommend;

import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import kr.hojun.policymatch.guide.ApplyMode;
import kr.hojun.policymatch.guide.ApplySite;
import kr.hojun.policymatch.match.MatchedPolicy;

/**
 * 신청하러 가는 경로 3종.
 *  - SITE: 신청 주소가 있음. 버튼 이름은 사이트 템플릿의 역할을 따른다
 *  - GUIDE: 참고 주소만 있음 → 기관 안내 열기(신청 화면이 아닌 경우가 많다)
 *  - TEXT: 열 주소가 없음 → 신청 방법 원문 · 기관 · 방식
 *
 * 배경: docs/decisions.md D-039 · D-045
 *
 * @param url     앱의 이동 주소(/go/{id}). TEXT 면 null
 * @param site    사람이 확인한 사이트 템플릿만. 없으면 null(일반형 안내)
 * @param noRoute 사용자가 신청할 길이 없음(할 일 없음 · 방법 미상)
 * @param done    돌아왔을 때 버튼 이름: 제출함 · 이용함
 * @param method  신청 방법 원문. TEXT 일 때만
 */
public record ApplyRoute(Kind kind, String buttonLabel, String url, ApplySite site, Set<ApplyMode> modes,
                         boolean noRoute, String done, String method) {

    public enum Kind { SITE, GUIDE, TEXT }

    static ApplyRoute of(Candidate c, Function<String, Optional<ApplySite>> sites, Function<Long, String> method) {
        MatchedPolicy p = c.policy();
        String done = c.modes().equals(Set.of(ApplyMode.USE_ONLY)) ? "이용함" : "제출함";
        boolean nothingToDo = c.modes().equals(Set.of(ApplyMode.NONE));

        Optional<String> applyHost = Links.host(p.applyUrl());
        if (applyHost.isPresent()) {
            ApplySite site = reviewed(applyHost.get(), sites);
            ApplySite.Role role = nothingToDo ? ApplySite.Role.INFO : site == null ? ApplySite.Role.APPLY : site.role();
            return new ApplyRoute(Kind.SITE, role.buttonLabel(), "/go/" + p.id(), site, c.modes(), c.noRoute(), done, null);
        }
        Optional<String> refHost = Links.host(p.refUrl());
        if (refHost.isPresent()) {
            return new ApplyRoute(Kind.GUIDE, "기관 안내 열기", "/go/" + p.id() + "?to=ref",
                    reviewed(refHost.get(), sites), c.modes(), c.noRoute(), done, null);
        }
        return new ApplyRoute(Kind.TEXT, null, null, null, c.modes(), c.noRoute(), done, method.apply(p.id()));
    }

    private static ApplySite reviewed(String host, Function<String, Optional<ApplySite>> sites) {
        return sites.apply(host).filter(ApplySite::reviewed).orElse(null);
    }
}
