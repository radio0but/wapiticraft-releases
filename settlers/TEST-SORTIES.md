# Sorties et billetterie — validation locale

Aucun de ces essais ne doit être fait sur le serveur public ni sur le profil Wapiticraft habituel.

## Restaurant (Settlers seulement suffit)

1. Poser une **Shop Sign**, choisir **Restaurant**, définir la zone et son entrée comme pour les autres commerces.
2. Placer une **Shop Shelf** dans la zone et y mettre de vrais aliments. Un Settler affamé va prendre une **Restaurant Chair** libre, manger un aliment du stock, puis libérer la chaise. Laisser au moins une case où il peut se tenir à côté de la chaise. Plusieurs résidents peuvent manger ensemble sur des chaises différentes.
3. Viser un Settler : **PV**, **Faim** (points de nourriture restants) et **Intérêt**. La jauge d’intérêt monte à 100 après un repas. Les trois jauges disparaissent dès qu’on regarde ailleurs.
4. Parler au Settler et demander ce qui lui manque. Il distingue un magasin absent d’un magasin aux étalages vides. Un adulte curieux, sans partenaire ni enfant à charge, peut partir lorsqu’il manque d’intérêt sur la durée. Il marche réellement, conserve sa faim et peut se fixer près d’un commerce qui l’intéresse s’il y trouve un lit accessible. Les déplacements reprennent quand sa zone est à nouveau simulée, sans charger le monde de force.

## Spectacle (Settlers + Musicians)

1. Configurer le spectacle, sa scène, les musiciens et une source sonore **comme d’habitude** dans Musicians.
2. Délimiter la **Concert Hall** avec une Shop Sign. La vraie scène inscrite au contrat et les **Concert Seats** doivent être dans la zone. Laisser une allée et orienter les fauteuils vers la scène.
3. Délimiter une **Box Office** distincte. Poser une **Ticket Printer** à l’intérieur. L’étalage est facultatif. Comme organisateur ou admin, faire un clic droit sur l’imprimante avec le contrat lié à un spectacle programmé. Le contrat n’est pas consommé.
4. Mettre du papier par le dessus, ou cliquer avec du papier. Les joueurs peuvent prendre un billet à main vide; accroupi à main vide, tu vois le diagnostic et le nombre de places sans retirer de billet. Les Settlers prennent un billet directement à l’imprimante ou à l’étalage. La sortie peut garder neuf billets, ou alimenter un étalage par le côté/dessous. L’impression s’arrête après un billet par siège, même avec plusieurs imprimantes reliées au même spectacle.
5. Dès la mise en vente, les fans de musique se pressent. Ceux qui aiment la musique en deuxième viennent ensuite, et les curieux plus tard, tant qu’il reste des billets. Environ une minute avant le spectacle, ils vont au fauteuil indiqué; un Settler déjà couché peut se lever s’il a un billet. Si tu prends un billet toi-même à l’étalage, fais un clic droit sur le fauteuil indiqué pendant l’admission. Un billet utilisé ne permet pas d’asseoir une deuxième personne.
6. Un spectacle complet remplit l’intérêt. Un spectacle écourté n’a pas le même effet. Un billet lié à une ancienne date, à une scène modifiée ou à un spectacle annulé n’ouvre pas la nouvelle séance.

Les Ponders sont en français et en anglais : chaise de restaurant, imprimante et fauteuil. Le lot n’ajoute pas de monnaie ni de prix aux billets.

## Quand un Settler croise un musicien

Avec les deux mods, les Settlers ne reconnaissent un musicien qu’à portée et dans leur champ de vision. Un mur plein bloque la rencontre. Les fans parlent spontanément du musicien et se souviennent de son nom. Les fans les plus expressifs peuvent ouvrir une conversation en s’exclamant avant même de dire bonjour. Les résidents indifférents peuvent raconter l’avoir croisé si on leur pose la question, mais n’en tirent pas de gain d’intérêt.

## Essais reproductibles

Depuis cette copie de développement avec Java 21 et le cache Gradle local :

```sh
./gradlew --offline :settlers:build :musicians:build
python validation/dialogue-catalog-check.py
python validation/venues-smoke.py solo
python validation/venues-smoke.py musicians
python validation/venues-smoke.py combined
python validation/venues-smoke.py fans
python validation/venues-smoke.py rush
```

Chaque essai Minecraft utilise un monde jetable et écoute seulement sur 127.0.0.1.

## Résultats contrôlés en bac à sable

- Settlers seul : deux résidents réellement assis en même temps, deux aliments consommés, faim de 5/20 à 13/20, intérêt à 100.
- Migration : départ d’un résident curieux, marche sans téléportation, puis installation vérifiée près d’une librairie en stock et d’un lit libre dans un scénario d’arrivée.
- Mods ensemble : deux imprimantes concurrentes prennent huit feuilles; deux fauteuils donnent deux billets, six feuilles restent. Un résident prend le billet à l’étalage, monte sur le vrai siège Create, puis finit un spectacle WAV et récupère 100 d’intérêt.
- Musicians seul : démarrage et commande de concert fonctionnels sans Settlers.
- Le profil habituel, le monde de test habituel et le serveur public n’ont pas été modifiés.

Les résultats d’essai sont des validations de développement. Ils ne remplacent pas la validation manuelle en jeu par Marc-André.

## Sortie des musiciens et demandes des fans

- Un musicien recruté et libre peut quitter son repère de **midi à 14 h Minecraft** (ticks 6000 à 8000). Les spectacles du jour, le coucher et le retour d’un instrument emprunté gardent leur priorité. La sortie ne se répète pas si l’on recule l’horloge le même jour.
- Il emprunte les chemins et les portes, s’arrête près d’un joueur, d’un villageois ou d’un Settler, puis rentre à 14 h. S’il a de l’appétit et que son frigo contient de la nourriture, il y prend un vrai repas. Sa routine de pratique reprend ensuite.
- Un fan se rappelle ses artistes rencontrés. Il peut demander de programmer son favori à l’ouverture d’une discussion, au plus une fois par jour Minecraft, ou en réponse à « Qui devrais-je booker ? ». Une seule nouvelle rencontre ne remplace pas automatiquement son favori. Aucune demande ne créera un contrat toute seule.
- Vérifié dans deux mondes jetables : un vrai détour par la porte, une rencontre, le maintien à la maison d’un musicien déjà programmé, retour au même frigo, consommation de pain, reprise du chant, stabilité du favori puis changement après de vraies rencontres répétées.
- Reproduire : `python validation/community-walk-smoke.py` pour les deux mods et `python validation/community-walk-smoke.py solo` pour Musicians avec un villageois vanilla.
