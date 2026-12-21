-- V18: 신청 사이트 템플릿 — 도메인 자식 표 · 역할(role) · 초기 데이터 16개 (12/14분, 12/21 실행)
-- 결정: docs/decisions.md D-045. 원본: docs/guide-dictionary/apply-sites.tsv → scripts/apply-site-sql.py 로 생성.
--   이 파일을 손으로 고치지 않는다. 템플릿이 바뀌면 TSV 를 고치고 새 V 파일(UPDATE)을 만든다.
--
-- 1. 도메인을 자식 표로 옮긴다: 지역 청년포털은 도메인 10개(203자)라 V17 의 domain_pattern VARCHAR(100)에 안 들어간다.
--    '|' 로 이어 붙인 문자열 대신 1:N 표 — 도메인 하나가 한 사이트에만 속하는지(UNIQUE)를 DB 가 지킨다(9/4 콤마 문자열 실험과 같은 이유).
--    apply_site 는 V17 이후 비어 있고 domain_pattern 을 읽는 코드가 없어 DROP 이 안전하다.
-- 2. role: 화면 버튼 이름을 정한다. APPLY → '신청 사이트 열기' · NOTICE_HUB → '공고 보기' · INFO → '안내 보기'.
-- 3. 사이트 찾기 규칙(12/15 경로 판정에서 구현): 링크 호스트가 domain 과 같거나 '.' + domain 으로 끝나면 맞음,
--    여러 개가 맞으면 가장 긴 domain 이 이긴다(youth.seoul.go.kr > go.kr). 'evilbokjiro.go.kr' 는 bokjiro.go.kr 가 아님.

ALTER TABLE apply_site
    DROP COLUMN domain_pattern,
    ADD COLUMN role ENUM('APPLY','NOTICE_HUB','INFO') NOT NULL
        COMMENT 'APPLY: 그 사이트에서 신청 · NOTICE_HUB: 공고 모음(지원은 공고에 적힌 곳) · INFO: 안내만' AFTER name;

