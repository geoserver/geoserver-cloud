/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.autoconfigure.core;

import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.geoserver.cloud.autoconfigure.extensions.GeoServerServiceCondition;
import org.geoserver.config.ServiceInfo;
import org.geoserver.ogcapi.APIDispatcher;
import org.geoserver.ogcapi.APIService;
import org.geoserver.ows.AbstractDispatcherCallback;
import org.geoserver.ows.HttpErrorCodeException;
import org.geoserver.ows.Request;
import org.geoserver.platform.Service;
import org.geoserver.platform.ServiceException;
import org.geoserver.wcs.WCSInfo;
import org.geoserver.wfs.WFSInfo;
import org.geoserver.wms.WMSInfo;
import org.geoserver.wps.WPSInfo;
import org.springframework.core.env.Environment;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Rejects the client requests for the services not enabled in this application.
 *
 * <p>An application can have the beans of a service it does not run. The web UI needs those of WMS, WFS, WCS, WPS and
 * OGC API Features for its pages, WPS needs those of WCS and WFS, and GeoWebCache needs those of WMS to render tiles.
 * Such an application does not have the endpoint of the service, like {@code /wms}. The service is still within reach
 * of two endpoints: {@code /ows}, in an application running another OWS service, and the OGC API paths, mapped for all
 * the OGC API services found. The dispatcher finds the service among those beans and would answer its requests. This
 * callback answers them as an application without the service does: with the exception of the dispatcher for an unknown
 * service for an OWS service, and with status 404 for an OGC API service.
 *
 * <p>An OGC API service runs with an OWS service: OGC API Features with WFS, OGC API Maps with WMS. It is rejected when
 * that OWS service is not enabled.
 *
 * <p>Only the requests of clients are rejected. GeoWebCache renders a tile by sending a WMS request of its own to the
 * dispatcher, in applications that may not have WMS enabled.
 *
 * @see GeoServerServiceCondition#isServiceEnabled(String, Environment)
 * @see <a href="https://github.com/geoserver/geoserver-cloud/issues/1157">Issue #1157</a>
 * @since 3.0.3
 */
public class EnabledServicesDispatcherCallback extends AbstractDispatcherCallback {

    /**
     * The services enabled by name, each with the type of its configuration. An OGC API service declares the
     * configuration type of the OWS service it runs with. The dispatcher has other services, like the GeoWebCache ones,
     * enabled by other means.
     */
    private static final Map<String, Class<? extends ServiceInfo>> OWS_SERVICES =
            Map.of("wms", WMSInfo.class, "wfs", WFSInfo.class, "wcs", WCSInfo.class, "wps", WPSInfo.class);

    private final Set<String> disabledServices;

    private final Set<Class<? extends ServiceInfo>> disabledConfigurations;

    public EnabledServicesDispatcherCallback(Environment environment) {
        this.disabledServices = OWS_SERVICES.keySet().stream()
                .filter(service -> !GeoServerServiceCondition.isServiceEnabled(service, environment))
                .collect(Collectors.toUnmodifiableSet());
        this.disabledConfigurations =
                disabledServices.stream().map(OWS_SERVICES::get).collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public Service serviceDispatched(Request request, Service service) {
        if (!isClientRequest(request)) {
            return service;
        }
        if (isDisabledOwsService(service)) {
            throw noService(service);
        }
        if (runsWithDisabledOwsService(service)) {
            throw notFound(service);
        }
        return service;
    }

    /**
     * Whether the dispatcher is handling the request being served by the servlet container on this thread. The requests
     * created by the application for its own use are not: GeoWebCache dispatches a request of its own while serving a
     * tile request, or from a seeding thread serving no request at all.
     */
    private static boolean isClientRequest(Request request) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            ServletRequest served = unwrap(servletAttributes.getRequest());
            ServletRequest dispatched = unwrap(request.getHttpRequest());
            return served == dispatched;
        }
        return false;
    }

    /** Servlet filters wrap the request on its way to the dispatcher. */
    private static ServletRequest unwrap(ServletRequest request) {
        ServletRequest unwrapped = request;
        while (unwrapped instanceof ServletRequestWrapper wrapper) {
            unwrapped = wrapper.getRequest();
        }
        return unwrapped;
    }

    private boolean isDisabledOwsService(Service service) {
        String id = service.getId().toLowerCase(Locale.ROOT);
        return disabledServices.contains(id);
    }

    /** Whether the service is an OGC API service declaring the configuration type of an OWS service not enabled. */
    private boolean runsWithDisabledOwsService(Service service) {
        Class<?> serviceType = service.getService().getClass();
        APIService apiService = APIDispatcher.getApiServiceAnnotation(serviceType);
        return apiService != null && disabledConfigurations.contains(apiService.serviceClass());
    }

    /** The exception thrown by the dispatcher when it finds no service with the requested name. */
    private static ServiceException noService(Service service) {
        String name = service.getId().toUpperCase(Locale.ROOT);
        String message = "No service: ( %s )".formatted(name);
        return new ServiceException(message, ServiceException.INVALID_PARAMETER_VALUE, "service");
    }

    /** Status 404: the answer to the paths of an OGC API service in an application without the service. */
    private static HttpErrorCodeException notFound(Service service) {
        String message = "No service: ( %s )".formatted(service.getId());
        return new HttpErrorCodeException(HttpServletResponse.SC_NOT_FOUND, message);
    }
}
