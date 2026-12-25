package kr.hojun.policymatch.recommend;

import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import kr.hojun.policymatch.guide.ApplyMode;
import kr.hojun.policymatch.guide.ApplySite;
import kr.hojun.policymatch.match.MatchedPolicy;
import kr.hojun.policymatch.usage.RedirectTarget;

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

    /** OTHER 신청 · 참고 주소 가운데 버튼에 쓰지 않은 쪽 · HOME 버튼 주소와 같은 사이트의 첫 화면 */
    public enum BackupKind { OTHER, HOME }

    /** @param target 실제로 보낼 주소. 화면에는 주지 않는다 */
    public record Backup(BackupKind kind, String target) {
    }

    /**
     * 버튼 주소가 열리지 않을 때 쓸 예비 주소 하나. 저장된 두 주소에서만 정하고 짐작해서 만들지 않는다.
     *
     * 배경: docs/decisions.md D-082
     */
    public static Optional<Backup> backup(String applyUrl, String refUrl) {
        boolean apply = Links.host(applyUrl).isPresent();
        String main = apply ? applyUrl : refUrl;
        if (apply && Links.host(refUrl).isPresent() && !Links.same(applyUrl, refUrl)) {
            boolean home = Links.sameSite(applyUrl, refUrl) && Links.isFront(refUrl);
            return RedirectTarget.of(refUrl).map(t -> new Backup(home ? BackupKind.HOME : BackupKind.OTHER, t));
        }
        return Links.front(main).map(t -> new Backup(BackupKind.HOME, t));
    }

    static ApplyRoute of(Candidate c, Function<String, Optional<ApplySite>> sites, Function<Long, String> method) {
        MatchedPolicy p = c.policy();
        return of(p.id(), p.applyUrl(), p.refUrl(), c.modes(), c.noRoute(), sites, () -> method.apply(p.id()));
    }

    /**
     * @param modes  화면에 쓸 수 있는 신청 방식. 비어 있으면 방법 미상
     * @param method 신청 방법 원문. 열 주소가 없을 때만 읽는다
     */
    public static ApplyRoute of(long policyId, String applyUrl, String refUrl, Set<ApplyMode> modes, boolean noRoute,
                                Function<String, Optional<ApplySite>> sites, Supplier<String> method) {
        String done = modes.equals(Set.of(ApplyMode.USE_ONLY)) ? "이용함" : "제출함";
        boolean nothingToDo = modes.equals(Set.of(ApplyMode.NONE));

        Optional<String> applyHost = Links.host(applyUrl);
        if (applyHost.isPresent()) {
            ApplySite site = reviewed(applyHost.get(), sites);
            ApplySite.Role role = nothingToDo ? ApplySite.Role.INFO : site == null ? ApplySite.Role.APPLY : site.role();
            return new ApplyRoute(Kind.SITE, role.buttonLabel(), "/go/" + policyId, site, modes, noRoute, done, null);
        }
        Optional<String> refHost = Links.host(refUrl);
        if (refHost.isPresent()) {
            return new ApplyRoute(Kind.GUIDE, "기관 안내 열기", "/go/" + policyId + "?to=ref",
                    reviewed(refHost.get(), sites), modes, noRoute, done, null);
        }
        return new ApplyRoute(Kind.TEXT, null, null, null, modes, noRoute, done, method.get());
    }

    /**
     * 신청 경로가 없는가: 할 일 없음(기업 · 기관이 신청) 또는 방법 미상.
     * 방법 미상 = 신청 방식 · 신청 주소 · 신청 방법 원문이 모두 없음. 참고 주소는 신청하는 곳이 아니라서 세지 않는다.
     * '신청 없이 이용'(USE_ONLY)은 이용 방법이 경로이므로 여기에 들지 않는다.
     */
    public static boolean noRoute(Set<ApplyMode> modes, String applyUrl, boolean hasMethod) {
        if (!modes.isEmpty()) {
            return modes.equals(Set.of(ApplyMode.NONE));
        }
        return Links.host(applyUrl).isEmpty() && !hasMethod;
    }

    private static ApplySite reviewed(String host, Function<String, Optional<ApplySite>> sites) {
        return sites.apply(host).filter(ApplySite::reviewed).orElse(null);
    }
}
