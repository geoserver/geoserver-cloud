/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.gateway.predicate;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.geoserver.cloud.gateway.filter.OwsBodyServiceFilter;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.function.RequestPredicate;
import org.springframework.web.servlet.function.ServerRequest;

/**
 * {@link RequestPredicate} that matches HTTP request query parameters using Java regular expressions for both parameter
 * name and value.
 *
 * <p>Similar to the built-in {@code Query} route predicate, but supports regular expressions on the parameter name in
 * addition to the value. This is useful for case-insensitive matching or matching multiple parameter name variants.
 *
 * <p>If {@code valueRegexp} is blank, only the presence of a matching parameter name is required. Otherwise, at least
 * one value of the matched parameter must also match {@code valueRegexp}.
 *
 * <p>A POST request to an {@code /ows} endpoint can name its service in the body. {@link OwsBodyServiceFilter} finds it
 * when the query string names none, and this predicate matches it as the {@code service} parameter.
 *
 * <p>Instances are created via {@link GeoServerGatewayRequestPredicates#regExpQuery(String, String)} for YAML route
 * configuration:
 *
 * <p>{@snippet lang = "yaml": - id: wms_ows uri: http://wms:8080 predicates: # match service=wms case insensitively -
 * RegExpQuery=(?i:service),(?i:wms) }
 *
 * @see GeoServerGatewayRequestPredicates#regExpQuery(String, String)
 * @since 3.0.0
 */
class RegExpQueryRoutePredicate implements RequestPredicate {

    private final String paramRegexp;
    private final String valueRegexp;

    /**
     * @param paramRegexp regex to match query parameter names (matched against the full name via
     *     {@link String#matches(String)})
     * @param valueRegexp optional regex to match parameter values; if blank, only the parameter name is checked
     */
    public RegExpQueryRoutePredicate(String paramRegexp, String valueRegexp) {
        this.paramRegexp = paramRegexp;
        this.valueRegexp = valueRegexp;
    }

    @Override
    public boolean test(ServerRequest request) {
        boolean matchNameOnly = !StringUtils.hasText(valueRegexp);
        Map<String, String[]> parameterMap = requestParameters(request);
        Set<String> parameterNames = parameterMap.keySet();
        Optional<String> paramName = parameterNames.stream()
                .filter(name -> name.matches(paramRegexp))
                .findFirst();
        boolean paramNameMatches = paramName.isPresent();
        if (matchNameOnly) {
            return paramNameMatches;
        }
        if (!paramNameMatches) {
            return false;
        }
        String[] values = parameterMap.get(paramName.get());
        return values != null && Arrays.stream(values).anyMatch(v -> v != null && v.matches(valueRegexp));
    }

    /** The query parameters, and the service named in the body of an OWS POST request when the query names none. */
    private static Map<String, String[]> requestParameters(ServerRequest request) {
        HttpServletRequest servletRequest = request.servletRequest();
        Map<String, String[]> queryParameters = servletRequest.getParameterMap();
        Object bodyService = servletRequest.getAttribute(OwsBodyServiceFilter.SERVICE_ATTRIBUTE);
        if (bodyService == null) {
            return queryParameters;
        }
        Map<String, String[]> parameters = new LinkedHashMap<>(queryParameters);
        parameters.put(OwsBodyServiceFilter.SERVICE_PARAMETER, new String[] {bodyService.toString()});
        return parameters;
    }
}
