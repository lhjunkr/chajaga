-- 12/25 탈퇴할 때 로그인 회사의 연결을 끊으려고 두는 토큰 (D-086).
-- 네이버는 토큰이 있어야 연결을 끊을 수 있다. 카카오는 앱 키로 끊으므로 이 표에 줄이 없다.
-- token = 갱신 토큰을 AES-256-GCM 으로 암호화한 값(앞 12바이트는 매번 새로 만든 IV). 암호화 키는 서버 설정(LOGIN_TOKEN_KEY)에만 있고
-- DB 와 백업에는 없다. 다른 일에는 쓰지 않으며, 탈퇴하면 회원 줄과 함께 지워진다.
CREATE TABLE member_login_token (
    member_id  BIGINT          NOT NULL,
    token      VARBINARY(4096) NOT NULL COMMENT '암호화한 갱신 토큰: IV 12바이트 + 암호문 + 확인값',
    updated_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '마지막으로 바꾼 시각',
    PRIMARY KEY (member_id),
    CONSTRAINT fk_member_login_token_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
