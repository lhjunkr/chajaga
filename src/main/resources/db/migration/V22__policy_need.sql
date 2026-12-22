-- --- 문장으로 찾기 (D-052) ---
-- 정책마다 '무엇이 필요한 사람에게 맞는가' 태그(닫힌 목록 15개) + 한 줄 요약.
-- 배치(관리 API)가 원문 해시가 바뀐 정책만 다시 만든다. 사용자 문장은 어느 테이블에도 저장하지 않는다.

CREATE TABLE need_run (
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
    KEY idx_need_run_started (started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE policy_need (
    policy_id      BIGINT       NOT NULL,
    source_hash    CHAR(64)     NOT NULL COMMENT 'AI 입력 글(NeedInput.build)의 SHA-256 — 다르면 다시 만든다',
    status         ENUM('READY','FAILED') NOT NULL,
    fail_reason    VARCHAR(300) NULL,
    summary        VARCHAR(200) NULL COMMENT '한 줄 요약. 문장으로 찾기 3단계에서 AI 가 후보를 고를 때 읽는다',
    model          VARCHAR(60)  NOT NULL,
    prompt_version VARCHAR(20)  NOT NULL,
    prompt_tokens  INT          NOT NULL DEFAULT 0,
    output_tokens  INT          NOT NULL DEFAULT 0,
    run_id         BIGINT       NULL,
    generated_at   DATETIME     NOT NULL,
    PRIMARY KEY (policy_id),
    CONSTRAINT fk_policy_need_policy FOREIGN KEY (policy_id) REFERENCES policy (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE policy_need_tag (
    policy_id BIGINT      NOT NULL,
    need_tag  VARCHAR(20) NOT NULL COMMENT 'NeedTag 이름(RENT · HOME …). 목록은 코드의 닫힌 목록',
    PRIMARY KEY (policy_id, need_tag),
    KEY idx_need_tag (need_tag, policy_id),
    CONSTRAINT fk_need_tag_need FOREIGN KEY (policy_id) REFERENCES policy_need (policy_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
