# Lits Settlers · banc de test isolé

- Lit de Settler : un lit bleu vanilla et une planche de sapin, sans ordre de fabrication.
- Même géométrie que Musicians; modèles embarqués dans le JAR Settlers, sans dépendance à Musicians.
- Un Settler sans lit recherche automatiquement un lit libre et accessible dans les environs (32 blocs, 8 blocs de dénivelé). Pas d’affectation manuelle.
- Le propriétaire est enregistré par UUID. La place est identifiée par dimension et position de la tête du lit, et la réservation reste après redémarrage. Casser l’une des moitiés ou la mort de l’habitant libère la place. Un passage temporairement bloqué ne réassigne pas le lit.
- La nuit, les habitants marchent jusqu’à une case accessible à côté de la tête du lit, puis prennent la pose de sommeil. Ils se lèvent le matin sans abandonner la réservation. Les arrivées du drapeau ne dépendent toujours pas des lits disponibles.

## Répéter le contrôle local sans Codex

Depuis la racine de la copie Settlers :

```sh
bash scripts/test-settlers.sh build     # Compilation hors ligne du seul module Settlers
bash scripts/test-settlers.sh test      # Drapeaux, déplacements et lits en mondes jetables; empreinte du JAR testé
bash scripts/test-settlers.sh install   # Uniquement avec le client de test fermé et sans joueur dans le village
```

L’installation exige cette empreinte. Elle conserve les anciens JAR et une sauvegarde vérifiée du village. Elle refuse les chemins différents de la copie et du profil de test. Elle n'utilise ni sudo, ni serveur public, ni profil Prism habituel.

En jeu : placer deux lits bleus dans des maisons accessibles. Garder une porte en bois et une marche sur un des trajets. Dans le chat en tant qu’opérateur, `/time set night` lance l’essai nocturne; `/time set day` permet de vérifier le réveil. Vérifier séparément le rendu du modèle et de la pose.

## Couples et lits doubles

- Chaque lit bleu isolé est un lit simple. Deux lits bleus ou plus, côte à côte, avec les têtes alignées et orientées pareil, composent **un seul lit double de deux places**. Une rangée de trois ne loge donc ni trois habitants ni un couple plus un célibataire.
- Pour loger un deuxième couple, laisse un bloc vide entre les deux rangées. Deux lits opposés, en quinconce ou tête contre tête ne forment pas un lit double.
- Laisse un passage au pied des lits. Les Settlers doivent être capables de rejoindre leurs deux accès; une réservation ne force pas le passage à travers un mur.
- Après plusieurs rencontres compatibles, deux adultes peuvent former un couple. Ils libèrent leurs lits simples immédiatement. Ils ne reprennent pas de lits simples s’ils attendent un lit double. La réservation des deux places se fait ensemble. Le lien est conservé sans logement et après redémarrage.
- Dans leurs déplacements, celui qui cherche à manger passe devant, sinon le même partenaire mène par défaut. L’autre suit au-delà de quelques blocs; les portes et les couloirs sont traversés à la file. Pas de téléportation ni de changement de partenaire quand un des deux sort des chunks chargés.
- On peut demander à un Settler avec qui il est en couple dans la fenêtre de dialogue. Les cœurs signalent un nouveau couple; les rencontres ne sont pas toutes réciproques.
- Casser un des deux lits occupés fait libérer la réservation partagée. Le couple reste ensemble et peut prendre un autre lit double ou reprendre le même après réparation. Le décès libère les places sans retirer le souvenir du partenaire. Les naissances ne font pas partie de ce lot.

`validation/couples-smoke.py` exerce les rencontres, les claims, le déplacement par la navigation, trois lits, un redémarrage froid et la destruction d’un lit dans deux serveurs de test jetables.
