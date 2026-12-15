# Architecture approuvée — mise en œuvre des phases 2 et 3

> **Addendum propriétaire — interactions et identité (4 décembre 2026).** Cet addendum actualise les décisions d'interface et de données ci-dessous. Le code est organisé sous forme de deux JAR Gradle dans le même dépôt, Toolkit indépendant et Musicians dépendant de Toolkit.

## Interfaces et données de personnage approuvées

- Les interactions d'assignation et de conversation sont des écrans Minecraft client, avec des actions transmises par payload NeoForge et validées côté serveur. Aucun flux de chat ou « clic droit une deuxième fois » ne constitue le parcours d'acceptation.
- Le lit Musician reste le bloc rouge à deux parties déjà accepté. Son modèle monde, ses dimensions et son apparence ne sont pas modifiés pour ce chantier; le modèle d'item utilise le modèle vanilla du lit rouge. Les clics sur tête et pied sont normalisés vers la même position canonique.
- Le serveur fournit à la fenêtre de lit les musiciens recrutés du groupe du joueur. Assignation, libération, changement et occupation sont revérifiés côté serveur, ainsi que la distance, le chunk chargé et l'état du bloc.
- Un visiteur reçoit un profil parmi 20 à sa création. Son identifiant et Guitar/Bass/Piano/Drums sont persistés avec l'entité et ne sont pas reroulés au chargement ni au recrutement. Les réponses client ne font qu'afficher les clés renvoyées par le serveur; le serveur choisit les réponses de profil et de compétence.
- Les compétences progressent par la pratique réelle : l'XP est gagnée selon les ticks de séance et fait progresser la compétence persistée. Les notes et les animations ne donnent pas d'XP directement.
- Le cycle de pratique partagé arrête les séances à fatigue 40 et les reprend à 20; la récupération éveillée ou en sommeil retire 1 point par 40 ticks (récupération éveillée avec Rest ≥ 16). Les goals Guitar et piano/batterie demandent une mise à jour chaque tick serveur, afin que la fatigue, l'XP et le quota correspondent au temps monde réel. Un quota persistant de 2 000 ticks actifs par jour Minecraft est partagé entre Guitar, Piano et Drums, dédupliqué par game tick et réarmé seulement au-delà du jour persistant le plus récent. Approche, repos et chunks déchargés ne sont pas comptés. Ces réglages/tests du cycle répétable sont dans le snapshot en cours et leur validation automatisée reste en attente.
- **Arbitrage des pratiques — décision propriétaire.** Seuls les musiciens recrutés sont candidats. Ils classent les instruments qu'ils peuvent effectivement pratiquer par compétence correspondante, du niveau le plus élevé au plus faible. Pour le niveau prioritaire, ils choisissent la cible valide et libre la plus proche : stand Wapiti-Strat complet et occupé pour Guitar, siège et station compatibles pour Piano ou Drums. Si aucune cible de ce niveau n'est disponible (absente, invalide, occupée, réservée, déchargée, inaccessible ou hors restriction), ils essaient le niveau de compétence suivant. À compétence égale, la distance décide, puis un départage stable garantit le même résultat.
- Les contraintes communes d'éligibilité sont appliquées avant le classement : statut RECRUITED, éveillé, hors demande de sommeil et de session active, besoins Food/Rest suffisants, fatigue sous le seuil de reprise, compétence non plafonnée. Un instrument sans mécanique de pratique disponible pour le personnage n'est pas candidat. Un lease runtime réserve la cible gagnante pendant l'approche et la séance, puis est libéré à l'arrêt; il ne persiste pas après rechargement.
- L'arbitrage choisit l'instrument et sa cible sans remplacer les mécaniques propres à chaque pratique. La guitare existante reste la référence : seule la Wapiti-Strat du stand est prise, pratiquée puis rendue au stand ou déposée selon son cycle actuel.
- Les descriptions alimentaires ne révèlent pas les valeurs internes. La cadence de faim est fonction de l'intervalle persisté dans le catalogue du profil; les habitudes textuelles doivent refléter ce comportement réel. Aucun filtre de préférence par aliment n'est inclus pour le moment.
- Les dialogues sont des données de localisation, sous `en_us.json`; aucun service génératif ni appel externe n'est requis. `fr_fr.json` conserve pour l'instant des valeurs anglaises provisoires; ce n'est pas une traduction française livrée.
- La progression Guitar, Piano et Drums par pratique est implémentée et persistée. Bass possède des données de compétence, mais n'a pas encore de cible de pratique dans ce jalon.

Ces décisions priment sur les passages ci-dessous qui décrivent encore les interfaces, profils, calendriers ou états comme « à concevoir ». Les critères d'acceptation visuels et multijoueurs restent à vérifier manuellement par le propriétaire.

## Périmètre et frontières

