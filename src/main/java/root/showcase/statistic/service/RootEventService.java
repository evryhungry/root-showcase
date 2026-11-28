package root.showcase.statistic.service;

import root.showcase.statistic.constants.EventType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RootEventService {
    private final RootEventWriter rootEventWriter;

    /**
     * 사용자 행동 이벤트를 기록한다. 발생 시각은 큐 대기·DB 지연과 무관하도록 호출 시점에 찍고,
     * 실제 저장은 {@link RootEventWriter}가 비동기로 처리해 API 응답을 지연시키거나 실패시키지 않는다.
     *
     * @param userId    이벤트를 발생시킨 사용자 ID
     * @param eventType 이벤트 타입
     */
    public void record(UUID userId, EventType eventType) {
        rootEventWriter.write(userId, eventType, Instant.now());
    }
}
