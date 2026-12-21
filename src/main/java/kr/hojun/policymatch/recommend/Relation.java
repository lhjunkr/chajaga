package kr.hojun.policymatch.recommend;

/** 사람이 확인한 정책 사이의 관계(policy_relation). REQUIRES 는 a 를 받으려면 b 가 먼저라는 뜻. */
record Relation(long a, long b, Type type) {

    enum Type { EXCLUSIVE, DEDUCT, REQUIRES }

    boolean connects(long x, long y) {
        return (a == x && b == y) || (a == y && b == x);
    }
}
