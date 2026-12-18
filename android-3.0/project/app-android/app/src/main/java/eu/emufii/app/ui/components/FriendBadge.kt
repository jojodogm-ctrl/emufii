package eu.emufii.app.ui.components

/** Letters and digits only: "Animal Crossing™: New Horizons" must match "Animal Crossing: New Horizons". */
internal fun titleKey(title: String): String =
    java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFD)
        .lowercase()
        .filter { it.isLetterOrDigit() }
