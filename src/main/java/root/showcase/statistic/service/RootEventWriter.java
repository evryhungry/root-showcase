package root.showcase.statistic.service;

import root.showcase.statistic.constants.EventType;
import root.showcase.statistic.entity.RootEvent;
import root.showcase.statistic.repo.RootEventRepo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class RootEventWriter {
    private static final String DEDUPE_KEY_PREFIX = "event:dedupe:";
    private static final Map<EventType, Duration> DEDUPE_WINDOWS = Map.of(
            EventType.SEARCH, Duration.ofSeconds(30), // 검색 화면은 입력할 때마다 재호출되므로 검색 세션 단위로 집계
            EventType.APP_ACCESS, Duration.ofSeconds(30) // 구버전 앱이 사용자 조회를 한순간에 수십 번 호출하므로 접속 단위로 집계
    );

    private final RootEventRepo rootEventRepo;
    private final RedisTemplate<String, String> redisTemplate;

    /**
     * 이벤트를 이벤트 전용 풀(eventTaskExecutor)에서 비동기로 저장한다. 중복 제거 대상 타입은 사용자별 간격 내 1회만 저장한다.
     *
     * <p>Redis 확인 중 DB 커넥션을 점유하지 않도록 메서드 전체에 트랜잭션을 걸지 않고,
     * 커넥션은 {@code save} 자체 트랜잭션 동안에만 사용한다.
     *
     * @param userId     이벤트를 발생시킨 사용자 ID
     * @param eventType  이벤트 타입
     * @param occurredAt 요청 시점에 기록한 발생 시각
     */
    @Async("eventTaskExecutor")
    public void write(UUID userId, EventType eventType, Instant occurredAt) {
        if (isDuplicate(userId, eventType)) {
            return;
        }
        rootEventRepo.save(RootEvent.create(userId, eventType, occurredAt));
    }

    /**
     * 같은 사용자의 같은 타입 이벤트가 중복 제거 간격 내에 이미 기록됐는지 Redis로 판단한다.
     * Redis 장애 시에는 이벤트 유실보다 과다 집계가 낫다고 보고 중복이 아닌 것으로 처리한다.
     *
     * @param userId    이벤트를 발생시킨 사용자 ID
     * @param eventType 이벤트 타입
     * @return 간격 내 이미 기록된 이벤트면 true
     */
    private boolean isDuplicate(UUID userId, EventType eventType) {
        Duration window = DEDUPE_WINDOWS.get(eventType);
        if (window == null || userId == null) {
            return false;
        }
        try {
            Boolean firstInWindow = redisTemplate.opsForValue()
                    .setIfAbsent(DEDUPE_KEY_PREFIX + eventType + ":" + userId, "1", window);
            return Boolean.FALSE.equals(firstInWindow);
        } catch (RuntimeException e) {
            log.warn("이벤트 중복 제거 확인 실패, 중복 확인 없이 기록함 (type={}): {}", eventType, e.getMessage());
            return false;
        }
    }
}
