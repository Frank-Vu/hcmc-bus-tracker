package vn.hcmc.bustracker.domain

import java.text.Normalizer

private val COMBINING_MARKS = Regex("\\p{Mn}+")

/**
 * Case- and diacritic-insensitive fold shared by line search, stop-name
 * tie-breaking, and the searchable destination picker. Pure and unit-tested:
 * "Bến Thành" -> "ben thanh", "Đà Lạt" -> "da lat", "Đường" -> "duong".
 *
 * NFD strips tone marks and the circumflex/breve (â, ô, ă, ê…) as combining
 * marks. The three Vietnamese letters WITHOUT a canonical decomposition —
 * đ, ơ, ư — are mapped explicitly, so "Đường 1" folds to "duong 1" and
 * matches a diacritic-free query.
 */
fun normalizeForSearch(text: String): String =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace(COMBINING_MARKS, "")
        .replace('đ', 'd')
        .replace('ơ', 'o')
        .replace('ư', 'u')