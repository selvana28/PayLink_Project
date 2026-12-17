package com.paylnk.paylink.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on @Scheduled (retry job and recovery sweeper). Person 4's jobs can share it. */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
