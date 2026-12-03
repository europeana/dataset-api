package eu.europeana.api.dataset.serving.utils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import eu.europeana.api.dataset.serving.exception.FileServingException;
import eu.europeana.api.dataset.serving.model.FileInfo;
import eu.europeana.api.dataset.serving.service.FileService;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.http.HttpStatus;

/**
 * Provides utility methods for scanning file trees, deriving file metadata, resolving
 * checksum files, determining content types, and converting flat file metadata into
 * a nested directory structure.
 *
 * @author Hugo
 * @since 1 December 2026
 */
public class FileUtils {

    private static final Logger LOG = LogManager.getLogger(FileService.class);

    private static final Map<String, String> PATH_TO_TYPE = Map.of(
        "TTL", "text/turtle",
        "XML", "application/rdf+xml",
        "PARQUET", "application/rdf+xml",
        "alto", "application/xml",
        "edm_issue", "application/rdf+xml",
        "edm", "application/rdf+xml",
        "metadata", "application/rdf+xml"
    );

    private static final Map<String, String> EXTENSION_TO_TYPE = Map.of(
        "zip", "application/zip"
    );

    /**
     * Extracts the request URI from the specified servlet request, normalizes it as a file path,
     * converts path separators to forward slashes, and removes any leading slash.
     *
     * @param request the servlet request containing the URI to convert to a relative file path
     * @return the normalized relative file path derived from the request URI
     * @throws IllegalArgumentException if the normalized path attempts to traverse above the root
     */
    public static String getFilePathFromRequest(HttpServletRequest request) {
        String requestPath = request.getRequestURI();

        String path = Path.of(requestPath)
                .normalize()
                .toString()
                .replace('\\', '/');

        //remove the leading slash before validating it.
        path = path.startsWith("/") ? path.substring(1) : path;

        if (path.equals("..") || path.startsWith("../")) {
            throw new IllegalArgumentException("Invalid file path");
        }
        return path;
    }

    /**
     * Creates file metadata for the specified regular file relative to the given root path.
     *
     * @param root the root path used to calculate the relative file path
     * @param file the file path to inspect
     * @param attrs the file attributes used to populate size and last modified time
     * @return a FileInfo instance for the regular file, or {@code null} if the path is not a regular file
     * @throws FileServingException if the MD5 checksum information cannot be accessed
     */
    public static FileInfo getFileInfo(Path root, Path file, BasicFileAttributes attrs) throws FileServingException {
        if ( !Files.isRegularFile(file) ) { return null; }
        Path relative = root.relativize(file);
        return new FileInfo(
            relative,
            //Path.of("/" + relative.toString().replace("\\", "/")),
            attrs.size(),
            getPackageType(relative),
            getMediaType(relative),
            attrs.lastModifiedTime().toInstant().truncatedTo(ChronoUnit.MILLIS),
            getMD5(file).orElse(null));
    }

    /**
     * Creates file metadata for the specified file relative to the given root path.
     *
     * Example:
     * root: /datset/storage
     * file: /dataset/storage/abcd/xpto.json
     * file is a complete path along with the root, We need to make sure we are not exposing the root path anywhere
     * via exceptions or any response
     *
     * @param root the root path used to calculate the relative file path
     * @param file the file path to inspect.
     * @return a {@link FileInfo} instance for the regular file, or {@code null} if the path is not a regular file
     * @throws IOException if the file attributes cannot be read
     */
    public static FileInfo getFileInfo(Path root, Path file) throws FileServingException {
        try {
            return getFileInfo(root, file, Files.readAttributes(file, BasicFileAttributes.class));
        } catch (IOException e) {
            LOG.error("Error reading attributes of file: {}", file.getFileName(), e);
            if (e instanceof NoSuchFileException) {
                throw new FileServingException("File not found - " + file.getFileName(), HttpStatus.NOT_FOUND);
            } else {
                throw new FileServingException("Could not read attributes of file " + file.getFileName());
            }
        }
    }

    /**
     * Reads the MD5 checksum for the specified file from an available checksum sidecar file.
     *
     * The checksum is read from a sibling file located by {@code getChecksumFile(Path)}.
     * If the checksum file contains additional text after the hash, only the text before
     * the first space is returned. If no checksum file is found or the checksum value is
     * empty, an empty {@code Optional} is returned.
     *
     * @param file the file whose MD5 checksum sidecar file is to be read
     * @return an {@code Optional} containing the MD5 checksum, or an empty {@code Optional} if unavailable
     * @throws FileServingException if the checksum file exists but cannot be read
     */
    public static Optional<String> getMD5(Path file) throws FileServingException {
        Optional<Path> checksumFile = getChecksumFile(file);
        if (checksumFile.isEmpty()) { return Optional.empty(); }

        try {
            String checksum = Files.readString(checksumFile.get(), StandardCharsets.UTF_8).trim();
            int i = checksum.indexOf(' ');
            String hash = ((i == -1) ? checksum : checksum.substring(0, i));

            if (!hash.isEmpty()) {
                return Optional.of(hash);
            }
        } catch (IOException e) {
            // Do not expose the root path
            LOG.error("Error reading checksum file: {}", checksumFile.get().getFileName(), e);
            throw new FileServingException("Could not read checksum of " + checksumFile.get().getFileName());
        }
        return Optional.empty();
    }

