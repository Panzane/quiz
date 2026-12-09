package com.panzane.quiz.game

import java.text.Normalizer

enum class Category(val label: String, val emoji: String, val prompt: String) {
    CULTURE("Culture générale", "🧠", ""),
    COLLEGE("Niveau collège", "🎒", ""),
    FILMS("Films en consonnes", "🎬", "Quel est ce film ?"),
    QUEBEC("Films québécois", "⚜️", "Quel est le titre de ce film en France ?"),
    ACTORS("Filmographies", "🎭", "Quel acteur ou actrice a joué dans ces films ?"),
    FRAMES("Film en 3 images", "🎞️", "Quel est ce film ?"),
    CLIPS("Extrait de film", "📽️", "Quel est ce film ?"),
    FLAGS("Drapeaux", "🏳️", "À quel pays appartient ce drapeau ?"),
    SHAPES("Formes de pays", "🗺️", "Quel est ce pays ?"),
    BLINDTEST("Blindtest", "🎵", "Trouvez le titre ou l'artiste"),
}

/**
 * Une question, quelle que soit sa catégorie : [text] est la consigne, [clue] un indice en grand
 * (titre en consonnes), [items] une liste affichée sous la consigne (filmographie),
 * [image] une image servie par le téléphone hôte, [frames] des images de film (TMDB) dévoilées une à une,
 * [video] un extrait de film (YouTube) joué par la TV, [trackId] un morceau Deezer.
 */
data class Question(
    val category: Category,
    val text: String,
    val answer: String,
    val clue: String? = null,
    val items: List<String> = emptyList(),
    val image: String? = null,
    val frames: List<String> = emptyList(),
    val video: Video? = null,
    val trackId: Long? = null,
)

/** Un film et trois de ses images, pour la catégorie « Film en 3 images ». */
data class FilmFrames(val title: String, val images: List<String>)

/** Vidéo YouTube [youtubeId], lue à partir de [start] secondes. */
data class Video(val youtubeId: String, val start: Int)

/** Un film et un extrait vidéo, pour la catégorie « Extrait de film ». */
data class FilmClip(val title: String, val video: Video)

/** Contenus chargés en ligne au lancement de la partie (vides si la catégorie n'est pas cochée). */
data class Online(
    val songs: List<Song> = emptyList(),
    val frames: List<FilmFrames> = emptyList(),
    val clips: List<FilmClip> = emptyList(),
)

/** Un morceau de blindtest, avec son extrait (lien valable environ 15 minutes). */
data class Song(val id: Long, val title: String, val artist: String, val preview: String)

