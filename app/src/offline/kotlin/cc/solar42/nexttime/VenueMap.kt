package cc.solar42.nexttime

import androidx.compose.runtime.Composable

val mapAvailable = false
@Composable fun MapNotice(cancel: ()->Unit, agree: ()->Unit) = Unit
@Composable fun VenueMap(markers: List<VenueMarker>, satellite: Boolean, select: (Int)->Unit) = Unit

internal fun revokeMapSdk(context: android.content.Context) = true
