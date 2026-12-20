package com.example.input

/** Where one control sits and how it looks. Positions are fractions of the pad area. */
data class ControlOverride(
    val cx: Float,
    val cy: Float,
    val scale: Float = 1f,
    val rotationDeg: Float = 0f,
) {
  /** Same override kept inside the ranges the editor offers. */
  fun clamped() =
      ControlOverride(
          cx.coerceIn(0f, 1f),
          cy.coerceIn(0f, 1f),
          scale.coerceIn(MIN_SCALE, MAX_SCALE),
          rotationDeg.coerceIn(-180f, 180f),
      )

  companion object {
    const val MIN_SCALE = 0.5f
    const val MAX_SCALE = 2f
  }
}

/** A named arrangement of controls. Controls missing from [overrides] keep their default place. */
data class ControllerPreset(val name: String, val overrides: Map<String, ControlOverride> = emptyMap()) {
  val isDefault: Boolean get() = name == DEFAULT_NAME

  companion object {
    const val DEFAULT_NAME = "Default"
    const val MAX_NAME = 24

    /** The built-in preset: never stored, never overwritten, never deleted. */
    val Default = ControllerPreset(DEFAULT_NAME)

    /** Null when [raw] is a usable new preset name, otherwise what is wrong with it. */
    fun nameProblem(raw: String, existing: Collection<String>): String? {
      val name = raw.trim()
      return when {
        name.isEmpty() -> "Enter a name."
        name.length > MAX_NAME -> "Use $MAX_NAME characters or fewer."
        name.any { it == '\t' || it == '\n' || it == '\r' } -> "Remove line breaks and tabs."
        name.equals(DEFAULT_NAME, ignoreCase = true) -> "\"$DEFAULT_NAME\" is reserved."
        existing.any { it.equals(name, ignoreCase = true) } -> "A preset with that name already exists."
        else -> null
      }
    }
  }
}

/**
 * Plain-text storage for a layout's user presets (no JSON library, so it is unit-testable on the
 * JVM). One preset per line: name, then tab-separated `id=cx,cy,scale,rotation` entries.
 */
object ControllerPresetCodec {
  fun encode(presets: List<ControllerPreset>): String =
      presets
          .filter { !it.isDefault }
          .joinToString("\n") { p ->
            (listOf(p.name) + p.overrides.map { (id, o) -> "$id=${o.cx},${o.cy},${o.scale},${o.rotationDeg}" })
                .joinToString("\t")
          }

  /** Reads stored text, dropping anything malformed, clamping values and dropping unknown control ids. */
  fun decode(text: String?, knownIds: Set<String>): List<ControllerPreset> {
    if (text.isNullOrBlank()) return emptyList()
    val seen = HashSet<String>()
    return text.lines().mapNotNull { line ->
      val parts = line.split('\t')
      val name = parts.firstOrNull()?.trim().orEmpty()
      if (name.isEmpty() || name.equals(ControllerPreset.DEFAULT_NAME, true) || !seen.add(name.lowercase())) return@mapNotNull null
      val overrides = LinkedHashMap<String, ControlOverride>()
      for (entry in parts.drop(1)) {
        val id = entry.substringBefore('=', "")
        val nums = entry.substringAfter('=', "").split(',').mapNotNull { it.toFloatOrNull() }
        if (id in knownIds && nums.size == 4 && nums.none { it.isNaN() || it.isInfinite() }) {
          overrides[id] = ControlOverride(nums[0], nums[1], nums[2], nums[3]).clamped()
        }
      }
      ControllerPreset(name.take(ControllerPreset.MAX_NAME), overrides)
    }
  }
}
