# Cloud Native GeoServer Gateway Service

The gateway is the single entry point for all HTTP requests to GeoServer Cloud.
It routes requests to the appropriate backend microservice (WFS, WMS, WCS, WPS, REST, GWC, WebUI)
using service discovery and client-side load balancing.

Starting with GeoServer Cloud 3.0.0, the gateway is built on
[Spring Cloud Gateway Server MVC](https://docs.spring.io/spring-cloud-gateway/reference/spring-cloud-gateway-server-webmvc.html)
(servlet-based with virtual threads).
The previous WebFlux-based gateway was available for 3.0.x only and was removed in 3.1.0.

**Docker image**: `geoservercloud/geoserver-cloud-gateway`

**Service name**: `gateway`

## Architecture

The gateway is a Spring Boot application that uses Spring Cloud Gateway Server MVC to define
HTTP routes. Each route maps a set of request predicates (path patterns, query parameters)
to a backend service URI, optionally applying filters to transform the request or response.

Service targets are resolved via:

- **Eureka service discovery** (default): routes use `lb://` URIs (e.g., `lb://wms`) for client-side load-balanced routing across all healthy instances of a service.
- **Static targets** (`standalone` profile): routes use fixed HTTP URLs (e.g., `http://wms:8080`), useful for Docker Compose or Kubernetes deployments without a discovery server.

Routes are defined in `etc/geoserver/gateway.yml`.

## Custom Filters

SCG Server MVC does not support `default-filters`, so each filter must be added explicitly to every
route that needs it. The following custom filters are provided:

### StripBasePath

Strips a configurable base path prefix from request URIs before forwarding to downstream services.
This enables deploying GeoServer Cloud under a sub-path (e.g., `/geoserver/cloud`).

```yaml
filters:
  - StripBasePath=/geoserver/cloud
```

For example, a request to `/geoserver/cloud/wms?SERVICE=WMS` is forwarded as `/wms?SERVICE=WMS`.

### SharedAuth

Shares WebUI authentication with backend services via the HTTP session. This filter has two phases:

- **Pre-processing**: strips incoming `x-gsc-username` and `x-gsc-roles` headers to prevent external impersonation, then injects session-stored credentials for downstream services.
- **Post-processing**: captures `x-gsc-username` and `x-gsc-roles` from the proxied response, updates the gateway session, and removes these headers from the final client response.

```yaml
filters:
  - SharedAuth
```

Can be disabled with `geoserver.security.gateway-shared-auth.enabled=false`.

### SecureHeaders

Adds security-related HTTP response headers (`X-Frame-Options`, `X-Content-Type-Options`,
`Strict-Transport-Security`, `Referrer-Policy`, etc.). This bridges the WebFlux-only
`SecureHeadersGatewayFilterFactory` that is absent in SCG Server MVC.

```yaml
filters:
  - SecureHeaders
```

Headers already set by the backend service are not overwritten.
Configurable via `spring.cloud.gateway.server.webmvc.filter.secure-headers.*` (see [Secure Headers configuration](#secure-headers) below).

### RouteProfile

Conditionally activates a route based on Spring profiles. Returns a configurable HTTP status code
when the profile condition is not met. This is useful because SCG MVC routes are defined as a list
and cannot be selectively overridden per profile.

```yaml
filters:
  - RouteProfile=dev,403
```

Supports negation: `RouteProfile=!production,404` proceeds only when the `production` profile is *not* active.

### OwsNoService

Answers an OWS request with the exception report GeoServer gives for an unknown service, instead of forwarding
it: `No service: ( CSW )` for a request naming the `CSW` service, `No service: ( OWS )` for a request naming none.

The routes send an `/ows` request to the service it names. The gateway cannot tell which OWS services are
deployed to hand the other requests to one of them. A route with this filter answers them:

```yaml
- id: ows_no_service
  uri: no://op
  predicates:
    - Path=${basepath}/ows,${basepath}/{workspace}/ows,${basepath}/{workspace}/{layer}/ows
  filters:
    - SecureHeaders
    - OwsNoService
```

Place the route after the routes of the OWS services, the REST API and GeoWebCache. A path such as
`/rest/workspaces/ows` matches the last pattern too, and the order of the routes keeps it with the REST API.

## Custom Predicates

### RegExpQuery

Matches query parameters by regular expression on both parameter name and value.
Enables case-insensitive OWS service parameter matching, which is necessary because
OGC clients may send `SERVICE=WMS`, `service=wms`, or any mixed case variant.

```yaml
predicates:
  - RegExpQuery=(?i:service),(?i:wms)
```

If the value regex is omitted or blank, only the presence of a matching parameter name is required.

A POST request to an `/ows` endpoint can name its service in the body instead of the query string: in a form
field, or in the `service` attribute of the request element of an XML document. When the query string names
no service, the gateway reads it from the body and `RegExpQuery` matches it as the `service` parameter. The
gateway reads the first 8 KB of an XML body for that, and forwards the request unchanged. When the query
string names a service, the body is not read.

## Backend Response Content-Type

Spring Cloud Gateway Server MVC parses the `Content-Type` of every proxied response to decide whether to
flush after each chunk, as required by streaming media types such as `text/event-stream`. Spring rejects
several of the GML media types used by GeoServer because they are not valid under RFC 9110, while the OGC
specifications require those exact strings:

- `text/xml; subtype=gml/3.1.1` (WFS 1.1.0 GetFeature and DescribeFeatureType, WMS GetFeatureInfo, WPS raw
  GML 3 geometry outputs)
- `text/xml; subtype=gml/2.1.2` (WFS 1.0.0 GetFeature, WPS raw GML 2 geometry outputs)
- `application/vnd.ogc.gml/3.1.1` (WMS and WMTS GetFeatureInfo)
- `text/xml; subtype=wfs-collection/1.0` and `/1.1` (WPS raw feature collection outputs)

`LenientContentTypeProxyExchange` replaces the default proxy exchange: responses with an unparsable
`Content-Type` are copied through without per-chunk flushing and with the header forwarded verbatim; all
other responses take the default Spring Cloud Gateway path. Upstream issue:
[spring-cloud-gateway#3695](https://github.com/spring-cloud/spring-cloud-gateway/issues/3695).

## Service Configuration

### Base Path

Set `geoserver.base-path` (or the environment variable `GEOSERVER_BASE_PATH`) to deploy GeoServer Cloud
under a sub-path. Default: empty (served at root). The `StripBasePath` filter removes this prefix
before forwarding requests to backend services.

The gateway normalizes the value before routes consume it: `/` is equivalent to empty (served at
root), trailing slashes are dropped (`/geoserver/` means `/geoserver`), and a missing leading slash
is added (`geoserver` means `/geoserver`).

```yaml
geoserver:
  base-path: /geoserver/cloud
```

### Trusted Proxies

`geoserver.gateway.trusted-proxies` is a regular expression matching the addresses of the reverse
proxies in front of the gateway, as seen by the gateway. The gateway reads the client address of a
request from its `X-Forwarded-For` header, and the request id of the logs from its `X-Request-ID`
header, only when a trusted proxy sent the request. By default, no proxy is trusted. See
[Client address behind a reverse proxy](../../configuration/index.md#client-address-behind-a-reverse-proxy).

```yaml
geoserver:
  gateway:
    trusted-proxies: 10\.0\.0\.\d+
```

The `spring.cloud.gateway.server.webmvc.trusted-proxies` setting of Spring Cloud Gateway stays at
`.*`: it decides which clients get `X-Forwarded-*` headers sent to the services, not the client
address.

### Service Targets

Service targets are defined at the top of `etc/geoserver/gateway.yml`:

```yaml
targets:
  wfs: lb://wfs       # Eureka-based (default)
  wms: lb://wms
  # ...
```

The `standalone` profile overrides these with static URLs:

```yaml
# spring.config.activate.on-profile: standalone
targets:
  wfs: http://wfs:8080
  wms: http://wms:8080
```

The `local` profile uses localhost URLs for IDE-based development.

### Secure Headers

Configured under `spring.cloud.gateway.server.webmvc.filter.secure-headers`:

| Property | Default | Description |
|----------|---------|-------------|
| `enabled` | `true` | Master switch |
| `disable` | `[]` | List of header names to skip (e.g., `content-security-policy`) |
| `frame-options` | `DENY` | `X-Frame-Options` value |
| `xss-protection-header` | `1 ; mode=block` | `X-Xss-Protection` value |
| `strict-transport-security` | `max-age=631138519` | `Strict-Transport-Security` value |
| `referrer-policy` | `no-referrer` | `Referrer-Policy` value |
| `content-type-options` | `nosniff` | `X-Content-Type-Options` value |

### CORS

Configured under `spring.cloud.gateway.server.webmvc.globalcors.cors-configurations`:

```yaml
spring:
  cloud:
    gateway:
      server:
        webmvc:
          globalcors:
            cors-configurations:
              "[/**]":
                allowedOrigins: "*"
                allowedHeaders: "*"
                allowedMethods: GET, PUT, POST, DELETE, OPTIONS, HEAD
```

### Connection Pool

The gateway keeps a pool of connections to each upstream address, from which it sends the proxied requests.
Spring Cloud Gateway Server MVC has no settings for this pool. The gateway binds the `httpclient.pool`
properties of the WebFlux gateway under `spring.cloud.gateway.server.webmvc.httpclient.pool`:

| Property | Default | Description |
|----------|---------|-------------|
| `max-connections` | `500` | Maximum number of connections to each upstream address. Further requests wait for a connection |
| `acquire-timeout` | `10s` | Maximum time a request waits for a connection, then it fails |
| `max-idle-time` | `30s` | Idle time after which a connection is not reused. Keep it below the keep-alive timeout of the services, 60 seconds by default |
| `eviction-interval` | `15s` | Interval of the background task closing the expired connections. `0` disables it |
| `metrics` | `true` | Publishes the pool metrics, named `reactor.netty.connection.provider.*` |

The services close the connections that stay idle longer than their keep-alive timeout. If `max-idle-time`
were longer, the gateway could send a request on a connection being closed, and the request would fail.

### Timeouts

The proxied requests use the timeouts of the Spring Boot HTTP clients, set in `gateway.yml`:

| Property | Default | Description |
|----------|---------|-------------|
| `spring.http.clients.connect-timeout` | `5s` | Time to open a connection to a service. `GATEWAY_CONNECT_TIMEOUT` overrides it |
| `spring.http.clients.read-timeout` | `300s` | Time between two reads of a response, the first byte included. `GATEWAY_READ_TIMEOUT` overrides it |

The read timeout is long on purpose. The services bound their own work, with control-flow and the WMS rendering
limits, and a long GetFeature download or WPS execution must not fail at the gateway. The timeout protects the
gateway from a service holding a request without ever answering it.

### Profiles

| Profile | Description |
|---------|-------------|
| `discovery-eureka` | Enables Eureka service discovery with 5-second registry refresh |
| `standalone` | Uses static service target URLs instead of discovery |
| `local` | Development mode: port 9090, localhost targets |
| `bootstrap-standalone` | Loads external config from `/etc/geoserver/gateway-webmvc.yml` |

## Developing

**Module path**: `src/apps/infrastructure/gateway-webmvc`

Build and run tests:

```bash
mvn -pl src/apps/infrastructure/gateway-webmvc verify
```

Run locally with IDE: activate the `local` and `discovery-eureka` profiles.
The gateway will start on port 9090 and connect to a local Eureka server.
