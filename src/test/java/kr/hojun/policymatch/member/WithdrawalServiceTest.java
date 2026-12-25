package kr.hojun.policymatch.member;

import static kr.hojun.policymatch.member.MemberTestSupport.count;
import static kr.hojun.policymatch.member.MemberTestSupport.insertPolicy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import kr.hojun.policymatch.alert.FakeAlertSender;
import kr.hojun.policymatch.auth.KakaoLogin;
import kr.hojun.policymatch.auth.KakaoUnlinkClient;
import kr.hojun.policymatch.auth.LoginAddresses;
import kr.hojun.policymatch.auth.LoginProviders;
import kr.hojun.policymatch.auth.LoginTokenVault;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;

/** 탈퇴 순서: 우리 데이터 삭제가 먼저, 카카오 연결 끊기는 그다음. 끊기가 실패해도 데이터는 남지 않는다. */
@SpringBootTest
@Transactional
class WithdrawalServiceTest {

    static final String NO = "9000000004";

    @Autowired JdbcTemplate jdbc;
    @Autowired MemberStore members;
    @Autowired FavoriteStore favorites;
    @Autowired MemberSessions sessions;
    @Autowired LoginTokenVault vault;

    /** 연결 끊기를 흉내 낸다. fail 이면 카카오 오류처럼 예외를 던진다. */
    private static LoginProviders fakeUnlink(boolean fail) {
        KakaoUnlinkClient client = new KakaoUnlinkClient("test-admin-key", "http://127.0.0.1:1/unused") {
            @Override
            public boolean unlink(String memberNo) {
                if (fail) {
                    throw new RestClientException("401 Unauthorized");
                }
                return true;
            }
        };
        return new LoginProviders(List.of(new KakaoLogin("", "", client, new LoginAddresses())), "", text -> { });
    }

    @Test
    void 연결_끊기가_실패해도_회원_데이터는_지우고_번호_없이_알린다() {
        long memberId = members.ensure("kakao", NO);
        favorites.add(memberId, insertPolicy(jdbc, "T-WS1", "T-WS 1", "2099-12-31"));
        FakeAlertSender alert = new FakeAlertSender();

        WithdrawalService.Result result = new WithdrawalService(members, sessions, fakeUnlink(true), vault, alert).withdraw("kakao", NO);

        assertEquals(1, result.deletedMembers());
        assertFalse(result.unlinked());
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM member WHERE provider_user_id = ?", NO));
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM member_favorite WHERE member_id = ?", memberId));
        assertEquals(1, alert.sent.size());
        assertFalse(alert.sent.get(0).contains(NO), "알림에 회원번호를 넣지 않는다");
    }

    @Test
    void 연결을_끊으면_알림이_없다() {
        members.ensure("kakao", NO);
        FakeAlertSender alert = new FakeAlertSender();

        WithdrawalService.Result result = new WithdrawalService(members, sessions, fakeUnlink(false), vault, alert).withdraw("kakao", NO);

        assertEquals(1, result.deletedMembers());
        assertTrue(result.unlinked());
        assertTrue(alert.sent.isEmpty());
    }

    @Test
    void 번호가_같아도_다른_회사의_회원은_다른_사람이다() {
        long kakao = members.ensure("kakao", NO);
        long naver = members.ensure("naver", NO);
        assertNotEquals(kakao, naver);

        new WithdrawalService(members, sessions, fakeUnlink(false), vault, new FakeAlertSender()).withdraw("naver", NO);

        assertEquals(kakao, members.find("kakao", NO).orElseThrow());
        assertTrue(members.find("naver", NO).isEmpty());
    }

    @Test
    void 회원번호는_대소문자까지_같아야_같은_사람이고_255자까지_담는다() {
        long one = members.ensure("naver", "aBcD-9000000004_");
        assertNotEquals(one, members.ensure("naver", "abcd-9000000004_"));
        assertTrue(members.find("naver", "ABCD-9000000004_").isEmpty());
        assertEquals(one, members.find("naver", "aBcD-9000000004_").orElseThrow());
        String longest = "9".repeat(255);
        assertEquals(members.ensure("google", longest), members.find("google", longest).orElseThrow());
    }
}
