package root.showcase.statistic.entity;

import root.showcase.statistic.constants.EventType;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "root_events", indexes = {
        @Index(name = "idx_root_events_type_occurred_at", columnList = "event_type, occurred_at"),
        @Index(name = "idx_root_events_user_id", columnList = "user_id")
})
public class RootEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "user_id")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 32)
    private EventType eventType;

    @Column(name = "occurred_at", nullable = false)
    private Instant timestamp;

    /**
     * 주어진 발생 시각으로 이벤트 엔티티를 생성한다.
     *
     * @param userId     이벤트를 발생시킨 사용자 ID
     * @param eventType  이벤트 타입
     * @param occurredAt 이벤트 발생 시각
     * @return 저장할 이벤트 엔티티
     */
    public static RootEvent create(UUID userId, EventType eventType, Instant occurredAt) {
        return RootEvent.builder()
                .userId(userId)
                .eventType(eventType)
                .timestamp(occurredAt)
                .build();
    }
}
