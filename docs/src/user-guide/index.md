# User guide

Task-oriented guides for operating GeoServer Cloud. Each one walks through a
complete, real-world workflow against a running deployment.

Available guides:

- [Additional libraries and fonts](additional-libs-and-fonts.md): mount
  user-provided jar files and fonts into the containers, like JDBC drivers,
  GeoServer extensions, and fonts for map labeling, without rebuilding the
  images.
- [Logging](logging.md): select a logging profile for all the service
  instances from the web UI or the REST API, define your own profiles,
  change the log output, and write JSON logs.
- [OpenID Connect login and Bearer tokens](openid-connect.md): sign users in
  to the web UI with an OpenID Connect provider, and accept the access tokens
  of API clients in the services.
- [ImageMosaics through the REST API](imagemosaic-rest-api.md): publish an
  ImageMosaic of Cloud Optimized GeoTIFFs stored on object storage, using the
  same REST API calls that work against vanilla GeoServer.
- [Cloud Optimized GeoTIFFs through the REST API](cog-rest-api.md): publish
  Cloud Optimized GeoTIFFs from a public HTTPS server or from object storage
  with the "COG" coverage store, one file per store or the files of a
  directory or glob, creating the stores and layers through the REST API.
- [GeoParquet through the REST API](geoparquet-rest-api.md): publish
  GeoParquet files from a local volume or object storage as vector layers,
  creating the datastores and layers through the REST API.
- [GeoParquet and Arrow IPC over WFS](wfs-geoparquet-arrow-ipc.md): download
  any vector layer as a GeoParquet file or an Arrow IPC stream through WFS
  GetFeature, tune the Parquet output, and read the results back with DuckDB
  and Python.
- [Monitoring control-flow](controlflow-monitoring.md): run the dev compose
  stack with Prometheus and Grafana, generate load, and watch request
  throttling live on the control-flow dashboard.
- [Control-flow metrics reference](controlflow-metrics-reference.md): the
  exported metrics, example PromQL queries, and the Grafana recipes the
  shipped dashboard is built from.

For deployment instructions see the [Deployment](../deploy/index.md) section,
and for service configuration the
[externalized configuration guide](../configuration/index.md).
