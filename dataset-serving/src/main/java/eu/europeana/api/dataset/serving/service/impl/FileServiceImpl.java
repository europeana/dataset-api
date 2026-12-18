package eu.europeana.api.dataset.serving.service.impl;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;

import eu.europeana.api.dataset.serving.exception.FileServingException;
import eu.europeana.api.dataset.serving.model.FileInfo;
import eu.europeana.api.dataset.serving.service.FileService;
import eu.europeana.api.dataset.serving.utils.FileUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * File system-backed implementation of {@link FileService}.
 *
 * Provides access to file metadata under a configured root directory, including
 * lookup of a single file, recursive listing of available files, and conversion
 * of the flat file list into a nested directory structure.
 *
 * File paths supplied to this service are resolved relative to the configured
 * root path. Returned file metadata uses paths relative to that root.
 *
 * @author Hugo
 * @since 1 December 2026
 */
public class FileServiceImpl implements FileService {

    private static final Logger LOG = LogManager.getLogger(FileService.class);
    private final Path root;

    public FileServiceImpl(Path root) {
        this.root = root;
    }

    @Override
    public Optional<FileInfo> getFile(String filepath) throws FileServingException {
        return Optional.ofNullable(
            FileUtils.getFileInfo(root, getPathFromRoot(filepath)));
    }

    @Override
    public Collection<FileInfo> listFiles() {
        return FileUtils.scanFolder(root);
    }

    @Override
    public Map<String,Object> listFileStructure() {
        return FileUtils.toDirStructure(listFiles());
    }

    private Path getPathFromRoot(String path) {
        return root.resolve(Path.of(path));
    }
}
