package com.shieldstream.tv.model

/** Grupo de canales en directo devuelto por el servidor Xtream Codes. */
data class IptvCategory(
    val id: String,
    val name: String,
)

/** Canal en directo. La URL solo vive en memoria y se entrega al reproductor al seleccionarlo. */
data class IptvChannel(
    val id: String,
    val name: String,
    val categoryId: String?,
    val iconUrl: String?,
    val streamUrl: String,
    val epgId: String? = null,
    /** Cabeceras HTTP declaradas por el proveedor en la entrada M3U. */
    val requestHeaders: Map<String, String> = emptyMap(),
    /** MIME explícito para manifiestos DASH/HLS cuando la extensión no basta. */
    val mimeType: String? = null,
)
