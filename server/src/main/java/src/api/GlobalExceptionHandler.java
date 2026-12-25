package src.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponse;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import src.exceptions.csv.CsvException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.multipart.MultipartException;

import src.exceptions.api.*;
import src.exceptions.tree.TreeOperationException;
import src.exceptions.MigrationException;

import java.io.IOException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleGenericException(Exception ex) {
        if (ex instanceof ErrorResponse error) return error.getBody();
        org.slf4j.LoggerFactory.getLogger(getClass()).error("Ошибка обработки запроса", ex);
        return handleApiException(new ApiException(500, "INTERNAL", "Внутренняя ошибка сервера"));
    }

    @ExceptionHandler(CsvException.class)
    public ProblemDetail csv(CsvException ex) {
        return handleApiException(new ApiException(400, ex.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ProblemDetail tooLarge(MaxUploadSizeExceededException ex) {
        return handleApiException(new ApiException(413, "FILE_SIZE", "Лимит файла — 256 МиБ"));
    }

    @ExceptionHandler(ApiException.class)
    public ProblemDetail handleApiException(ApiException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(
                HttpStatus.valueOf(ex.status),
                ex.getMessage()
        );
        pd.setProperty("code", ex.code);
        return pd;
    }

    @ExceptionHandler(TreeOperationException.class)
    public ProblemDetail handleTreeException(TreeOperationException ex) {
        return handleApiException(new TreeApiException(ex));
    }

    @ExceptionHandler(MigrationException.class)
    public ProblemDetail handleMigrationException(MigrationException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                ex.getMessage()
        );
        pd.setProperty("code", ex.getReason() == MigrationException.Reason.FUTURE_VERSION
                        ? "VERSION_TOO_NEW"
                        : ex.getReason().name()
        );
        return pd;
    }

    @ExceptionHandler({
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class,
            MultipartException.class,
            IllegalArgumentException.class
    })
    public ProblemDetail handleBadRequest(Exception ex) {
        return handleApiException(new ValidationException(ex.getMessage()));
    }

    @ExceptionHandler(IOException.class)
    public ProblemDetail handleIoException(IOException ex) {
        return handleApiException(new FileStorageException(
                ex.getMessage() == null ? "Ошибка файла" : ex.getMessage()
        ));
    }
}