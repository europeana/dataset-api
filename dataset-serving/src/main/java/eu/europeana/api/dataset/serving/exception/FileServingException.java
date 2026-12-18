package eu.europeana.api.dataset.serving.exception;

import org.springframework.http.HttpStatus;

public class FileServingException extends Exception {

    private HttpStatus httpStatus;

    public FileServingException(String message) {
        super(message);
    }

    public FileServingException(String message, Throwable throwable) {
        super(message, throwable);
    }

    public FileServingException(String message, HttpStatus httpStatus) {
        super(message);
        this.httpStatus = httpStatus;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }
}
