-- V17: 신청 완주 가이드 — 가이드 · 칸 판정 · 서류 사전 · 표시 스위치 · 민감 정책 (12/14)
-- 결정: docs/decisions.md D-039(신청 완주 코치) · D-040(칸별 표시 기준) · D-041 ④(민감 정책) · D-042(데이터 규칙) · D-044(초기 스위치)
-- 설계 초안: 프로젝트 문서 data-design-12-09 → 12/11 · 12/13 결과로 바꾼 점은 각 표 주석에.
--
-- 새 표 7개 + policy 칸 1개. 기존 표의 데이터는 바꾸지 않는다(is_sensitive 초기값은 앱이 기동할 때 계산 — SensitivePolicyRule).
-- 순서: 참조되는 표(document_master · apply_site) → guide → guide_field · guide_document → 나머지.

-- 1. D-041 ④: 건강 · 심리 관련 정책. 여정 · 즐겨찾기를 서버에 저장하지 않는다(12/16 · 즐겨찾기 API).
--    칸 이름이 sensitive 가 아니라 is_sensitive 인 이유: SENSITIVE 는 MySQL 예약어(커서 선언용)라 그대로 쓰면 문법 오류(12/14 로컬 테스트에서 발견).
--    값은 정규화가 끝날 때마다(그리고 앱 기동 때) normalize.SensitivePolicyRule 이 다시 계산한다.
--    정규화의 INSERT … ON DUPLICATE KEY UPDATE 칸 목록에 없으므로 매일 갱신이 덮어쓰지 않는다(V16 hidden 과 같은 방식).
ALTER TABLE policy
    ADD COLUMN is_sensitive BOOLEAN NOT NULL DEFAULT FALSE
        COMMENT 'D-041 규칙 4: TRUE 면 여정 · 즐겨찾기 서버 저장 안 함(브라우저에만). SensitivePolicyRule 이 계산' AFTER hidden_at;

