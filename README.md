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
- 🎬 **Films en consonnes** : le titre d'un film sans ses voyelles ni ses espaces (« JRSSCPRK »).
- 🏳️ **Drapeaux** et 🗺️ **Formes de pays** : environ 120 pays connus.
- 🎵 **Blindtest** : extraits de 30 s de Deezer, joués par la TV (appuyer une fois sur OK sur la page TV pour autoriser le son).
  Thèmes : tubes du moment, années 80 à 2010, variété française, rap français, rock, Disney. Trouver le titre ou l'artiste suffit.
  Nécessite internet sur le téléphone hôte et la TV.

## Déroulement (buzzer libre)

1. Le MJ choisit les catégories, la durée du chrono (15 s par défaut, de 5 à 60 s) et le nombre de questions, puis crée la partie.
   Les joueurs rejoignent (10 maximum) et le MJ lance.
2. Chaque question s'affiche sur la TV et les téléphones, et le chrono démarre. Le MJ voit la réponse attendue sur son téléphone.
3. Le premier qui buzze a la main et répond à l'oral : le chrono se met en pause.
   - **Juste** : +1 point, la réponse s'affiche sur la TV et la question suivante arrive après 5 s.
   - **Faux** : le joueur est bloqué pour cette question et le chrono repart là où il s'était arrêté.
4. Si le chrono arrive à zéro (ou si le MJ passe la question), la réponse s'affiche et on passe à la suite.
   Classement final à la fin.

**Équité des buzz** : chaque téléphone mesure en continu son délai réseau. Des buzz quasi simultanés (à 150 ms près)
sont départagés selon l'instant réel de l'appui, ce qui évite d'avantager les téléphones les plus proches du wifi. Le chrono s'arrête à l'instant de l'appui.

## Sources des données

- Silhouettes des pays : [Natural Earth](https://www.naturalearthdata.com/) (domaine public), via [world-atlas](https://github.com/topojson/world-atlas).
  Générées par `tools/shapes.py` à partir de la liste `tools/countries.py` (qui produit aussi `game/Countries.kt`).
- Drapeaux : [flag-icons](https://github.com/lipis/flag-icons) (licence MIT).
- Musiques : [API publique Deezer](https://developers.deezer.com/api), playlists éditoriales.

## Stack

- Kotlin, Jetpack Compose (Material 3) pour l'appli hôte
- Ktor (serveur CIO + WebSocket) embarqué dans l'appli, ZXing pour les QR codes
- Pages web en HTML/JS sans dépendance : `app/src/main/assets/player.html` (buzzer) et `tv.html` (écran TV)

```
app/src/main/java/com/panzane/quiz/
├── data/   Accès à Deezer et thèmes du blindtest
├── game/   Règles du jeu (QuizGame), catégories et questions, pays, ViewModel
├── net/    Serveur local, protocole échangé avec les pages, service au premier plan
└── ui/     Écrans de l'appli hôte
```

## Build

Prérequis : JDK 17 et SDK Android (platform 35).

```bash
./gradlew assembleDebug    # APK dans app/build/outputs/apk/debug/
./gradlew installDebug     # installe sur un téléphone branché en débogage USB
```

Compatible Android 8 et plus (Android 17 compris).