/** Titre d'un film réduit à ses consonnes, sans espaces : « Le Roi lion » -> « LRLN ». */
fun consonants(title: String): String {
    val plain = Normalizer.normalize(title, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        .replace("œ", "oe").replace("Œ", "OE").replace("æ", "ae").replace("Æ", "AE")
    return plain.uppercase()
        .replace(Regex("[AEIOUY]"), "")
        .replace(Regex("[^A-Z0-9]+"), "")
}

object QuestionBank {

    /** Nombre de questions disponibles dans une catégorie (hors blindtest et films en images, chargés en ligne). */
    fun available(category: Category): Int = when (category) {
        Category.CULTURE -> culture.size
        Category.COLLEGE -> SchoolQuestions.all.size
        Category.FILMS -> films.size
        Category.QUEBEC -> quebecFilms.size
        Category.ACTORS -> actors.size
        Category.FLAGS -> countries.size
        Category.SHAPES -> countries.count { it.hasShape }
        Category.BLINDTEST -> MAX_BLINDTEST
        Category.FRAMES, Category.CLIPS -> MAX_QUESTIONS_ONLINE
    }

    /**
     * Tire [count] questions réparties équitablement entre les [categories], puis les mélange.
     * Une catégorie qui manque de questions laisse sa place aux autres.
     */
    fun draw(categories: Set<Category>, count: Int, online: Online): List<Question> {
        val pools = categories.associateWith { pool(it, online).shuffled().toMutableList() }
            .filterValues { it.isNotEmpty() }
            .toMutableMap()
        val picked = mutableListOf<Question>()
        val order = pools.keys.shuffled()
        var i = 0
        while (picked.size < count && pools.isNotEmpty()) {
            val category = order[i++ % order.size]
            val pool = pools[category] ?: continue
            picked += pool.removeAt(0)
            if (pool.isEmpty()) pools.remove(category)
        }
        return picked.shuffled()
    }

    private fun pool(category: Category, online: Online): List<Question> = when (category) {
        Category.CULTURE -> culture
        Category.COLLEGE -> SchoolQuestions.all
        Category.FILMS -> films.map { Question(Category.FILMS, Category.FILMS.prompt, it, clue = consonants(it)) }
        Category.QUEBEC -> quebecFilms.map { Question(Category.QUEBEC, Category.QUEBEC.prompt, it.france, clue = it.quebec) }
        Category.ACTORS -> actors.map { Question(Category.ACTORS, Category.ACTORS.prompt, it.name, items = it.films) }
        Category.FLAGS -> countries.map { Question(Category.FLAGS, Category.FLAGS.prompt, it.name, image = "/img/flags/${it.code}.svg") }
        Category.SHAPES -> countries.filter { it.hasShape }
            .map { Question(Category.SHAPES, Category.SHAPES.prompt, it.name, image = "/img/shapes/${it.code}.svg") }
        Category.FRAMES -> online.frames.map { Question(Category.FRAMES, Category.FRAMES.prompt, it.title, frames = it.images) }
        Category.CLIPS -> online.clips.map { Question(Category.CLIPS, Category.CLIPS.prompt, it.title, video = it.video) }
        Category.BLINDTEST -> online.songs.take(MAX_BLINDTEST)
            .map { Question(Category.BLINDTEST, Category.BLINDTEST.prompt, "${it.title} — ${it.artist}", trackId = it.id) }
    }

    private const val MAX_BLINDTEST = 50
    private const val MAX_QUESTIONS_ONLINE = 50

    private fun q(text: String, answer: String) = Question(Category.CULTURE, text, answer)

    val culture = listOf(
        q("Quelle est la capitale de l'Australie ?", "Canberra"),
        q("Combien de cœurs possède une pieuvre ?", "Trois"),
        q("Quel peintre a réalisé « La Nuit étoilée » ?", "Vincent van Gogh"),
        q("En quelle année l'homme a-t-il marché sur la Lune pour la première fois ?", "1969"),
        q("Quel est le plus grand océan du monde ?", "L'océan Pacifique"),
        q("Quel élément chimique a pour symbole « Fe » ?", "Le fer"),
        q("Qui a écrit « Les Misérables » ?", "Victor Hugo"),
        q("Quelle planète est surnommée la planète rouge ?", "Mars"),
        q("Dans quel pays se trouve le Machu Picchu ?", "Le Pérou"),
        q("Quel est l'os le plus long du corps humain ?", "Le fémur"),
        q("Combien de touches compte un piano standard ?", "88"),
        q("Quel compositeur, devenu sourd, a composé la « Neuvième Symphonie » avec l'« Hymne à la joie » ?", "Ludwig van Beethoven"),
        q("Quel est le plus haut sommet des Alpes ?", "Le mont Blanc"),
        q("Quel est l'animal terrestre le plus rapide ?", "Le guépard"),
        q("De quel pays la paella est-elle originaire ?", "L'Espagne"),
        q("Quel gaz les plantes absorbent-elles pour la photosynthèse ?", "Le dioxyde de carbone (CO₂)"),
        q("Combien de côtés compte un hexagone ?", "Six"),
        q("Qui a peint « La Joconde » ?", "Léonard de Vinci"),
        q("Quelle est la monnaie du Japon ?", "Le yen"),
        q("Quelle est la capitale du Canada ?", "Ottawa"),
        q("Quel est le plus long fleuve de France ?", "La Loire"),
        q("Combien de joueurs une équipe de football aligne-t-elle sur le terrain ?", "11"),
        q("Quel élément chimique a pour symbole « Au » ?", "L'or"),
        q("Qui a peint « Guernica » ?", "Pablo Picasso"),
        q("Quelle est la plus grande planète du système solaire ?", "Jupiter"),
        q("Combien de jours compte une année bissextile ?", "366"),
        q("En quelle année a eu lieu la prise de la Bastille ?", "1789"),
        q("Qui a écrit « Le Petit Prince » ?", "Antoine de Saint-Exupéry"),
        q("Quelle est la capitale du Brésil ?", "Brasília"),
        q("Combien de pattes a une araignée ?", "Huit"),
        q("Quel est le plus grand désert chaud du monde ?", "Le Sahara"),
        q("Quel instrument mesure la pression atmosphérique ?", "Le baromètre"),
        q("Qui a découvert la pénicilline ?", "Alexander Fleming"),
        q("Combien de cordes a une guitare classique ?", "Six"),
        q("Quel est le plus petit pays du monde ?", "Le Vatican"),
        q("Dans quelle ville se trouve la statue du Christ Rédempteur ?", "Rio de Janeiro"),
        q("Quelle est la langue officielle du Brésil ?", "Le portugais"),
        q("Combien de minutes dure un match de football, hors prolongations ?", "90 minutes"),
        q("Qui a composé « Les Quatre Saisons » ?", "Antonio Vivaldi"),
        q("Quel organe produit l'insuline ?", "Le pancréas"),
        q("Combien de dents compte la dentition complète d'un adulte ?", "32"),
        q("Quel célèbre détective a été créé par Arthur Conan Doyle ?", "Sherlock Holmes"),
        q("Quelle est la capitale de la Turquie ?", "Ankara"),
        q("Quel métal est liquide à température ambiante ?", "Le mercure"),
        q("Combien de couleurs compte traditionnellement un arc-en-ciel ?", "Sept"),
        q("Qui a été le premier président de la Ve République ?", "Charles de Gaulle"),
        q("Quelle est la capitale de l'Égypte ?", "Le Caire"),
        q("Dans quel pays se trouve la tour de Pise ?", "L'Italie"),
        q("Quel animal est le symbole du WWF ?", "Le panda géant"),
        q("Comment s'appelle la galaxie dans laquelle se trouve la Terre ?", "La Voie lactée"),
        q("Combien d'États composent les États-Unis ?", "50"),
        q("Qui a écrit « Roméo et Juliette » ?", "William Shakespeare"),
        q("Quel est le plus grand mammifère du monde ?", "La baleine bleue"),
        q("Quelle est la capitale du Portugal ?", "Lisbonne"),
        q("Qui a formulé la théorie de la relativité ?", "Albert Einstein"),
        q("Quel est le plus haut sommet du monde ?", "L'Everest"),
        q("Dans quel sport utilise-t-on un volant ?", "Le badminton"),
        q("Comment s'appelait le navire du commandant Cousteau ?", "La Calypso"),
        q("Quelle est la capitale de la Norvège ?", "Oslo"),
        q("Combien de secondes y a-t-il dans une heure ?", "3 600"),
        q("Qui a écrit « Germinal » ?", "Émile Zola"),
        q("Quelle est la plus grande île du monde ?", "Le Groenland"),
        q("Quel est le plus grand pays du monde par sa superficie ?", "La Russie"),
        q("Combien de pièces compte un jeu d'échecs au début d'une partie ?", "32"),
        q("De quoi se nourrit principalement le panda géant ?", "De bambou"),
        q("Dans quelle ville se trouve le musée du Prado ?", "Madrid"),
        q("En quelle année est tombé le mur de Berlin ?", "1989"),
        q("Qui a réalisé le film « Titanic » sorti en 1997 ?", "James Cameron"),
        q("Quel animal est l'un des symboles de la France ?", "Le coq"),
        q("Quelle est la capitale de l'Argentine ?", "Buenos Aires"),
        q("Combien de joueurs une équipe de basket aligne-t-elle sur le terrain ?", "Cinq"),
        q("Quel est le gaz le plus abondant dans l'atmosphère terrestre ?", "L'azote"),
        q("Quel chanteur a sorti l'album « Thriller » ?", "Michael Jackson"),
        q("Combien de symphonies Beethoven a-t-il composées ?", "Neuf"),
        q("Quelle ville est surnommée la « Ville lumière » ?", "Paris"),
        q("Quelle est la capitale de la Suède ?", "Stockholm"),
        q("Qui a été le premier homme à marcher sur la Lune ?", "Neil Armstrong"),
        q("Qui a écrit la fable « Le Corbeau et le Renard » ?", "Jean de La Fontaine"),
        q("Quel pays a remporté la Coupe du monde de football 2018 ?", "La France"),
        q("Dans quel pays se trouve Marrakech ?", "Le Maroc"),
        q("Quelle est la capitale de la Grèce ?", "Athènes"),
        q("Quelle planète est la plus proche du Soleil ?", "Mercure"),
        q("Qui a peint le plafond de la chapelle Sixtine ?", "Michel-Ange"),
        q("Combien de côtés compte un octogone ?", "Huit"),
        q("Quel personnage de dessin animé vit dans un ananas sous la mer ?", "Bob l'éponge"),
        q("Quelle est la capitale de l'Irlande ?", "Dublin"),
        q("En quelle année a commencé la Première Guerre mondiale ?", "1914"),
        q("Comment s'appelle le célèbre plombier moustachu de Nintendo ?", "Mario"),
        q("Quelle est la monnaie du Royaume-Uni ?", "La livre sterling"),
        q("Quelle distance parcourt-on lors d'un marathon ?", "42,195 km"),
        q("Quel savant a énoncé la loi de la gravitation universelle ?", "Isaac Newton"),
        q("Quelle est la capitale du Mexique ?", "Mexico"),
        q("Dans quelle ville se trouve la Sagrada Família ?", "Barcelone"),
        q("Quel oiseau pond les plus gros œufs ?", "L'autruche"),
    )

    val films = listOf(
        "Titanic", "Le Roi lion", "Avatar", "Star Wars", "Retour vers le futur", "Jurassic Park",
        "Le Seigneur des anneaux", "Harry Potter", "Les Dents de la mer", "Indiana Jones", "Le Parrain",
        "Pulp Fiction", "Forrest Gump", "Matrix", "Gladiator", "Inception", "Interstellar",
        "Le Fabuleux Destin d'Amélie Poulain", "Intouchables", "Bienvenue chez les Ch'tis", "Les Visiteurs",
        "Le Dîner de cons", "La Grande Vadrouille", "Astérix et Obélix : Mission Cléopâtre",
        "Le Père Noël est une ordure", "Les Bronzés font du ski", "OSS 117 : Le Caire, nid d'espions", "Taxi",
        "Le Grand Bleu", "Léon", "Le Cinquième Élément", "La Haine", "Les Choristes",
        "Qu'est-ce qu'on a fait au Bon Dieu ?", "La Cité de la peur", "Le Corniaud", "Les Tontons flingueurs",
        "La Vérité si je mens !", "Camping", "Brice de Nice", "Le Prénom", "La La Land", "Le Loup de Wall Street",
        "Le Silence des agneaux", "Shining", "Psychose", "Les Évadés", "Fight Club", "Le Pianiste",
        "La Liste de Schindler", "Il faut sauver le soldat Ryan", "Rocky", "Rambo", "Terminator", "Alien",
        "SOS Fantômes", "Toy Story", "Le Monde de Nemo", "Shrek", "Les Indestructibles", "Ratatouille",
        "Là-haut", "Vice-versa", "La Reine des neiges", "Coco", "Aladdin", "La Belle et la Bête",
        "Blanche-Neige et les Sept Nains", "Cendrillon", "Le Livre de la jungle", "Mulan", "Pocahontas", "Bambi",
        "Dumbo", "Pinocchio", "Peter Pan", "Les 101 Dalmatiens", "Le Bossu de Notre-Dame", "Hercule", "Tarzan",
        "Raiponce", "Vaiana", "Zootopie", "Moi, moche et méchant", "L'Âge de glace", "Madagascar", "Kung Fu Panda",
        "Spider-Man", "Batman", "Iron Man", "Avengers", "Black Panther", "Joker", "Les Gardiens de la Galaxie",
        "Pirates des Caraïbes", "Mission impossible", "Skyfall", "Casino Royale", "Le Diable s'habille en Prada",
        "Mamma Mia !", "Grease", "Dirty Dancing", "Pretty Woman", "Ghost", "Top Gun", "Men in Black",
        "Independence Day", "Armageddon", "Pearl Harbor", "Mad Max", "Gravity", "Barbie", "Oppenheimer", "Dune",
        "Le Comte de Monte-Cristo", "Bohemian Rhapsody", "Slumdog Millionaire", "The Artist", "Le Hobbit",
        "Kill Bill", "Django Unchained", "Les Aristochats", "La Môme", "Les Petits Mouchoirs", "Le Sens de la fête",
        "Babysitting", "Rien à déclarer", "Les Minions", "Le Petit Nicolas", "Le Grinch",
    )
}
