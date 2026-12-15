# Wapiticraft Settlers

Module NeoForge 1.21.1, identifiant `wapiticraft_settlers`. Depuis la racine, `./gradlew :settlers:build` construit le JAR dans `settlers/build/libs/`. Les drapeaux de colonie sont posables et expirent 30 jours Minecraft après leur pose. Un seul par chunk attire un habitant par jour au maximum. L’état est sauvegardé par dimension et par chunk.

## Frontières des données

| Propriétaire futur | Données et contrat |
| --- | --- |
| Entité habitant | Son UUID Minecraft, un identifiant d’apparence locale, l’UUID du territoire, un identifiant éventuel de résidence, ses besoins et les faits qu’elle a appris. Sauvegarder en NBT versionné, avec valeurs par défaut pour les champs absents. Le synchroniseur client ne reçoit que les données nécessaires au rendu. |
| Territoire | Un `SavedData` serveur attribue un UUID stable au territoire et tient son registre d’habitants et de résidences. Une résidence référence sa dimension et les positions de couchage. Une revendication de lit survit au déchargement du chunk et se vérifie au prochain chargement. |
| Besoins et stocks | Les besoins appartiennent à l’habitant. La quantité réelle appartient au conteneur. Un fait « nourriture vue ici » garde le lieu et le moment de l’observation. Vérifier le stock sur place avant de consommer. Un chunk déchargé se traite comme inconnu. |
| Comportements | Les objectifs lisent les données puis réclament les contrôles de mouvement requis. Priorité proposée, du plus urgent au moins urgent : survie immédiate, manger ou dormir, rejoindre la résidence, activité, promenade. Réévaluer à l’interruption et libérer les réservations temporaires. Ne sauvegarder ni chemin ni instance de Goal. |
| Dialogue | Filtrer la banque existante d’après les faits effectivement connus. Trier les identifiants de réplique éligibles, choisir dans cet ordre avec un curseur propre à l’habitant et au sujet, puis sauvegarder ce curseur. Une même clé et des paramètres identiques vont aux deux clients via `Component.translatable`. FR et EN ont les mêmes clés et arguments. Si aucun fait ne répond, utiliser la réponse d’ignorance de la banque. |
| Apparence | Gabarit humain neutre indépendant, identifiant local stable et apparence générique de repli dans le namespace Settlers. Ressources du renderer exclusivement côté client. |
| Spectacles | Musicians possède scènes, contrats, billets, programmation et éventuelle passerelle. Un futur adaptateur facultatif peut échanger des identifiants et faits publics lorsque les deux modules sont présents. Aucun objectif Settlers ne référence les classes de Musicians. |

## Navigation vérifiable

Dans les sources Musicians de l’instantané, `MusicianEntity.registerGoals` active l’ouverture des portes sur `GroundPathNavigation` et installe `OpenDoorGoal`. `ShowPathNavigation.findShowPath` évalue plusieurs positions d’approche, exige `Path.canReach()` et rétablit le budget de recherche après le calcul. `ShowTravelGoal` cherche aussi des approches à des hauteurs différentes. Ces règles peuvent se réimplémenter contre les API Minecraft pour une porte de résidence ou un conteneur.

Le GameTest Musicians `ShowRouteGameTests.musicianDetoursViaDoor` ferme un mur, insère une porte en bois aux deux moitiés, vérifie un nœud de chemin à la porte, puis exige que le PNJ atteigne réellement l’autre pièce. Son sol est plat. Pour Settlers, ajouter une marche montante, une descendante, puis une issue bloquée après le départ. Vérifier l’arrivée réelle ou l’abandon propre, sans téléportation. `MusicianNeeds.BedClaims` et `MusicianEntity.addAdditionalSaveData/readAdditionalSaveData` illustrent la séparation entre propriété globale et mémoire personnelle.

## Fondation et relais

Le registre de l’Overworld sauvegarde les drapeaux et leurs jours de pose, séparément par dimension et par chunk. Le premier drapeau encore valable est actif; les suivants attendent, mais leur propre calendrier continue. Leur ordre de pose tranche les égalités, même après redémarrage. Poser un drapeau, en casser un ou perdre les habitants n’efface pas la dernière arrivée du chunk. Les anciens mondes conservent le calendrier d’un drapeau encore actif, sans garder l’interdiction mondiale de replanter.

Une arrivée est possible dès le jour de pose si une case sûre est libre. Quand le drapeau actif disparaît, le suivant peut prendre le relais pour le temps qui lui reste. Les jours manqués ne s’accumulent pas; un chunk déchargé n’est pas forcé au chargement. L’expiration retire le bloc sans dégât ni butin. La recette de survie coûte quatre blocs d’or, un diamant, une laine (toute couleur) et un bâton.

Les habitants éveillés qui n’ont rien de prioritaire à faire se promènent autour de leur lieu d’arrivée ou de leur lit s’ils en ont un. Cette promenade cède le passage au retour au lit. Les anciens habitants prennent leur position actuelle comme repère au premier chargement.

Pour une future réconciliation après un arrêt brutal, enregistrer dans le SavedData la réservation et un UUID d’habitant dérivé du territoire et du jour. Réconcilier cette même identité avec l’entité sauvegardée au chargement, sans faire apparaître de nouveau candidat tant que l’issue d’une réservation est inconnue. Ne jamais parcourir les jours sautés. Le futur système de naissances prend le relais selon le logement disponible, les besoins satisfaits et les réserves observées. Les seuils et fréquences restent à définir.

## Gabarit client et test du calendrier

`client.SettlerRenderer<T extends Mob>` est le point d’entrée graphique préparé pour la future entité. Son constructeur accepte le contexte NeoForge du renderer. Lors de l’enregistrement client de l’entité, fournir `SettlerRenderer::new` comme fabrique. Il utilise la géométrie vanilla `ModelLayers.PLAYER` à bras classiques et une apparence neutre originale de Settlers, `assets/wapiticraft_settlers/textures/entity/settler_neutral.png` (PNG RGBA 64 × 64, seconde couche transparente). Aucun téléchargement de skin. Une entité enregistrée sera nécessaire pour observer ce rendu en jeu.

Depuis la racine de la copie, le test autonome utilise seulement un JDK et écrit sous `settlers/build/` :

```sh
mkdir -p settlers/build/domain-check
javac -d settlers/build/domain-check \
  settlers/src/main/java/fr/wapiticraft/settlers/domain/FoundingCampaign.java \
  settlers/src/test/java/fr/wapiticraft/settlers/domain/CampaignCheck.java
java -ea -cp settlers/build/domain-check fr.wapiticraft.settlers.domain.CampaignCheck
```


## Premier commerce automatisable

Voir [Tester les magasins](TEST-MAGASINS.md). Les besoins, centres d’intérêt et souvenirs d’un habitant sont séparés. La première mémoire conserve six boutiques visitées, leur nom au moment de la visite, la catégorie, la date, le résultat et éventuellement un article. Les dialogues tirent des variantes localisées depuis ces faits, sans modèle d’IA en jeu. L’identité inclusive, les traits héritables, les liens familiaux, la réputation des commerces et la mémoire des spectacles restent des couches futures indépendantes.

Voir aussi [la fiche de conception d’un Settler](PROFIL-SETTLER.md) pour les attributs et leurs rôles dans les dialogues.
