package fr.ozi.antispoil

import java.text.Normalizer
import java.util.Locale

object TextNorm {
    private val marks = Regex("\\p{Mn}+")
    private val nonWord = Regex("[^\\p{L}\\p{N}]+")

    /** Minuscules, sans accents. */
    fun fold(s: CharSequence): String =
        marks.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

    /** Forme « mots » : uniquement lettres/chiffres séparés par un espace, encadrée d'espaces. */
    fun words(s: CharSequence): String = " " + nonWord.replace(fold(s), " ").trim() + " "
}

/**
 * Un mot-clé compilé. « Star Ac » matche « star ac », « #StarAc », « STAR-AC », « star'ac »…
 * Un mot qui finit par * est un préfixe : « elimin* » matche éliminé, éliminée, élimination…
 */
class Needle(raw: String) {
    private val prefix = raw.trim().endsWith("*")
    private val core = TextNorm.words(raw.trim().removeSuffix("*")).trim()
    private val spaced = " " + core + if (prefix) "" else " "
    private val joinedCore = core.replace(" ", "")

    // Forme collée (hashtags, pseudos) : « Star Academy » matche aussi #StarAcademy et @staracademytf1.
    private val joined: String? =
        if (core.contains(' ')) " " + joinedCore + (if (prefix || joinedCore.length >= 6) "" else " ") else null

    val valid: Boolean = core.isNotEmpty()

    fun matches(w: String): Boolean = w.contains(spaced) || (joined != null && w.contains(joined))
}

class CompiledShield(val shield: Shield) {
    private val subject = shield.keywords.map(::Needle).filter { it.valid }
    private val spoil = shield.spoilWords
        .ifEmpty { Presets.DEFAULT_SPOIL_WORDS }
        .map(::Needle)
        .filter { it.valid }

    val usable: Boolean = subject.isNotEmpty()

    fun matchesSubject(w: String): Boolean = subject.any { it.matches(w) }

    fun matchesSpoil(w: String, folded: String): Boolean =
        spoil.any { it.matches(w) } || SCORE.containsMatchIn(folded)

    companion object {
        /** Scores du type 2-1, 3 – 0, 6-4 (pas les heures 20:45, ni les saisons 2025-2026). */
        val SCORE = Regex("(?<![\\d.,:/])\\d{1,2} ?[-–] ?\\d{1,2}(?![\\d.,:/h])")
    }
}

object Matcher {
    /** Vérifie un texte complet (notifications, champ de test). Renvoie le bouclier qui le bloque. */
    fun check(text: CharSequence, shields: List<CompiledShield> = Store.compiled): CompiledShield? {
        if (text.isBlank()) return null
        val w = TextNorm.words(text)
        val f = TextNorm.fold(text)
        return shields.firstOrNull { cs ->
            cs.matchesSubject(w) && (!cs.shield.resultsOnly || cs.matchesSpoil(w, f))
        }
    }
}