    /**
     * Locates an MD5 checksum sidecar file for the specified file.
     *
     * Searches for a regular sibling file named with the source file name followed by
     * ".md5" or ".md5sum
     */
    public static Optional<Path> getChecksumFile(Path file) {
        String fileName = file.getFileName().toString();

        return Stream.of(fileName + ".md5", fileName + ".md5sum")
            .map(file::resolveSibling)
            .filter(Files::isRegularFile)
            .findFirst();
    }

    /**
     * Converts a flat collection of file metadata into a nested directory structure.
     *
     * Each {@link FileInfo} is inserted according to its {@link FileInfo#fileUrl()}
     * path. Intermediate path elements are represented as nested maps, and the final
     * path element is mapped to the corresponding {@link FileInfo}.
     *
     * @param list the file metadata entries to organize by their file paths
     * @return a nested map representing the directory hierarchy, with directory names
     *         mapped to child maps and file names mapped to {@link FileInfo} instances
     */
    @SuppressWarnings("unchecked")
    public static Map<String,Object> toDirStructure(Collection<FileInfo> list) {
        Map<String, Object> ret = new LinkedHashMap<>();
        for ( FileInfo info : list ) {

            // Traverse/create all parent directory maps
            Path path = info.fileUrl();
            int lastIndex = path.getNameCount() - 1;
            Map<String, Object> cursor = ret;
            for (int i = 0; i < lastIndex; i++) {
                cursor = (Map<String, Object>)
                    cursor.computeIfAbsent(path.getName(i).toString()
                                         , k -> new LinkedHashMap<>());
            }
            cursor.put(path.getName(lastIndex).toString(), info);
        }
        return ret;
    }

    /**
     * Determines the media type associated with a path by inspecting its directory segments.
     *
     * @param path the path whose parent directory segments are used to resolve the media type
     * @return the media type mapped to the first matching directory segment,
     *         or {@code null} if no matching segment is found
     */
    public static String getMediaType(Path path) {
        int folderCount = path.getNameCount() - 1;
        for (int i = folderCount; i > 0; i--) {
            String segment = path.getName(i).toString();
            String mediaType = PATH_TO_TYPE.get(segment);
            if ( mediaType != null ) {
                return mediaType;
            }
        }
        return null;
    }

    /**
     * Determines the package type associated with the specified path.
     *
     * The package type is resolved first from the file extension using the configured
     * extension-to-type mapping. If no mapped type is found, the path content type is
     * probed. Returns {@code null} if the content type cannot be determined or an I/O
     * error occurs while probing the path.
     *
     * @param path the path whose package type is to be resolved
     * @return the mapped package type, the probed content type, or {@code null} if unavailable
     */
    public static String getPackageType(Path path) {
        try {
            String ext = getExtension(path);
            String packageType = EXTENSION_TO_TYPE.get(ext);
            return ( packageType != null ? packageType : Files.probeContentType(path) );
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Returns the extension of the file name represented by the specified path.
     *
     * The extension is the substring after the last dot in the file name. If the file
     * name has no dot, or the only dot is the first character, an empty string is returned.
     *
     * @param path the path whose file name extension is to be extracted
     * @return the file extension without the dot, or an empty string if no extension is present
     */
    public static String getExtension(Path path) {
        String fileName = path.getFileName().toString();
        int dotIndex = fileName.lastIndexOf('.');
        return ((dotIndex > 0) ? fileName.substring(dotIndex + 1) : "");
    }

    /**
     * Scans the specified root directory tree for ZIP files and returns their file metadata.
     *
     * Hidden directories are skipped during traversal. Only regular files with names ending
     * in ".zip", case-insensitively, are included. If an I/O error occurs while traversing
     * the directory tree, the error is logged and any metadata collected before the error is
     * returned.
     *
     * @param root the root directory path to traverse
     * @return a list of {@link FileInfo} entries for ZIP files found under the root directory
     */
    public static List<FileInfo> scanFolder(Path root) {
        List<FileInfo> ret = new ArrayList<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                
                @Override
                public FileVisitResult preVisitDirectory(
                        Path dir, BasicFileAttributes attrs) throws IOException {

                    //skip hidden directories
                    return ( Files.isHidden(dir) ? FileVisitResult.SKIP_SUBTREE
                                                 : FileVisitResult.CONTINUE );
                }

                @Override
                public FileVisitResult visitFile(
                        Path path, BasicFileAttributes attrs) throws IOException {


                    if ( !attrs.isRegularFile() || !path.getFileName()
                                                        .toString().toLowerCase()
                                                        .endsWith(".zip")) {
                        return FileVisitResult.CONTINUE;
                    }

                    try {
                        ret.add(FileUtils.getFileInfo(root, path, attrs));
                    } catch (FileServingException e) {
                        LOG.error("Error getting file info for file: {}", path);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        }
        catch (IOException e) { 
            LOG.error("Issue traversing directories: {}", e.getMessage());
        }
        return ret;
    }
}
