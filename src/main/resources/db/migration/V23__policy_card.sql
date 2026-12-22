-- --- 정책 카드 (D-054) ---
-- 정책마다 '무엇을 주는가 · 누가 신청할 수 있는가'를 AI 배치가 정리한 카드. 추천에서 거르고 · 고르고 · 화면에 보일 때 쓴다.
-- 배치(관리 API · 매일 자동 실행)가 원문 해시가 바뀐 정책만 다시 만든다. 사용자 문장은 어느 테이블에도 저장하지 않는다.

CREATE TABLE card_run (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    started_at     DATETIME      NOT NULL,
    finished_at    DATETIME      NULL,
    status         ENUM('RUNNING','DONE','STOPPED','FAILED') NOT NULL,
    model          VARCHAR(60)   NOT NULL,
    prompt_version VARCHAR(20)   NOT NULL,
    target_count   INT           NOT NULL DEFAULT 0 COMMENT '대상(가이드 배치와 같은 조건)',
    skipped_count  INT           NOT NULL DEFAULT 0 COMMENT '같은 원문 · 같은 판으로 이미 READY',
    ready_count    INT           NOT NULL DEFAULT 0,
    failed_count   INT           NOT NULL DEFAULT 0,
    prompt_tokens  BIGINT        NOT NULL DEFAULT 0,
    output_tokens  BIGINT        NOT NULL DEFAULT 0 COMMENT '생각 토큰 포함(출력 요금 기준)',
    cost_usd       DECIMAL(10,4) NULL COMMENT '표준 가격 기준 추정(guide.batch.price-*)',
    note           VARCHAR(300)  NULL,
    PRIMARY KEY (id),
    KEY idx_card_run_started (started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- kinds · targets 는 코드의 닫힌 목록(CardKind · CardTarget)의 이름 배열이다.
-- 추천은 자격이 맞는 정책의 카드를 통째로 읽어 자바에서 거르므로(값 하나로 찾는 SQL 이 없음) 자식 테이블로 나누지 않았다.
CREATE TABLE policy_card (
    policy_id       BIGINT       NOT NULL,
    source_hash     CHAR(64)     NOT NULL COMMENT 'AI 입력 글(CardInput.build)의 SHA-256 — 다르면 다시 만든다',
    status          ENUM('READY','FAILED') NOT NULL,
    fail_reason     VARCHAR(300) NULL,
    summary         VARCHAR(200) NULL COMMENT '한 줄 요약',
    kinds           JSON         NULL COMMENT '주는 것의 종류. ["CASH","COUNSEL"]',
    amount_text     VARCHAR(200) NULL COMMENT '금액. 숫자가 원문에 그대로 있을 때만',
    period_text     VARCHAR(200) NULL COMMENT '받는 기간. 숫자가 원문에 그대로 있을 때만',
    targets         JSON         NULL COMMENT '신청 대상 묶음. ["ANYONE"]',
    target_text     VARCHAR(200) NULL COMMENT '화면에 보일 신청 대상',
    target_evidence VARCHAR(600) NULL COMMENT '대상의 원문 근거(원문에 있는 글자 그대로)',
    target_checked  BOOLEAN      NOT NULL DEFAULT FALSE COMMENT '근거가 원문에 있고 그 대상의 낱말이 들어 있는가. FALSE 면 거르지 않고 대상 확인 필요로 보인다',
    residence_sido  CHAR(2)      NULL COMMENT '이 시도에 살아야만 신청할 수 있음(원문에 지역 이름이 있을 때만)',
    dropped         VARCHAR(200) NULL COMMENT '원문 확인에서 버린 칸. AMOUNT_NUMBER · PERIOD_NUMBER · TARGET_EVIDENCE …',
    model           VARCHAR(60)  NOT NULL,
    prompt_version  VARCHAR(20)  NOT NULL,
    prompt_tokens   INT          NOT NULL DEFAULT 0,
    output_tokens   INT          NOT NULL DEFAULT 0,
    run_id          BIGINT       NULL,
    generated_at    DATETIME     NOT NULL,
    PRIMARY KEY (policy_id),
    KEY idx_policy_card_status (status),
    CONSTRAINT fk_policy_card_policy FOREIGN KEY (policy_id) REFERENCES policy (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
