package com.moviemux.kronusintegrationtool.adapter.repository.rest.mapper;

import com.moviemux.kronusintegrationtool.domain.exception.IntegrationFailure;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.UnknownContentTypeException;

public final class IntegrationFailureMapper {
    private IntegrationFailureMapper() { }

    public static IntegrationFailure map(Exception failure) {
        if (failure instanceof IntegrationFailure typed) return typed;
        if (failure instanceof RestClientResponseException response)
            return new IntegrationFailure(IntegrationFailure.Kind.REMOTE_STATUS, response.getStatusCode().value(), failure, retryAfter(response));
        if (failure instanceof UnknownContentTypeException || failure instanceof IllegalArgumentException
                || failure instanceof NullPointerException || hasConversionFailure(failure))
            return new IntegrationFailure(IntegrationFailure.Kind.INVALID_RESPONSE, null, failure);
        return new IntegrationFailure(IntegrationFailure.Kind.TRANSPORT, null, failure);
    }

    private static java.time.Duration retryAfter(RestClientResponseException response) {
        if (response.getResponseHeaders() == null) return null;
        String value = response.getResponseHeaders().getFirst("Retry-After");
        if (value == null) return null;
        try {
            long seconds = Long.parseLong(value.strip());
            return seconds >= 0 && seconds <= Integer.MAX_VALUE ? java.time.Duration.ofSeconds(seconds) : null;
        } catch (RuntimeException ignored) {
            try {
                var duration = java.time.Duration.between(java.time.Instant.now(),
                    java.time.ZonedDateTime.parse(value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant());
                return duration.isNegative() ? java.time.Duration.ZERO : duration;
            } catch (RuntimeException invalid) { return null; }
        }
    }

    private static boolean hasConversionFailure(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpMessageConversionException) return true;
        }
        return false;
    }
}
