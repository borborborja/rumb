package cat.rumb.app.data.gpx

/** Track file formats the app can import. */
enum class TrackFormat { GPX, KML, KMZ, TCX, UNSUPPORTED }

/** Detects the import format from a file/display name (extension-based). Pure. */
fun formatFor(fileName: String?): TrackFormat = when (fileName?.substringAfterLast('.', "")?.lowercase()) {
    "gpx" -> TrackFormat.GPX
    "kml" -> TrackFormat.KML
    "kmz" -> TrackFormat.KMZ
    "tcx" -> TrackFormat.TCX
    else -> TrackFormat.UNSUPPORTED
}

/** MIME type for a track [format] (for the share intent). */
fun mimeFor(format: TrackFormat): String = when (format) {
    TrackFormat.GPX -> "application/gpx+xml"
    TrackFormat.TCX -> "application/vnd.garmin.tcx+xml"
    TrackFormat.KML -> "application/vnd.google-earth.kml+xml"
    TrackFormat.KMZ -> "application/vnd.google-earth.kmz"
    TrackFormat.UNSUPPORTED -> "application/octet-stream"
}
