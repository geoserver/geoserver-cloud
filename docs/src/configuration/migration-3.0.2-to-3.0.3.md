# Migrating from GeoServer Cloud 3.0.2 to 3.0.3

This guide lists the changes to check when upgrading from GeoServer Cloud 3.0.2,
3.0.2.1 or 3.0.2.2 to 3.0.3. Most of them concern deployments with their own
configuration files, and the memory given to the containers.

> **Note**: The default configuration in the `/etc/geoserver` directory of the
> Docker images already has these changes. Check them if you use your own
> configuration files.

## Forwarded headers

GeoServer Cloud 3.0.3 runs on Spring Boot 4.2. Spring Boot 4.2 replaces the
`server.forward-headers-strategy` property with
`server.request.header.forwarded.strategy`, and a service fails at startup
when both are set.

Spring Boot 4.2 also reads the `X-Forwarded-Prefix` header only when
`server.request.header.forwarded.use-prefix` is `true`. The services need this
header to return URLs under the public base path, such as `/geoserver/cloud`,
in the capabilities documents and the web UI. Without it, these URLs miss the
base path.

The default `geoserver_spring.yml` sets both. If your configuration sets
`server.forward-headers-strategy`, replace it:

```yaml
server:
  request:
    header:
      forwarded:
        strategy: framework
        use-prefix: true
```

## Endpoints of the services enabled in a container

A container answers the endpoints of the services enabled in it:

- `/wms` when WMS is enabled;
- `/gwc/service` and `/gwc/rest` when GeoWebCache is enabled;
- `/ows` when WMS, WFS, WCS or WPS is enabled.

The other endpoints answer 404. On `/ows`, a request for a service not enabled
in the container gets the GeoServer exception report for an unknown service,
such as `No service: ( WFS )`. An OGC API service follows its OWS service: OGC
API Features answers 404 in a container without WFS.

Behind the gateway, the routes send each request to the service it names, and
nothing changes. Check your own routes if they send requests to the web UI, the
REST or the GeoWebCache containers for a service not enabled in them.

The gateway answers an `/ows` request naming no service, or a service with no
route, with `No service: ( OWS )` instead of sending it to the web UI. A POST
to `/ows` can name its service in a form field or in the XML body. See
[the gateway service](../developer-guide/services/gateway-service.md).

## pgconfig caches

The `pgconfig` backend keeps the catalog and configuration objects, and the
files of the resource store, in memory caches. They are on by default and take
5% and 1% of the heap. See [PgConfig backend: caches](index.md#pgconfig-backend-caches)
for their settings.

The `geoserver.catalog.caching.enabled` property is removed with the catalog
cache it switched on. `geoserver.backend.pgconfig.cache.enabled` controls the
new cache, and a service started with the old property logs a warning naming
the new one. See [Removed property](index.md#removed-property).

## Memory of the containers

The images give the Java heap 70% of the memory of the container, instead of
80%. A GeoServer service uses about 350 MB outside of the heap, and a container
under about 1.75 GB was killed by the kernel when the heap grew. Give the
containers of the GeoServer services 1.5 GB or more. See
[Memory of a service container](index.md#memory-of-a-service-container).

## DuckDB data store

The default configuration disables the DuckDB data store. Upstream GeoServer
split its GeoParquet store into a GeoParquet store and a DuckDB store. A DuckDB
database is a file, or lives in the memory of one process, and its use by
several pods is not verified.

## Default configuration in the GeoServer Cloud repository

The default externalized configuration lives in the `etc/geoserver` directory
of the [geoserver-cloud](https://github.com/geoserver/geoserver-cloud)
repository, instead of the `geoserver-cloud-config` repository. The images
include it in `/etc/geoserver`, as before.

With the `git` profile, the config service reads
`https://github.com/geoserver/geoserver-cloud.git` by default, and the
`etc/geoserver` directory besides the repository root. To read the
configuration of a release, set `SPRING_CLOUD_CONFIG_SERVER_GIT_DEFAULT_LABEL`
to its tag, such as `v3.0.3`. A repository of your own, set with
`CONFIG_GIT_URI`, keeps working with its files at the root.

## New extensions

Two extensions are enabled by default:

- The OpenID Connect extension. Nobody logs in through it until an
  administrator configures a provider. `geoserver.extension.security.oidc.enabled=false`
  turns it off. See [OpenID Connect login and Bearer tokens](../user-guide/openid-connect.md).
- The COG coverage store of the tileverse COG plugin, for Cloud Optimized
  GeoTIFFs on HTTP, S3, Azure Blob Storage, Google Cloud Storage or local
  files. `geoserver.extension.tileverse.cog.enabled=false` turns it off. The
  community COG module stays available next to it. See
  [Cloud Optimized GeoTIFFs through the REST API](../user-guide/cog-rest-api.md).

The web UI has a Store migration page, under Tools, to convert the stores of the
community GeoParquet and COG modules to the tileverse stores in place.

## GeoServer ACL 3.1.0

GeoServer Cloud 3.0.3 includes the GeoServer ACL 3.1.0 client, and the examples
run the ACL service 3.1.0. An older ACL service keeps working. Before upgrading
it, read the
[ACL upgrade notes](https://geoserver.org/geoserver-acl/admin_guide/upgrading/).
Some defaults change:

- The client checks the certificate of an HTTPS ACL service against the trust
  store of the JVM.
- A GeoServer request fails after waiting 10 seconds for its authorization
  decision, set by `geoserver.acl.client.cache.wait-timeout`.
- The authorization cache holds its decisions within a share of the heap, set
  by the `geoserver.acl.client.cache.*` properties.
- Each ACL service instance opens up to 20 database connections, instead of 50.

The rule tables of the web UI search and page the rules on the ACL service.
Against an ACL service older than 3.1.0, they list the rules in memory.
