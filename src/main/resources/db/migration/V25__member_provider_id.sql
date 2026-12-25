-- 12/25 카카오가 아닌 로그인도 받을 준비 (D-085). 저장된 값은 바뀌지 않는다: 카카오 회원번호는 숫자라 아래 두 가지에 영향이 없다.
--
-- 대소문자를 구분한다(utf8mb4_bin): 기본 정렬 규칙은 'aB' 와 'Ab' 를 같은 값으로 본다. 네이버 회원번호는 대소문자를 구분하는
-- BASE64 라, 그대로 두면 서로 다른 두 사람이 한 회원이 될 수 있다.
-- 길이 255: 구글 회원번호(sub)는 최대 255자다. 세션 표에도 같은 번호가 들어가므로 함께 늘린다.
ALTER TABLE member
    MODIFY provider         VARCHAR(20) NOT NULL COMMENT '로그인 회사: kakao',
    MODIFY provider_user_id VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '그 회사의 회원번호';

ALTER TABLE SPRING_SESSION
    MODIFY PRINCIPAL_NAME VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '로그인 회사의 회원번호. 로그인하는 중이면 NULL';
