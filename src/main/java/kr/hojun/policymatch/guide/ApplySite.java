package kr.hojun.policymatch.guide;

/**
 * 신청 사이트 템플릿 한 개.
 *
 * 배경: docs/decisions.md D-045
 *
 * @param reviewed 사람이 실제 화면으로 확인했는가. false 면 화면에 쓰지 않는다
 */
public record ApplySite(String code, String name, Role role, String loginHint, String searchHint,
                        String commonCautions, boolean reviewed) {

    /** 그 사이트에서 하는 일. 버튼 이름이 실제 도착지와 맞도록 정한다. */
    public enum Role {
        APPLY("신청 사이트 열기"),
        NOTICE_HUB("공고 보기"),
        INFO("안내 보기");

        private final String buttonLabel;

        Role(String buttonLabel) {
            this.buttonLabel = buttonLabel;
        }

        public String buttonLabel() {
            return buttonLabel;
        }
    }
}
