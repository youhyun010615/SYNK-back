package com.synk.service;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 초대 코드 반복 대입을 막는 사용자별 시도 제한.
 * 10분 안에 틀린 코드를 10번 넣으면 그 이후 시도를 거절한다.
 * 서버 1대 기준으로 메모리에 기록한다. (재배포하면 초기화되고, 서버를 늘리면 공유 저장소가 필요하다)
 */
@Component
public class JoinAttemptLimiter {

    static final int MAX_FAILURES = 10;
    static final Duration WINDOW = Duration.ofMinutes(10);

    private final Map<Long, Deque<Instant>> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    public JoinAttemptLimiter() {
        this(Clock.systemUTC());
    }

    JoinAttemptLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * 시도 한 번을 먼저 기록한다. 이미 한도에 찼으면 false.
     * 확인과 기록을 한 번에 해서, 요청을 동시에 여러 개 보내도 한도를 넘지 못한다.
     */
    public boolean tryAcquire(Long userId) {
        Instant now = clock.instant();
        boolean[] allowed = {false};
        attempts.compute(userId, (id, times) -> {
            Deque<Instant> recent = times != null ? times : new ArrayDeque<>();
            while (!recent.isEmpty() && !recent.peekFirst().isAfter(now.minus(WINDOW))) {
                recent.pollFirst();
            }
            if (recent.size() < MAX_FAILURES) {
                recent.addLast(now);
                allowed[0] = true;
            }
            return recent;
        });
        return allowed[0];
    }

    /** 존재하는 코드였던 시도는 실패 횟수에서 뺀다. */
    public void release(Long userId) {
        attempts.computeIfPresent(userId, (id, times) -> {
            times.pollLast();
            return times.isEmpty() ? null : times;
        });
    }
}
