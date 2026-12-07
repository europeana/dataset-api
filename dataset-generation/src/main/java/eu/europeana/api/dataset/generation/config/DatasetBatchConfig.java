package eu.europeana.api.dataset.generation.config;

import eu.europeana.api.dataset.generation.listener.ScheduledDatasetItemListener;
import eu.europeana.api.dataset.generation.model.ReaderType;
import eu.europeana.api.dataset.generation.model.ScheduledDataset;
import eu.europeana.api.dataset.generation.processor.*;
import eu.europeana.api.dataset.generation.service.ReaderFactory;
import jakarta.annotation.Resource;

import org.springframework.batch.core.ItemProcessListener;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.EnableBatchProcessing;
import org.springframework.batch.core.configuration.support.DefaultBatchConfiguration;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.skip.SkipPolicy;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.item.ItemWriter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.*;
import org.springframework.core.task.TaskExecutor;

import org.springframework.transaction.PlatformTransactionManager;
import static eu.europeana.api.dataset.generation.utils.AppConfigConstants.*;

/**
 * DatasetBatchConfig is a Spring configuration class responsible for defining and
 * managing the batch job and step beans for dataset generation tasks. This includes
 * configuring tasklets, step executors, transactions, and job repositories to orchestrate
 * the batch processing flow.
 *
 * It integrates the execution of dataset downloading tasks and allows for extensibility
 * for future batch processing requirements.
 *
 * @author Srishti Singh
 * @since 23 Feb 2026
 */
@Configuration(DATASET_GENERATION_JOB_FACTORY)
@EnableBatchProcessing
public class DatasetBatchConfig extends DefaultBatchConfiguration {

    /** SkipPolicy to ignore all failures when executing jobs, as they can be handled later */
    private static final SkipPolicy NOOP_SKIP_POLICY = (Throwable t, long skipCount) -> true;
    private static final String JOB_DOWNLOAD_SCHEDULED_DATASETS = "download-scheduled-dataset-job";

    @Resource
    GeneratorSettings settings;

    @Autowired
    ApplicationContext appContext;

    @Resource
    ScheduledDatasetItemListener itemListener;

    @Resource
    PlatformTransactionManager transactionManager;

    /**
     * Creates and configures a Spring Batch {@link Job} to handle the scheduled download,
     * processing, and management of datasets. This job orchestrates the following steps:
     *
     * - {@code datasetGenerationStep}: Processes scheduled datasets by reading, processing,
     *   and writing data, with fault-tolerant and parallel execution capabilities.
     * - {@code removeDatasets}: Identifies and deletes outdated datasets no longer in use.
     * - {@code updateAndSendReport}: Updates the dataset status and sends a corresponding report.
     *
     * @param jobRepository the {@link JobRepository} instance required to manage and persist
     *                      the state of the batch job execution and metadata.
     * @return a configured {@link Job} that sequentially executes the dataset download,
     *         removal, and reporting steps.
     */
    @Bean
    public Job createScheduledDownloadJob(JobRepository jobRepository) {
        return new JobBuilder(JOB_DOWNLOAD_SCHEDULED_DATASETS, jobRepository)
                .start(datasetGenerationStep(jobRepository))
                .next(removeDatasets(jobRepository))
                .next(publishMetadata(jobRepository))
                .next(generateCheckSums(jobRepository))
                .next(updateAndSendReport(jobRepository))
                .build();
    }

    /**
     * Configures and returns a Spring Batch {@link Step} for generating datasets.
     * This step processes scheduled datasets by reading their information from a data source,
     * applying processing logic, and writing the results. It also includes features such as
     * fault tolerance, skipping policies, and parallel task execution to ensure robustness and efficiency.
     *
     * @param jobRepository the {@link JobRepository} instance used to manage job execution and metadata.
     * @return a configured {@link Step} instance for the dataset generation process,
     *         including reading, processing, writing, and fault tolerance capabilities.
     */
    @Bean
    Step datasetGenerationStep(JobRepository jobRepository) {
        return new StepBuilder("downloadDataset", jobRepository)
                .<ScheduledDataset, ScheduledDataset>chunk(getChunkSize(), transactionManager)
                .reader(getReader())
                .processor(getProcessor())
                .writer(getWriter())
                .listener((ItemProcessListener<? super ScheduledDataset, ? super ScheduledDataset>) itemListener)
                .faultTolerant()
                .skipPolicy(NOOP_SKIP_POLICY)
                .taskExecutor(getCustomTaskExecutor())
                .throttleLimit(settings.getBatchUpdatesThrottleLimit())
                .build();

    }

