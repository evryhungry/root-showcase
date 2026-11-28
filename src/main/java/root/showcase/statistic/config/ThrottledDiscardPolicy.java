package root.showcase.statistic.config;

import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;

@Slf4j
class ThrottledDiscardPolicy implements RejectedExecutionHandler {

    private final long intervalNanos;
    private final LongSupplier nanoClock;
    private final LongConsumer reporter;

    private final AtomicLong droppedSinceLastReport = new AtomicLong();
    private final AtomicLong totalDropped = new AtomicLong();
    private final AtomicLong lastReportNanos;

    /**
     * 거부된 작업을 버리고, 보고(경고 로그)는 주어진 간격마다 최대 1회로 제한하는 정책을 생성한다.
     *
     * @param interval 보고 최소 간격
     */
    ThrottledDiscardPolicy(Duration interval) {
        this(interval, System::nanoTime, dropped ->
                log.warn("이벤트 저장 큐 포화로 최근 {}건의 이벤트를 버림 (보고 간격 {}s)", dropped, interval.toSeconds()));
    }

    /**
     * 시계와 보고 방식을 주입받아 정책을 생성한다. 테스트에서 시간 흐름과 보고 내용을 제어하기 위해 사용한다.
     *
     * @param interval  보고 최소 간격
     * @param nanoClock 나노초 단위 단조 증가 시계
     * @param reporter  직전 보고 이후 버려진 건수를 받는 보고 함수
     */
    ThrottledDiscardPolicy(Duration interval, LongSupplier nanoClock, LongConsumer reporter) {
        this.intervalNanos = interval.toNanos();
        this.nanoClock = nanoClock;
        this.reporter = reporter;
        this.lastReportNanos = new AtomicLong(nanoClock.getAsLong() - intervalNanos);
    }

    /**
     * 거부된 작업을 실행하지 않고 버린다. 직전 보고로부터 간격이 지났을 때만 누적 건수를 보고한다.
     *
     * @param task     거부된 작업
     * @param executor 작업을 거부한 실행기
     */
    @Override
    public void rejectedExecution(Runnable task, ThreadPoolExecutor executor) {
        totalDropped.incrementAndGet();
        droppedSinceLastReport.incrementAndGet();

        long now = nanoClock.getAsLong();
        long last = lastReportNanos.get();
        if (now - last >= intervalNanos && lastReportNanos.compareAndSet(last, now)) {
            reporter.accept(droppedSinceLastReport.getAndSet(0));
        }
    }

    long totalDropped() {
        return totalDropped.get();
    }
}
