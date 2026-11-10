# Integración Moria — fase 1

Esta fase añade `MoriaDatabaseReader`, un lector aislado de la SQLite de Moria.

## Alcance

- Abre el fichero SQLite con `SQLiteDatabase.OPEN_READONLY`.
- Comprueba disponibilidad e integridad (`PRAGMA quick_check`).
- Lee el catálogo de películas (`pelis`) y series (`series`) por páginas.
- Busca fichas por ID TMDB.
- Lee enlaces de películas y enlaces de episodios por TMDB/temporada/episodio.
- Limita el tamaño de página y el número de enlaces devueltos.
- No consulta ni modifica la tabla `keys` ni modifica la base de datos.

## Uso desde la capa de datos

```kotlin
val reader = MoriaDatabaseReader(File(context.filesDir, "moria.cm3"))
if (reader.isAvailable()) {
    val movies = reader.searchMovies("", limit = 50, offset = 0)
    val series = reader.searchSeries("", limit = 50, offset = 0)
    val links = reader.movieLinks(tmdbId = 123L)
}
```

La base debe copiarse previamente al almacenamiento privado de la aplicación mediante el futuro flujo de sincronización. No se debe usar una ruta arbitraria ni ejecutar código procedente de Moria.

## Pendiente para la fase siguiente

Conectar este lector al `CatalogRepository` de Bambi, convertir sus fichas al modelo `CatalogItem` y mapear sus enlaces a `StreamSource` sin fingir `infoHash`/magnet para URLs de hosters. La resolución de cada tipo de enlace debe pasar por el flujo de proveedores compatible que ya tenga Bambi.

Este cambio es una primera pieza de datos; todavía no activa Moria en la interfaz ni sincroniza automáticamente la base.


## Fase 2: búsqueda integrada

- `MoriaDatabaseReader` se inyecta mediante Hilt y busca la base en `files/moria.cm3` del almacenamiento privado de Bambi.
- La búsqueda normal combina TMDB y Moria; TMDB tiene prioridad y se eliminan duplicados por tipo/ID TMDB.
- Los perfiles infantiles siguen consultando solo TMDB: no se expone Moria porque su clasificación de edad no está suficientemente validada.
- El lector continúa abriendo SQLite en solo lectura y no consulta la tabla `keys`.
- Esta fase no descarga ni instala la base de Moria y todavía no incorpora sus enlaces al reproductor.

## Fase 3: enlaces de hosters y AllDebrid

- `StreamSource` incorpora `debridLinkUrl` para conservar el enlace original de un hoster sin inventar un infoHash ni un magnet.
- `CatalogRepositoryImpl` consulta los enlaces Moria de la película o del episodio seleccionado, solo cuando existe la base local y hay una clave AllDebrid guardada.
- Los enlaces HTTP/HTTPS se muestran como fuentes de la sección `Moria · AllDebrid`.
- `ResolveStreamUseCase` los desbloquea mediante la API oficial `/v4/link/unlock` de AllDebrid y atiende también el flujo de enlaces diferidos (`/v4/link/delayed`).
- La clave se obtiene de `TokenStore` y se envía en `Authorization: Bearer`; no se imprime ni se incorpora al ZIP.
- Las fuentes Moria se excluyen de las comprobaciones de caché/bloqueo de Real-Debrid para no confundir un hoster con un torrent.
- Si la base no está instalada o no hay clave AllDebrid, el resto de buscadores sigue funcionando sin cambios.

### Límites de esta fase

Esta fase conecta enlaces HTTP/HTTPS de hosters compatibles con AllDebrid. Los magnets/torrents de Moria y los enlaces de hosters no compatibles requieren su flujo específico y quedan pendientes. La base `moria.cm3` aún debe importarse al almacenamiento privado de la app. No se ha podido compilar en este entorno porque Gradle necesita descargar su distribución y no hay resolución DNS/conexión a `services.gradle.org`.


## Fase 4: importación segura de moria.cm3

- Ajustes incorpora una sección Moria con selector de archivos Android (SAF).
- El fichero se copia a un temporal en el almacenamiento privado de Bambi; nunca se ejecuta código del archivo.
- Antes de sustituir la base instalada se ejecuta `PRAGMA quick_check` y se verifican las columnas necesarias de `pelis`, `series`, `enlaces_pelis` y `enlaces_series`.
- Se limita el tamaño de importación a 512 MB.
- La sustitución conserva la base anterior si la nueva no pasa las comprobaciones o falla el movimiento final.
- Se muestran el número de películas y series detectadas.
- No se consulta ni se muestra la tabla `keys`.
- La base queda en `files/moria.cm3`, que es la ruta utilizada por `MoriaDatabaseReader`.

La importación se realiza manualmente desde Ajustes. No descarga bases de terceros ni ejecuta el actualizador del addon Kodi.
