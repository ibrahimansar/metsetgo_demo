package com.medsetgo.api.error;

/** Exceptions that map to a specific HTTP status in {@code ApiExceptionHandler}. */
public final class ApiErrors {

    private ApiErrors() {
    }

    public static class Unauthorized extends RuntimeException {
        public Unauthorized(String message) { super(message); }
    }

    public static class Forbidden extends RuntimeException {
        public Forbidden(String message) { super(message); }
    }

    public static class BadRequest extends RuntimeException {
        public BadRequest(String message) { super(message); }
    }

    public static class NotFound extends RuntimeException {
        public NotFound(String message) { super(message); }
    }

    /** The remote system failed or answered with something we could not use. */
    public static class Upstream extends RuntimeException {
        public Upstream(String message) { super(message); }
        public Upstream(String message, Throwable cause) { super(message, cause); }
    }
}
