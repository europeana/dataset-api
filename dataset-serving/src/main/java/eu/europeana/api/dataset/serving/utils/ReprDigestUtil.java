package eu.europeana.api.dataset.serving.utils;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.stream.Stream;

/**
 * Utility for building Repr-Digest header values from checksum sidecar files.
 *
 * The utility searches the source file's parent directory for regular files whose
 * names begin with the source file name followed by a period. The text after that
 * period is treated as the digest algorithm name. The first whitespace-delimited
 * token in each matching file is treated as a hexadecimal digest value, converted
 * to Base64, and formatted as a Repr-Digest field item.
 *
 * Returns combined digest values suitable for use with the Repr-Digest HTTP
 * header, or null when no matching checksum files are found.
 *
 * @author Srishti Singh
 * @since 1 December 2026
 */
public class ReprDigestUtil {

    private static final Logger LOG = LogManager.getLogger(ReprDigestUtil.class);

    public static String createReprDigest(Path sourceFile) {
        String fileName = sourceFile.getFileName().toString();
        Path directory = sourceFile.getParent();

        List<String> digests = new ArrayList<>();

        try (Stream<Path> files = Files.list(directory)) {
            for (Path checksumFile : files
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString()
                            .startsWith(fileName + "."))
                    .toList()) {

                String checksumFileName = checksumFile.getFileName().toString();
                String algorithm = checksumFileName.substring(fileName.length() + 1);

                String checksum = Files.readString(checksumFile).trim().split("\\s+")[0];
                byte[] digestBytes = java.util.HexFormat.of().parseHex(checksum);
                String base64Digest = Base64.getEncoder().encodeToString(digestBytes);

                digests.add(algorithm + "=:" + base64Digest + ":");
            }
        } catch (IOException e) {
            LOG.error("Error creating repr-digest for file: {}", sourceFile, e);
        }
        return digests.isEmpty() ? null : String.join(", ", digests);
    }
}