-- 2. 서류 사전 (D-042 ①: 발급 ISSUE · 작성 WRITE · 보관 KEEP). 초기 데이터 = docs/guide-dictionary/documents.tsv 66개.
--    설계 초안의 aliases JSON · default_options 는 쓰지 않는다: 연결은 pattern(정규식) 하나로 하고(12/11 연결률 89.5%),
--    발급 조건(세대원 포함 등)은 정책마다 달라 사전이 아니라 가이드 서류 행(guide_document.options)에 둔다.
CREATE TABLE document_master (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    code           VARCHAR(40)  NOT NULL COMMENT '영문 키(예: resident_copy). 코드 · 화면 · 회원 서류 상태가 이 값으로 연결',
    canonical_name VARCHAR(100) NOT NULL COMMENT '화면에 보일 이름',
    doc_class      ENUM('ISSUE','WRITE','KEEP') NOT NULL COMMENT 'D-042 ①: 발급받을 서류 · 작성할 서식 · 가지고 있는 서류',
    issuer         VARCHAR(100) NULL COMMENT '발급처(발급 서류만)',
    issue_url      VARCHAR(300) NULL COMMENT '발급처 주소 — 사람이 눌러 확인한 것만',
    aliases        VARCHAR(500) NULL COMMENT '다른 이름(| 구분, 사람 참고용)',
    pattern        VARCHAR(500) NOT NULL COMMENT 'AI가 뽑은 서류 이름(공백 제거)에 찾을 정규식(Java, UNICODE_CHARACTER_CLASS). 가장 길게 맞은 항목으로 연결',
    note           VARCHAR(300) NULL,
    reviewed_at    DATE         NULL COMMENT '사람이 발급 링크까지 확인한 날. NULL 이면 미확인',
    PRIMARY KEY (id),
    UNIQUE KEY uk_document_master_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO document_master (code, canonical_name, doc_class, issuer, issue_url, aliases, pattern, note) VALUES
    ('resident_copy', '주민등록표 등본', 'ISSUE', '정부24', 'https://www.gov.kr', '주민등록등본|주민등록 등본|주민등록표등본', '주민등록(?:표)?등본|주민등록(?:표)?등[·‧ㆍ.,]?초본', NULL),
    ('resident_abstract', '주민등록표 초본', 'ISSUE', '정부24', 'https://www.gov.kr', '주민등록초본|주민등록 초본|초본', '주민등록(?:표)?초본|등[·‧ㆍ.,]?초본|또는초본|(?<![가-힣])초본', '주소 이력 포함 여부를 원문이 자주 지정'),
    ('family_relation', '가족관계증명서', 'ISSUE', '대법원 전자가족관계등록시스템(정부24에서도 발급)', 'https://efamily.scourt.go.kr', '가족관계증명서(상세)|가족관계 증명서', '가족관계(?:증명|등록부)', '''상세'' · ''부모 기준'' 같은 발급 조건을 원문이 자주 지정'),
    ('marriage_relation', '혼인관계증명서', 'ISSUE', '대법원 전자가족관계등록시스템(정부24에서도 발급)', 'https://efamily.scourt.go.kr', '혼인관계 증명서', '혼인관계(?:증명|등록)', NULL),
    ('nhis_history', '건강보험 자격득실확인서', 'ISSUE', '국민건강보험공단(정부24에서도 발급)', 'https://www.nhis.or.kr', '건강보험자격득실확인서|자격득실확인서|건강보험득실확인서', '(?:건강보험)?자격득실(?:확인|내역)?|건강보험득실확인', NULL),
    ('nhis_eligibility', '건강보험 자격확인서', 'ISSUE', '국민건강보험공단', 'https://www.nhis.or.kr', '건강보험자격확인서', '건강보험료?자격확인', NULL),
    ('nhis_payment', '건강보험료 납부확인서', 'ISSUE', '국민건강보험공단', 'https://www.nhis.or.kr', '건강보험 납부확인서|건강보험료납부확인서|건강·장기요양보험료 납부확인서', '건강보험료?납부확인|(?:건강|장기요양)(?:·장기요양)?보험료납부확인', NULL),
    ('biz_reg_cert', '사업자등록증명', 'ISSUE', '홈택스', 'https://www.hometax.go.kr', '사업자등록증명원', '사업자등록증명', NULL),
    ('tax_fact_cert', '사실증명(홈택스)', 'ISSUE', '홈택스', 'https://www.hometax.go.kr', '사업자등록여부 사실증명|사업자등록사실증명서|신고사실없음 사실증명|사실증명원|총사업자등록내역|휴·폐업사실증명', '사실증명|사업자등록(?:여부|사실여부)(?:사실)?증명서?|사업자등록사실증명|신고사실없[음는]|휴·?폐업(?:사실)?증명|(?<!휴·)폐업(?:사실)?증명', '같은 서류에서 발급 항목만 다름 — 사업자등록 사실여부 · 신고사실 없음 · 총사업자등록내역 · 휴폐업 → 원문의 항목을 옵션으로 표시. ''사업자등록증명''(사업자가 있는 사람)과 다름'),
    ('income_amount_cert', '소득금액증명', 'ISSUE', '홈택스', 'https://www.hometax.go.kr', '소득금액증명원', '소득금액증명', NULL),
    ('vat_base_cert', '부가가치세 과세표준증명', 'ISSUE', '홈택스', 'https://www.hometax.go.kr', '부가가치세과세표준증명원|과세표준증명원', '(?:부가가치세)?과세표준증명', NULL),
    ('withholding_receipt', '근로소득 원천징수영수증', 'ISSUE', '홈택스 또는 근무처', 'https://www.hometax.go.kr', '원천징수영수증', '원천징수영수증', NULL),
    ('local_tax_paid', '지방세 납세증명서', 'ISSUE', '위택스(정부24에서도 발급)', 'https://www.wetax.go.kr', '지방세 완납증명서', '지방세(?:납세|완납)증명', NULL),
    ('national_tax_paid', '국세 납세증명서', 'ISSUE', '홈택스', 'https://www.hometax.go.kr', '국세 완납증명서|납세증명서', '국세(?:납세|완납)증명|(?<!지방세)납세증명', NULL),
    ('local_tax_assess', '지방세 세목별 과세증명서', 'ISSUE', '위택스(정부24에서도 발급)', 'https://www.wetax.go.kr', '세목별 과세증명서|과세증명서', '(?:세목별)?과세증명', NULL),
    ('building_registry', '부동산 등기사항전부증명서', 'ISSUE', '대법원 인터넷등기소', 'https://www.iros.go.kr', '등기부등본|건물 등기사항 전부증명서|등기사항증명서', '(?<!법인)(?:등기사항(?:전부)?증명|등기부(?:등본)?)', NULL),
    ('corp_registry', '법인 등기사항전부증명서', 'ISSUE', '대법원 인터넷등기소', 'https://www.iros.go.kr', '법인등기부등본', '법인등기(?:부등본|사항(?:전부)?증명)', NULL),
    ('enrollment_cert', '재학증명서', 'ISSUE', '소속 학교', NULL, '재학 증명서|재/휴학증명서', '재학(?:\\(?예정\\)?)?증명|재학[·‧/]|재[·‧/]휴', NULL),
    ('graduation_cert', '졸업증명서', 'ISSUE', '출신 학교', NULL, '졸업(예정)증명서|최종학력증명서|학위증명서', '졸업(?:\\(?예정\\)?)?증명|최종학력증명|학위증명|졸업[·‧/]', NULL),
    ('transcript', '성적증명서', 'ISSUE', '소속 · 출신 학교', NULL, '성적 증명서', '성적증명', NULL),
    ('leave_cert', '휴학증명서', 'ISSUE', '소속 학교', NULL, '휴학 증명서', '휴학증명', NULL),
    ('career_cert', '경력증명서', 'ISSUE', '근무했던 기관', NULL, '경력 증명서', '경력증명', NULL),
    ('employment_cert', '재직증명서', 'ISSUE', '근무처', NULL, '재직 증명서', '재직증명', NULL),
    ('emp_insurance_history', '고용보험 피보험자격 이력내역서', 'ISSUE', '고용24 · 근로복지공단(확인 필요)', 'https://www.work24.go.kr', '고용보험자격이력내역|고용보험 가입이력', '고용보험(?:피보험)?자격이력|고용보험(?:가입)?이력|고용보험내역', NULL),
    ('social_ins_roster', '4대 사회보험 사업장 가입자 명부', 'ISSUE', '4대사회보험 정보연계센터', 'https://www.4insure.or.kr', '4대보험 가입자명부|사업장 가입자 명부', '가입자명부', NULL),
    ('social_ins_paid', '4대보험 완납증명서', 'ISSUE', '4대사회보험 정보연계센터', 'https://www.4insure.or.kr', '4대 사회보험 완납증명서', '(?:4대|사대)(?:사회)?보험(?:료)?완납', NULL),
    ('military_cert', '병적증명서', 'ISSUE', '병무청(정부24에서도 발급)', 'https://www.mma.go.kr', '병적 증명서', '병적증명', NULL),
    ('veteran_cert', '취업지원대상자 증명서', 'ISSUE', '국가보훈부(정부24에서도 발급)', 'https://www.gov.kr', '취업지원 대상자 증명서|취업지원대상자확인서', '취업지원대상자(?:증명|확인)', '채용 공고 가점 서류'),
    ('disability_cert', '장애인증명서', 'ISSUE', '정부24', 'https://www.gov.kr', '장애인 증명서|장애인등록증|장애정도 확인서', '장애인(?:증명|등록증)|장애정도', '채용 출처의 민감 키워드(D-041 ④)와 겹침 — 사전 등록은 무관, 여정 저장 규칙만 해당'),
    ('basic_livelihood', '국민기초생활수급자 증명서', 'ISSUE', '정부24 · 복지로', 'https://www.gov.kr', '수급자증명서|기초생활수급자 증명서', '수급자(?:증명|확인)', NULL),
    ('near_poverty', '차상위계층 확인서', 'ISSUE', '정부24 · 복지로', 'https://www.gov.kr', '차상위계층 증명서|차상위 확인서', '차상위(?:계층)?(?:확인|증명)', NULL),
    ('single_parent', '한부모가족 증명서', 'ISSUE', '정부24', 'https://www.gov.kr', '한부모가족증명서', '한부모(?:가족)?(?:증명|확인)', NULL),
    ('credit_report', '본인신용정보조회서', 'ISSUE', '신용평가회사(NICE · KCB)', NULL, '신용정보조회서', '신용정보(?:조회|확인)', NULL),
    ('fin_tx_cert', '금융거래확인서', 'ISSUE', '거래 은행', NULL, '금융거래 확인서', '금융거래확인', NULL),
    ('sme_cert', '중소기업 확인서', 'ISSUE', '중소기업현황정보시스템', 'https://sminfo.mss.go.kr', '중소기업확인서|중소·중견기업 확인서', '중소(?:기업)?(?:또는중견)?(?:기업)?(?:\\(소상공인\\))?확인', NULL),
    ('farm_reg', '농업 · 어업경영체 등록확인서', 'ISSUE', '국립농산물품질관리원 · 수산물품질관리원(확인 필요)', NULL, '경영체등록증|농업경영체확인서|어업경영체 등록확인서', '(?:농업|어업)경영체(?:등록)?(?:확인|증)|경영체등록증', NULL),
    ('exam_proof', '시험 응시 확인서 · 성적표', 'ISSUE', '시험 시행 기관', NULL, '응시확인서|응시사실 증명서류|성적표|공인어학성적표|수험표', '응시(?:사실)?(?:확인|증명)|(?<!학기)성적표|수험(?:\\))?표', '직전 학기 ''성적표''는 학교 서류 — 문맥으로 구분 필요'),
    ('diagnosis', '진단서 · 소견서', 'ISSUE', '진료 병원', NULL, '진단서|소견서', '진단서|소견서', '건강 관련 — D-041 ④ 민감 정책과 함께 나올 수 있음'),
    ('id_card', '신분증', 'KEEP', '본인 보관', NULL, '신분증 사본|주민등록증|운전면허증', '신분증|주민등록증(?!명)|운전면허증', NULL),
    ('bankbook', '통장 사본', 'KEEP', '본인 보관', NULL, '통장사본|본인명의 통장사본|입금통장 사본|계좌 사본', '통장(?:사본|표지)?|계좌(?:사본|확인)', '''본인 명의'' 조건을 원문이 자주 지정'),
    ('lease', '임대차계약서', 'KEEP', '본인 보관', NULL, '확정일자부 임대차계약서|전세계약서|월세계약서', '임대차계약|(?:전세|월세|임대)계약서', '''확정일자'' 조건을 원문이 자주 지정'),
    ('rent_transfer', '월세 이체 증빙', 'KEEP', '본인 보관(은행 이체 내역)', NULL, '월세이체 증빙서류|이체내역|이체확인증', '(?:월세|임차료|임대료)?이체(?:내역|증빙|확인)|월세(?:납부|지급)(?:내역|증빙|확인)', NULL),
    ('labor_contract', '근로계약서', 'KEEP', '본인 보관', NULL, '근로 계약서', '근로계약', NULL),
    ('biz_reg', '사업자등록증', 'KEEP', '본인 보관', NULL, '사업자등록증 사본', '사업자등록증(?!명)', NULL),
    ('nonprofit_reg', '고유번호증', 'KEEP', '본인 보관', NULL, '고유번호증 사본', '고유번호증', NULL),
    ('license_copy', '자격증 사본', 'KEEP', '본인 보관', NULL, '자격증사본|면허증 사본|자격증명서류', '자격증(?:명)?|면허증', NULL),
    ('receipt', '결제 영수증', 'KEEP', '본인 보관', NULL, '시험 결제 영수증|응시료 결제 영수증|결제영수증|현금영수증|보증료 납부 증빙서류', '(?<!원천징수)영수증|보증료납부(?:증빙|확인|영수)', NULL),
    ('guarantee', '전세보증금반환보증 보증서', 'KEEP', '본인 보관', NULL, '보증서|전세보증금반환보증서', '보증서', NULL),
    ('application_form', '신청서(기관 서식)', 'WRITE', '정책마다 다름(공고 첨부 서식)', NULL, '지원신청서|참가신청서|참여신청서|사업신청서|입주신청서', '신청(?:\\(변경\\))?서', '정책마다 다른 서식 — 여러 신청을 합쳐도 하나로 묶지 않음'),
    ('social_security_form', '사회보장급여 제공(변경) 신청서', 'WRITE', '주민센터 · 복지로 서식', 'https://www.bokjiro.go.kr', '사회보장급여 신청서', '사회보장급여(?:제공)?(?:\\(변경\\))?신청서', NULL),
    ('income_asset_report', '소득 · 재산 신고서', 'WRITE', '주민센터 · 복지로 서식', 'https://www.bokjiro.go.kr', '소득·재산 신고서', '소득·?재산신고', NULL),
    ('privacy_consent', '개인정보 수집 · 이용 동의서', 'WRITE', '정책마다 다름(공고 첨부 서식)', NULL, '개인정보동의서|개인정보 수집 및 이용 동의서|개인정보제공동의서|고유식별정보 처리 동의서', '개인정보.{0,30}?동의|고유식별정보.{0,15}?동의', '정책마다 다른 서식'),
    ('fin_info_consent', '금융정보 등 제공 동의서', 'WRITE', '주민센터 · 복지로 서식', NULL, '금융정보등 제공동의서', '금융정보(?:등)?제공동의', NULL),
    ('admin_info_consent', '행정정보 공동이용 사전동의서', 'WRITE', '정책마다 다름', NULL, '행정정보 공동이용 동의서', '행정정보공동이용(?:사전)?동의서', '동의하면 일부 서류 제출이 생략될 수 있음 — 생략 여부는 정책 원문에 근거가 있을 때만 표시'),
    ('pledge', '서약서', 'WRITE', '정책마다 다름(공고 첨부 서식)', NULL, '결격사유 확인 서약서', '서약서', NULL),
    ('notice_confirm', '유의사항 · 부정수급 방지 확인서(기관 서식)', 'WRITE', '정책마다 다름(공고 첨부 서식)', NULL, '부정수급방지확인서|유의사항확인서|준수사항 안내 확인서', '(?:부정수급(?:방지)?|유의사항|준수사항)(?:안내)?확인', '정책마다 다른 서식'),
    ('power_of_attorney', '위임장', 'WRITE', '정책마다 다름(공고 첨부 서식)', NULL, '위임장', '위임장', '대리인이 접수할 때만 필요 — 찾아가는 대리 신청을 하지 않음(D-041 ③), 서류 안내만'),
    ('resume', '이력서', 'WRITE', '채용 기관 서식', NULL, '자사이력서양식|이력서 양식', '이력서', NULL),
    ('self_intro', '자기소개서', 'WRITE', '채용 · 지원 기관 서식', NULL, '자소서', '자기소개서|자소서', '작성 대필 없음(D-041 ③)'),
    ('job_application', '입사지원서 · 응시원서', 'WRITE', '채용 기관 서식', NULL, '입사지원서|응시원서|지원서|채용 입사지원서|입사원서', '입사지원서|응시원서|입사원서|(?<!신청)지원서', NULL),
    ('business_plan', '사업계획서', 'WRITE', '지원 기관 서식', NULL, '사업 계획서', '사업계획서', NULL),
    ('plan_other', '계획서(활동 · 학업 · 자립 · 직무수행)', 'WRITE', '정책마다 다름(공고 첨부 서식)', NULL, '활동계획서|학업계획서|자립계획서|직무수행계획서', '(?<!사업)계획서', NULL),
    ('career_statement', '경험 · 경력 기술서', 'WRITE', '채용 기관 서식', NULL, '경력기술서|경험기술서', '기술서', NULL),
    ('fair_hiring', '공정채용 확인서', 'WRITE', '채용 기관 서식', NULL, '공정채용확인서', '공정채용확인', NULL),
    ('misconduct_checklist', '비위면직자 취업제한 체크리스트', 'WRITE', '채용 기관 서식', NULL, '비위면직자등 취업제한 관련 체크리스트', '비위면직|취업제한.{0,6}체크리스트', NULL),
    ('portfolio', '포트폴리오', 'WRITE', '본인 작성', NULL, '포트폴리오', '포트폴리오', NULL);

-- 3. 신청 사이트 템플릿 (동행 카드의 뼈대, 12/21 화면). 데이터는 사람이 링크를 눌러 확인한 뒤 V17_1 로 넣는다.
CREATE TABLE apply_site (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    code            VARCHAR(30)  NOT NULL COMMENT 'bokjiro · gov24 · work24 · youthcenter · lh · myhome · kstartup · local …',
    name            VARCHAR(50)  NOT NULL,
    domain_pattern  VARCHAR(100) NOT NULL COMMENT '신청 주소의 호스트 끝부분 일치(예: bokjiro.go.kr)',
    login_hint      VARCHAR(300) NULL,
    search_hint     VARCHAR(300) NULL,
    common_cautions VARCHAR(500) NULL,
    reviewed_at     DATE         NULL COMMENT '사람이 마지막으로 확인한 날',
    PRIMARY KEY (id),
    UNIQUE KEY uk_apply_site_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 4. 가이드: 정책 1개당 1행(AI 생성). 원문이 바뀌거나(source_hash) 프롬프트 · 모델을 바꾸면 같은 행을 다시 쓴다.
--    source_hash = SHA-256(GuideInput.build 결과) — 정규화한 AI 입력 기준이라 온통청년 이스케이프 문제(text())를
--    나중에 고쳐도 해시가 바뀌지 않는다(12/12 발견 · 12/14 결정).
CREATE TABLE guide_run (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    started_at     DATETIME     NOT NULL,
    finished_at    DATETIME     NULL,
    status         ENUM('RUNNING','DONE','STOPPED','FAILED') NOT NULL,
    model          VARCHAR(60)  NOT NULL,
    prompt_version VARCHAR(20)  NOT NULL,
    target_count   INT          NOT NULL DEFAULT 0 COMMENT '대상(활성 · 숨김 아님 · 청소년 전용 제외)',
    skipped_count  INT          NOT NULL DEFAULT 0 COMMENT '같은 원문 · 같은 판으로 이미 READY',
    ready_count    INT          NOT NULL DEFAULT 0,
    failed_count   INT          NOT NULL DEFAULT 0,
    prompt_tokens  BIGINT       NOT NULL DEFAULT 0,
    output_tokens  BIGINT       NOT NULL DEFAULT 0 COMMENT '생각 토큰 포함(출력 요금 기준)',
    cost_usd       DECIMAL(10,4) NULL COMMENT '표준 가격 기준 추정(guide.batch.price-*)',
    note           VARCHAR(300) NULL,
    PRIMARY KEY (id),
    KEY idx_guide_run_started (started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE guide (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    policy_id      BIGINT       NOT NULL,
    source_hash    CHAR(64)     NOT NULL COMMENT 'AI 입력 글(GuideInput.build)의 SHA-256 — 다르면 다시 추출',
    status         ENUM('READY','FAILED','STALE') NOT NULL COMMENT 'READY 검증까지 끝남(칸별 판정은 guide_field) · FAILED 쓸 결과 없음(다음 실행에서 다시) · STALE 원문 바뀜(12/27)',
    fail_reason    VARCHAR(200) NULL COMMENT 'FAILED 일 때: API_429 · FINISH_MAX_TOKENS · FORMAT … (API 키는 남기지 않음)',
    model          VARCHAR(60)  NOT NULL,
    model_version  VARCHAR(80)  NULL COMMENT '실제로 응답한 모델 판',
    prompt_version VARCHAR(20)  NOT NULL,
    apply_site_id  BIGINT       NULL COMMENT '신청 주소 도메인으로 고른 템플릿(V17_1 이후)',
    raw_output     JSON         NULL COMMENT 'AI 응답 원본(검증 전) — 검증기 · 채점기를 바꾸면 다시 판정',
    prompt_tokens  INT          NOT NULL DEFAULT 0,
    output_tokens  INT          NOT NULL DEFAULT 0,
    run_id         BIGINT       NULL,
    generated_at   DATETIME     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_guide_policy (policy_id),
    KEY idx_guide_status (status),
    CONSTRAINT fk_guide_policy FOREIGN KEY (policy_id) REFERENCES policy (id),
    CONSTRAINT fk_guide_site   FOREIGN KEY (apply_site_id) REFERENCES apply_site (id),
    CONSTRAINT fk_guide_run    FOREIGN KEY (run_id) REFERENCES guide_run (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 5. 칸별 판정 (13칸 = GuideField). 설계 초안의 '항목마다 1행'을 '칸마다 1행'으로 바꿈:
--    검증기가 목록 칸을 항목 하나만 틀려도 칸 전체 '원문 그대로'로 판정하므로(12/13) 표시 · 검수 · 신고 단위가 칸이다.
--    화면 표시 = status 가 PASS 이고 display_switch 의 field:{칸} · source:{출처} 가 둘 다 켜져 있을 때만 AI 문구.
CREATE TABLE guide_field (
    guide_id      BIGINT      NOT NULL,
    field         VARCHAR(30) NOT NULL COMMENT 'GuideField.key — program_name … conflict_hint (benefit_amount 포함 13칸)',
    status        ENUM('FAIL_FORMAT','FAIL_VALUE','FAIL_FORBIDDEN','FAIL_EVIDENCE','FAIL_NUMBER','FAIL_AMOUNT','EMPTY','PASS') NOT NULL COMMENT 'FieldStatus(검증기 대표 판정)',
    reasons       VARCHAR(200) NULL COMMENT '걸린 사유 전부(쉼표) — 관리자 화면 · 프롬프트 개선용',
    value_json    JSON        NULL COMMENT '그 칸의 AI 출력(화면 문구 + 근거). benefit_amount 는 benefit 과 같은 덩어리',
    review_status ENUM('NONE','APPROVED','REJECTED') NOT NULL DEFAULT 'NONE' COMMENT '주간 표본 검수(12/27)',
    reviewed_at   DATETIME    NULL,
    report_count  INT         NOT NULL DEFAULT 0 COMMENT '[틀렸어요] 누적(12/27)',
    PRIMARY KEY (guide_id, field),
    KEY idx_guide_field_status (field, status),
    CONSTRAINT fk_guide_field_guide FOREIGN KEY (guide_id) REFERENCES guide (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 6. 가이드의 서류(4단계 3묶음). 사전 연결이 안 되면 document_code NULL + 원문 이름 그대로.
CREATE TABLE guide_document (
    guide_id        BIGINT       NOT NULL,
    seq             INT          NOT NULL,
    document_code   VARCHAR(40)  NULL COMMENT 'document_master.code — 연결 실패면 NULL',
    raw_name        VARCHAR(300) NOT NULL COMMENT 'AI가 뽑은 서류 이름(원문 그대로)',
    options         VARCHAR(300) NULL COMMENT '발급 조건(세대원 포함 · 사본 등) — 원문 근거가 있을 때만',
    doc_condition   VARCHAR(300) NULL COMMENT '내야 하는 경우(해당자만 · 면접 때 등)',
    evidence        TEXT         NULL,
    shared_use_skip BOOLEAN      NOT NULL DEFAULT FALSE COMMENT 'D-042 ①: 행정정보 공동이용으로 생략 가능 — 정책 원문 근거가 있을 때만 TRUE',
    PRIMARY KEY (guide_id, seq),
    KEY idx_guide_document_code (document_code),
    CONSTRAINT fk_guide_document_guide FOREIGN KEY (guide_id) REFERENCES guide (id) ON DELETE CASCADE,
    CONSTRAINT fk_guide_document_code  FOREIGN KEY (document_code) REFERENCES document_master (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 7. 중복 불가 · 차감 · 선행 조건. 사람이 확인한 것(confirmed)만 추천 · 금액 계산에 쓴다(12/15).
--    12/11 정답 20개에 중복 불가 문장이 0개 → AI 후보보다 사람이 아는 대표 조합부터 넣는다.
CREATE TABLE policy_relation (
    id         BIGINT   NOT NULL AUTO_INCREMENT,
    policy_a   BIGINT   NOT NULL,
    policy_b   BIGINT   NOT NULL,
    relation   ENUM('EXCLUSIVE','DEDUCT','REQUIRES') NOT NULL COMMENT '중복 불가 · 금액 차감 · a 를 받으려면 b 가 먼저',
    origin     ENUM('HUMAN','AI') NOT NULL,
    evidence   TEXT     NULL COMMENT '근거 문장 또는 출처 주소',
    confirmed  BOOLEAN  NOT NULL DEFAULT FALSE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_policy_relation (policy_a, policy_b, relation),
    KEY idx_policy_relation_b (policy_b),
    CONSTRAINT fk_relation_a FOREIGN KEY (policy_a) REFERENCES policy (id),
    CONSTRAINT fk_relation_b FOREIGN KEY (policy_b) REFERENCES policy (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 8. AI 표시 스위치: 칸 단위(D-040) + 출처 단위(D-041). 둘 중 하나라도 꺼지면 그 칸은 '원문 그대로'.
--    배포 없이 SQL 한 줄로 끈다: UPDATE display_switch SET enabled = FALSE, note = '이유' WHERE scope = 'source:youth';
--    설계 초안의 threshold · accuracy DECIMAL 은 기준이 3개(지어냄 · 정밀도 · 재현율)라 글로 바꿈.
CREATE TABLE display_switch (
    scope      VARCHAR(40)  NOT NULL COMMENT 'field:{GuideField.key} · source:{출처 코드}',
    enabled    BOOLEAN      NOT NULL DEFAULT FALSE,
    criteria   VARCHAR(100) NULL COMMENT '칸 단위: D-040 기준(채점 전에 정함)',
    accuracy   VARCHAR(100) NULL COMMENT '칸 단위: 마지막 판정 근거',
    note       VARCHAR(300) NULL COMMENT '켜고 끈 이유',
    changed_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (scope)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO display_switch (scope, enabled, criteria, accuracy, note) VALUES
    ('field:program_name', FALSE, '보조: 지어냄 ≤ 1 · 정밀도 ≥ 80% · 표본 ≥ 5', '정밀도 75% · 재현율 75% · 지어냄 0', 'D-044 초기값(gemini-3.5-flash-lite · 프롬프트 2026-12-14.1 · 정답 20개)'),
    ('field:apply_mode', TRUE, '핵심: 지어냄 0 · 정밀도 ≥ 90% · 재현율 ≥ 80% · 표본 ≥ 5', '정밀도 100% · 재현율 100% · 지어냄 0', 'D-044 초기값(gemini-3.5-flash-lite · 프롬프트 2026-12-14.1 · 정답 20개)'),
    ('field:benefit', FALSE, '핵심: 지어냄 0 · 정밀도 ≥ 90% · 재현율 ≥ 80% · 표본 ≥ 5', '정밀도 88% · 재현율 88% · 지어냄 0', 'D-044 초기값(gemini-3.5-flash-lite · 프롬프트 2026-12-14.1 · 정답 20개)'),
    ('field:benefit_amount', FALSE, '핵심: 지어냄 0 · 정밀도 ≥ 90% · 재현율 ≥ 80% · 표본 ≥ 5', '표본 부족(정답 항목 2개)', 'D-044 초기값(gemini-3.5-flash-lite · 프롬프트 2026-12-14.1 · 정답 20개)'),
    ('field:contact', TRUE, '보조: 지어냄 ≤ 1 · 정밀도 ≥ 80% · 표본 ≥ 5', '정밀도 100% · 재현율 33% · 지어냄 0', 'D-044 초기값(gemini-3.5-flash-lite · 프롬프트 2026-12-14.1 · 정답 20개)'),
    ('field:exclusion', FALSE, '핵심: 지어냄 0 · 정밀도 ≥ 90% · 재현율 ≥ 80% · 표본 ≥ 5', '정밀도 85% · 재현율 34% · 지어냄 0', 'D-044 초기값(gemini-3.5-flash-lite · 프롬프트 2026-12-14.1 · 정답 20개)'),
    ('field:check_question', FALSE, '핵심: 지어냄 0 · 정밀도 ≥ 90% · 재현율 ≥ 80% · 표본 ≥ 5', '정밀도 92% · 재현율 40% · 지어냄 0', 'D-044 초기값(gemini-3.5-flash-lite · 프롬프트 2026-12-14.1 · 정답 20개)'),
    ('field:documents', FALSE, '핵심: 지어냄 0 · 정밀도 ≥ 90% · 재현율 ≥ 80% · 표본 ≥ 5', '정밀도 100% · 재현율 73% · 지어냄 0', 'D-044 초기값(gemini-3.5-flash-lite · 프롬프트 2026-12-14.1 · 정답 20개)'),
    ('field:form_tip', FALSE, '보조: 지어냄 ≤ 1 · 정밀도 ≥ 80% · 표본 ≥ 5', '정밀도 67% · 재현율 29% · 지어냄 0', 'D-044 초기값(gemini-3.5-flash-lite · 프롬프트 2026-12-14.1 · 정답 20개)'),
    ('field:attach_caution', FALSE, '보조: 지어냄 ≤ 1 · 정밀도 ≥ 80% · 표본 ≥ 5', '표본 부족(정답 항목 3개)', 'D-044 초기값(gemini-3.5-flash-lite · 프롬프트 2026-12-14.1 · 정답 20개)'),
    ('field:pre_submit', FALSE, '보조: 지어냄 ≤ 1 · 정밀도 ≥ 80% · 표본 ≥ 5', '정밀도 40% · 재현율 25% · 지어냄 0', 'D-044 초기값(gemini-3.5-flash-lite · 프롬프트 2026-12-14.1 · 정답 20개)'),
    ('field:result_announce', TRUE, '보조: 지어냄 ≤ 1 · 정밀도 ≥ 80% · 표본 ≥ 5', '정밀도 100% · 재현율 71% · 지어냄 0', 'D-044 초기값(gemini-3.5-flash-lite · 프롬프트 2026-12-14.1 · 정답 20개)'),
    ('field:conflict_hint', FALSE, '보조: 지어냄 ≤ 1 · 정밀도 ≥ 80% · 표본 ≥ 5', '표본 부족(정답 항목 0개)', 'D-044 초기값(gemini-3.5-flash-lite · 프롬프트 2026-12-14.1 · 정답 20개)'),
    ('source:youth', TRUE, NULL, NULL, 'D-041 대비책: 이의 · 문제가 생기면 FALSE → 이 출처의 모든 칸이 원문 그대로'),
    ('source:kstartup', TRUE, NULL, NULL, 'D-041 대비책: 이의 · 문제가 생기면 FALSE → 이 출처의 모든 칸이 원문 그대로'),
    ('source:myhome', TRUE, NULL, NULL, 'D-041 대비책: 이의 · 문제가 생기면 FALSE → 이 출처의 모든 칸이 원문 그대로'),
    ('source:alio', TRUE, NULL, NULL, 'D-041 대비책: 이의 · 문제가 생기면 FALSE → 이 출처의 모든 칸이 원문 그대로'),
    ('source:cleaneye', TRUE, NULL, NULL, 'D-041 대비책: 이의 · 문제가 생기면 FALSE → 이 출처의 모든 칸이 원문 그대로');