Musicians prend en charge l'entité, le frigidaire, les visites, l'autonomie, le recrutement, les groupes, les lits, les besoins et les spectacles. Les instruments, l'audio, le Drum Roll et les animations musicales restent dans leurs systèmes existants. Des interfaces d'intégration étroites doivent permettre de détecter les instruments puis de consommer les événements musicaux sans changer leur autorité. Le contrat cible est que le Drum Roll commande les événements et que les animations les suivent ; l’existence et la réutilisabilité d’une API événementielle restent à vérifier. Les vrais joueurs et les NPC doivent pouvoir coexister sur scène.

## Organisation Gradle et frontières des mods

Le projet Toolkit conserve sa racine, ses sources et son JAR ; `musicians/` est un sous-projet Gradle du même dépôt avec ses propres sources, ressources, métadonnées et sortie. Le mod `wapiticraft_musicians` dépend du mod `wapiticraft_tools`, jamais l'inverse. La compilation utilise `compileOnly project(':')` et les métadonnées déclarent Toolkit requis `[0.2.33,)`, Minecraft `[1.21.1]` et NeoForge `[21.1.233,)`. Toolkit a lui-même une dépendance requise à Create `[6.0.10,6.1.0)`. Les classes Toolkit ne sont pas intégrées au JAR Musicians. Le fonctionnement effectif des deux mods et de leur distribution reste à vérifier.

Le sous-projet déclare les sources des deux mods pour les runs ModDev, et des répertoires séparés `musicians/run/client`, `musicians/run/dev-server` et `musicians/run/gametest` ; le serveur de distribution est indépendant dans `musicians/run/server`. Les propriétés de version et d'identifiant de Musicians sont distinctes de celles de Toolkit. La version de Toolkit est celle de ses métadonnées, pas celle de son nom de fichier. La configuration et les runs sont à valider par chargement effectif ; une dépendance de compilation ne suffit pas à prouver la découverte des mods. Voir la [documentation NeoForge des fichiers de mod](https://docs.neoforged.net/docs/1.21.1/gettingstarted/modfiles/) et [ModDevGradle](https://github.com/neoforged/ModDevGradle).

La base constatée est Minecraft 1.21.1, NeoForge 21.1.233 et Java 21. Les commandes candidates et les contraintes d'isolation sont décrites dans [tests.md](tests.md). La chaîne exacte de distribution reste à confirmer.

## État et données

Chaque musicien possède une identité stable, un nom, une référence de skin et un type de modèle Classic ou Slim, une référence de frigidaire (dimension et position, avec identité stable à concevoir) et un statut explicite. `VISITOR` est temporaire, sans besoin permanent ni lit ; `RECRUITED` est permanent, appartient à un groupe et peut recevoir un lit et des besoins. Le recrutement doit former une transition logique atomique entre le groupe et le changement de statut, annuler l'échéance de départ et conserver identité et apparence. Les garanties physiques en cas de panne entre sauvegardes et leur récupération restent à concevoir et tester. Les transitions invalides ou concurrentes doivent être refusées côté serveur. La gestion d'un départ ultérieur pour négligence reste à définir ; elle ne doit pas être confondue avec l'expiration d'un visiteur.

L'entité conserve ses données persistantes ; les associations nécessitant une recherche globale ou des contrôles d'unicité doivent être conservées dans des données de monde appropriées, autoritaires côté serveur. Le stockage exact et la synchronisation client/serveur restent à concevoir. Versionner les données et prévoir les migrations avant toute modification du format. Dimension, UUID, références absentes, destruction et reconstruction d'un frigidaire ou d'un lit exigent une politique explicite ; ne jamais supposer qu'une position seule garantit la même identité.

## Frigidaire et cycle quotidien

Le même bloc fabrique une communauté : apparition, ralliement et inventaire alimentaire. Chaque frigidaire possède sa zone et ses associations ; le rayon, les limites par frigidaire et monde, les conditions de terrain, dimensions et créneaux de visite restent à valider. Une date Minecraft et l'identité du frigidaire permettent de limiter les apparitions à une tentative par jour selon une politique à définir. Le moment précis de fin de journée doit être choisi avant implémentation.

La date d'expiration du visiteur et le dernier jour traité doivent être persistants. Au chargement d'une entité ou du frigidaire, réconcilier les échéances avec le temps du monde, y compris après redémarrage et chunks déchargés : un visiteur expiré non recruté repart, un recruté reste ; aucune duplication ni accumulation rétroactive automatique sans règle approuvée. Les modifications de temps, le sommeil et les sauts de plusieurs jours nécessitent des tests explicites et une politique déterministe. Aucune simulation continue n'est imposée aux chunks déchargés. La suppression contrôlée doit préserver les données pertinentes et éviter tout chargement forcé de chunks.

## Vie autonome et rendu

Navigation et pathfinding Minecraft/NeoForge existants sont à examiner avant choix entre objectifs et système de comportements ; les déplacements respectent les obstacles et une zone configurable. Une activité sociale bornée rapproche deux musiciens, les fait se regarder puis reprendre leur route. Le ralliement alterne avec d'autres activités pour éviter l'immobilité. Un détecteur d'instruments existants doit permettre de s'approcher et d'observer, sans jouer ; limiter fréquence et portée des recherches et vérifier le comportement des cibles disparues. Aucune animation musicale personnalisée au prototype ; déplacement et interaction ordinaires, modèles Classic et Slim côté client.

