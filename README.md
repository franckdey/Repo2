# FD Scan

Scanner de documents pour Android : une ou plusieurs pages, recadrage et redressement automatiques,
orientation détectée d'après le contenu, lampe à intensité réglable, et sorties cumulables.

## Fonctions

**Prise de vue**
- « Nouveau scan » ouvre le scanner de documents de Google (ML Kit, services Google Play, sur l'appareil) :
  détection de la feuille par apprentissage automatique, même blanc sur blanc ; pages renvoyées déjà recadrées.
- « Appareil photo FD Scan » garde la prise de vue propre à l'appli (lampe réglable, détection ci-dessous).
- Détection des bords de la feuille en direct (contour affiché sur l'aperçu), capture automatique quand l'image est stable (option).
- Recadrage et correction de perspective automatiques quand la photo n'est pas prise bien en face ; ajustement manuel des 4 coins possible.
- Orientation déterminée par la lecture du texte (0/90/180/270°), indépendamment de la façon dont le téléphone est tenu.
- Lampe avec réglage d'intensité : vrai dosage de la torche sur les téléphones qui le permettent (Android 15+), sinon le réglage atténue l'exposition pour éviter les reflets.
- Mise au point au toucher, capture pleine résolution (~12 Mpx), import de photos existantes.

**Révision**
- Filtres : Original, Couleur + (fond blanchi, ombres supprimées), Gris, Noir & blanc ; pour une page ou toutes.
- Pivoter, réordonner, supprimer, ajouter des pages.

**Sorties (cumulables)**
- PDF haute qualité (3 niveaux), cherchable grâce au texte reconnu (OCR sur l'appareil, sans Internet), format A4, Lettre ou taille du document.
- Impression immédiate (service d'impression Android : toute imprimante Wi-Fi / Mopria / marque).
- Enregistrement dans un dossier choisi à la demande (ou dossier par défaut mémorisé).
- Envoi par e-mail avec destinataires, objet et message préremplis (modifiables dans les réglages).
- Partage vers n'importe quelle appli, images JPEG, copie du texte reconnu.
- Manuscrit détecté : proposition d'une version Word (.docx) pour du texte, Excel (.xlsx) pour un tableau.
- Tout document créé reste 10 jours dans « Récents » (enregistré ou non) pour être renvoyé, imprimé ou enregistré ; purge automatique ensuite.
- « Modifier » rouvre un document des Récents (photos d'origine gardées 10 jours) pour reprendre le cadrage, la rotation, le filtre ou l'ordre des pages ; le nouveau document remplace l'ancien.

## Tests

`./gradlew testDebugUnitTest` lance les tests de `app/src/test/` (JVM + Robolectric, sans téléphone) :
PDF (structure, table xref, formats, couche de texte), Word/Excel (XML valide, nombres, noms de feuilles),
réglages et noms de fichier, documents récents et purge à 10 jours, analyse texte/tableau, ordre des coins.

Le workflow `.github/workflows/ci.yml` les lance sur chaque branche et chaque pull request, avec le lint
et la compilation de l'APK de publication. Les contrôles **Tests unitaires** et **Compilation et lint**
sont ceux à exiger dans la protection de la branche `main`.

## Compilation

Le workflow GitHub Actions (`.github/workflows/build.yml`) compile l'APK à chaque push sur `main`
et le publie dans les *Releases* du dépôt. En local : Android Studio, ou `./gradlew assembleRelease`.

L'APK est signé avec la clé de `keystore/` pour que les mises à jour s'installent par-dessus la version précédente.

**Mise à jour intégrée** (à partir de la 1.0.3) : la Release contient aussi `version.json`. Au lancement, l'appli lit
`https://github.com/franckdey/Repo2/releases/latest/download/version.json` ; si la version est plus récente,
l'accueil propose « Installer » (téléchargement de l'APK puis confirmation Android).
