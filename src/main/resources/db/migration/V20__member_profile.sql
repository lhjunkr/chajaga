-- V20: 회원의 검색 조건 (결정: docs/decisions.md D-041 · D-048)
-- 다음에 로그인했을 때 조건을 다시 넣지 않게 한다. 칸은 검색 조건(MatchRequest)과 같고 이름 · 생년월일은 받지 않는다.
-- 만 18세 이상만 받는다. 앱(PolicyMatchService.MIN_AGE)이 먼저 막고, 앱을 거치지 않는 쓰기는 CHECK 가 막는다.
CREATE TABLE member_profile (
    member_id  BIGINT   NOT NULL,
    age        INT      NOT NULL COMMENT '만 나이. 해가 바뀌면 틀릴 수 있어 화면이 updated_at 을 보고 다시 묻는다',
    sido       CHAR(2)  NOT NULL COMMENT '시도 코드 2자리',
    income     BIGINT   NULL COMMENT '연소득(만원, 선택)',
    job        CHAR(7)  NULL COMMENT '취업 상태 코드(선택)',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (member_id),
    CONSTRAINT ck_member_profile_age CHECK (age BETWEEN 18 AND 120),
    CONSTRAINT fk_member_profile_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
