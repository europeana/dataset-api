package eu.europeana.api.dataset.serving.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import eu.europeana.api.dataset.serving.exception.FileServingException;
import eu.europeana.api.dataset.serving.model.FileInfo;
import eu.europeana.api.dataset.serving.service.impl.FileServiceImpl;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static eu.europeana.api.dataset.serving.utils.DatasetServingVocab.DATE_FORMAT;
import static org.junit.jupiter.api.Assertions.*;

public class FileServiceTest {

    private static FileService fileService;
    private static ObjectMapper mapper;

    @BeforeAll
    static void setup() throws URISyntaxException, IOException {
        Path localRootStorage = Path.of(FileServiceTest.class.getClassLoader().getResource("").toURI());
        assertNotNull(localRootStorage, "local storage path not found");

        fileService = new FileServiceImpl(localRootStorage);

        mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        mapper.registerModule(new JavaTimeModule());
        mapper.setDateFormat(new SimpleDateFormat(DATE_FORMAT));
        mapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
        mapper.registerModule(new Jdk8Module());

        // set fixed time on test folder
        Path folder = Path.of(FileServiceTest.class.getClassLoader().getResource("metadata").toURI());
        FileTime fixedTime = FileTime.from(Instant.parse("2026-01-01T00:00:00Z"));

        try (Stream<Path> paths = Files.walk(folder)) {
            paths.forEach(path -> {
                try {
                    Files.setLastModifiedTime(path, fixedTime);
                } catch (IOException e) {
                    System.err.println("Error setting last modified time: " + e.getMessage());
                }
            });
        }
    }

    @Test
    void getFileTest() throws FileServingException {
        Optional<FileInfo> fileInfo = fileService.getFile("metadata/XML/test_123.zip");
        assertTrue(fileInfo.isPresent());

        FileInfo f = fileInfo.get();
        assertNotNull(f, "file info not found");
        assertEquals("metadata/XML/test_123.zip", f.fileUrl().toString());
        assertEquals(0, f.fileSize());
        assertEquals("application/zip", f.packageFormat());
        assertEquals("application/rdf+xml", f.mediaType());
        assertEquals("f07d6c4b132695469e5457e2c1808430", f.md5());
    }

    @Test
    void getFile_NotFound_Test() {
        FileServingException exception = assertThrows(FileServingException.class, () ->
                fileService.getFile("metadata/TTL/xpto.zip"));
        assertEquals("File not found - xpto.zip", exception.getMessage());
    }

    @Test
    void listFilesTest() throws IOException {
        Collection<FileInfo> fileInfo = fileService.listFiles();
        assertNotNull(fileInfo);

        var expectedResource = getClass().getClassLoader().getResource("listFilesResponse.json");
        String expected = mapper.writeValueAsString(mapper.readTree(expectedResource));
        String actual = mapper.writeValueAsString(fileInfo);

        assertEquals(expected, actual);
    }

    @Test
    void listFileStructureTest() throws IOException {
        Map<String,Object> dirStructure = fileService.listFileStructure();
        assertNotNull(dirStructure);
        var expectedResource = getClass().getClassLoader().getResource("listFilesStructureResponse.json");

        String expected = mapper.writeValueAsString(mapper.readTree(expectedResource));
        String actual = mapper.writeValueAsString(dirStructure);

        assertEquals(expected, actual);
    }
}
