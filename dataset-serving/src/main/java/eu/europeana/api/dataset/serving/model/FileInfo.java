package eu.europeana.api.dataset.serving.model;

import java.nio.file.Path;
import java.time.Instant;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import eu.europeana.api.dataset.serving.service.ToPathSerializer;

public record FileInfo(
        @JsonSerialize(using = ToPathSerializer.class)
        Path fileUrl, 
        long fileSize, 
        String packageFormat,
        String mediaType,
        Instant lastModified,
        String md5) {

}
