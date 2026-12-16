package com.example.network

/**
 * org.json hands back the literal string "null" for JSON nulls, which used to be persisted as a
 * bogus boxart URL and then rendered as a blank cover. Normalise those placeholders to null.
 */
internal fun cleanOptionalString(raw: String?): String? {
  val value = raw?.trim() ?: return null
  return value.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}
