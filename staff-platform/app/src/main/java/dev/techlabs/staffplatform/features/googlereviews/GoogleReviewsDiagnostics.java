package dev.techlabs.staffplatform.features.googlereviews;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.stream.MalformedJsonException;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.io.IOException;
import java.util.concurrent.CompletionException;

import static dev.techlabs.staffplatform.features.googlereviews.GoogleReviewsViewModel.*;

enum GoogleReviewsDiagnostics {
    CHECKING, READY, SETUP_REQUIRED, MISSING_OAUTH_SETTINGS, INVALID_OAUTH_SETTINGS, INVALID_REDIRECT_URI,
    CREDENTIAL_STORAGE_UNAVAILABLE, DISABLED, SIGN_IN_REQUIRED, ROUTE_UNAUTHORIZED, ACCESS_DENIED,
    ENDPOINT_UNAVAILABLE, NETWORK_UNAVAILABLE, BACKEND_UNAVAILABLE;

    static GoogleReviewsDiagnostics fromStatus(JsonObject status) {
        if (status == null || !status.has("state") || !status.has("configured")
                || !status.get("state").isJsonPrimitive() || !status.getAsJsonPrimitive("state").isString()
                || !status.get("configured").isJsonPrimitive() || !status.getAsJsonPrimitive("configured").isBoolean())
            return ENDPOINT_UNAVAILABLE;
        if (flag(status, "configured")) return READY;
        var configuration = status.get("configurationStatus");
        if (configuration == null || !configuration.isJsonPrimitive() || !configuration.getAsJsonPrimitive().isString())
            return SETUP_REQUIRED;
        switch (configuration.getAsString()) {
            case "MISSING_OAUTH_SETTINGS": return MISSING_OAUTH_SETTINGS;
            case "INVALID_OAUTH_SETTINGS": return INVALID_OAUTH_SETTINGS;
            case "INVALID_REDIRECT_URI": return INVALID_REDIRECT_URI;
            case "CREDENTIAL_STORAGE_UNAVAILABLE": return CREDENTIAL_STORAGE_UNAVAILABLE;
            case "DISABLED": return DISABLED;
            default: return SETUP_REQUIRED;
        }
    }

    static GoogleReviewsDiagnostics fromFailure(Throwable failure) {
        if (failure instanceof CompletionException && failure.getCause() != null) failure = failure.getCause();
        if (failure instanceof ApiFailure) {
            switch (((ApiFailure) failure).status) {
                case 401: return SIGN_IN_REQUIRED;
                case 403: return ACCESS_DENIED;
                case 404:
                case 405: return ENDPOINT_UNAVAILABLE;
                default: return BACKEND_UNAVAILABLE;
            }
        }
        if (failure == null || failure instanceof MalformedJsonException
                || failure instanceof JsonParseException || failure instanceof IllegalStateException)
            return ENDPOINT_UNAVAILABLE;
        return failure instanceof IOException ? NETWORK_UNAVAILABLE : BACKEND_UNAVAILABLE;
    }

    boolean needsSetup() {
        switch (this) {
            case SETUP_REQUIRED:
            case MISSING_OAUTH_SETTINGS:
            case INVALID_OAUTH_SETTINGS:
            case INVALID_REDIRECT_URI:
            case CREDENTIAL_STORAGE_UNAVAILABLE:
            case DISABLED: return true;
            default: return false;
        }
    }
}
