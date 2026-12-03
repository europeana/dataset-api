package eu.europeana.api.dataset.serving.model;

import java.nio.file.Path;
import java.time.Instant;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

public record FileInfo(
        @JsonSerialize(using = ToStringSerializer.class)
        Path fileUrl, 
        long fileSize, 
        String packageFormat,
        String mediaType,
        Instant lastModified,
        String md5) {

}
