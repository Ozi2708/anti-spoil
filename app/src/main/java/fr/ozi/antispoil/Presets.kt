package fr.ozi.antispoil

import java.util.UUID

data class Preset(
    val id: String,
    val emoji: String,
    val name: String,
    val category: String,
    val keywords: List<String>,
    val spoilWords: List<String>,
) {
    fun toShield(): Shield = Shield(
        id = UUID.randomUUID().toString(),
        name = name,
        emoji = emoji,
        category = category,
        keywords = keywords,
        spoilWords = spoilWords,
        resultsOnly = false,
        enabled = true,
        presetId = id,
    )
}

object Presets {
    const val TV = "Télé"
    const val SPORT = "Sport"
    const val PERSO = "Perso"

    /** Mots de résultat pour la télé-réalité / les émissions. */
    val TV_SPOIL = listOf(
        "elimin*", "nomin*", "nomme", "nommee", "nommes", "nommees", "sauve", "sauvee", "sauves", "sauvees",
        "quitte*", "depart", "gagnant*", "gagne", "remport*", "vainqueur*", "finale*", "finaliste*",
        "demi finale*", "elu", "elue", "couronn*", "sacre", "sacree", "resultat*", "classement",
        "verdict", "abandon*", "qualifi*", "immunis*", "en danger", "c est fini", "adieu",
    )

    /** Mots de résultat pour le sport. */
    val SPORT_SPOIL = listOf(
        "score*", "resultat*", "victoir*", "gagn*", "remport*", "vainqu*", "defait*", "perd", "perdu",
        "perdent", "battu*", "bat", "s impose*", "qualifi*", "elimin*", "match nul", "nul", "but", "buts",
        "buteur*", "egalis*", "sacre", "sacres", "titre", "titres", "champion", "podium", "abandon*",
        "pole", "carton*", "humili*", "renvers*", "remontada", "fin du match", "mi temps",
        "penalty*", "prolongation*", "tirs au but", "chute", "crash", "medaille*",
    )

    val DEFAULT_SPOIL_WORDS: List<String> = (TV_SPOIL + SPORT_SPOIL).distinct()

