/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.quartz.nip73ExternalIds.location

import androidx.compose.runtime.Stable
import com.vitorpamplona.quartz.nip73ExternalIds.ExternalId
import com.vitorpamplona.quartz.utils.ensure

/** An OpenStreetMap object: `osm:node:240949599`, `osm:way:5013364`, `osm:relation:62422`. */
@Stable
class OsmId(
    val type: Type,
    val id: Long,
    val hint: String? = null,
) : ExternalId {
    enum class Type(
        val code: String,
    ) {
        NODE("node"),
        WAY("way"),
        RELATION("relation"),
        ;

        companion object {
            fun fromCode(code: String) = entries.firstOrNull { it.code == code }
        }
    }

    override fun toScope() = toScope(type, id)

    override fun toKind() = KIND

    override fun hint() = hint

    /** The object's page on openstreetmap.org. */
    fun toUrl() = "https://www.openstreetmap.org/${type.code}/$id"

    companion object {
        const val KIND = "osm"
        const val PREFIX_COLON = "osm:"

        fun toScope(
            type: Type,
            id: Long,
        ) = PREFIX_COLON + type.code + ":" + id

        fun parse(
            encoded: String,
            hint: String? = null,
        ): OsmId? {
            ensure(encoded.startsWith(PREFIX_COLON)) { return null }
            val parts = encoded.substring(PREFIX_COLON.length).split(':')
            ensure(parts.size == 2) { return null }
            val type = Type.fromCode(parts[0]) ?: return null
            ensure(parts[1].isNotEmpty() && parts[1].all { it in '0'..'9' }) { return null }
            val id = parts[1].toLongOrNull() ?: return null
            return OsmId(type, id, hint)
        }

        /** Reads an openstreetmap.org page's address, `https://www.openstreetmap.org/way/5013364`. */
        fun parseUrl(url: String): OsmId? {
            val path =
                url
                    .substringAfter("://", "")
                    .substringBefore('?')
                    .substringBefore('#')
                    .split('/')
            ensure(path.size >= 3) { return null }
            ensure(path[0].lowercase().removePrefix("www.") == "openstreetmap.org") { return null }
            return parse(PREFIX_COLON + path[1] + ":" + path[2])
        }
    }
}
