package com.mapstrix.api.directions.v5.models

import kotlinx.serialization.json.Json

internal val DirectionsJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = false
    coerceInputValues = true
}
