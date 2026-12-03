package eu.europeana.api.dataset.serving.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.europeana.api.dataset.serving.auth.DatasetAuthService;
import eu.europeana.api.commons_sb3.error.exceptions.ApplicationAuthenticationException;
import eu.europeana.api.dataset.serving.config.DatasetServingConfig;
import eu.europeana.api.dataset.serving.exception.FileServingException;
import eu.europeana.api.dataset.serving.model.FileInfo;
import eu.europeana.api.dataset.serving.service.FileService;
import eu.europeana.api.dataset.serving.utils.FileUtils;
import eu.europeana.api.dataset.serving.utils.ReprDigestUtil;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import static eu.europeana.api.dataset.serving.utils.DatasetServingVocab.*;

/**
 * Controller class for the endpoints exposed by dataset-serving module
 */
@RestController
public class DatasetServingController {

    private static final Logger LOG = LogManager.getLogger(DatasetServingController.class);

    private final DatasetAuthService   authService;
    private final FileService          fileService;
    private final DatasetServingConfig config;
    private final ObjectMapper         mapper;

    /**
     * Constructs a new {@code DatasetServingController}
     * @param authService  service used to handle authorization
     * @param config provides settings for dataset serving
     */
    @Autowired
    public DatasetServingController(DatasetAuthService authService,
                                    @Qualifier(DATASET_SERVING_FILE_SERVICE_BEAN) FileService fileService,
                                    DatasetServingConfig config,
                                    @Qualifier(DATASET_SERVING_OBJECT_MAPPER_BEAN) ObjectMapper mapper){
        this.authService= authService;
        this.fileService = fileService;
        this.config = config;
        this.mapper = mapper;
    }

    /**
     * Fetches the downloadable file details grouped by their respective dataset ID. Results can be
     * sorted with {@code sortBy} and {@code sortOrder}.
     *
     * @return map containing the datasetID and respective file details list, in the requested order
     */
    @GetMapping(value = "/", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<StreamingResponseBody> getFileList() {

        StreamingResponseBody stream = outputStream -> {
            mapper.writeValue(outputStream, fileService.listFileStructure());
        };

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(stream);
    }


    @GetMapping({"/metadata/TTL/{datasetId}",
            "/metadata/XML/{datasetId}",
            "/newspapers/fulltext/edm/{datasetId}",
            "/newspapers/fulltext/alto/{datasetId}",
            "/newspapers/metadata/{datasetId}"})
    public ResponseEntity<Resource> getFileResource(
        @PathVariable("datasetId") String datasetID, // comes with the file extension, example xpto.zip
        HttpServletRequest request) throws IOException, ApplicationAuthenticationException, FileServingException {
        Authentication auth = authService.authorizeReadAccess(request);

        String filePath = FileUtils.getFilePathFromRequest(request);
        LOG.info("Fetching file - {}", filePath);

        Optional<FileInfo> fileInfo = fileService.getFile(filePath);
        if (fileInfo.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        FileInfo file = fileInfo.get();

        // construct the full path for downloading the file
        Path fullPath = Path.of(config.getDataSetLocalStoragePath()).resolve(file.fileUrl()).normalize();

        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("application/zip"))
            .header(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(datasetID).build().toString())
            .header(HttpHeaders.ACCEPT_RANGES, "bytes")
            .header(REPR_DIGEST, ReprDigestUtil.createReprDigest(fullPath))
            .eTag("\"" + file.md5() + "\"")
            .lastModified(file.lastModified())
            .contentLength(file.fileSize())
            .body(new FileSystemResource(fullPath));
    }
}
