package dev.techlabs.staffplatform.features.googlereviews;

import com.google.gson.JsonParser;
import dev.techlabs.staffplatform.shared.network.ApiFailure;
import java.net.UnknownHostException;
import java.util.concurrent.CompletionException;
import org.junit.Test;

import static dev.techlabs.staffplatform.features.googlereviews.GoogleReviewsDiagnostics.*;
import static org.junit.Assert.assertEquals;

public class GoogleReviewsDiagnosticsTest {
    @Test public void distinguishesStructuredReadinessAndOlderBackendResponses() {
        assertEquals(READY, status("{\"state\":\"DISCONNECTED\",\"configured\":true}"));
        assertEquals(SETUP_REQUIRED, status("{\"state\":\"DISCONNECTED\",\"configured\":false}"));
        for (GoogleReviewsDiagnostics diagnostic : new GoogleReviewsDiagnostics[]{
                MISSING_OAUTH_SETTINGS, INVALID_OAUTH_SETTINGS, INVALID_REDIRECT_URI,
                CREDENTIAL_STORAGE_UNAVAILABLE, DISABLED}) {
            assertEquals(diagnostic, status("{\"state\":\"DISCONNECTED\",\"configured\":false,"
                    + "\"configurationStatus\":\"" + diagnostic.name() + "\"}"));
        }
        assertEquals(ENDPOINT_UNAVAILABLE, status("{\"application\":\"frontend\"}"));
    }

    @Test public void distinguishesNetworkAuthenticationAuthorizationAndEndpointFailures() {
        assertEquals(SIGN_IN_REQUIRED, fromFailure(new ApiFailure(401, "")));
        assertEquals(ACCESS_DENIED, fromFailure(new ApiFailure(403, "")));
        assertEquals(ENDPOINT_UNAVAILABLE, fromFailure(new ApiFailure(404, "")));
        assertEquals(BACKEND_UNAVAILABLE, fromFailure(new ApiFailure(503, "")));
        assertEquals(NETWORK_UNAVAILABLE, fromFailure(new CompletionException(new UnknownHostException())));
    }

    private static GoogleReviewsDiagnostics status(String json) {
        return fromStatus(JsonParser.parseString(json).getAsJsonObject());
    }
}
