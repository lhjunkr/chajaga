package kr.hojun.policymatch.guide;

/** 가이드 배치가 이미 돌고 있음 → 409. 같은 정책을 두 실행이 동시에 쓰지 않게 한다. */
public class GuideBusyException extends RuntimeException {

    public GuideBusyException(String message) {
        super(message);
    }
}
