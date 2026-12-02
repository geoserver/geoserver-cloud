# Cloud Native GeoServer externalized configuration

This folder contains the default spring configuration files for all
micro-services in the [Cloud Native GeoServer](https://github.com/geoserver/geoserver-cloud) project, as used by the `config-service`, following 
[spring-cloud-config](https://cloud.spring.io/spring-cloud-config/reference/html/) guidelines.

The build copies these files into the Docker images, at `/etc/geoserver/`.
