package com.mapstrix.api.directions.v5.models

import com.mapstrix.geojson.Point
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.DoubleArraySerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Directions JSON writes locations as `[longitude, latitude]`. */
internal object PointAsLngLatArraySerializer : KSerializer<Point> {
    private val delegate = DoubleArraySerializer()
    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun deserialize(decoder: Decoder): Point {
        val a = decoder.decodeSerializableValue(delegate)
        require(a.size >= 2) { "location needs [lng, lat]" }
        return Point.fromLngLat(a[0], a[1])
    }

    override fun serialize(encoder: Encoder, value: Point) =
        encoder.encodeSerializableValue(delegate, doubleArrayOf(value.longitude(), value.latitude()))
}
