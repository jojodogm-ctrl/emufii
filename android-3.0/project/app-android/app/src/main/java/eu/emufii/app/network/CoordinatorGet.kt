package eu.emufii.app.network

import java.net.HttpURLConnection
import java.net.URL

internal fun coordinatorGet(url: String): HttpURLConnection =
    (URL(url).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
    }
