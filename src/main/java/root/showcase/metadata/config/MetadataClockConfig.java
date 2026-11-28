package root.showcase.metadata.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class MetadataClockConfig {

    /**
     * 크롤링 구간 지연 계산에 쓰는 UTC 시계 빈을 생성한다. 테스트에서 고정 시계로 교체할 수 있게 주입받아 사용한다.
     *
     * @return UTC 시스템 시계
     */
    @Bean
    public Clock metadataClock() {
        return Clock.systemUTC();
    }
}
