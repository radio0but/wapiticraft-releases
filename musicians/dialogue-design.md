# Interfaces de conversation et profils

Les dialogues de cette itération sont des conversations scénarisées et localisées, sans service externe. La langue de départ est l'anglais. Toutes les phrases, biographies, questions, réponses, boutons et états d'interface doivent être des clés de traduction; `en_us.json` constitue la source anglaise. Le fichier `fr_fr.json` est temporairement un jeu de valeurs anglaises et ne prétend pas être une traduction.

## Parcours de l'interface

Un clic droit ouvre la fenêtre du personnage. Elle montre son portrait dérivé du skin local, son nom, son statut, sa biographie et sa réponse courante. Le joueur peut interroger la personnalité, demander son niveau Guitar, Bass, Piano/Keyboard ou Drums, puis fermer ou proposer le recrutement. Le recrutement présente une confirmation explicite. Il n'est pas effectué par un deuxième clic droit.

Les visiteurs comme les musiciens déjà recrutés ont un état de conversation adapté. La fermeture/retour doit fonctionner. Le client envoie un choix identifié; le serveur valide la session, la distance, l'entité, le statut et le recrutement avant de répondre ou de modifier le groupe. Les réponses ou changements d'état sont renvoyés au client.

## Catalogue des profils

Le catalogue versionné est `src/main/resources/data/wapiticraft_musicians/musician_profiles.json`; les biographies et dialogues sont dans `assets/wapiticraft_musicians/lang/en_us.json`. Chaque profil a un ID stable, un jeu de dialogue, un intervalle de faim et quatre niveaux initiaux. Les 20 profils sont attribués au visiteur lors de sa création; ils restent identiques après sauvegarde, redémarrage et recrutement. Les compétences sont persistées avec l'entité et les seuils de réponse distinguent débutant, expérimenté et expert.

Les descriptions donnent un indice qualitatif sur les habitudes alimentaires. Les valeurs numériques restent internes et ne doivent pas apparaître dans les biographies. La cadence réellement utilisée doit correspondre au texte : un intervalle court signifie que le musicien a plus souvent faim, tandis qu'un intervalle long correspond à un appétit léger ou à des repas oubliés. Pour l'instant, aucun type d'aliment préféré n'est appliqué; les profils modifient la fréquence de faim seulement.

## Extension future

Ajouter un profil ou une conversation ne doit demander aucune modification de code Java : fournir les données du profil et les clés de localisation associées. Les compétences pourront progresser ultérieurement par la pratique, selon l'instrument utilisé, le temps, le niveau initial, la personnalité et le bien-être. Le système d'entraînement est documenté à la feuille de route et n'est pas implémenté dans ce jalon.

## Validation restant à faire

Une compilation ne valide pas le portrait, la mise en page, l'utilisation des boutons, les réponses selon profil/compétence, la confirmation du recrutement, la synchronisation serveur-client ni la persistance réellement observée. Ces points figurent dans le protocole manuel de `tests.md` et attendent l'essai du propriétaire.
