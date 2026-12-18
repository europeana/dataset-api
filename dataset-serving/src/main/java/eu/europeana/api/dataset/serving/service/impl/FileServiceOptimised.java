package eu.europeana.api.dataset.serving.service.impl;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;

import eu.europeana.api.dataset.serving.exception.FileServingException;
import eu.europeana.api.dataset.serving.model.FileInfo;
import eu.europeana.api.dataset.serving.service.FileService;
import eu.europeana.api.dataset.serving.utils.FileUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * File service implementation that maintains an in-memory cache of file metadata
 * for a configured root directory.
 *
 * @author Hugo
 * @since 1 December 2026
 */
public class FileServiceOptimised implements FileService, AutoCloseable {

    private static final Logger LOG = LogManager.getLogger(FileService.class);

    private final Path         root;
    private final WatchService watchService;

    private final AtomicReference<Map<String, FileInfo>> cachedListing = new AtomicReference<>(Map.of());

    private final ScheduledExecutorService scheduler =
        Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "zip-cache-debounce");
            t.setDaemon(true);
            return t;
        });

    private final ExecutorService watcherExecutor =
        Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "zip-cache-watcher");
            t.setDaemon(true);
            return t;
        });

    private ScheduledFuture<?> pendingRefresh;

    public FileServiceOptimised(Path root) throws IOException {
        this.root = root;
        this.watchService = FileSystems.getDefault().newWatchService();

        // 1. Initial scan & register all existing directories
        registerAllDirectories(root);
        refreshCache();
        
        // 2. Start listening for changes in the background
        watcherExecutor.submit(this::watchLoop);
    }

    @Override
    public Optional<FileInfo> getFile(String filepath) throws FileServingException {
        return Optional.ofNullable(cachedListing.get().get(filepath));
    }

    @Override
    public Collection<FileInfo> listFiles() {
        return cachedListing.get().values();
    }

    @Override
    public Map<String, Object> listFileStructure() {
        return FileUtils.toDirStructure(listFiles());
    }

    @Override
    public void close() throws IOException {
        watcherExecutor.shutdownNow();
        scheduler.shutdownNow();
        watchService.close();
    }

    private void watchLoop() {
        try {
            while ( !Thread.currentThread().isInterrupted() ) {
                WatchKey key = watchService.take(); // Blocks until an OS event fires
                Path dir = (Path)key.watchable();

                for ( WatchEvent<?> event : key.pollEvents() ) {
                    if (event.kind() == StandardWatchEventKinds.OVERFLOW) {
                        scheduleRefresh();
                        continue;
                    }

                    Path path = dir.resolve((Path)event.context());

                    // WatchService is NOT recursive: register newly created subdirectories
                    if (event.kind() == StandardWatchEventKinds.ENTRY_CREATE 
                            && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                        registerAllDirectories(path);
                    }

                    scheduleRefresh();
                }

             // Root directory was deleted/inaccessible
                if (!key.reset()) { break; }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            LOG.error(String.format("Issue with watch loop: %s" 
                    , e.getMessage()));
        }
    }

    // Debounce: waits 500ms after file activity stops before rescanning
    private synchronized void scheduleRefresh() {
        if (pendingRefresh != null && !pendingRefresh.isDone()) {
            pendingRefresh.cancel(false);
        }

        pendingRefresh = scheduler.schedule(this::refreshCache
                                          , 500, TimeUnit.MILLISECONDS);
    }

    private void refreshCache() {
        List<FileInfo> updated = FileUtils.scanFolder(root);
        Map<String, FileInfo> map = updated.stream()
                .collect(Collectors.toMap(
                    info -> info.fileUrl().toString(),
                    Function.identity(),
                    (existing, replacement) -> replacement, // Defensive duplicate merge
                    LinkedHashMap::new                      // Preserves sorted order in .values()
                ));
        cachedListing.set(Map.copyOf(map));  // Atomic swap with immutable map
        LOG.info("Cache is refreshed");
    }

    private void registerAllDirectories(Path start) throws IOException {
        Files.walkFileTree(start, new SimpleFileVisitor<>() {


            @Override
            public FileVisitResult preVisitDirectory(
                    Path dir, BasicFileAttributes attrs) throws IOException {

                //skip hidden directories
                if ( Files.isHidden(dir) ) { return FileVisitResult.SKIP_SUBTREE; }

                dir.register(
                    watchService,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_DELETE,
                    StandardWatchEventKinds.ENTRY_MODIFY
                );
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
