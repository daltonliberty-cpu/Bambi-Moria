package com.shieldstream.tv.domain

import com.shieldstream.tv.model.IptvChannel
import javax.inject.Inject
import javax.inject.Singleton

/** Pasa el canal seleccionado del navegador al reproductor sin poner credenciales en la navegación. */
@Singleton
class SelectedIptvChannelHolder @Inject constructor() {
    @Volatile private var selected: IptvChannel? = null

    fun select(channel: IptvChannel) { selected = channel }
    fun current(): IptvChannel? = selected
    fun clear() { selected = null }
}
