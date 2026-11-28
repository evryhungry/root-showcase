package root.showcase.metadata.service;

import java.time.Duration;

public interface ThumbnailStoreService {

    /**
     * 외부 썸네일을 자체 저장소에 올리고 그 URL을 돌려준다. 남은 시간 예산 안에서만 시도한다.
     *
     * <p>운영에서는 S3에 올린다. 이 저장소는 S3 연동을 빼고 {@link PassThroughThumbnailStore}로 대신한다.
     *
     * @param imageUrl 원본 썸네일 URL
     * @param budget   업로드에 쓸 수 있는 남은 시간
     * @return 저장된 썸네일 URL
     */
    String saveThumbnailFromUrl(String imageUrl, Duration budget);
}
