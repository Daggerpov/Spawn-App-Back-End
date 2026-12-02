package com.danielagapov.spawn.ServiceTests;

import com.danielagapov.spawn.activity.internal.services.ActivityService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.cache.annotation.AnnotationCacheOperationSource;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.cache.interceptor.CacheInterceptor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.*;

/**
 * Runs getFullActivityById through Spring's real caching interceptor, so the
 * @Cacheable key and condition are evaluated like in the app. Public share-code
 * lookups call it with no requesting user.
 */
class FullActivityByIdCacheTests {

    private ActivityService target;
    private ActivityService cached;

    @BeforeEach
    void setUp() {
        target = mock(ActivityService.class);

        ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager("fullActivityById");
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        beanFactory.registerSingleton("cacheManager", cacheManager);

        CacheInterceptor interceptor = new CacheInterceptor();
        interceptor.setCacheOperationSource(new AnnotationCacheOperationSource());
        interceptor.setCacheManager(cacheManager);
        interceptor.setBeanFactory(beanFactory);
        interceptor.afterPropertiesSet();
        interceptor.afterSingletonsInstantiated();

        ProxyFactory factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(interceptor);
        cached = (ActivityService) factory.getProxy();
    }

    @Test
    void lookupWithoutRequestingUserWorksAndIsNotCached() {
        UUID activityId = UUID.randomUUID();

        assertDoesNotThrow(() -> cached.getFullActivityById(activityId, null));
        assertDoesNotThrow(() -> cached.getFullActivityById(activityId, null));

        verify(target, times(2)).getFullActivityById(activityId, null);
    }

    @Test
    void lookupWithRequestingUserIsStillCached() {
        UUID activityId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        cached.getFullActivityById(activityId, userId);
        cached.getFullActivityById(activityId, userId);

        verify(target, times(1)).getFullActivityById(activityId, userId);
    }
}
