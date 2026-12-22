-- --- 자격 질문 (D-055) ---
-- 원문의 자격 · 제한 문장을 '네 / 아니요 / 모르겠어요'로 답하는 질문으로 바꾼 것. AI 배치가 미리 만들고 서버가 원문과 맞춰 본다.
-- 사용자의 답은 어느 테이블에도 저장하지 않는다(브라우저에만 있다).

CREATE TABLE question_run (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    started_at     DATETIME      NOT NULL,
    finished_at    DATETIME      NULL,
    status         ENUM('RUNNING','DONE','STOPPED','FAILED') NOT NULL,
    model          VARCHAR(60)   NOT NULL,
    prompt_version VARCHAR(20)   NOT NULL,
    target_count   INT           NOT NULL DEFAULT 0,
    skipped_count  INT           NOT NULL DEFAULT 0 COMMENT '같은 원문 · 같은 판으로 이미 READY',
    ready_count    INT           NOT NULL DEFAULT 0,
    failed_count   INT           NOT NULL DEFAULT 0,
    prompt_tokens  BIGINT        NOT NULL DEFAULT 0,
    output_tokens  BIGINT        NOT NULL DEFAULT 0 COMMENT '생각 토큰 포함(출력 요금 기준)',
    cost_usd       DECIMAL(10,4) NULL COMMENT '표준 가격 기준 추정(question.price-*)',
    note           VARCHAR(300)  NULL,
    PRIMARY KEY (id),
    KEY idx_question_run_started (started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE policy_question_set (
    policy_id      BIGINT       NOT NULL,
    source_hash    CHAR(64)     NOT NULL COMMENT '조건 문장(QuestionInput)의 SHA-256 — 다르면 화면에 쓰지 않고 다시 만든다',
    status         ENUM('READY','FAILED') NOT NULL,
    fail_reason    VARCHAR(300) NULL,
    type_names     JSON         NULL COMMENT '신청 유형. 원문 순서. ["Ⅰ유형","Ⅱ유형"]. 유형이 나뉘지 않으면 []',
    dropped        TEXT         NULL COMMENT '검사에서 버린 질문과 이유(검수용)',
    model          VARCHAR(60)  NOT NULL,
    prompt_version VARCHAR(20)  NOT NULL,
    prompt_tokens  INT          NOT NULL DEFAULT 0,
    output_tokens  INT          NOT NULL DEFAULT 0,
    run_id         BIGINT       NULL,
    generated_at   DATETIME     NOT NULL,
    PRIMARY KEY (policy_id),
    KEY idx_policy_question_set_status (status),
    CONSTRAINT fk_policy_question_set_policy FOREIGN KEY (policy_id) REFERENCES policy (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE policy_question (
    policy_id      BIGINT       NOT NULL,
    seq            INT          NOT NULL COMMENT '묻는 순서. 모든 유형에서 못 받는 조건이 먼저',
    question       VARCHAR(200) NOT NULL,
    yes_result     ENUM('OK','HARD','ASK') NOT NULL COMMENT 'OK 조건에 맞음 · HARD 신청하기 어려움 · ASK 신청처에 물어보기',
    no_result      ENUM('OK','HARD','ASK') NOT NULL,
    unknown_result ENUM('OK','HARD','ASK') NOT NULL DEFAULT 'ASK',
    evidence       TEXT         NOT NULL COMMENT '근거가 된 원문. 글자 그대로, 여러 군데면 줄바꿈',
    choices        JSON         NULL COMMENT '하나만 해당하면 되는 조건의 보기(원문 그대로)',
    type_names     JSON         NOT NULL COMMENT '이 질문이 걸리는 유형. [] 이면 모든 유형',
    min_age        INT          NULL COMMENT '이 나이부터 적용. NULL 이면 아래 제한 없음',
    max_age        INT          NULL COMMENT '이 나이까지 적용',
    topic          ENUM('NONE','NOT_WORKING','WORKING') NOT NULL DEFAULT 'NONE' COMMENT '넣은 취업 상태로 미리 답할 수 있는 질문인가',
    PRIMARY KEY (policy_id, seq),
    CONSTRAINT fk_policy_question_set FOREIGN KEY (policy_id) REFERENCES policy_question_set (policy_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 질문에 연결하지 못한 조건 문장. 화면의 '직접 확인하세요'에 원문 그대로 보인다
CREATE TABLE policy_question_direct (
    policy_id  BIGINT        NOT NULL,
    seq        INT           NOT NULL,
    sentence   VARCHAR(1000) NOT NULL,
    reason     VARCHAR(40)   NOT NULL COMMENT 'NOT_LINKED 질문 없음 · PARTLY 일부만 질문이 됨 · DROPPED 질문이 검사에서 떨어짐',
    type_names JSON          NOT NULL COMMENT '떨어진 질문이 걸리던 유형. [] 이면 모름 또는 모든 유형',
    PRIMARY KEY (policy_id, seq),
    CONSTRAINT fk_policy_question_direct_set FOREIGN KEY (policy_id) REFERENCES policy_question_set (policy_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 기준 중위소득(월, 원). 해마다 한 번 새 V 파일로 더한다.
CREATE TABLE median_income (
    income_year    INT          NOT NULL COMMENT '적용 연도(1월 1일부터)',
    household_size INT          NOT NULL COMMENT '가구원 수',
    monthly_krw    INT          NOT NULL,
    source_name    VARCHAR(200) NOT NULL,
    source_url     VARCHAR(500) NOT NULL,
    checked_on     DATE         NOT NULL COMMENT '공식 페이지에서 확인한 날',
    PRIMARY KEY (income_year, household_size)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO median_income (income_year, household_size, monthly_krw, source_name, source_url, checked_on) VALUES
    (2026, 1, 2564238, '보건복지부 고시, 2026년 기준 중위소득', 'https://www.mohw.go.kr/menu.es?mid=a10708010900', '2026-12-22'),
    (2026, 2, 4199292, '보건복지부 고시, 2026년 기준 중위소득', 'https://www.mohw.go.kr/menu.es?mid=a10708010900', '2026-12-22'),
    (2026, 3, 5359036, '보건복지부 고시, 2026년 기준 중위소득', 'https://www.mohw.go.kr/menu.es?mid=a10708010900', '2026-12-22'),
    (2026, 4, 6494738, '보건복지부 고시, 2026년 기준 중위소득', 'https://www.mohw.go.kr/menu.es?mid=a10708010900', '2026-12-22'),
    (2026, 5, 7556719, '보건복지부 고시, 2026년 기준 중위소득', 'https://www.mohw.go.kr/menu.es?mid=a10708010900', '2026-12-22'),
    (2026, 6, 8555952, '보건복지부 고시, 2026년 기준 중위소득', 'https://www.mohw.go.kr/menu.es?mid=a10708010900', '2026-12-22'),
    (2026, 7, 9515150, '보건복지부 고시, 2026년 기준 중위소득', 'https://www.mohw.go.kr/menu.es?mid=a10708010900', '2026-12-22'),
    (2027, 1, 2736042, '보건복지부 고시, 2027년 기준 중위소득', 'https://www.mohw.go.kr/menu.es?mid=a10708010900', '2026-12-22'),
    (2027, 2, 4480645, '보건복지부 고시, 2027년 기준 중위소득', 'https://www.mohw.go.kr/menu.es?mid=a10708010900', '2026-12-22'),
    (2027, 3, 5718091, '보건복지부 고시, 2027년 기준 중위소득', 'https://www.mohw.go.kr/menu.es?mid=a10708010900', '2026-12-22'),
    (2027, 4, 6929885, '보건복지부 고시, 2027년 기준 중위소득', 'https://www.mohw.go.kr/menu.es?mid=a10708010900', '2026-12-22'),
    (2027, 5, 8063019, '보건복지부 고시, 2027년 기준 중위소득', 'https://www.mohw.go.kr/menu.es?mid=a10708010900', '2026-12-22'),
    (2027, 6, 9129201, '보건복지부 고시, 2027년 기준 중위소득', 'https://www.mohw.go.kr/menu.es?mid=a10708010900', '2026-12-22'),
    (2027, 7, 10152665, '보건복지부 고시, 2027년 기준 중위소득', 'https://www.mohw.go.kr/menu.es?mid=a10708010900', '2026-12-22');

-- 질문 화면 스위치. 문제가 생기면 배포 없이 끈다: UPDATE display_switch SET enabled = FALSE WHERE scope = 'screen:question';
INSERT INTO display_switch (scope, enabled, criteria, accuracy, note) VALUES
    ('screen:question', TRUE, '자주 나오는 30건 원문 대조: 조건 누락 0 · 뜻이 바뀐 질문 0', NULL, 'D-055');
