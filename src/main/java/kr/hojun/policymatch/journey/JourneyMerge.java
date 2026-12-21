package kr.hojun.policymatch.journey;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import kr.hojun.policymatch.journey.JourneyStore.MoveResult;
import kr.hojun.policymatch.journey.JourneyStore.StartResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 로그인하지 않고 브라우저에 쌓은 여정을 로그인 직후 서버와 합친다.
 *
 *  - 서버에 없으면 새로 만들고, 둘 다 있으면 더 멀리 간 쪽을 남긴다. 그래서 두 번 합쳐도 결과가 같다.
 *  - 상태를 바로 덮어쓰지 않고 허용된 전이만 차례로 밟는다. 브라우저 값은 고칠 수 있으므로
 *    API 로 갈 수 없는 상태는 합치기로도 갈 수 없어야 하고, 단계별 기록도 빠지지 않는다.
 *  - 저장하지 않은 것은 이유별로 돌려준다. 화면은 그것을 브라우저에서 지우지 않는다.
 *
 * 배경: docs/decisions.md D-048
 */
@Service
public class JourneyMerge {

    /** 브라우저 여정 한 건. eligibility 는 자격 확인을 지난 상태면 있어야 한다. */
    public record Local(Long policyId, JourneyState state, Eligibility eligibility, List<String> documents) {
    }

    /**
     * @param localOnly          건강 관련이라 브라우저에만 두는 정책
     * @param localOnlyDocuments 건강이 드러나 브라우저에만 두는 서류
     * @param notFound           내려갔거나 없는 정책
     */
    public record Result(int saved, List<Long> localOnly, List<String> localOnlyDocuments, List<Long> notFound) {
    }

    private final JourneyStore journeys;
    private final MemberDocumentStore documents;

    public JourneyMerge(JourneyStore journeys, MemberDocumentStore documents) {
        this.journeys = journeys;
        this.documents = documents;
    }

    @Transactional
    public Result merge(long memberId, List<Local> locals) {
        int saved = 0;
        List<Long> localOnly = new ArrayList<>();
        List<Long> notFound = new ArrayList<>();
        TreeSet<String> localDocuments = new TreeSet<>();
        for (Local local : locals) {
            StartResult start = journeys.start(memberId, local.policyId());
            if (start == StartResult.LOCAL_ONLY) {
                localOnly.add(local.policyId());
                continue;
            }
            Optional<Journey> found = journeys.findByPolicy(memberId, local.policyId());
            if (found.isEmpty()) {
                notFound.add(local.policyId());
                continue;
            }
            Journey server = found.get();
            if (start == StartResult.STARTED || progress(local.state()) > progress(server.state())) {
                advance(memberId, server, local);
            }
            for (String code : local.documents() == null ? List.<String>of() : local.documents()) {
                if (documents.set(memberId, server.id(), code, true) == MemberDocumentStore.Result.LOCAL_ONLY) {
                    localDocuments.add(code);
                }
            }
            saved++;
        }
        return new Result(saved, localOnly, List.copyOf(localDocuments), notFound);
    }

    private void advance(long memberId, Journey server, Local local) {
        for (JourneyState step : path(server.state(), local.state())) {
            MoveResult moved = step == JourneyState.CHECKED
                    ? journeys.check(memberId, server.id(), local.eligibility())
                    : journeys.move(memberId, server.id(), step);
            if (moved != MoveResult.MOVED) {
                return;     // 그 사이 다른 기기가 바꿨다 → 서버 상태를 남긴다
            }
        }
    }

    /** 얼마나 멀리 갔는가. 그만둔 여정은 가장 뒤라 어느 쪽이든 진행 중인 것이 남는다. 선정 · 미선정은 같은 단계다. */
    static int progress(JourneyState state) {
        return switch (state) {
            case STOPPED -> -1;
            case REJECTED -> JourneyState.APPROVED.ordinal();
            default -> state.ordinal();
        };
    }

    /** 허용 전이만으로 가는 가장 짧은 길(너비 우선 탐색). from 은 빼고 to 는 넣는다. 길이 없으면 빈 목록. */
    static List<JourneyState> path(JourneyState from, JourneyState to) {
        Map<JourneyState, JourneyState> previous = new HashMap<>();
        Deque<JourneyState> queue = new ArrayDeque<>(List.of(from));
        while (!queue.isEmpty() && !previous.containsKey(to)) {
            JourneyState at = queue.poll();
            for (JourneyState next : at.next()) {
                if (next != from && previous.putIfAbsent(next, at) == null) {
                    queue.add(next);
                }
            }
        }
        LinkedList<JourneyState> path = new LinkedList<>();
        for (JourneyState s = to; s != from && previous.containsKey(s); s = previous.get(s)) {
            path.addFirst(s);
        }
        return path;
    }
}
