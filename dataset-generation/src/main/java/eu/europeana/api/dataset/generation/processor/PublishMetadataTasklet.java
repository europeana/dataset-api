package eu.europeana.api.dataset.generation.processor;

import eu.europeana.api.commons_sb3.definitions.format.RdfFormat;
import eu.europeana.api.dataset.generation.format.DataFormatter;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;

import java.io.IOException;
import java.nio.file.*;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Spring Batch tasklet that publishes generated metadata archive files from a working location
 * to a live location.
 *
 * @author Srishti Singh
 * @since 2026-12-04
 */
public class PublishMetadataTasklet extends TaskletSupport implements Tasklet {

    private final String workingDirectory;
    private final String liveDirectory;
    private final Map<RdfFormat, DataFormatter> formats;

    /**
     * Creates a tasklet for publishing generated metadata archives from a working directory
     * to a live directory using the configured RDF formatters.
     *
     * @param workingDirectory the directory containing generated metadata files prepared for publishing
     * @param liveDirectory the directory where published metadata files are made available
     * @param formats the mapping of RDF formats to data formatters used when producing metadata output
     */
    public PublishMetadataTasklet(String workingDirectory, String liveDirectory, Map<RdfFormat, DataFormatter> formats) {
        this.workingDirectory = workingDirectory;
        this.liveDirectory = liveDirectory;
        this.formats = formats;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws Exception {

        LOG.info("Starting publish metadata tasklet...");
        long start = System.currentTimeMillis();

        formats.keySet().forEach(format -> {
            LOG.info("Publishing metadata for format {}", format);
            Path sourceDirectory = Paths.get(workingDirectory).resolve(TaskletSupport.getFolderName(format));
            Path targetDirectory = Paths.get(liveDirectory).resolve(TaskletSupport.getFolderName(format));
            try {
                moveFile(sourceDirectory, targetDirectory);
            } catch (IOException e) {
                LOG.error("Failed to publish metadata for format {} ", format, e);
            }
        });

        LOG.info("Publsihed metadata in {} ms", System.currentTimeMillis() - start);
        return RepeatStatus.FINISHED;
    }

    /**
     * Creates the target directory if it does not already exist and moves all regular
     * metadata archive files from the source directory to the target directory.
     * Only files ending with ".zip" or ".zip.md5" are selected for moving.
     *
     * @param sourceDirectory the directory containing the files to be moved
     * @param targetDirectory the directory where matching files should be moved
     * @throws IOException if the target directory cannot be created, the source directory
     *                     cannot be listed, or a file cannot be moved
     */
    private void moveFile(Path sourceDirectory, Path targetDirectory) throws IOException {
        if (!Files.isDirectory(sourceDirectory)) {
            LOG.info("No working directory found at {}", sourceDirectory);
            return;
        }

        Files.createDirectories(targetDirectory);

        try (Stream<Path> files = Files.list(sourceDirectory)) {

            for (Path file : files
                    .filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".zip")
                            || path.toString().endsWith(".zip.md5"))
                    .toList()) {

                Path target = targetDirectory.resolve(file.getFileName());

                LOG.info("Moving {} to {}", file, target);

                try {
                    Files.move(
                            file,
                            target,
                            StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE
                    );
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(
                            file,
                            target,
                            StandardCopyOption.REPLACE_EXISTING
                    );
                }
            }
        }
    }
}