package root.showcase.metadata.event;

import java.time.Duration;
import java.time.Instant;

public record JobTiming(Long queueWaitMs, long processingMs, Long totalMs, int attempts) {

    /**
     * 메타데이터 작업 1건의 구간별 지연 시간을 계산한다.
     * enqueue 시각이 없으면(구버전 작업) 큐 대기·전체 지연은 측정 불가로 null을 둔다.
     *
     * @param enqueuedAtMillis enqueue 시각(epoch ms), 없으면 null
     * @param startedAt        처리 시작 시각
     * @param processing       처리 시작부터 최종 결과까지 걸린 시간(재시도 포함)
     * @param attempts         fetch 시도 횟수
     * @return 구간별 지연 시간
     */
    public static JobTiming of(Long enqueuedAtMillis, Instant startedAt, Duration processing, int attempts) {
        long processingMs = processing.toMillis();
        if (enqueuedAtMillis == null) {
            return new JobTiming(null, processingMs, null, attempts);
        }
        // blue/green 컨테이너 간 시계 차이로 음수가 나올 수 있어 0으로 보정
        long queueWaitMs = Math.max(0L, startedAt.toEpochMilli() - enqueuedAtMillis);
        return new JobTiming(queueWaitMs, processingMs, queueWaitMs + processingMs, attempts);
    }
}
