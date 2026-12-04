# Cloud Optimized GeoTIFFs through the REST API

This guide shows how to publish [Cloud Optimized GeoTIFFs](https://cogeo.org/) (COGs) as raster layers through the REST API, using the "COG" coverage store contributed by the tileverse COG extension. A store reads one file, or the TIFFs of a directory or glob with one coverage per file. The store reads with block-aligned range requests from the local filesystem, a plain HTTP server, Amazon S3 (and S3-compatible services), Azure Blob Storage, or Google Cloud Storage, and never downloads a whole file.

The store is independent from the "GeoTIFF" store and its COG range readers (the upstream `gs-cog` community module); both stay available, and existing stores of either type are unaffected by the other. Use the "COG" store for files on object storage, where its structural verification and read discipline pay off; use the "GeoTIFF" store for any TIFF on a local volume.

## Prerequisites

- GeoServer Cloud 3.1.0 or newer. The tileverse COG extension is enabled by default (`geoserver.extension.tileverse.cog.enabled: true`).
- One or more Cloud Optimized GeoTIFFs reachable from every GeoServer pod: a public or authenticated HTTP(S) server, a bucket, or a mounted volume. A store over a folder needs a bucket or a volume, because a plain HTTP server cannot list its files.
- Admin credentials for the REST API.

Every command below uses these variables; set them to match your deployment:

```bash
export GEOSERVER_URL="https://geoserver.example.com/geoserver/cloud"
export REST="$GEOSERVER_URL/rest"
export AUTH="admin:geoserver"

export WORKSPACE=rasters
export STORE=land_shallow_topo
export COVERAGE=land_shallow_topo
```

The walkthrough publishes a public sample, the north-western quadrant of NASA's Blue Marble land and shallow-water imagery, served over HTTPS from a public S3 bucket.

## Publish a COG from a public HTTPS server

### 1. Create the workspace

```bash
curl -sS -u "$AUTH" -X POST -H "Content-type: text/xml" \
    -d "<workspace><name>$WORKSPACE</name></workspace>" "$REST/workspaces"
```

Expect `201 Created`.

### 2. Create the coverage store

```bash
curl -sS -u "$AUTH" -X POST -H "Content-type: text/xml" -d @- \
    "$REST/workspaces/$WORKSPACE/coveragestores" <<EOF
<coverageStore>
  <name>$STORE</name>
  <type>COG</type>
  <enabled>true</enabled>
  <url>https://test-data-cog-public.s3.amazonaws.com/public/land_shallow_topo_21600_NW_cog.tif</url>
  <connectionParameters>
    <entry key="storage.provider">http</entry>
  </connectionParameters>
</coverageStore>
EOF
```

Expect `201 Created`. The `url` names the file; the `storage.*` connection parameters configure the backend that reads it. `storage.provider=http` reads the object with plain HTTP range requests, the right choice for a public file served over HTTPS, regardless of the host serving it.

The REST API saves the store without opening the file. The layout verification runs the first time a reader opens it, on the next step: listing the coverages, or publishing one, fails with a diagnostic when the file is not a proper COG (see [What the store accepts](#what-the-store-accepts)). The web admin interface runs the same verification when the store is saved.

### 3. Discover the coverage

```bash
curl -sS -u "$AUTH" \
    "$REST/workspaces/$WORKSPACE/coveragestores/$STORE/coverages.json?list=all"
```

A store over one file exposes one coverage, named after the file without its extension:

```json
{"list":{"string":["land_shallow_topo_21600_NW_cog"]}}
```

### 4. Publish the layer

```bash
curl -sS -u "$AUTH" -X POST -H "Content-type: text/xml" \
    -d "<coverage><name>$COVERAGE</name><nativeName>land_shallow_topo_21600_NW_cog</nativeName><enabled>true</enabled></coverage>" \
    "$REST/workspaces/$WORKSPACE/coveragestores/$STORE/coverages"
```

Expect `201 Created`. The grid geometry, CRS, bounds, and band structure come from the file's headers; no manual bounding box computation is needed.

### 5. Verify

Render a map over WMS and describe the coverage over WCS. On a scaled deployment these are served by `wms` and `wcs` pods, different containers than the one that handled the REST calls; a successful response is the cross-pod check:

```bash
curl -sS -o map.png \
    "$GEOSERVER_URL/$WORKSPACE/wms?service=WMS&version=1.1.1&request=GetMap&layers=$WORKSPACE:$COVERAGE&bbox=-180,0,0,90&width=512&height=256&srs=EPSG:4326&format=image/png"

curl -sS "$GEOSERVER_URL/$WORKSPACE/wcs?service=WCS&version=2.0.1&request=DescribeCoverage&coverageId=${WORKSPACE}__${COVERAGE}"
```

## The same store over S3

Only the store creation changes: the `url` points at the bucket and the `storage.*` parameters configure the backend. Steps 3 to 5 are identical.

```bash
curl -sS -u "$AUTH" -X POST -H "Content-type: text/xml" -d @- \
    "$REST/workspaces/$WORKSPACE/coveragestores" <<EOF
<coverageStore>
  <name>${STORE}-s3</name>
  <type>COG</type>
  <enabled>true</enabled>
  <url>s3://my-bucket/rasters/land_shallow_topo_21600_NW_cog.tif</url>
  <connectionParameters>
    <entry key="storage.provider">s3</entry>
    <entry key="storage.s3.region">us-east-1</entry>
  </connectionParameters>
</coverageStore>
EOF
```

Without credential parameters, the pods authenticate through the AWS default credential chain: environment variables, web identity token (IRSA on EKS), the shared credentials file, or the instance profile. The store configuration holds no secrets. For a public bucket use `storage.s3.anonymous=true` instead; static keys through `storage.s3.aws-access-key-id` and `storage.s3.aws-secret-access-key` also work, at the cost of credentials inside the catalog.

Set `storage.s3.region` to the region of the bucket. The store does not read `AWS_REGION` from the environment, and uses `us-east-1` when neither the store nor its URL names a region.

!!! note "S3-compatible services"
    For MinIO, Cloudflare R2, DigitalOcean Spaces, or any other S3-compatible service, add `storage.s3.endpoint` with the service root (for example `http://minio:9000`). Setting an endpoint turns on path-style addressing automatically; `storage.s3.force-path-style` overrides that if needed.

Azure Blob Storage, Google Cloud Storage, local volumes, and authenticated HTTP servers follow the same pattern: point `url` at the backend's URI form and add that backend's `storage.*` parameters from the [storage configuration reference](geoparquet-rest-api.md#storage-configuration-properties), shared with the GeoParquet store of the same plugin family.

## Many COGs in one store

A store URL can also name a directory or a glob. The store then exposes one coverage per TIFF:

| URL | Coverages |
|-----|-----------|
| `s3://my-bucket/rasters/scene.tif` | one Cloud Optimized GeoTIFF, opened by key with no listing |
| `s3://my-bucket/rasters/` | one per TIFF directly under the prefix |
| `s3://my-bucket/rasters/**/*.tif` | one per TIFF matching the glob, at any depth |

The rules apply in this order, and the first match decides:

- A URL with `*` is a glob. `*` matches within a path segment and `**` across segments. Matching is case-sensitive: `*.tif` leaves `SCENE.TIF` out. The glob must match the files, not their folders: write `2024-*/*.tif`, not `2024-*/`.
- A URL ending in `/` is a directory, and the store lists its immediate children.
- A bucket root, `s3://my-bucket` or `s3://my-bucket/`, lists the objects directly under the bucket.
- A URL ending in `.tif` or `.tiff`, in upper or lower case, names one file. Any other `http(s)://` URL also names one file: presigned URLs keep working.
- A URL matching none of these rules, such as `s3://my-bucket/my-cog`, names a file when an object exists at that key, and a directory otherwise. The store asks the backend once, when it opens. End a directory URL with `/` to skip that request.

Listing a directory or a glob needs the list permission of the backend: `s3:ListBucket` on the prefix for S3, and the equivalent on Google Cloud Storage and Azure. A plain HTTP server cannot list. The `s3://`, `az://`, and `gs://` forms list with no `storage.provider`. For a bucket addressed by an `https://` URL, set `storage.provider` to the backend of the bucket: the store rejects a directory or glob URL read with the HTTP backend.

### Coverage names

A coverage is named after the path of its file below the folder of the store URL, without the extension and with `/` replaced by `.`. Under `s3://my-bucket/rasters/**/*.tif`, the file `rasters/2024/scene.tif` is the coverage `2024.scene`. The store skips files with a name starting with a dot, such as the macOS companion file `._scene.tif`. Two files mapping to one name, such as `a/b.tif` and `a.b.tif`, fail a coverage listing reaching both, with a message naming them: rename one, or narrow the store URL.

### Publish from a directory or glob

```bash
curl -sS -u "$AUTH" -X POST -H "Content-type: text/xml" -d @- \
    "$REST/workspaces/$WORKSPACE/coveragestores" <<EOF
<coverageStore>
  <name>scenes</name>
  <type>COG</type>
  <enabled>true</enabled>
  <url>s3://my-bucket/rasters/**/*.tif</url>
  <connectionParameters>
    <entry key="storage.provider">s3</entry>
    <entry key="storage.s3.region">us-west-2</entry>
  </connectionParameters>
</coverageStore>
EOF

curl -sS -u "$AUTH" \
    "$REST/workspaces/$WORKSPACE/coveragestores/scenes/coverages.json?list=all"

curl -sS -u "$AUTH" -X POST -H "Content-type: text/xml" \
    -d "<coverage><name>scene_2024</name><nativeCoverageName>2024.scene</nativeCoverageName><enabled>true</enabled></coverage>" \
    "$REST/workspaces/$WORKSPACE/coveragestores/scenes/coverages"
```

The coverage listing names one coverage per TIFF. Always pass `nativeCoverageName` when publishing from a directory or glob store. A layer published without it reads the store as a single coverage, and fails once the store holds a second TIFF.

The store lists its files when it first opens: on the first coverage listing or publish over REST, or on save in the web admin interface. A prefix or glob without a TIFF fails with a message. For a folder with subfolders, the message names some of them and suggests a glob. The store verifies a file when its coverage is first published or read, with the rules of [What the store accepts](#what-the-store-accepts).

A product stored as one TIFF per band, such as a Sentinel-2 scene, takes one directory store over its folder, with one coverage per band. A coverage view composes bands of several coverages, such as `B04`, `B03`, and `B02`, into one layer. In the web admin interface, open Layers > Add a new layer, select the store, and follow "Configure new CoverageView".

### Listing limit

A coverage listing of a directory or glob store examines up to 10,000 entries by default, files and folders alike, matched by the glob or not. The store lists at most once every five seconds, and new TIFFs appear on the next listing. Past the limit, the coverage listing fails. The store keeps serving the published coverages, and publishes new ones by native name. Narrow the store URL or raise the limit to list its coverages.

The limit comes from the first of these settings present:

| Setting | Where |
|---------|-------|
| `cog.listing.limit` | a connection parameter of the store |
| `io.tileverse.cog.listing.limit` | a Java system property of the GeoServer containers |
| `IO_TILEVERSE_COG_LISTING_LIMIT` | an environment variable of the GeoServer containers |
| 10,000 | the default |

A pod reads the system property and the environment variable from its own container. Set the one you use on all GeoServer services. A store parameter other than a whole number above zero fails the store with a message. Such a system property or environment variable is ignored, with a warning in the log.

## Replacing files

A change of the store URL, credentials, or listing limit reaches the pods as a modification of the store. A change inside the bucket reaches none of them. A new TIFF of a directory or glob store appears on the next coverage listing, and a removed one fails only its own layer. A pod keeps a TIFF open while its coverage is in use, and closes it after ten idle minutes. After replacing a file under its key, send the global reset:

```bash
curl -sS -u "$AUTH" -X POST "$REST/reset"
```

GeoServer Cloud forwards the global reset to the pods. The reset of one store or one coverage acts only on the pod answering the request.

## Store configuration

| Field or parameter | Required | Description |
|--------------------|----------|-------------|
| `url` | yes | Location of one file, a directory, or a glob: a `file:///` path readable from every pod, an `http(s)://` URL, `s3://bucket/key`, an Azure or Google Cloud Storage URI |
| `storage.provider` | no | Backend: `file`, `http`, `s3`, `azure`, or `gcs`. Without it, the scheme of `url` selects the backend, and an `https://` URL opens with the HTTP backend. Set it to read a bucket through its `https://` URL |
| `cog.listing.limit` | no | Entries examined by a coverage listing of a directory or glob store; see [Listing limit](#listing-limit) |
| `storage.<backend>.*` | no | The backend's own parameters (region, credentials, endpoint, timeouts), listed in the [storage configuration reference](geoparquet-rest-api.md#storage-configuration-properties) |
| `storage.caching.*` | no | Accepted and ignored: the COG reader block-aligns and caches its range reads itself |

## What the store accepts

The store verifies a file's structure before it ever serves a tile, and opens only files laid out for cloud reads. Accepted:

- tiled TIFF and BigTIFF, either byte order, any codec handled by the imageio-ext TIFF decoder (uncompressed, Deflate, LZW, JPEG, ZSTD, PackBits, and more);
- with or without overviews, with or without the GDAL COG "ghost header";
- metadata and tile indexes placed before the tile data.

A store over one file checks it the first time a reader opens it: on the coverage listing or the layer publication over REST, or on the store save in the web admin interface. A directory or glob store checks a file when its coverage is first published or read. A rejection comes with a diagnostic naming the reason. Rejected:

- stripped (non-tiled) TIFFs;
- tiled TIFFs with image directories or tile indexes placed after the tile data, for example a plain tiled TIFF whose overviews were appended later with `gdaladdo`;
- files with no georeferencing, and files that declare no image directories.

Convert a rejected file with GDAL's COG driver, which writes the accepted layout:

```bash
gdal_translate -of COG -co COMPRESS=LZW -co OVERVIEWS=AUTO input.tif output_cog.tif
```

## Switching the extension off

```yaml
geoserver:
  extension:
    tileverse:
      cog:
        enabled: false
```

With the switch off, "COG" disappears from the store types offered by the web admin interface, existing "COG" stores fail to open, and About > Server Status > Modules lists "COG Coverage Store" as disabled. The REST API keeps no list of store types: a POST with `<type>COG</type>` still returns 201, and the store fails the first time a reader opens it. Existing "GeoTIFF" stores, with or without the upstream COG range readers, are unaffected.

## Troubleshooting

**Listing or publishing the coverage fails with a message about the file's layout** (stripped, offsets after the tile data, no image directories). The file is not a Cloud Optimized GeoTIFF by the rules above. Rewrite it with `gdal_translate -of COG`, or publish it through the "GeoTIFF" store from a local volume.

**Listing or publishing the coverage fails with `403` or `AccessDenied` from the backend.** The pods have no credentials for the bucket, or no list permission for a directory or glob store. Add the credential parameters of the backend. For a public bucket, set the backend's `anonymous` parameter, or read a single file over `https://` with the HTTP backend.

**S3 answers `301 PermanentRedirect`.** The request reached the endpoint of another region. Set `storage.s3.region` to the region of the bucket.

**The coverage listing of a directory or glob store fails.** The new-layer page of the web admin interface shows the reason. The REST API may answer with a generic error, and the reason is then in the log of the pod answering the request. Usual reasons: no TIFF under the prefix or glob, more entries than the [listing limit](#listing-limit), or an `https://` URL read with the HTTP backend.

**A layer still shows a file replaced in the bucket.** The pods keep the old file open. Send the global reset, as shown in [Replacing files](#replacing-files).

**`COG` is not listed among the coverage store types.** The extension is off, or the plugin classes are missing from the image. Check About > Server Status > Modules: a "COG Coverage Store" row reporting disabled means the switch is off; no row at all means the extension jar is absent.

**GetMap renders slowly or every request downloads a lot of data.** The file probably lacks overviews, in which case every zoomed-out request reads full-resolution tiles. Regenerate it with `gdal_translate -of COG -co OVERVIEWS=AUTO`.

## Notes

- The store is read-only: layers serve WMS, WMTS, and WCS reads.
- A directory or glob store exposes one coverage per file. To publish many files as a single layer, index them in an ImageMosaic; see [ImageMosaics through the REST API](imagemosaic-rest-api.md).
