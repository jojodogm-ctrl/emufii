package eu.emufii.app.theme

internal fun List<List<ArtMotion>>.encodeSteps() = joinToString("|") { group ->
    group.joinToString(",") { it.name }
}

internal fun decodeSteps(value: String): List<List<ArtMotion>> = value.split('|').take(16).mapNotNull { group ->
    group.split(',').mapNotNull { name -> ArtMotion.entries.find { it.name == name } }
        .distinct().ifEmpty { null }
}

internal fun ThemeArtLayer.sequence() = steps.ifEmpty { listOf(listOf(motion)) }

internal fun ThemeArtLayer.withSteps(groups: List<List<ArtMotion>>) =
    copy(steps = groups, motion = groups.firstOrNull()?.firstOrNull() ?: ArtMotion.Still)

internal fun ThemeArtLayer.toPreset() = listOf(trigger.name, sequence().encodeSteps(), duration, repeat,
    sound.orEmpty(), delayMs, condition, travel, intensity).joinToString(";")

internal fun ThemeArtLayer.applyPreset(code: String, project: ThemeArtProject): ThemeArtLayer {
    val fields = code.split(';')
    if (fields.size != 9) return this
    val event = ArtTrigger.entries.find { it.name == fields[0] && it != ArtTrigger.Contact } ?: ArtTrigger.Enter
    return withSteps(decodeSteps(fields[1])).copy(trigger = event, target = null,
        duration = fields[2].toIntOrNull()?.coerceIn(200, 3000) ?: duration,
        repeat = fields[3].toBoolean(), sound = fields[4].takeIf { project.asset(it)?.ext == "wav" },
        delayMs = fields[5].toIntOrNull()?.coerceIn(0, 10000) ?: delayMs,
        condition = fields[6].toIntOrNull()?.coerceIn(0, 60) ?: condition,
        travel = fields[7].toFloatOrNull()?.takeIf { it in 0f..1f } ?: travel,
        intensity = fields[8].toIntOrNull()?.coerceIn(2, 32) ?: intensity)
}

internal fun ThemeArtLayer.compatibleWith(image: ThemeArtAsset?): ThemeArtLayer {
    if (image == null || image.ext != "obj" && image.ticks.isEmpty() && !fill) return this
    val groups = sequence().map { group ->
        group.filterNot { it == ArtMotion.Snow || it == ArtMotion.Burst }.ifEmpty { listOf(ArtMotion.Still) }
    }
    return if (groups == sequence()) this else withSteps(groups)
}

internal fun ThemeArtLayer.replaceMotion(next: ArtMotion): ThemeArtLayer {
    if (steps.isEmpty()) return copy(motion = next)
    val first = (listOf(next) + steps.first().drop(1)).distinct()
    return withSteps(listOf(first) + steps.drop(1))
}
