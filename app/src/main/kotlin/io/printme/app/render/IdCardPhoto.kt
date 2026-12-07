// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.render

import android.net.Uri

internal data class IdCardPhoto(
    val originalUri: Uri,
    val printUri: Uri = originalUri,
    val corners: List<CardPoint>? = null,
    val reduceShadow: Boolean = true,
)
