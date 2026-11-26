/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.autoconfigure.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.util.List;
import org.geoserver.config.ServiceInfo;
import org.geoserver.ogcapi.APIService;
import org.geoserver.ows.HttpErrorCodeException;
import org.geoserver.ows.Request;
import org.geoserver.platform.Service;
import org.geoserver.platform.ServiceException;
import org.geoserver.wfs.WFSInfo;
import org.geoserver.wms.WMSInfo;
import org.geotools.util.Version;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** @since 3.0.3 */
class EnabledServicesDispatcherCallbackTest {

    private final MockEnvironment environment = new MockEnvironment().withProperty("geoserver.services", "webui,wfs");

    private final EnabledServicesDispatcherCallback callback = new EnabledServicesDispatcherCallback(environment);

    private final MockHttpServletRequest clientRequest = new MockHttpServletRequest("GET", "/ows");

    @BeforeEach
    void setClientRequest() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(clientRequest));
    }

    @AfterEach
    void clearClientRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void enabledService() {
        Service wfs = service("wfs");

        Service dispatched = callback.serviceDispatched(dispatching(clientRequest), wfs);

        assertThat(dispatched).isSameAs(wfs);
    }

    @Test
    void disabledService() {
        Request request = dispatching(clientRequest);
        Service wms = service("wms");

        assertThatThrownBy(() -> callback.serviceDispatched(request, wms))
                .isInstanceOf(ServiceException.class)
                .hasMessage("No service: ( WMS )")
                .asInstanceOf(type(ServiceException.class))
                .returns("InvalidParameterValue", ServiceException::getCode)
                .returns("service", ServiceException::getLocator);
    }

    // Servlet filters wrap the request of the client on its way to the dispatcher
    @Test
    void disabledService_wrappedRequest() {
        Request request = dispatching(new HttpServletRequestWrapper(clientRequest));
        Service wms = service("wms");

        assertThatThrownBy(() -> callback.serviceDispatched(request, wms)).isInstanceOf(ServiceException.class);
    }

    // GeoWebCache renders a tile by sending a WMS request of its own to the dispatcher
    @Test
    void internalRequest() {
        Request request = dispatching(new MockHttpServletRequest("GET", "/wms"));
        Service wms = service("wms");

        Service dispatched = callback.serviceDispatched(request, wms);

        assertThat(dispatched).isSameAs(wms);
    }

    // A tile seeding thread serves no client request
    @Test
    void internalRequest_noClientRequest() {
        RequestContextHolder.resetRequestAttributes();
        Request request = dispatching(new MockHttpServletRequest("GET", "/wms"));
        Service wms = service("wms");

        Service dispatched = callback.serviceDispatched(request, wms);

        assertThat(dispatched).isSameAs(wms);
    }

    // Only WMS, WFS, WCS and WPS are enabled by name: GeoWebCache dispatches its services under the id gwc
    @Test
    void otherService() {
        Service gwc = service("gwc");

        Service dispatched = callback.serviceDispatched(dispatching(clientRequest), gwc);

        assertThat(dispatched).isSameAs(gwc);
    }

    // An OGC API service declares the configuration type of the OWS service it runs with
    @Test
    void apiService() {
        Service features = service("Features", new FeaturesApi());

        Service dispatched = callback.serviceDispatched(dispatching(clientRequest), features);

        assertThat(dispatched).isSameAs(features);
    }

    @Test
    void apiService_owsServiceDisabled() {
        Request request = dispatching(clientRequest);
        Service maps = service("Maps", new MapsApi());

        assertThatThrownBy(() -> callback.serviceDispatched(request, maps))
                .isInstanceOf(HttpErrorCodeException.class)
                .hasMessage("No service: ( Maps )")
                .asInstanceOf(type(HttpErrorCodeException.class))
                .returns(404, HttpErrorCodeException::getErrorCode);
    }

    // Some OGC API services have a configuration type of their own, and run with no OWS service
    @Test
    void apiService_ownConfiguration() {
        Service tiles = service("Tiles", new TilesApi());

        Service dispatched = callback.serviceDispatched(dispatching(clientRequest), tiles);

        assertThat(dispatched).isSameAs(tiles);
    }

    private static Service service(String id) {
        return service(id, new Object());
    }

    private static Service service(String id, Object bean) {
        return new Service(id, bean, new Version("1.0.0"), List.of());
    }

    private static Request dispatching(HttpServletRequest httpRequest) {
        Request request = new Request();
        request.setHttpRequest(httpRequest);
        return request;
    }

    @APIService(service = "Features", version = "1.0.1", landingPage = "ogc/features/v1", serviceClass = WFSInfo.class)
    private static class FeaturesApi {}

    @APIService(service = "Maps", version = "1.0.1", landingPage = "ogc/maps/v1", serviceClass = WMSInfo.class)
    private static class MapsApi {}

    @APIService(service = "Tiles", version = "1.0.0", landingPage = "ogc/tiles/v1", serviceClass = TilesInfo.class)
    private static class TilesApi {}

    private interface TilesInfo extends ServiceInfo {}
}