    val all: List<Preset> = listOf(
        // ---------- Télé ----------
        Preset(
            "starac", "⭐", "Star Academy", TV,
            listOf(
                "Star Academy", "Star Ac", "StarAc", "Star Acad", "Star Ac Tour", "#StarAcademy", "#StarAc",
                "château de Dammarie", "Dammarie-les-Lys", "Dammaries-les-Lys", "académicien*",
                "Sofia Morgavi", "Jonathan Jenvrin", "Fanny Delaigue", "Philippine Lavrey", "Michael Goldman",
            ),
            TV_SPOIL,
        ),
        Preset(
            "missfrance", "👑", "Miss France", TV,
            listOf(
                "Miss France", "#MissFrance", "élection de Miss", "Jean-Pierre Foucault",
                "Miss Alsace", "Miss Aquitaine", "Miss Auvergne", "Miss Bourgogne", "Miss Bretagne",
                "Miss Centre-Val de Loire", "Miss Champagne-Ardenne", "Miss Corse", "Miss Côte d'Azur",
                "Miss Franche-Comté", "Miss Guadeloupe", "Miss Guyane", "Miss Île-de-France", "Miss Languedoc",
                "Miss Limousin", "Miss Lorraine", "Miss Martinique", "Miss Mayotte", "Miss Midi-Pyrénées",
                "Miss Nord-Pas-de-Calais", "Miss Normandie", "Miss Nouvelle-Calédonie", "Miss Pays de la Loire",
                "Miss Picardie", "Miss Poitou-Charentes", "Miss Provence", "Miss Réunion", "Miss Rhône-Alpes",
                "Miss Roussillon", "Miss Saint-Martin", "Miss Tahiti",
            ),
            TV_SPOIL + listOf("dauphine*", "top 15", "top 5", "miss france 2027"),
        ),
        Preset("kohlanta", "🏝️", "Koh-Lanta", TV, listOf("Koh-Lanta", "#KohLanta", "Denis Brogniart"), TV_SPOIL),
        Preset("dals", "💃", "Danse avec les stars", TV, listOf("Danse avec les stars", "#DALS", "DALS"), TV_SPOIL),
        Preset("thevoice", "🎤", "The Voice", TV, listOf("The Voice", "#TheVoice", "The Voice Kids"), TV_SPOIL),
        Preset("topchef", "👨‍🍳", "Top Chef", TV, listOf("Top Chef", "#TopChef"), TV_SPOIL),
        Preset("pekin", "🎒", "Pékin Express", TV, listOf("Pékin Express", "#PekinExpress"), TV_SPOIL),
        Preset("traitres", "🗡️", "Les Traîtres", TV, listOf("Les Traîtres", "#LesTraitres"), TV_SPOIL),
        Preset("secretstory", "🤫", "Secret Story", TV, listOf("Secret Story", "#SecretStory"), TV_SPOIL),
        Preset("masksinger", "🎭", "Mask Singer", TV, listOf("Mask Singer", "#MaskSinger"), TV_SPOIL),
        Preset("adp", "🚜", "L'amour est dans le pré", TV, listOf("L'amour est dans le pré", "#LAmourEstDansLePre"), TV_SPOIL),
        Preset("eurovision", "🎶", "Eurovision", TV, listOf("Eurovision", "#Eurovision"), TV_SPOIL),

        // ---------- Sport ----------
        Preset("ligue1", "⚽", "Ligue 1", SPORT, listOf("Ligue 1", "#Ligue1"), SPORT_SPOIL),
        Preset("psg", "🗼", "PSG", SPORT, listOf("PSG", "Paris Saint-Germain", "Paris SG", "Parc des Princes"), SPORT_SPOIL),
        Preset("om", "🌊", "OM", SPORT, listOf("OM", "Olympique de Marseille", "Vélodrome"), SPORT_SPOIL),
        Preset("ol", "🦁", "OL", SPORT, listOf("OL", "Olympique lyonnais", "Groupama Stadium"), SPORT_SPOIL),
        Preset("losc", "🐶", "LOSC", SPORT, listOf("LOSC", "Lille OSC", "Pierre-Mauroy"), SPORT_SPOIL),
        Preset("lens", "🟡", "RC Lens", SPORT, listOf("RC Lens", "RCL", "Racing Club de Lens", "Sang et Or", "Bollaert"), SPORT_SPOIL),
        Preset("monaco", "🔴", "AS Monaco", SPORT, listOf("AS Monaco", "ASM", "stade Louis-II"), SPORT_SPOIL),
        Preset("rennes", "🐐", "Stade Rennais", SPORT, listOf("Stade Rennais", "SRFC", "Roazhon Park"), SPORT_SPOIL),
        Preset("ldc", "🏆", "Ligue des champions", SPORT, listOf("Ligue des champions", "Champions League", "LDC", "UCL"), SPORT_SPOIL),
        Preset("bleus", "🇫🇷", "Équipe de France (foot)", SPORT, listOf("Équipe de France", "les Bleus", "Stade de France"), SPORT_SPOIL),
        Preset(
            "rugby", "🏉", "Rugby", SPORT,
            listOf("Top 14", "XV de France", "Six Nations", "Champions Cup", "Stade Toulousain", "#Top14"),
            SPORT_SPOIL,
        ),
        Preset(
            "f1", "🏎️", "Formule 1", SPORT,
            listOf(
                "Formule 1", "F1", "#F1", "Grand Prix", "GP de", "Verstappen", "Leclerc", "Hamilton",
                "Norris", "Piastri", "Gasly", "Hadjar", "Ocon",
            ),
            SPORT_SPOIL,
        ),
        Preset(
            "tennis", "🎾", "Tennis", SPORT,
            listOf(
                "ATP", "WTA", "Roland-Garros", "Wimbledon", "US Open", "Open d'Australie", "Masters 1000",
                "Coupe Davis", "Sinner", "Alcaraz", "Djokovic",
            ),
            SPORT_SPOIL,
        ),
        Preset(
            "nba", "🏀", "NBA", SPORT,
            listOf("NBA", "Wembanyama", "Wemby", "Spurs", "Lakers", "Celtics", "Warriors", "Knicks"),
            SPORT_SPOIL,
        ),
        Preset(
            "cyclisme", "🚴", "Cyclisme", SPORT,
            listOf("Tour de France", "maillot jaune", "Giro", "Vuelta", "Pogačar", "Vingegaard", "Evenepoel"),
            SPORT_SPOIL,
        ),
        Preset("ufc", "🥊", "MMA / UFC", SPORT, listOf("UFC", "MMA", "PFL", "Ciryl Gane"), SPORT_SPOIL),
    )

    /** Boucliers présents au premier lancement. */
    fun defaultShields(): List<Shield> = listOf(all.first { it.id == "starac" }.toShield())
}
