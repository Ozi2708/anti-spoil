# 🛡️ Anti-Spoil

Appli Android qui cache les spoils (Star Academy, Miss France, foot, F1…) **par-dessus toutes tes applis** : X, Instagram, YouTube, Chrome, Google Discover, WhatsApp… et dans les notifications.

## Installer sur le téléphone

1. Sur ton téléphone, ouvre : **https://github.com/Ozi2708/anti-spoil/releases/latest/download/AntiSpoil.apk**
2. Ouvre le fichier téléchargé → autorise Chrome à installer des applis si Android le demande.
3. Si Play Protect affiche un avertissement : « Plus de détails » → « Installer quand même » (normal pour une appli perso qui utilise l'accessibilité).
4. Ouvre Anti-Spoil et suis les 2 étapes affichées :
   - **Accessibilité** → « Applis téléchargées » → Anti-Spoil → activer.
   - Interrupteur grisé ? **Infos de l'appli → ⋮ → « Autoriser les paramètres restreints »**, puis recommence.
5. (Conseillé) Autorise l'accès aux notifications, et ajoute la tuile « Anti-Spoil » dans tes réglages rapides.

Pour mettre à jour : retélécharge le même lien et installe par-dessus (tes réglages sont conservés).

## Comment ça marche

- Un **service d'accessibilité** lit le texte affiché à l'écran et le compare à tes boucliers.
- Quand un sujet est repéré, un **cache** se pose dessus (toute la publication si l'option est active). Tu peux toujours scroller à travers ; la pastille **👁 Voir** (2 touches) révèle le contenu.
- Les **notifications** qui spoilent sont retirées et gardées dans « Notifications masquées ».
- Deux modes par bouclier : **Tout masquer** (dès que le sujet apparaît) ou **Seulement les résultats** (sujet + mot comme « éliminé », « gagne », ou un score 2-1).
- Tout reste sur le téléphone, rien n'est envoyé.

## Limites connues (V1)

- Le texte incrusté dans les images (miniatures, visuels de score) n'est pas lu : l'option « Masquer toute la publication » compense en cachant le post entier quand son texte parle du sujet.
- En scroll très rapide, un élément peut apparaître une fraction de seconde avant son cache.
- Quelques applis exposent mal leur texte (certains jeux, vidéos plein écran).

## Développement

Kotlin + Jetpack Compose, minSdk 30. Chaque push sur `main` compile l'APK via GitHub Actions et publie une Release.
