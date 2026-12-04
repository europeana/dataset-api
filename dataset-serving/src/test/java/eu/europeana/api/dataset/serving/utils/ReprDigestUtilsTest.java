package eu.europeana.api.dataset.serving.utils;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertNotNull;

public class ReprDigestUtilsTest {

    @Test
    void testReprDigestUtils() throws IOException, URISyntaxException {
        var resource = getClass().getClassLoader().getResource("metadata/TTL/test_123.zip");
        assertNotNull(resource, "Test ZIP file not found");
        Path zipPath = Paths.get(resource.toURI());
        String reprDigest = ReprDigestUtil.createReprDigest(zipPath);
        assertNotNull(reprDigest, "ReprDigest is null");
    }
}
