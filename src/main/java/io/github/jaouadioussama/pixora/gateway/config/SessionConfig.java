package io.github.jaouadioussama.pixora.gateway.config;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.ReactiveSessionRepository;

@Configuration(proxyBeanMethods = false)
class SessionConfig {

  /** Wraps Spring Session's repository, whichever store Boot configures (see the decorator). */
  @Bean
  @SuppressWarnings({"unchecked", "rawtypes"})
  static BeanPostProcessor tolerantSessionRepository() {
    return new BeanPostProcessor() {
      @Override
      public Object postProcessAfterInitialization(Object bean, String beanName) {
        return bean instanceof ReactiveSessionRepository repository
                && !(bean instanceof TolerantSessionRepository)
            ? new TolerantSessionRepository<>(repository)
            : bean;
      }
    };
  }

  @Bean
  static BeanPostProcessor endedSessionCookieExpiry() {
    return new EndedSessionCookieExpiry();
  }
}
