package com.panzane.quiz.game

data class Question(val text: String, val answer: String)

/** Questions de démonstration du prototype ; elles seront remplacées par l'éditeur, l'import et l'IA. */
val demoQuestions = listOf(
    Question("Quelle est la capitale de l'Australie ?", "Canberra"),
    Question("Combien de cœurs possède une pieuvre ?", "Trois"),
    Question("Quel peintre a réalisé « La Nuit étoilée » ?", "Vincent van Gogh"),
    Question("En quelle année l'homme a-t-il marché sur la Lune pour la première fois ?", "1969"),
    Question("Quel est le plus grand océan du monde ?", "L'océan Pacifique"),
    Question("Quel élément chimique a pour symbole « Fe » ?", "Le fer"),
    Question("Qui a écrit « Les Misérables » ?", "Victor Hugo"),
    Question("Combien de joueurs une équipe de rugby à XV aligne-t-elle sur le terrain ?", "15"),
    Question("Quelle planète est surnommée la planète rouge ?", "Mars"),
    Question("Dans quel pays se trouve le Machu Picchu ?", "Le Pérou"),
    Question("Quel est l'os le plus long du corps humain ?", "Le fémur"),
    Question("Combien de touches compte un piano standard ?", "88"),
    Question("Quel compositeur, devenu sourd, a composé la « Neuvième Symphonie » avec l'« Hymne à la joie » ?", "Ludwig van Beethoven"),
    Question("Quel est le plus haut sommet des Alpes ?", "Le mont Blanc"),
    Question("Quel est l'animal terrestre le plus rapide ?", "Le guépard"),
    Question("De quel pays la paella est-elle originaire ?", "L'Espagne"),
    Question("Quel gaz les plantes absorbent-elles pour la photosynthèse ?", "Le dioxyde de carbone (CO₂)"),
    Question("Combien de côtés compte un hexagone ?", "Six"),
    Question("Qui a peint « La Joconde » ?", "Léonard de Vinci"),
    Question("Quelle est la monnaie du Japon ?", "Le yen"),
)
