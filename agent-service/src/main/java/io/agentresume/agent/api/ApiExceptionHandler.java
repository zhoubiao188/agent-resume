package io.agentresume.agent.api;

import io.agentresume.agent.downstream.DownstreamException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    public record ApiError(String error, String message) {
    }

    @ExceptionHandler(RunNotFoundException.class)
    public ResponseEntity<ApiError> notFound(RunNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiError("run_not_found", e.getMessage()));
    }

    @ExceptionHandler({RunBusyException.class, RunNotResumableException.class})
    public ResponseEntity<ApiError> conflict(RuntimeException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("run_state", e.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> badRequest(MethodArgumentNotValidException e) {
        return ResponseEntity.badRequest()
                .body(new ApiError("bad_request", e.getMessage()));
    }

    @ExceptionHandler(DownstreamException.class)
    public ResponseEntity<ApiError> badGateway(DownstreamException e) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(new ApiError("downstream_unavailable", e.getMessage()));
    }
}
