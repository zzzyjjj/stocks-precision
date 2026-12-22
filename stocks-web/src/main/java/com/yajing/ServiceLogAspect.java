package com.yajing;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.util.StopWatch;

/**
 * @description: 日志切面
 * @author: 朱雅静
 * @date: 2026/3/27 14:35
 */
@Component
@Slf4j
@Aspect
public class ServiceLogAspect {

    @Around("execution(* com.yajing.service.impl..*..*(..))")
    public Object recordTimeLog(ProceedingJoinPoint joinPoint) throws Throwable {

        // long beginTime = System.currentTimeMillis();

        StopWatch stopWatch = new StopWatch();
        stopWatch.start();

        Object proceed = joinPoint.proceed();
        String pointCut = joinPoint.getTarget().getClass().getName()+"."+joinPoint.getSignature().getName();

        stopWatch.stop();
        // long endTime = System.currentTimeMillis();

        // long takeTime = endTime-beginTime;
        long takeTime = stopWatch.getTotalTimeMillis();

        if (takeTime > 3000) {//3s
            log.error("[{}], [{}], [{}], [{}]", pointCut, takeTime, "SLOW", joinPoint.getArgs());
        } else if (takeTime > 2000) {
            log.warn("[{}], [{}], [{}], [{}]", pointCut, takeTime, "NORMAL", joinPoint.getArgs());
        } else {
            log.info("[{}], [{}], [{}], [{}]", pointCut, takeTime, "OK", joinPoint.getArgs());
        }

        return proceed;
    }
}
