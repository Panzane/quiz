# Panzane Quiz

Quiz multijoueur sur TV : les questions s'affichent sur la télé, chaque joueur buzze depuis son téléphone.

## Principe

- **Un seul téléphone Android installe l'appli** : le téléphone hôte. Il sert de serveur pour la partie, et son propriétaire joue aussi.
- **La TV** (Smart TV ou Nvidia Shield) ouvre dans son navigateur l'adresse affichée par l'hôte, par exemple `192.168.1.20:8080/tv`.
- **Les joueurs** scannent le QR code affiché sur la TV : une page buzzer s'ouvre dans leur navigateur (Android ou iPhone, rien à installer).
- Tous les appareils doivent être sur le même wifi. Certains réseaux (hôtels, wifi invités) bloquent les échanges entre appareils.

## Déroulement (V1 : buzzer libre)

1. L'hôte crée la partie, les joueurs rejoignent (10 maximum, hôte compris), l'hôte lance.
2. La question s'affiche sur la TV et les téléphones. Le premier qui buzze a la main et répond à l'oral.
3. L'hôte appuie sur **Juste** (+1 point) ou **Faux** : le joueur est bloqué et les autres peuvent buzzer à nouveau.
   En cas de doute, « Révéler la réponse » l'affiche sur la TV avant de trancher ; la question s'arrête alors.
4. Si personne ne trouve, « Révéler la réponse » clôt la question. Classement final à la fin.

L'hôte ne voit jamais la réponse avant qu'elle soit révélée sur la TV.

**Équité des buzz** : chaque téléphone mesure en continu son délai réseau. Des buzz quasi simultanés (à 150 ms près)
sont départagés selon l'instant réel de l'appui, ce qui supprime l'avantage du téléphone hôte (sans délai réseau).

## Stack

- Kotlin, Jetpack Compose (Material 3) pour l'appli hôte
- Ktor (serveur CIO + WebSocket) embarqué dans l'appli, ZXing pour les QR codes
- Pages web en HTML/JS sans dépendance : `app/src/main/assets/player.html` (buzzer) et `tv.html` (écran TV)

```
app/src/main/java/com/panzane/quiz/
├── game/   Règles du jeu (QuizGame), questions de démonstration, ViewModel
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
