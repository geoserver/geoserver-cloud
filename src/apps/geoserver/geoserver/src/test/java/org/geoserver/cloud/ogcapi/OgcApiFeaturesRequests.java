/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.ogcapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpStatus.OK;
import static org.springframework.http.MediaType.APPLICATION_JSON;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * OGC API Features requests shared by the role combinations that run the extension, each hitting a different Spring MVC
 * owner. The OGC API dispatcher serves both documents through the handler adapter and message converters it builds for
 * itself; answering them proves the extension works without owning the context's Spring MVC infrastructure.
 */
final class OgcApiFeaturesRequests {

    private static final String LANDING_PAGE = "/ogc/features/v1?f=application/json";
    private static final String CONFORMANCE = "/ogc/features/v1/conformance?f=application/json";

    private OgcApiFeaturesRequests() {
        // static assertions only
    }

    static void assertLandingPageAnswersJson(RestTestClient restClient) {
        JsonObject landingPage = getJsonObject(restClient, LANDING_PAGE);
        assertThat(landingPage.has("links")).as("landing page: %s", landingPage).isTrue();
    }

    static void assertConformanceAnswersJson(RestTestClient restClient) {
        JsonObject conformance = getJsonObject(restClient, CONFORMANCE);
        assertThat(conformance.has("conformsTo"))
                .as("conformance: %s", conformance)
                .isTrue();
    }

    private static JsonObject getJsonObject(RestTestClient restClient, String uri) {
        EntityExchangeResult<String> response =
                restClient.get().uri(uri).exchange().returnResult(String.class);
        assertThat(response.getStatus())
                .as("%s -> %s", uri, response.getResponseBody())
                .isEqualTo(OK);

        MediaType contentType = response.getResponseHeaders().getContentType();
        assertThat(contentType).as("%s content type", uri).isNotNull();
        assertThat(contentType.isCompatibleWith(APPLICATION_JSON))
                .as("%s: expected %s got %s", uri, APPLICATION_JSON, contentType)
                .isTrue();

        return JsonParser.parseString(response.getResponseBody()).getAsJsonObject();
    }
}
