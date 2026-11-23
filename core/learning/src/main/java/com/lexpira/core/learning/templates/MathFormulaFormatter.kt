package com.lexpira.core.learning.templates

/**
 * Pure-Kotlin offline LaTeX-to-Unicode pretty formatter for mathematical formulas
 * on Formula Recall cards and previews (zero WebView, zero network dependency).
 */
object MathFormulaFormatter {

    private val GREEK_AND_SYMBOLS: Map<String, String> = mapOf(
        "\\alpha" to "α", "\\beta" to "β", "\\gamma" to "γ", "\\delta" to "δ",
        "\\epsilon" to "ε", "\\varepsilon" to "ε", "\\zeta" to "ζ", "\\eta" to "η",
        "\\theta" to "θ", "\\vartheta" to "ϑ", "\\iota" to "ι", "\\kappa" to "κ",
        "\\lambda" to "λ", "\\mu" to "μ", "\\nu" to "ν", "\\xi" to "ξ",
        "\\pi" to "π", "\\rho" to "ρ", "\\sigma" to "σ", "\\tau" to "τ",
        "\\upsilon" to "υ", "\\phi" to "φ", "\\varphi" to "ϕ", "\\chi" to "χ",
        "\\psi" to "ψ", "\\omega" to "ω",
        "\\Gamma" to "Γ", "\\Delta" to "Δ", "\\Theta" to "Θ", "\\Lambda" to "Λ",
        "\\Xi" to "Ξ", "\\Pi" to "Π", "\\Sigma" to "Σ", "\\Phi" to "Φ",
        "\\Psi" to "Ψ", "\\Omega" to "Ω",
        "\\sum" to "∑", "\\prod" to "∏", "\\int" to "∫", "\\iint" to "∬",
        "\\oint" to "∮", "\\partial" to "∂", "\\nabla" to "∇", "\\infty" to "∞",
        "\\pm" to "±", "\\mp" to "∓", "\\times" to "×", "\\cdot" to "·",
        "\\div" to "÷", "\\leq" to "≤", "\\le" to "≤", "\\geq" to "≥",
        "\\ge" to "≥", "\\neq" to "≠", "\\ne" to "≠", "\\approx" to "≈",
        "\\equiv" to "≡", "\\sim" to "∼", "\\propto" to "∝",
        "\\to" to "→", "\\rightarrow" to "→", "\\leftarrow" to "←",
        "\\Rightarrow" to "⇒", "\\Leftarrow" to "⇐", "\\Leftrightarrow" to "⇔",
        "\\iff" to "⟺", "\\mapsto" to "↦",
        "\\in" to "∈", "\\notin" to "∉", "\\subset" to "⊂", "\\subseteq" to "⊆",
        "\\supset" to "⊃", "\\supseteq" to "⊇", "\\cup" to "∪", "\\cap" to "∩",
        "\\emptyset" to "∅", "\\forall" to "∀", "\\exists" to "∃",
        "\\neg" to "¬", "\\land" to "∧", "\\lor" to "∨",
        "\\mathbb{R}" to "ℝ", "\\mathbb{N}" to "ℕ", "\\mathbb{Z}" to "ℤ",
        "\\mathbb{Q}" to "ℚ", "\\mathbb{C}" to "ℂ", "\\mathbb{E}" to "𝔼",
        "\\ldots" to "…", "\\cdots" to "⋯", "\\dots" to "…",
    )

    private val SUPERSCRIPTS = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
        '+' to '⁺', '-' to '⁻', '=' to '⁼', '(' to '⁽', ')' to '⁾',
        'n' to 'ⁿ', 'i' to 'ⁱ', 'T' to 'ᵀ', 't' to 'ᵗ', 'k' to 'ᵏ',
    )

    private val SUBSCRIPTS = mapOf(
        '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
        '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
        '+' to '₊', '-' to '₋', '=' to '₌', '(' to '₍', ')' to '₎',
        'a' to 'ₐ', 'e' to 'ₑ', 'i' to 'ᵢ', 'j' to 'ⱼ', 'k' to 'ₖ',
        'm' to 'ₘ', 'n' to 'ₙ', 'o' to 'ₒ', 'p' to 'ₚ', 'r' to 'ᵣ',
        's' to 'ₛ', 't' to 'ₜ', 'u' to 'ᵤ', 'v' to 'ᵥ', 'x' to 'ₓ',
    )

    private val FRAC_REGEX = Regex("""\\(?:d|t)?frac\{([^{}]+)\}\{([^{}]+)\}""")
    private val SQRT_REGEX = Regex("""\\sqrt\{([^{}]+)\}""")
    private val TEXT_WRAP_REGEX = Regex("""\\(?:text|mathrm|mathbf|mathit|operatorname)\{([^{}]+)\}""")
    private val SUP_BRACE_REGEX = Regex("""\^\{([^{}]+)\}""")
    private val SUB_BRACE_REGEX = Regex("""_\{([^{}]+)\}""")
    private val SUP_SINGLE_REGEX = Regex("""\^([A-Za-z0-9+\-])""")
    private val SUB_SINGLE_REGEX = Regex("""_([A-Za-z0-9+\-])""")

    fun format(latex: String): String {
        var out = latex.trim()
            .removePrefix("$$").removeSuffix("$$")
            .removePrefix("$").removeSuffix("$")
            .removePrefix("\\[").removeSuffix("\\]")
            .removePrefix("\\(").removeSuffix("\\)")
            .trim()
        if (out.isEmpty()) return ""

        // Expand nested \frac and \sqrt iteratively (up to 4 nesting levels)
        repeat(4) {
            out = FRAC_REGEX.replace(out) { m -> "(${m.groupValues[1]}) / (${m.groupValues[2]})" }
            out = SQRT_REGEX.replace(out) { m -> "√(${m.groupValues[1]})" }
            out = TEXT_WRAP_REGEX.replace(out) { m -> m.groupValues[1] }
        }

        // Replace longer LaTeX commands first to avoid prefix collisions (\leq before \le)
        GREEK_AND_SYMBOLS.entries
            .sortedByDescending { it.key.length }
            .forEach { (cmd, sym) ->
                out = out.replace(cmd, sym)
            }

        out = SUP_BRACE_REGEX.replace(out) { m -> toSuper(m.groupValues[1]) }
        out = SUB_BRACE_REGEX.replace(out) { m -> toSub(m.groupValues[1]) }
        out = SUP_SINGLE_REGEX.replace(out) { m -> toSuper(m.groupValues[1]) }
        out = SUB_SINGLE_REGEX.replace(out) { m -> toSub(m.groupValues[1]) }

        return out
            .replace("\\left", "")
            .replace("\\right", "")
            .replace("\\,", " ")
            .replace("\\;", " ")
            .replace("\\ ", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun toSuper(raw: String): String {
        val mapped = raw.map { SUPERSCRIPTS[it] }
        return if (mapped.all { it != null }) mapped.filterNotNull().joinToString("") else "^($raw)"
    }

    private fun toSub(raw: String): String {
        val mapped = raw.map { SUBSCRIPTS[it] }
        return if (mapped.all { it != null }) mapped.filterNotNull().joinToString("") else "_($raw)"
    }
}
