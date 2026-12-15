# Bureau des contrats et prototype de spectacle

## Bureau des contrats — programmation persistante

Le Bureau des contrats est une voie distincte du prototype de commandes `/musiciansconcert` décrit plus bas. Il sert à préparer un horaire et des copies papier; il ne démarre pas le spectacle.

Recettes:

- **Contrat de spectacle vierge** : recette sans forme de 3 papiers.
- **Bureau des contrats** : recette formée, 8 planches de chêne autour d'une table de cartographie au centre, avec 2 papiers au milieu des rangées gauche et droite.

Utilisez le bureau pour ouvrir l'écran. Tenez un contrat vierge et choisissez **Create Original** pour le déposer comme original dans le bloc. L'écran affiche le jour/heure Minecraft actuels, une date future, son délai et une estimation quand l'horloge est fiable. Les commandes de jour, heure et minute modifient la cible; **Program Show** crée l'événement, ou **Reschedule Show** révise le même événement. Une programmation passée ou au-delà de 36 500 jours est refusée. Seul le propriétaire qui a programmé l'événement peut le reprogrammer. **Create 2 Copies** imprime deux contrats datés; ces papiers sont des copies et indiquent de vérifier l'original au bureau si leur horaire est périmé. Détruire le bureau rend l'original stocké.

L'original porte un UUID canonique. Les deux copies conservent ce même UUID et un marqueur de copie : elles ne peuvent pas créer un second événement. L'événement est stocké dans les données persistantes de l'Overworld, séparément du bloc et des chunks chargés. Une copie physique n'est qu'un état imprimé; le bureau et son horaire serveur font autorité.

Les dates sont converties depuis l'heure civile choisie vers les ticks absolus de `dayTime` de l'Overworld sauvegardé. Le jour Minecraft vaut 24 000 ticks et l'heure 1 000 ticks; il y a 1 440 minutes affichables par jour, soit une minute toutes les 16⅔ ticks en moyenne. Les conversions arrondissent au tick le plus proche. Le tick `dayTime=0` affiche 06:00; par conséquent midi correspond au tick 6 000 et minuit au tick 18 000. L'écran et la lore des copies utilisent la même conversion aller-retour. L'horaire n'est jamais recalculé à partir du TPS. L'estimation en secondes utilise une moyenne lissée de mesures serveur réelles et reste indisponible pendant le réchauffement, si l'horloge est peu fiable ou si le cycle jour/nuit est figé. Une échéance atteinte/dépassée ou un saut d'heure du monde marque durablement l'événement **Needs rescheduling**. Un balayage serveur périodique réconcilie les événements, même sans écran ouvert et sans charger les lieux. L'incertitude d'estimation seule ne supprime pas l'horaire.

**Limites actuelles :** programmer un événement ne lance ni musique, ni Drum Roll, ni animation, ni déplacement d'un musicien ou d'un spectateur. Aucun démarrage automatique n'est prévu dans cette tranche. Le statut « Needs rescheduling » est une demande d'intervention, pas un lancement ou un déplacement automatique. L'écran et le comportement en jeu restent à vérifier manuellement.

## Prototype de spectacle par commandes (`/musiciansconcert`)

Ces commandes expérimentales exigent le niveau opérateur 2. Elles ne démarrent pas la musique et ne commandent pas le Drum Roll.

* `/musiciansconcert start <prix>` démarre un spectacle dans la dimension courante, à la position du joueur ; le prix est de 0 à 64 émeraudes.
* `/musiciansconcert status` indique l'état, le nombre d'entrées et la recette.
* `/musiciansconcert stop` l'arrête ; seul le responsable peut l'arrêter ou retirer la recette.
* `/musiciansconcert collect` remet les émeraudes au responsable, ou les dépose si son inventaire est plein.
* `/musiciansconcert assign` confie la guitare Toolkit tenue au musicien engagé le plus proche (cinq blocs) ; `/musiciansconcert unassign` la récupère. L'assignation seule ne lance ni animation musicale ni son.

Le prix doit être réellement présent dans l'inventaire du villageois adulte. Les villageois capables de payer à moins de 24 blocs sont dirigés vers le point de spectacle ; ils ne sont débités qu'à leur arrivée à quatre blocs. Le nombre d'entrées est limité à seize. Les recettes et la liste des spectateurs sont conservées dans les données de la dimension. En pratique les villageois ne possèdent pas nécessairement d'émeraudes : utiliser un prix de zéro pour tester le déplacement sans fabriquer d'argent. Ce prototype manuel reste séparé du Bureau : il ne lit pas les horaires persistants des contrats.

Il s'agit d'une première mécanique, pas du système de spectacle complet : il manque notamment billets physiques, sièges, interface de groupe, départ ordonné, réputation, performances et lien aux événements du Drum Roll. Les déplacements des villageois peuvent être interrompus par leur IA. La transaction entre l'inventaire du villageois et la recette n'est pas garantie atomique lors d'un crash. Il n'y a pas de simulation lorsque la zone de la scène est déchargée. Le comportement et le rendu en jeu sont à vérifier manuellement.
