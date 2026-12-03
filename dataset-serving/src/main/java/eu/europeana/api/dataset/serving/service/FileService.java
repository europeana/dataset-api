package eu.europeana.api.dataset.serving.service;

import eu.europeana.api.dataset.serving.exception.FileServingException;
import eu.europeana.api.dataset.serving.model.FileInfo;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;

public interface FileService {

    Optional<FileInfo> getFile(String filepath) throws FileServingException;

    Collection<FileInfo> listFiles();

    Map<String,Object> listFileStructure();
}
