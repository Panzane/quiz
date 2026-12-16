# Panzane Quiz

Quiz multijoueur sur TV : les questions s'affichent sur la télé, chaque joueur buzze depuis son téléphone.

## Principe

- **Un seul téléphone Android installe l'appli** : le téléphone hôte. Il sert de serveur pour la partie et c'est le **maître du jeu (MJ)** : il ne joue pas, il valide les réponses.
- **La TV** (Smart TV ou Nvidia Shield) ouvre dans son navigateur l'adresse affichée par l'hôte, par exemple `192.168.1.20:8080/tv`.
- **Les joueurs** scannent le QR code affiché sur la TV : une page buzzer s'ouvre dans leur navigateur (Android ou iPhone, rien à installer).
- Tous les appareils doivent être sur le même wifi. Certains réseaux (hôtels, wifi invités) bloquent les échanges entre appareils.

## Catégories

Le MJ coche les catégories de la partie ; les questions sont réparties entre elles puis mélangées.

- 🧠 **Culture générale** : une centaine de questions.
- 🎒 **Niveau collège** : environ 200 questions de maths, géographie, histoire, sciences et français, mélangées.
- 🎬 **Films en consonnes** : le titre d'un film sans ses voyelles ni ses espaces (« JRSSCPRK »).
- ⚜️ **Films québécois** : le titre d'un film au Québec, il faut trouver son titre en France (« Rapides et dangereux » → « Fast and Furious »).
- 🎭 **Filmographies** : quatre films d'un acteur ou d'une actrice, il faut trouver qui c'est.
- 🎞️ **Film en 3 images** : trois images d'un film apparaissent une à une sur la TV au fil du chrono (TMDB).
- 📽️ **Extrait de film** : un extrait (ou à défaut une bande-annonce), de préférence en VF, joué dans un cadre sur la TV (YouTube via TMDB).
  La vidéo se met en pause quand un joueur buzze.
- 🏳️ **Drapeaux** et 🗺️ **Formes de pays** : environ 120 pays connus.
- 🎵 **Blindtest** : extraits de 30 s de Deezer, joués par la TV. Trouver le titre ou l'artiste suffit.
  Thèmes : tubes du moment, années 80 à 2010, variété française, rap français, rock, Disney.

Le blindtest et les catégories de films en ligne (3 images, extrait) nécessitent internet sur le téléphone hôte et la TV.
Les navigateurs bloquent le son tant qu'on n'a pas appuyé sur la page : dans le salon, la TV demande d'appuyer une fois sur OK, ce qui suffit pour toute la partie. Sans cet appui, les extraits vidéo démarrent sans le son et la TV rappelle d'appuyer sur OK.
Les films en ligne sont tirés des films les plus connus sur TMDB, plus des films français « tous publics » ou « -12 ans ».

## Déroulement (buzzer libre)

1. Le MJ choisit les catégories, la durée du chrono (15 s par défaut, de 5 à 60 s) et le nombre de questions, puis crée la partie.
   Les joueurs rejoignent (10 maximum) et le MJ lance.
2. Chaque question s'affiche sur la TV et les téléphones, et le chrono démarre. Le MJ voit la réponse attendue sur son téléphone.
3. Le premier qui buzze a la main et répond à l'oral : le chrono se met en pause.
   - **Juste** : +1 point, la réponse s'affiche sur la TV et la question suivante arrive après 5 s.
   - **Faux** : le joueur ne peut plus buzzer pendant 5 s et le chrono repart là où il s'était arrêté.
4. Si le chrono arrive à zéro (ou si le MJ passe la question), la réponse s'affiche et on passe à la suite.
   Classement final à la fin.

**Équité des buzz** : chaque téléphone mesure en continu son délai réseau. Des buzz quasi simultanés (à 150 ms près)
sont départagés selon l'instant réel de l'appui, ce qui évite d'avantager les téléphones les plus proches du wifi. Le chrono s'arrête à l'instant de l'appui.

## Sources des données

- Silhouettes des pays : [Natural Earth](https://www.naturalearthdata.com/) (domaine public), via [world-atlas](https://github.com/topojson/world-atlas).
  Générées par `tools/shapes.py` à partir de la liste `tools/countries.py` (qui produit aussi `game/Countries.kt`).
- Drapeaux : [flag-icons](https://github.com/lipis/flag-icons) (licence MIT).
- Musiques : [API publique Deezer](https://developers.deezer.com/api), playlists éditoriales.
- Films (images et vidéos) : [API TMDB](https://www.themoviedb.org/), vidéos hébergées sur YouTube.
  Ce produit utilise l'API TMDB mais n'est ni approuvé ni certifié par TMDB.
- Questions, films québécois et filmographies : écrits à la main dans `game/`.

## Stack

- Kotlin, Jetpack Compose (Material 3) pour l'appli hôte
- Ktor (serveur CIO + WebSocket) embarqué dans l'appli, ZXing pour les QR codes
- Pages web en HTML/JS sans dépendance : `app/src/main/assets/player.html` (buzzer) et `tv.html` (écran TV)

```
app/src/main/java/com/panzane/quiz/
├── data/   Accès à Deezer (blindtest) et à TMDB (films en images et extraits)
├── game/   Règles du jeu (QuizGame), catégories et questions, pays, ViewModel
├── net/    Serveur local, protocole échangé avec les pages, service au premier plan
└── ui/     Écrans de l'appli hôte
```

## Build

Prérequis : JDK 17 et SDK Android (platform 35).

Les catégories de films en ligne ont besoin d'une clé d'API TMDB (gratuite, sur themoviedb.org), à mettre hors du dépôt
dans `~/.gradle/gradle.properties` : `TMDB_API_KEY=…`. Sans clé, l'appli fonctionne mais ces deux catégories refusent de se lancer.

```bash
./gradlew assembleDebug    # APK dans app/build/outputs/apk/debug/
./gradlew installDebug     # installe sur un téléphone branché en débogage USB
```

Compatible Android 8 et plus (Android 17 compris).
