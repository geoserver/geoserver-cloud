# COG extension

Integrates the COG plugin of the
[tileverse-geoserver](https://github.com/tileverse-io/tileverse-geoserver) family: the "COG"
coverage store, which reads Cloud Optimized GeoTIFFs through tileverse-storage (local files, HTTP,
S3, Azure Blob Storage, Google Cloud Storage) with block-aligned range reads, and its store-edit
panel in the WebUI. A store reads one file, or the TIFFs of a directory or glob with one coverage
per file.

The store accepts only files laid out for cloud reads: tiled, with the image directories and
tile indexes placed ahead of the tile data. Stripped TIFFs, or tiled TIFFs with overviews
appended after the tile data, are rejected with a diagnostic naming the reason. A store over one
file checks it the first time a reader opens it: on the coverage listing or the publish call over
REST, on save in the web admin interface. A directory or glob store checks a file when its
coverage is first published or read. The store is read-only.

This extension is independent from the upstream `gs-cog` community module, which adds COG range
readers to the "GeoTIFF" store and stays available; both coexist, as the "COG" and "GeoTIFF" store
types.

## Configuration

```yaml
geoserver:
  extension:
    tileverse:
      cog:
        enabled: true
```

`enabled` (default `true`) controls everything contributed by the extension. It also drives the
`"[COG]"` entry of the `geotools.data.filtering.raster-formats` defaults in `etc/geoserver/geoserver.yml`,
which removes the SPI-discovered "COG" grid format from the store chooser and from
`GridFormatFinder` when the extension is off.

The extension registers, in every GeoServer service:

- the plugin's `CoverageReaderInputObjectConverter`, which builds the storage-backed source that a
  coverage reader opens from a store's `url` and `storage.*` connection parameters;
- the plugin's `EncryptedFieldsProvider`, which marks the password-flagged storage parameters of
  "COG" stores for encryption in the catalog;
- the `tileverse-geoserver-cog` module status. It reports enabled while the extension is on and
  stays listed, reporting disabled, when the extension is off.

In the WebUI service it also registers the store-edit panel, with the storage provider selector and
the per-backend connection parameters shared by the tileverse plugin family.

A coverage listing of a directory or glob store examines up to 10,000 entries by default. The
`cog.listing.limit` connection parameter sets the limit of one store. The
`IO_TILEVERSE_COG_LISTING_LIMIT` environment variable, or the `io.tileverse.cog.listing.limit`
system property, sets it for the containers of a deployment.

See the [Cloud Optimized GeoTIFFs through the REST API](../../../../docs/src/user-guide/cog-rest-api.md)
user guide for publishing COGs from object storage.
