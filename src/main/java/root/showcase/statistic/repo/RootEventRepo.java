package root.showcase.statistic.repo;

import root.showcase.statistic.entity.RootEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RootEventRepo extends JpaRepository<RootEvent, Long> {
}