## Skins

Prévoir une référence stable, variante Classic/Slim, fallback livré localement, cache local borné et fonctionnement multijoueur : le serveur transmet une identité/description autorisée, chaque client résout et affiche sans bloquer le serveur. Les sources, droits d'usage, politique réseau, invalidation et limites du cache, confiance et échec hors ligne sont à étudier. Comparer les solutions existantes et leurs licences avant toute réutilisation ; aucune dépendance externe nouvelle sans validation. Les noms et skins restent inchangés au recrutement et après redémarrage.

## Recrutement, groupes, logement et besoins

L'interaction présente profil, statut, spécialité et groupe ; elle demande au serveur de recruter un visiteur dans un groupe avec responsable et membres. Concevoir les identifiants pour plusieurs groupes même si une première interface limite à un groupe par joueur. Les conditions et coûts restent ouverts.

Les lits sont attribuables, réattribuables et persistants, avec exclusivité, validation du bloc et gestion de destruction, dimensions et chunks déchargés. Le sommeil utilise les mécanismes appropriés après étude. Les visiteurs n'ont pas besoin de lit. Les besoins des recrutés couvrent nourriture, logement et repos, quel que soit le mode du joueur. La nourriture est réellement retirée de l'inventaire du frigidaire ; types acceptés, cadence, satisfaction et conséquences sont à proposer et faire valider avant codage. Éviter les pénalités arbitraires liées au déchargement.

Pour Create, exposer à terme la capacité d'inventaire NeoForge appropriée et vérifier en jeu l'insertion, les limites et la concurrence avec la consommation. Create est déjà déclaré `compileOnly` dans le projet ; cela ne garantit pas sa présence à l'exécution. Une dépendance directe ou nouvelle n'est pas automatiquement autorisée.

## Spectacles et musique

Un spectacle associera groupe, salle, horaire, prix, billets, recettes et spectateurs villageois ; les parcours, places, achats et budgets de population doivent rester bornés. La réputation est optionnelle. La représentation des spectateurs et transactions doit être persistante et résistante aux doubles achats, déconnexions et redémarrages. Ces détails seront conçus dans leur phase.

Plus tard, attribuer des instruments existants et réutiliser les systèmes d'animation et audio compatibles. Batterie envisagée : musicien assis sur banc Create au Drum Pad, baguettes, animations déclenchées par les événements du Drum Roll. Plusieurs NPC doivent pouvoir être synchronisés pour captation locale et multijoueur, sans exiger un joueur par personnage.

## Décisions ouvertes avant les phases concernées

1. Confirmer le dépôt, l'artefact et la procédure de distribution principale ; valider l'emplacement proposé.
2. Choisir limites de population, rayons, plage de visite, règles de sauts temporels et de frigidaires détruits/transférés.
3. Choisir sources, droits et stratégie de cache/fallback des skins ; analyser les licences des solutions existantes.
4. Définir groupes, responsable, autorisations, coûts et comportement si groupe ou joueur disparaît.
5. Fixer critères de logement, alimentation, seuils et conséquences ; validation préalable obligatoire.
6. Déterminer les interfaces Create et les versions réellement présentes dans l'environnement de test ; aucune nouvelle dépendance sans approbation.
7. Définir transactions, capacité, spectacle, synchronisation musicale et contraintes de performance.
8. Choisir l'emplacement physique du monde de test et ses paramètres d'isolation avant tout lancement.

## Pistes à examiner

`WapiticraftTools.java` et `ModRegistry` sont des points d'entrée propres au Toolkit à examiner pour comprendre ses interfaces, sans y rattacher les registres Musicians. Le sous-projet `musicians` est déclaré dans `settings.gradle`. Le nom du JAR est actuellement fixé à `wapiticraft_tools-0.1.0.jar` tandis que la version du mod vaut `0.2.33` ; vérifier la chaîne de distribution plutôt que déduire sa version du nom du fichier. `DrumMatPlayback.playStep`, `GuitaristAnimation` et `api/GuitarInstrument` sont des pistes d'intégration futures, sans API NPC ni compatibilité garantie à ce stade.

Pour les skins, [Social Player Mobs](https://modrinth.com/mod/interactive-player-mobs/version/v0.64.0%2Bneoforge-1.21.1) constitue un précédent NPC NeoForge 1.21.1 avec skins locaux/en ligne et variantes Classic/Slim ; sa licence déclarée PolyForm Shield doit être vérifiée et étudiée avant réutilisation. [SkinRestorer](https://github.com/Suiranoil/SkinRestorer) déclare une licence MIT et propose des profils joueurs ; la licence doit être vérifiée avant réutilisation ; la compatibilité NPC n'est pas démontrée. [SkinsAndCapes](https://github.com/CodeAndCubes/SkinsAndCapes) propose notamment un cache de skins joueurs ; sa licence et la compatibilité NPC doivent être vérifiées. Il s'agit de pistes d'étude, sans adoption ni copie de code.