CREATE TABLE apply_site_domain (
    id      BIGINT       NOT NULL AUTO_INCREMENT,
    site_id BIGINT       NOT NULL,
    domain  VARCHAR(100) NOT NULL COMMENT '호스트 끝부분 일치(소문자, www 없이). 여러 사이트에 맞으면 가장 긴 domain 이 이김',
    PRIMARY KEY (id),
    UNIQUE KEY uk_apply_site_domain (domain),
    KEY idx_apply_site_domain_site (site_id),
    CONSTRAINT fk_apply_site_domain_site FOREIGN KEY (site_id) REFERENCES apply_site (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 4. 초기 데이터 (TSV 순서 그대로)
INSERT INTO apply_site (code, name, role, login_hint, search_hint, common_cautions, reviewed_at) VALUES
    ('alio', '잡알리오(공공기관 채용정보)', 'NOTICE_HUB', '잡알리오에서는 로그인 없이 공고를 봐요. 지원은 기관 채용 사이트에서 해요.', '공고 상세의 ''공고 URL''이나 ''전형절차''에 적힌 기관 채용 홈페이지로 가서 지원해요.', '서류 접수 마감 시각까지 확인하세요. 첨부된 채용공고문이 최종 기준이에요.', '2026-12-14'),
    ('cleaneye', '클린아이 잡플러스(지방공공기관 채용)', 'NOTICE_HUB', '클린아이에서는 로그인 없이 공고를 봐요. 지원은 공고에 적힌 방법으로 해요.', '공고 상세 ''원서접수 및 제출''의 접수방법(방문 · 우편 · e-mail 등)과 첨부 공고문을 확인해요.', '제출서류가 ''공고문 참조''면 첨부 공고문을 열어 확인하세요.', '2026-12-14'),
    ('kstartup', 'K-Startup', 'NOTICE_HUB', '온라인 신청은 K-Startup 통합회원 로그인이 필요해요.', '사업공고 > 모집중에서 공고명으로 찾고, 상세의 ''신청방법''을 확인해요(온라인 신청 · 이메일 · 기관 링크).', '신청 정보는 사업운영기관이 관리해요. 접수 마감 시각까지 확인하세요.', '2026-12-14'),
    ('forms', '온라인 신청서(구글 폼 등)', 'APPLY', '로그인 없이 바로 작성하는 경우가 많아요.', '링크를 열면 바로 신청서가 나와요.', '제출 전에 입력 내용을 다시 확인하세요.', '2026-12-14'),
    ('lh', 'LH청약플러스', 'APPLY', 'LH청약플러스는 로그인해야 청약 신청을 할 수 있어요. 공동인증서 · 금융인증서 · 간편인증 중 하나로 로그인하고 주민등록번호를 입력해요.', '위쪽 메뉴 ''청약'' > ''임대주택''(또는 ''분양주택'') > ''공고문''에서 공고명으로 찾아 공고문을 확인하고, 같은 메뉴의 ''청약신청''에서 신청해요.', '신청 기간 · 시간을 공고문에서 확인하세요. 처음이면 같은 메뉴의 ''청약연습하기''로 미리 해 볼 수 있어요.', '2026-12-21'),
    ('myhome', '마이홈', 'INFO', '마이홈은 공고를 모아 보여 줘요. 신청은 공급 기관(LH · SH · GH · 지방공사) 사이트에서 해요.', '공고 상세에서 공급 기관과 신청 방법을 확인해요.', NULL, '2026-12-21'),
    ('bokjiro', '복지로', 'APPLY', '복지로는 로그인해야 신청할 수 있어요. 간편인증(네이버 · 카카오 · 토스 · PASS · 은행 인증서 등) · 공동인증서 · 금융인증서 중 하나로 로그인해요.', '위쪽 검색창에 사업명을 넣고, 결과의 ''복지서비스'' 탭에서 사업을 눌러요. 상세 화면 아래 ''신청하기''를 눌러요.', '간편인증은 이름 · 주민등록번호 · 휴대폰 번호를 입력하고 휴대폰 앱에서 승인해요.', '2026-12-14'),
    ('gov24', '정부24', 'NOTICE_HUB', '정부24는 모바일 신분증 · 간편인증 · 공동인증서 · 금융인증서 · 정부24 아이디 · QR코드로 로그인해요. 회원가입 없이 이름과 주민등록번호로 들어가는 ''비회원 로그인''도 있어요.', '위쪽 검색창에 사업명을 넣어요. 결과의 ''혜택알리미'' · ''민원서비스'' 항목 오른쪽 ''사이트가기''를 누르면 운영 기관 사이트로 넘어가요. 신청은 그 사이트에서 해요.', '정부24에서는 안내만 보고, 신청은 넘어간 사이트에서 해요. 넘어간 사이트에서 따로 로그인 · 회원가입이 필요할 수 있어요.', '2026-12-14'),
    ('work24', '고용24', 'APPLY', '고용24는 로그인해야 신청할 수 있어요. 모바일 신분증 · 간편인증 · 금융인증서 · 아이핀으로 로그인해요. 공동인증서는 미리 등록해야 쓸 수 있고, 아이디 로그인은 신청할 때 본인 인증을 한 번 더 해요.', '위쪽 검색창에 사업명을 넣고 결과의 ''신고·신청'' 메뉴를 눌러요(로그인 후 이용). 예: 취업지원 > 국민취업지원제도 > Ⅰ유형 구직촉진수당 신청', '단계가 있는 사업(신청 → 심사 → 계획 수립 → 참여)은 ''마이 홈 > 참여 프로그램 관리''에서 진행 상황을 봐요.', '2026-12-14'),
    ('youthcenter', '온통청년', 'INFO', '온통청년은 정책 정보를 모아 보여 줘요. 신청은 정책마다 다른 곳에서 해요.', '정책 상세에 적힌 신청 방법과 신청 사이트를 따라요.', NULL, '2026-12-21'),
    ('kosaf', '한국장학재단', 'APPLY', NULL, NULL, NULL, NULL),
    ('kinfa', '서민금융진흥원', 'APPLY', NULL, NULL, NULL, NULL),
    ('nhuf', '주택도시기금', 'INFO', '주택도시기금 사이트는 상품 안내예요. 가입 · 대출 신청은 취급 은행에서 해요.', '상품 안내의 ''취급 은행''을 확인해요.', NULL, NULL),
    ('jobaba', '잡아바 어플라이(경기도일자리재단)', 'APPLY', '잡아바 어플라이는 통합로그인을 해야 신청할 수 있어요. 처음이면 회원가입이 필요해요.', '''지원사업'' 목록에서 지역 · 사업유형을 골라 사업명을 찾고, 접수기간 안에 신청해요.', '사업 목록은 주민등록된 지역 기준으로 나뉘어요.', '2026-12-21'),
    ('youth_portal', '지역 청년포털', 'NOTICE_HUB', '지역 청년포털은 포털마다 따로 회원가입 · 로그인을 해요. 카카오 · 네이버 간편 로그인을 받는 곳도 있어요.', '포털의 ''청년정책'' 메뉴나 검색창에서 사업명을 찾아 정책 상세로 들어가요. 상세에 신청 버튼이 있으면 거기서 신청하고, 없으면 상세에 적힌 신청 방법을 따라요.', '신청 기간과 거주 지역(시 · 군 · 구) 조건을 먼저 확인하세요.', '2026-12-21'),
    ('local_gov', '지자체 · 기관 홈페이지(일반형)', 'INFO', '기관 홈페이지는 안내와 서식 내려받기가 많아요.', '사업명으로 ''고시공고'' · ''공지사항''을 검색해 공고문과 신청서 서식을 확인해요.', '제출 방법(방문 · 이메일 · 우편)은 공고문에 적힌 대로 해요.', '2026-12-21');

INSERT INTO apply_site_domain (site_id, domain)
    SELECT id, 'job.alio.go.kr' FROM apply_site WHERE code = 'alio'
    UNION ALL
    SELECT id, 'job.cleaneye.go.kr' FROM apply_site WHERE code = 'cleaneye'
    UNION ALL
    SELECT id, 'k-startup.go.kr' FROM apply_site WHERE code = 'kstartup'
    UNION ALL
    SELECT id, 'forms.gle' FROM apply_site WHERE code = 'forms'
    UNION ALL
    SELECT id, 'docs.google.com' FROM apply_site WHERE code = 'forms'
    UNION ALL
    SELECT id, 'apply.lh.or.kr' FROM apply_site WHERE code = 'lh'
    UNION ALL
    SELECT id, 'myhome.go.kr' FROM apply_site WHERE code = 'myhome'
    UNION ALL
    SELECT id, 'bokjiro.go.kr' FROM apply_site WHERE code = 'bokjiro'
    UNION ALL
    SELECT id, 'gov.kr' FROM apply_site WHERE code = 'gov24'
    UNION ALL
    SELECT id, 'plus.gov.kr' FROM apply_site WHERE code = 'gov24'
    UNION ALL
    SELECT id, 'work24.go.kr' FROM apply_site WHERE code = 'work24'
    UNION ALL
    SELECT id, 'work.go.kr' FROM apply_site WHERE code = 'work24'
    UNION ALL
    SELECT id, 'youthcenter.go.kr' FROM apply_site WHERE code = 'youthcenter'
    UNION ALL
    SELECT id, 'kosaf.go.kr' FROM apply_site WHERE code = 'kosaf'
    UNION ALL
    SELECT id, 'kinfa.or.kr' FROM apply_site WHERE code = 'kinfa'
    UNION ALL
    SELECT id, 'nhuf.molit.go.kr' FROM apply_site WHERE code = 'nhuf'
    UNION ALL
    SELECT id, 'apply.jobaba.net' FROM apply_site WHERE code = 'jobaba'
    UNION ALL
    SELECT id, 'jobaba.net' FROM apply_site WHERE code = 'jobaba'
    UNION ALL
    SELECT id, 'youth.seoul.go.kr' FROM apply_site WHERE code = 'youth_portal'
    UNION ALL
    SELECT id, 'youth.incheon.go.kr' FROM apply_site WHERE code = 'youth_portal'
    UNION ALL
    SELECT id, 'youth.gwangju.go.kr' FROM apply_site WHERE code = 'youth_portal'
    UNION ALL
    SELECT id, 'youth.chungnam.go.kr' FROM apply_site WHERE code = 'youth_portal'
    UNION ALL
    SELECT id, 'youth.gyeongnam.go.kr' FROM apply_site WHERE code = 'youth_portal'
    UNION ALL
    SELECT id, 'gbyouth.go.kr' FROM apply_site WHERE code = 'youth_portal'
    UNION ALL
    SELECT id, 'young.busan.go.kr' FROM apply_site WHERE code = 'youth_portal'
    UNION ALL
    SELECT id, 'youth.jeonnam-gwangju.go.kr' FROM apply_site WHERE code = 'youth_portal'
    UNION ALL
    SELECT id, 'jejuyouthdream.com' FROM apply_site WHERE code = 'youth_portal'
    UNION ALL
    SELECT id, 'youthforest.iksan.go.kr' FROM apply_site WHERE code = 'youth_portal'
    UNION ALL
    SELECT id, 'go.kr' FROM apply_site WHERE code = 'local_gov';
