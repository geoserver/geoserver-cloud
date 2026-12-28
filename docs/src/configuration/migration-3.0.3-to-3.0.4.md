# Migrating from GeoServer Cloud 3.0.3 to 3.0.4

This guide lists the changes to check when upgrading from GeoServer Cloud 3.0.3
to 3.0.4.

## GeoWebCache settings during a rolling upgrade

The service instances tell each other about the changes to tile layers,
gridsets, blob stores and the GeoWebCache settings through RabbitMQ. GeoServer
Cloud 3.0.4 sends these messages in a new format. While instances of both
versions are running, each version ignores the GeoWebCache messages of the
other.

Do not change these settings until all the instances run 3.0.4. They include
the tile caching settings of layers and layer groups. If a change cannot wait,
restart the `gwc`, `wms`, `webui` and `restconfig` services after the upgrade.

The messages about the catalog, the services and the security settings keep
their format.

## Configuration changes while RabbitMQ is down

GeoServer Cloud stores a configuration change first, and then tells the other
instances. If RabbitMQ is down, the request succeeds because the change is
stored. In 3.0.3, some of these requests failed with HTTP 500 although the
change was stored.

The instance logs the warning `Event not sent to the other instances` and
counts the failure in the `geoserver.bus.send.failures` metric. Its name in
Prometheus is `geoserver_bus_send_failures_total`. Watch this metric if you
relied on the HTTP 500 to notice the problem.

The other instances may keep the old version of the changed object. Once
RabbitMQ is back, make them read it again:

- after a catalog or service change, send a `POST` to `/rest/reset` with the
  `pgconfig` backend, or to `/rest/reload` with a data directory;
- after a change to the security or GeoWebCache settings, restart the services.
