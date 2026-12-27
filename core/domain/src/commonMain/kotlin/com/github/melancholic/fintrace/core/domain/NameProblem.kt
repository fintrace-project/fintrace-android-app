package com.github.melancholic.fintrace.core.domain

private const val NAME_MAX = 60

// Core's NAME_PATTERN (§4.13.2), so that a name is refused here and not once it is sent.
private val NAME = Regex("""[^\p{C}\p{Z}\p{M}](?:[^\p{C}\p{Z}]| )*""")

enum class NameProblem { REQUIRED, TOO_LONG, CHARACTERS }

// Of a name as it is sent: trimmed.
fun nameProblem(name: String): NameProblem? = when {
    name.isBlank() -> NameProblem.REQUIRED

    // Code points, as Core counts them: a surrogate pair is one.
    name.count { !it.isLowSurrogate() } > NAME_MAX -> NameProblem.TOO_LONG

    !NAME.matches(name) -> NameProblem.CHARACTERS

    else -> null
}
