-- V19: 신청 여정 — 여정 · 여정 기록 · 회원 서류 · 재호출 기록 (결정: docs/decisions.md D-041 · D-047)
--
-- 로그인한 회원만 서버에 저장한다. 비회원은 브라우저에만 저장한다(D-039).
-- 네 테이블 모두 회원 행을 지우면 함께 지워진다(탈퇴 = 즉시 파기).
-- 사용자가 쓴 글은 저장하지 않는다. 막힌 이유도 정해 둔 코드만 받는다(개인정보 최소화).

-- 1. 건강 상태가 드러나는 서류. 준비 상태를 서버에 저장하지 않는다(D-041 규칙 4 를 서류에도 적용).
ALTER TABLE document_master
    ADD COLUMN is_sensitive BOOLEAN NOT NULL DEFAULT FALSE
        COMMENT 'TRUE 면 회원의 준비 상태를 서버에 저장하지 않음(브라우저에만)';

UPDATE document_master SET is_sensitive = TRUE WHERE code IN ('disability_cert', 'diagnosis');

-- 2. 여정: 회원이 고른 정책 하나의 진행 상태. 허용 전이는 Java JourneyState 가 정한다.
CREATE TABLE journey (
    id           BIGINT   NOT NULL AUTO_INCREMENT,
    member_id    BIGINT   NOT NULL,
    policy_id    BIGINT   NOT NULL,
    state        ENUM('SELECTED','CHECKED','PREPARED','MOVED','SUBMITTED','APPROVED','REJECTED','STOPPED') NOT NULL
                 COMMENT '고름 · 자격 확인함 · 서류 준비함 · 신청하러 이동함 · 제출함(이용함) · 선정 · 미선정 · 그만둠',
    eligibility  ENUM('CLEAR','WARNED') NULL COMMENT '자격 확인 결과. 경고가 있어도 계속할 수 있다. NULL 이면 아직 확인 전',
    submitted_at DATETIME NULL COMMENT '제출함을 누른 시각. 되돌리면 NULL',
    created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '마지막으로 상태가 바뀐 시각(재호출 기준)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_journey_member_policy (member_id, policy_id),
    KEY idx_journey_policy (policy_id),
    KEY idx_journey_state (state, updated_at),
    CONSTRAINT fk_journey_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE,
    CONSTRAINT fk_journey_policy FOREIGN KEY (policy_id) REFERENCES policy (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 3. 여정 기록: 상태가 바뀔 때마다 · 막힐 때마다 1행. 고치지 않고 더하기만 한다(단계 도달 · 막힘 집계용).
CREATE TABLE journey_event (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    journey_id   BIGINT      NOT NULL,
    event_type   ENUM('START','MOVE','BLOCKED') NOT NULL,
    from_state   VARCHAR(20) NULL COMMENT 'START 면 NULL',
    to_state     VARCHAR(20) NOT NULL COMMENT 'BLOCKED 면 from_state 와 같음(막혀도 단계는 그대로)',
    block_reason VARCHAR(30) NULL COMMENT 'BLOCKED 일 때만: Java BlockReason',
    created_at   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_journey_event_journey (journey_id, id),
    KEY idx_journey_event_type (event_type, created_at),
    CONSTRAINT fk_journey_event_journey FOREIGN KEY (journey_id) REFERENCES journey (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 4. 회원이 준비한 서류. 발급 · 보관 서류는 정책이 달라도 한 번만 체크한다.
--    작성 서식(WRITE)은 정책마다 달라 합치지 않으므로(D-042) journey_id 를 채워 여정별로 둔다.
--    UNIQUE 는 NULL 끼리 겹침을 막지 못하므로 NULL 을 0 으로 바꾼 생성 칼럼으로 묶는다.
CREATE TABLE member_document (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    member_id     BIGINT      NOT NULL,
    document_code VARCHAR(40) NOT NULL,
    journey_id    BIGINT      NULL COMMENT 'WRITE 서식만: 그 여정. 나머지는 NULL(모든 여정이 함께 씀)',
    journey_key   BIGINT      GENERATED ALWAYS AS (COALESCE(journey_id, 0)) VIRTUAL,
    prepared_on   DATE        NOT NULL COMMENT '준비했다고 체크한 날(발급 서류의 유효기간 안내용)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_member_document (member_id, document_code, journey_key),
    KEY idx_member_document_code (document_code),
    KEY idx_member_document_journey (journey_id),
    CONSTRAINT fk_member_document_member  FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE,
    CONSTRAINT fk_member_document_code    FOREIGN KEY (document_code) REFERENCES document_master (code),
    CONSTRAINT fk_member_document_journey FOREIGN KEY (journey_id) REFERENCES journey (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 5. 재호출 기록. 하루에 채널마다 1번을 UNIQUE 가 지킨다 → 발송 작업이 두 번 돌아도 메일은 1통.
--    여정이 지워져도 행을 남겨 그날 한도가 풀리지 않게 한다.
CREATE TABLE nudge_log (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    member_id  BIGINT      NOT NULL,
    journey_id BIGINT      NULL,
    channel    ENUM('SCREEN','MAIL') NOT NULL,
    nudge_type VARCHAR(30) NOT NULL COMMENT '마감 임박 · 제출 확인 · 결과 확인 등',
    sent_on    DATE        NOT NULL COMMENT '한국 날짜',
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_nudge_daily (member_id, channel, sent_on),
    KEY idx_nudge_journey (journey_id),
    CONSTRAINT fk_nudge_member  FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE,
    CONSTRAINT fk_nudge_journey FOREIGN KEY (journey_id) REFERENCES journey (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
