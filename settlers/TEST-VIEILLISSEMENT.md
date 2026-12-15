# Âge et vieillissement des Settlers

- L'âge avance d'un tick lorsqu'un Settler est simulé. Un jour d'âge = 24 000 ticks actifs (20 minutes à 20 TPS). Dormir, `/time set`, `/time add` et le temps passé hors ligne ou dans un chunk non simulé ne rattrapent pas l'âge. Le calendrier continue de servir aux horaires, drapeaux et dates de l'arbre.
- Un enfant passe 3 à 6 jours d'âge au berceau. Si sa durée d'enfance vaut C, il peut avoir des enfants dès C et avant 6 × C; sa durée de vie est tirée une fois entre 7 × C et 9 × C. Les deux parents doivent être fertiles et répondre aux conditions de nourriture, de logement et de berceau. Un seul enfant au berceau par couple.
- Drapeau, œuf et anciens habitants sans âge commencent jeunes adultes. La progression des enfants existants est conservée. Un décès naturel apparaît comme **Vieillesse / Old age** avec l'âge au décès dans l'arbre du panneau; un cimetière configuré peut recevoir la tombe.

## Essai rapide (administrateur, instance de test)

1. Place un œuf de Settler à l'écart. À côté de lui, lance `/settlers age inspect @e[type=wapiticraft_settlers:settler,sort=nearest,distance=..4,limit=1]`. Repère l'âge et sa durée de vie. Le panneau montre l'âge en sélectionnant sa fiche.
2. Lance `/settlers age advance @e[type=wapiticraft_settlers:settler,sort=nearest,distance=..4,limit=1] 1` pour lui ajouter un jour. Remplace **1** par le nombre de jours restant jusqu'à sa limite pour tester le décès. Le raccourci ne modifie ni l'heure ni les autres habitants.
3. Rouvre son dossier au panneau et vérifie **Vieillesse / Old age** et son âge. Si un cimetière proche est défini, vérifie la nouvelle tombe.
4. Pour vérifier les générations, donne à un jeune couple un lit double, assez de place pour un berceau et de la nourriture. À la naissance, inspecte l'enfant, puis avance uniquement cet enfant de sa durée d'enfance (3–6). Il quitte son berceau; des parents encore fertiles peuvent avoir un autre enfant lors d'une nuit suivante.
