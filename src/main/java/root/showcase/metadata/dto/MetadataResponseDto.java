package root.showcase.metadata.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class MetadataResponseDto {
    private String linkedUrl;
    private String title;
    private String thumbnail;
    private String siteName;
}