    /**
     * Configures and returns a Spring Batch {@link Step} for updating the dataset status
     * and sending a corresponding report. This step utilizes a {@link JobCompletionTasklet},
     * which performs the following operations:
     *
     * - Updates the last harvest date to the current date in the database.
     * - Deletes processed datasets to free up resources and maintain state consistency..
     *
     * @param jobRepository the {@link JobRepository} instance used to manage job execution and metadata.
     * @return a configured {@link Step} instance for updating the dataset status
     *         and sending a report.
     */
    @Bean
    public Step updateAndSendReport(JobRepository jobRepository) {
        return new StepBuilder("updateDatasetStatus", jobRepository)
                .tasklet(appContext.getBean(JobCompletionTasklet.class), transactionManager)
                .build();
    }

    /**
     * Configures and returns a Spring Batch {@link Step} for deleting outdated datasets.
     * This step uses a {@link DatasetDeletionTasklet} to identify and remove datasets
     * that are no longer part of the current dataset repository.
     *
     * The configured step will:
     * - Load a snapshot of previously existing dataset identifiers.
     * - Compare the snapshot with the current datasets returned by the search API.
     * - Identify and delete datasets that are no longer present in the current collection.
     * - Save the current dataset state as a new snapshot for future runs.
     *
     * @return a {@link Step} configured for dataset removal using a {@link DatasetDeletionTasklet}.
     */
    @Bean
    public Step removeDatasets(JobRepository jobRepository) {
        return new StepBuilder("removeDatasets", jobRepository)
                .tasklet(appContext.getBean(DatasetDeletionTasklet.class), transactionManager)
                .build();
    }

    /**
     * Retrieves the chunk size to be used for processing. The chunk size determines
     * the number of items to be processed in a single batch operation.
     * If the {@code ReaderType} is {@code LIST}, the chunk size is set to 1
     * as we have implmeneted Custom Atomic reader
     * Also, If processing one dataset takes a variable amount of time
     * (downloads, API calls, file generation, etc.), chunk(1) gives the best load balancing
     *
     * Otherwise,
     * the chunk size is determined by the value of {@code batchChunkSize} from
     * the configuration settings.
     * For JDBC readers a chunk size between 10-50 is recommended along with JdbcPagingItemReader
     *
     * @return an integer representing the chunk size for batch processing.
     */
    private int getChunkSize() {
        if (settings.getReaderType().equals(ReaderType.LIST)) {
            return 1;
        }
        return settings.getBatchChunkSize();
    }

    private ItemReader<ScheduledDataset> getReader() {
       return appContext.getBean(ReaderFactory.class).getReader(settings.getReaderType());
    }

    private ItemProcessor<ScheduledDataset, ScheduledDataset> getProcessor() {
        return appContext.getBean(OaiPmhZipProcessor.class);
    }

    private ItemWriter<ScheduledDataset> getWriter() {
        return (ItemWriter<ScheduledDataset>) appContext.getBean(SCHEDULED_DATASET_WRITER);
    }

    private TaskExecutor getCustomTaskExecutor() {
        return appContext.getBean(DATASET_GENERATION_STEP_EXECUTOR, TaskExecutor.class);
    }

    /**
     * Configures and returns a Spring Batch {@link Step} for generating checksum files
     * for generated dataset archives. This step delegates execution to a
     * {@link CheckSumGenerationTasklet}, which creates MD5 checksum files when checksum
     * generation is enabled.
     *
     * @param jobRepository the {@link JobRepository} instance used to manage step execution
     *                      state and batch metadata.
     * @return a configured {@link Step} instance for checksum generation.
     */
    @Bean
    public Step generateCheckSums(JobRepository jobRepository) {
        return new StepBuilder("generateCheckSums", jobRepository)
                .tasklet(appContext.getBean(CheckSumGenerationTasklet.class), transactionManager)
                .build();
    }

    /**
     * Configures and returns a Spring Batch {@link Step} for publishing dataset metadata.
     * This step delegates execution to a {@link PublishMetadataTasklet}, which performs
     * the metadata publishing operation within the configured transaction manager.
     *
     * @param jobRepository the {@link JobRepository} instance used to manage step execution
     *                      state and batch metadata.
     * @return a configured {@link Step} instance for publishing metadata.
     */
    @Bean
    public Step publishMetadata(JobRepository jobRepository) {
        return new StepBuilder("publishMetadata", jobRepository)
                .tasklet(appContext.getBean(PublishMetadataTasklet.class), transactionManager)
                .build();
    }

}
