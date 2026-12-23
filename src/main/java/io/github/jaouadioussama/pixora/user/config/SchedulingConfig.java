package io.github.jaouadioussama.pixora.user.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on {@code @Scheduled} jobs. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfig {}
