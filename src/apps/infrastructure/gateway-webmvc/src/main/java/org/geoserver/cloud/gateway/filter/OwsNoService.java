/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.gateway.filter;

import jakarta.servlet.http.HttpServletRequest;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import org.springframework.cloud.gateway.server.mvc.handler.GatewayServerResponse;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.function.HandlerFilterFunction;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Answers an OWS request with the exception report of GeoServer for an unknown service, instead of forwarding it.
 *
 * <p>The routes send an {@code /ows} request to the service it names. A request naming no service, or a service of no
 * route, belongs to none of them, and the gateway cannot tell which OWS services are deployed to hand it to one. A
 * route with this filter, placed after the routes of the services, answers such a request as GeoServer does: {@code No
 * service: ( CSW )} for a request naming the CSW service, {@code No service: ( OWS )} for one naming none.
 *
 * <p>Example usage in YAML config:
 *
 * <pre>{@code
 * - id: ows_no_service
 *   uri: no://op
 *   predicates:
 *     - Path=/ows,/{workspace}/ows,/{workspace}/{layer}/ows
 *   filters:
 *     - OwsNoService
 * }</pre>
 *
 * @see <a href="https://github.com/geoserver/geoserver-cloud/issues/1157">Issue #1157</a>
 * @since 3.0.3
 */
class OwsNoService implements HandlerFilterFunction<ServerResponse, ServerResponse> {

    private static final String OWS_NAMESPACE = "http://www.opengis.net/ows";

    private static final String OWS_PREFIX = "ows";

    /** The name GeoServer gives to the service of an {@code /ows} request naming none: the last part of its path. */
    private static final String UNNAMED_SERVICE = "OWS";

    @Override
    public ServerResponse filter(ServerRequest request, HandlerFunction<ServerResponse> next) throws Exception {
        String service = requestedService(request).orElse(UNNAMED_SERVICE);
        byte[] report = exceptionReport(service);
        return answer(report);
    }

    /** The service of the query string or, for a request naming none there, the one found in its body. */
    private static Optional<String> requestedService(ServerRequest request) {
        HttpServletRequest servletRequest = request.servletRequest();
        Optional<String> queryService = queryService(servletRequest);
        if (queryService.isPresent()) {
            return queryService;
        }
        Object bodyService = servletRequest.getAttribute(OwsBodyServiceFilter.SERVICE_ATTRIBUTE);
        return Optional.ofNullable(bodyService).map(Object::toString);
    }

    private static Optional<String> queryService(HttpServletRequest request) {
        Map<String, String[]> parameters = request.getParameterMap();
        for (Map.Entry<String, String[]> parameter : parameters.entrySet()) {
            if (OwsBodyServiceFilter.SERVICE_PARAMETER.equalsIgnoreCase(parameter.getKey())) {
                return firstWithText(parameter.getValue());
            }
        }
        return Optional.empty();
    }

    private static Optional<String> firstWithText(String[] values) {
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return Optional.of(value.strip());
            }
        }
        return Optional.empty();
    }

    /** The OWS 1.0 exception report of the GeoServer dispatcher for a service it does not have. */
    private static byte[] exceptionReport(String service) throws XMLStreamException {
        ByteArrayOutputStream report = new ByteArrayOutputStream();
        String encoding = StandardCharsets.UTF_8.name();
        XMLStreamWriter writer = XMLOutputFactory.newDefaultFactory().createXMLStreamWriter(report, encoding);
        writer.writeStartDocument(encoding, "1.0");
        writer.writeStartElement(OWS_PREFIX, "ExceptionReport", OWS_NAMESPACE);
        writer.writeNamespace(OWS_PREFIX, OWS_NAMESPACE);
        writer.writeAttribute("version", "1.0.0");
        writer.writeStartElement(OWS_PREFIX, "Exception", OWS_NAMESPACE);
        writer.writeAttribute("exceptionCode", "InvalidParameterValue");
        writer.writeAttribute("locator", OwsBodyServiceFilter.SERVICE_PARAMETER);
        writer.writeStartElement(OWS_PREFIX, "ExceptionText", OWS_NAMESPACE);
        writer.writeCharacters("No service: ( %s )".formatted(service));
        writer.writeEndDocument();
        writer.close();
        return report.toByteArray();
    }

    /**
     * A response of the gateway, for the filters in front of this one, like {@code SecureHeaders}, to add headers to
     * it.
     */
    private static ServerResponse answer(byte[] report) {
        ServerResponse.BodyBuilder response = GatewayServerResponse.ok();
        return response.contentType(MediaType.APPLICATION_XML).body(report);
    }
}
