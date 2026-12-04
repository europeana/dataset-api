package eu.europeana.api.dataset.serving.exception;

import eu.europeana.api.commons_sb3.error.EuropeanaApiErrorResponse;
import eu.europeana.api.commons_sb3.error.EuropeanaGlobalExceptionHandler;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler extends EuropeanaGlobalExceptionHandler {

    @ExceptionHandler
    public ResponseEntity<EuropeanaApiErrorResponse> handleFileServingException(FileServingException e, HttpServletRequest httpRequest) {
        HttpStatus status = e.getHttpStatus() != null ? e.getHttpStatus() : HttpStatus.INTERNAL_SERVER_ERROR;
        EuropeanaApiErrorResponse response = (new EuropeanaApiErrorResponse.Builder(
                httpRequest, e, this.stackTraceEnabled()))
                .setStatus(status.value())
                .setError(status.getReasonPhrase())
                .setMessage(e.getMessage())
                //.setCode(e.getErrorCode())
         .build();
        return (ResponseEntity.status(status).headers(this.createHttpHeaders(httpRequest))).body(response);
    }
}
