package root.showcase.metadata.service;

import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class PassThroughThumbnailStore implements ThumbnailStoreService {

    /**
     * 업로드 없이 원본 썸네일 URL을 그대로 돌려준다.
     *
     * @param imageUrl 원본 썸네일 URL
     * @param budget   사용하지 않음
     * @return 원본 썸네일 URL
     */
    @Override
    public String saveThumbnailFromUrl(String imageUrl, Duration budget) {
        return imageUrl;
    }
}
