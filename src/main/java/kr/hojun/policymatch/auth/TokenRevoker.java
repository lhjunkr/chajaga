package kr.hojun.policymatch.auth;

import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * 토큰 폐기(RFC 7009). 네이버는 토큰을 폐기하면 이용자의 '연결된 서비스' 목록에서도 우리 앱이 사라진다.
 * 토큰과 비밀 키는 주소가 아니라 본문에 싣는다. 주소는 기록에 남기 쉽다.
 *
 * 배경: docs/decisions.md D-086
 */
@Component
public class TokenRevoker {

    private final RestClient restClient;

    public TokenRevoker() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3_000);
        factory.setReadTimeout(5_000);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /** 응답이 2xx 가 아니면 RestClientException. */
    void revoke(String url, Map<String, String> form) {
        MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
        form.forEach(body::add);
        restClient.post().uri(url).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(body).retrieve().toBodilessEntity();
    }
}
