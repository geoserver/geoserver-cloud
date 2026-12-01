/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.gateway.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.springframework.cloud.gateway.server.mvc.filter.FormFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Finds the service named in the body of a POST request to an {@code /ows} endpoint, for the routes to send the request
 * to that service.
 *
 * <p>An OWS request names its service in the {@code service} query parameter, or in the body of a POST request: in a
 * form field, or in the {@code service} attribute of the request element of an XML document. The routes choose the
 * target of an {@code /ows} request by its service, and they see the query string only. Without this filter, a request
 * naming its service in the body matches no service route and falls through to the catch-all route of the web UI.
 *
 * <p>When the query string names no service, this filter stores the service of the body in the
 * {@link #SERVICE_ATTRIBUTE} request attribute, read by the {@code RegExpQuery} route predicate. The request sent to
 * the service is not changed. GeoServer prefers the service of an XML body over the query string. The gateway reads the
 * body only when the query string names no service: a request naming two services goes to the one of the query string.
 *
 * <p>An XML body is not read whole: the filter reads its first {@value #PEEK_SIZE} bytes, and the request it passes on
 * serves those bytes again, followed by the rest of the body.
 *
 * <p>Registered as a bean in {@link org.geoserver.cloud.autoconfigure.gateway.GatewayApplicationAutoconfiguration
 * GatewayApplicationAutoconfiguration}.
 *
 * @see <a href="https://github.com/geoserver/geoserver-cloud/issues/1157">Issue #1157</a>
 * @since 3.0.3
 */
public class OwsBodyServiceFilter extends OncePerRequestFilter implements Ordered {

    /** Name of the request attribute with the service named in the body, absent when the body names none. */
    public static final String SERVICE_ATTRIBUTE = OwsBodyServiceFilter.class.getName() + ".service";

    /** Name of the request parameter with the service of an OWS request. */
    public static final String SERVICE_PARAMETER = "service";

    /**
     * Runs after {@link FormFilter}: by then the servlet container has parsed the form fields, and the body of a form
     * post is the copy built by {@link FormFilter}.
     */
    public static final int ORDER = FormFilter.FORM_FILTER_ORDER + 1;

    /** Bytes read from an XML body to find its request element. */
    static final int PEEK_SIZE = 8192;

    private static final String OWS_ENDPOINT = "/ows";

    private static final Set<String> SOAP_NAMESPACES =
            Set.of("http://www.w3.org/2003/05/soap-envelope", "http://schemas.xmlsoap.org/soap/envelope/");

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!mayNameServiceInBody(request)) {
            chain.doFilter(request, response);
            return;
        }
        if (isForm(request)) {
            Optional<String> service = findFormService(request);
            service.ifPresent(name -> request.setAttribute(SERVICE_ATTRIBUTE, name));
            chain.doFilter(request, response);
            return;
        }
        ServletInputStream body = request.getInputStream();
        byte[] head = body.readNBytes(PEEK_SIZE);
        Optional<String> service = findXmlService(head);
        service.ifPresent(name -> request.setAttribute(SERVICE_ATTRIBUTE, name));
        chain.doFilter(new ReplayedHeadRequest(request, head, body), response);
    }

    private static boolean mayNameServiceInBody(HttpServletRequest request) {
        boolean post = HttpMethod.POST.matches(request.getMethod());
        return post && isOwsEndpoint(request) && !queryNamesService(request);
    }

    private static boolean isOwsEndpoint(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path != null && path.endsWith(OWS_ENDPOINT);
    }

    private static boolean queryNamesService(HttpServletRequest request) {
        String query = request.getQueryString();
        if (query == null) {
            return false;
        }
        for (String parameter : query.split("&")) {
            int valueStart = parameter.indexOf('=');
            String name = valueStart == -1 ? parameter : parameter.substring(0, valueStart);
            if (SERVICE_PARAMETER.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isForm(HttpServletRequest request) {
        String contentType = request.getContentType();
        return contentType != null && contentType.contains(MediaType.APPLICATION_FORM_URLENCODED_VALUE);
    }

    /**
     * The servlet container holds the form fields as request parameters. {@link FormFilter} hides them from the
     * requests it passes on, hence the lookup in the request of the container.
     */
    private static Optional<String> findFormService(HttpServletRequest request) {
        ServletRequest containerRequest = unwrap(request);
        Map<String, String[]> parameters = containerRequest.getParameterMap();
        for (Map.Entry<String, String[]> parameter : parameters.entrySet()) {
            if (SERVICE_PARAMETER.equalsIgnoreCase(parameter.getKey())) {
                return firstWithText(parameter.getValue());
            }
        }
        return Optional.empty();
    }

    private static ServletRequest unwrap(ServletRequest request) {
        ServletRequest unwrapped = request;
        while (unwrapped instanceof ServletRequestWrapper wrapper) {
            unwrapped = wrapper.getRequest();
        }
        return unwrapped;
    }

    private static Optional<String> firstWithText(String[] values) {
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }

    private static Optional<String> findXmlService(byte[] head) {
        if (head.length == 0) {
            return Optional.empty();
        }
        try {
            XMLStreamReader reader = newXmlFactory().createXMLStreamReader(new ByteArrayInputStream(head));
            try {
                return requestElementService(reader);
            } finally {
                reader.close();
            }
        } catch (XMLStreamException _) {
            // Not XML, or the request element does not end within the bytes read: no service to route by
            return Optional.empty();
        }
    }

    /** A parser that does not load DTDs or external entities: the body comes from the client. */
    private static XMLInputFactory newXmlFactory() {
        XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        return factory;
    }

    /** The request element is the root element, or the first element of the body of a SOAP envelope. */
    private static Optional<String> requestElementService(XMLStreamReader reader) throws XMLStreamException {
        if (!moveToNextElement(reader)) {
            return Optional.empty();
        }
        boolean found = !isSoap(reader, "Envelope") || moveToSoapRequest(reader);
        if (!found) {
            return Optional.empty();
        }
        String service = reader.getAttributeValue(null, SERVICE_PARAMETER);
        return StringUtils.hasText(service) ? Optional.of(service) : Optional.empty();
    }

    private static boolean moveToSoapRequest(XMLStreamReader reader) throws XMLStreamException {
        while (moveToNextElement(reader)) {
            if (isSoap(reader, "Body")) {
                return moveToNextElement(reader);
            }
        }
        return false;
    }

    private static boolean moveToNextElement(XMLStreamReader reader) throws XMLStreamException {
        while (reader.hasNext()) {
            if (reader.next() == XMLStreamConstants.START_ELEMENT) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSoap(XMLStreamReader reader, String elementName) {
        return elementName.equals(reader.getLocalName()) && SOAP_NAMESPACES.contains(reader.getNamespaceURI());
    }

    /** A request with the bytes already read from its body in front of the rest of the body. */
    private static class ReplayedHeadRequest extends HttpServletRequestWrapper {

        private final ServletInputStream body;

        ReplayedHeadRequest(HttpServletRequest request, byte[] head, ServletInputStream rest) {
            super(request);
            this.body = new ReplayedHeadInputStream(head, rest);
        }

        @Override
        public ServletInputStream getInputStream() {
            return body;
        }

        @Override
        public BufferedReader getReader() {
            String encoding = getCharacterEncoding();
            Charset charset = encoding == null ? StandardCharsets.ISO_8859_1 : Charset.forName(encoding);
            return new BufferedReader(new InputStreamReader(body, charset));
        }
    }

    private static class ReplayedHeadInputStream extends ServletInputStream {

        private final ByteArrayInputStream head;
        private final ServletInputStream rest;

        ReplayedHeadInputStream(byte[] head, ServletInputStream rest) {
            this.head = new ByteArrayInputStream(head);
            this.rest = rest;
        }

        @Override
        public int read() throws IOException {
            return headPending() ? head.read() : rest.read();
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            return headPending() ? head.read(buffer, offset, length) : rest.read(buffer, offset, length);
        }

        @Override
        public int available() throws IOException {
            return headPending() ? head.available() : rest.available();
        }

        @Override
        public boolean isFinished() {
            return !headPending() && rest.isFinished();
        }

        @Override
        public boolean isReady() {
            return headPending() || rest.isReady();
        }

        @Override
        public void setReadListener(ReadListener listener) {
            rest.setReadListener(listener);
        }

        @Override
        public void close() throws IOException {
            rest.close();
        }

        private boolean headPending() {
            return head.available() > 0;
        }
    }
}
