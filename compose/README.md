# Docker Compose for Development

This directory contains docker-compose files intended for **development and testing** only.

> For production deployments, follow the [Quick Start](https://geoserver.org/geoserver-cloud/#quick-start) guide in the user documentation.

## Running the Docker Compositions

GeoServer Cloud supports different catalog and configuration backends. Choose the one that fits your needs:

### Data Directory Backend

The data directory backend uses a traditional shared directory for catalog and configuration. All containers share the same directory.

Run with:

```bash
./datadir up -d
```

This is equivalent to:

```bash
docker compose -f compose.yml -f catalog-datadir.yml up -d
```

### PostgreSQL Backend

The PostgreSQL backend stores catalog and configuration in a PostgreSQL database. This is the recommended backend for production deployments.

Run with:

```bash
./pgconfig up -d
```

This is equivalent to:

```bash
docker compose -f compose.yml -f catalog-pgconfig.yml up -d
```

### Additional Docker Compose Parameters

You can pass additional docker compose parameters to either script. For example:

```bash
./datadir ps
./pgconfig logs -f gateway
./datadir down
```

## OpenID Connect with Keycloak

Both compositions start a [Keycloak](https://www.keycloak.org/) server, to try the OpenID Connect login and the Bearer tokens of GeoServer Cloud without setting up an identity provider:

- **Address**: http://localhost:8180. The administration console accepts `admin` / `admin`.
- **Realm**: `geoserver`, imported from [keycloak/geoserver-realm.json](keycloak/geoserver-realm.json) when the container is created.
- **Client**: `geoserver`, with the secret `geoserver-secret`.
- **Users**: the passwords are the user names.

| User | Realm role |
|---|---|
| `alice` | `wms-reader` |
| `bob` | none |
| `gsadmin` | `geoserver-admin` |

The acceptance compositions do not start Keycloak.

### Create the GeoServer Filter

GeoServer does not use Keycloak until an administrator creates an authentication filter for it. The [OpenID Connect guide](../docs/src/user-guide/openid-connect.md) describes the form. These are the values for this Keycloak:

1. Open http://localhost:9090/geoserver/cloud/web/ and log in as `admin` / `geoserver`.
2. Go to **Security > Authentication**, and add an authentication filter of type **OpenID Connect Login**. Name it `openid-connect`.
3. Check the **Redirect Base URI**: `http://localhost:9090/geoserver/cloud/`.
4. Select the OpenID Connect provider, and enter the **Client ID** `geoserver` and the **Client Secret** `geoserver-secret`.
5. Enter `preferred_username` as the **User name attribute**.
6. Enter `http://keycloak:8080/realms/geoserver/.well-known/openid-configuration` as the **OpenID Discovery document**, and click **Discover**. The web UI reads the document from its container, and `localhost:8180` does not answer there. In the document read at `keycloak:8080`, the endpoints for the browser are at `localhost:8180` and the endpoints called by GeoServer are at `keycloak:8080`.
7. Replace the **Scopes** with `openid profile email`. **Discover** fills in all the scopes supported by Keycloak, and one of them is `offline_access`. The users of this realm do not have the role for offline tokens, and Keycloak refuses their login.
8. Under **Advanced Settings**, uncheck **Force Access Token URI HTTPS Secured Protocol** and **Force User Authorization URI HTTPS Secured Protocol**. This Keycloak listens on plain HTTP.
9. Select **Access Token** as the role source, and enter `realm_access.roles` as the **JSON Path** of the roles.
10. Enter the role converter map:

    ```
    geoserver-admin=ROLE_ADMINISTRATOR;geoserver-admin=ADMIN;wms-reader=ROLE_WMS_READER
    ```

    The administrator role has two entries. The web UI asks for `ROLE_ADMINISTRATOR`. The default rules of the REST API ask for `ROLE_ADMINISTRATOR` on the data directory backend and for `ADMIN` on the PostgreSQL backend.
11. Save.

Then, under **Security > Authentication**, open each of these filter chains, add `openid-connect` before `anonymous`, and close it:

- `web`, for the login to the web UI;
- `default`, for Bearer tokens on the OGC services;
- `rest`, for Bearer tokens on the REST API.

Save the **Authentication** page afterwards: closing a chain does not store the change.

The login menu of the web UI then shows a button for Keycloak, and `gsadmin` gets the administration pages. A Keycloak user named `admin` gets no roles, unless the filter has **Allow the provider to log in the built-in "admin" account** checked.

### Bearer Tokens

An API client asks Keycloak for a token and sends it with each request:

```bash
token() {
  curl -s http://localhost:8180/realms/geoserver/protocol/openid-connect/token \
    -d grant_type=password -d client_id=geoserver -d client_secret=geoserver-secret \
    -d username="$1" -d password="$1" | jq -r .access_token
}

# REST API: 200 for gsadmin, 403 for alice
curl -H "Authorization: Bearer $(token gsadmin)" http://localhost:9090/geoserver/cloud/rest/workspaces.json

# OGC services
curl -H "Authorization: Bearer $(token alice)" \
  "http://localhost:9090/geoserver/cloud/wms?service=WMS&request=GetCapabilities"
```

A container of the composition asks for its tokens at `http://keycloak:8080`. GeoServer accepts the tokens of both addresses.

To see the realm roles at work on the OGC services, add a service rule under **Security > Services**, for example `wms.GetCapabilities` for `ROLE_WMS_READER`. A token of `alice` then gets the capabilities. Requests without that role get 403, the ones of an administrator included.

### Changing the Keycloak Setup

- **Port**: `KEYCLOAK_PORT` in `.env` sets the port of Keycloak on this machine. The addresses for the browser follow it: repeat steps 6 and 7 in a filter created before the change.
- **Administration console**: Keycloak keeps its data in the container. Changes made in the console are lost when the container is removed.
- **Realm file**: Keycloak imports the file only when it does not have the realm yet. After editing it, recreate the container with `./pgconfig up -d --force-recreate keycloak`, or the same with `./datadir`.

## Monitoring with Prometheus and Grafana

To enable monitoring, add the `monitoring.yml` overlay file:

```bash
./pgconfig -f monitoring.yml up -d
# or
./datadir -f monitoring.yml up -d
```

This adds:
- **Prometheus** at http://localhost:9091 - Metrics collection with Consul service discovery
- **Grafana** at http://localhost:3000 - Dashboards and visualization (login: admin/admin)

The monitoring setup automatically discovers all service instances via Consul and supports scaling:

```bash
./pgconfig -f monitoring.yml up -d --scale wms=3 --scale wfs=2
```

Configuration files are organized in the `monitoring/` directory. See [monitoring/MONITORING.md](monitoring/MONITORING.md) for detailed documentation.

## Slow Database Network with Toxiproxy

To reproduce a slow network between the GeoServer services and the catalog database, add the `toxiproxy.yml` overlay file to the PostgreSQL backend:

```bash
./pgconfig -f toxiproxy.yml up -d
```

The services connect to the database through [Toxiproxy](https://github.com/Shopify/toxiproxy). Its API listens on http://localhost:8474 and adds or removes toxics at runtime:

```bash
# add 5 ms of latency to the responses of the database
curl -XPOST localhost:8474/proxies/pgconfig/toxics -d \
  '{"name":"latency","type":"latency","stream":"downstream","attributes":{"latency":5,"jitter":0}}'
# remove it
curl -XDELETE localhost:8474/proxies/pgconfig/toxics/latency
```

Toxics live in the memory of Toxiproxy: set them again after it restarts. The header of `toxiproxy.yml` also shows how to limit the bandwidth, and how to turn off the entity cache of the pgconfig backend in the wms service. The request cache and the resource store cache stay on.

## Debugging from an IDE

For debugging a specific service from your IDE while the rest of the cluster runs in Docker, use the `localports.yml` compose file. This file exposes the discovery and config service ports, allowing your local application to join the cluster.

### Setup for Debugging

1. **Start the composition with local ports exposed:**

   For pgconfig backend:
   ```bash
   ./pgconfig -f localports.yml up -d
   ```

   For datadir backend:
   ```bash
   ./datadir -f localports.yml up -d
   ```

2. **Configure your IDE run configuration:**

   Enable the `local` profile plus the appropriate backend profile (`datadir` or `pgconfig`).

   For example, to debug the WMS service with pgconfig backend:
   - **Spring Profiles**: `local,pgconfig`
   - **Main Class**: `org.geoserver.cloud.wms.app.WmsApplication`

   For the datadir backend, you also need to set the environment variable:
   - **Environment Variable**: `GEOSERVER_DATA_DIR=/Users/groldan/git/geoserver/geoserver-cloud/compose/catalog-datadir/`

   Adjust the path to point to your local `compose/catalog-datadir/` directory.

3. **Stop the container for the service you're debugging:**

   To ensure the gateway directs requests only to your IDE instance (rather than load balancing between it and the container), stop the container:

   ```bash
   ./pgconfig down wms
   ```

   or

   ```bash
   ./datadir down wms
   ```

4. **Launch the application from your IDE:**

   Start the application with the configured run configuration. The application will:
   - Connect to the discovery service at `http://localhost:8500/consul`
   - Retrieve configuration from the config service
   - Join the cluster and be discoverable by the gateway
   - Be available for debugging with breakpoints and step-through

### Service Ports in Local Mode

When running with the `local` profile, each service uses a hard-coded port:

* `wfs-service`: [9101](http://localhost:9101)
* `wms-service`: [9102](http://localhost:9102)
* `wcs-service`: [9103](http://localhost:9103)
* `wps-service`: [9104](http://localhost:9104)
* `restconfig-v1`: [9105](http://localhost:9105)
* `web-ui`: [9106](http://localhost:9106)

### Accessing GeoServer

Access all services through the gateway at [http://localhost:9090/geoserver/cloud/](http://localhost:9090/geoserver/cloud/)

Test with:

```bash
curl "http://localhost:9090/geoserver/cloud/ows?request=getcapabilities&service={WMS,WFS,WCS}"
curl -u admin:geoserver "http://localhost:9090/geoserver/cloud/rest/workspaces.json"
```

### Example: Eclipse Debugging Workflow

1. Start the pgconfig composition with local ports:
   ```bash
   ./pgconfig -f localports.yml up -d
   ```

2. Stop the WMS container:
   ```bash
   ./pgconfig down wms
   ```

3. In Eclipse, create a run configuration for the WMS application:
   - Main class: `org.geoserver.cloud.wms.app.WmsApplication`
   - VM arguments: `-Dspring.profiles.active=local,pgconfig`
   - Set breakpoints in your code

4. Run the application from Eclipse. The WMS service will start on port 9102, join the cluster, and you can debug it while all other services run in containers.

5. Access WMS requests through the gateway, and Eclipse will hit your breakpoints.

## Additional Information

For more details on the project architecture and development practices, see the [Developer's Guide](../docs/develop/index.md).

