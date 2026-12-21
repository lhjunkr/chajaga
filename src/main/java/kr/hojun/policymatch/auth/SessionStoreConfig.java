package kr.hojun.policymatch.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.BeanClassLoaderAware;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.support.GenericConversionService;
import org.springframework.core.serializer.support.DeserializingConverter;
import org.springframework.core.serializer.support.SerializingConverter;

/**
 * 세션 값을 DB 에 넣고 꺼내는 변환.
 *
 * 스프링 버전을 올리면 옛 버전이 저장한 로그인 정보를 새 버전이 읽지 못할 수 있다. 기본 변환기는 그때 예외를 던져
 * 그 사용자의 모든 요청이 세션이 끝날 때까지 500 이 된다. 읽지 못하면 값이 없는 것으로 보고 로그아웃된 상태로 만든다.
 *
 * 배경: docs/decisions.md D-049
 */
@Configuration
public class SessionStoreConfig implements BeanClassLoaderAware {

    private static final Logger log = LoggerFactory.getLogger(SessionStoreConfig.class);

    private ClassLoader classLoader;

    @Override
    public void setBeanClassLoader(ClassLoader classLoader) {
        this.classLoader = classLoader;
    }

    /** 빈 이름은 Spring Session 이 정한 이름이다. */
    @Bean
    GenericConversionService springSessionConversionService() {
        DeserializingConverter reader = new DeserializingConverter(classLoader);
        GenericConversionService service = new GenericConversionService();
        service.addConverter(Object.class, byte[].class, new SerializingConverter());
        service.addConverter(byte[].class, Object.class, bytes -> {
            try {
                return reader.convert(bytes);
            } catch (RuntimeException e) {
                log.warn("저장된 세션 값을 읽지 못해 버림: {}", e.getClass().getSimpleName());
                return null;
            }
        });
        return service;
    }
}
